package com.mazharansari.lumi

import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** Thrown when a remote MCP server answers 401; carries the resource_metadata URL from WWW-Authenticate if any. */
class McpAuthNeeded(val metadata: String?) : Exception("The server needs sign-in (OAuth).")

/**
 * MCP authorization (2025-06-18 spec): RFC 9728 protected-resource metadata, RFC 8414 authorization-server metadata,
 * RFC 7591 dynamic client registration, then the authorization-code flow with PKCE (S256) and the resource parameter
 * in a Custom Tab. Redirect: kairo://oauth/mcp, or, for servers that only accept https/loopback redirects, a
 * one-shot loopback listener on http://127.0.0.1:<port>/cb (RFC 8252 section 7.3). Pending sign-ins are persisted
 * encrypted so a process restart while the browser is open does not lose them. Tokens are stored encrypted,
 * refreshed on 401, and revoked (RFC 7009) on disconnect.
 */
object McpOAuth {
    const val REDIRECT = "kairo://oauth/mcp"
    private val rnd = SecureRandom()
    @Volatile private var loop: ServerSocket? = null

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun get(url: String): JSONObject? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 12000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("MCP-Protocol-Version", "2025-06-18")
        if (c.responseCode !in 200..299) null else JSONObject(c.inputStream.bufferedReader().readText())
    }.getOrNull()
    private fun post(url: String, body: String, form: Boolean, basic: Pair<String, String>? = null): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 20000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json"); c.setRequestProperty("Accept", "application/json")
        basic?.let { c.setRequestProperty("Authorization", "Basic " + Base64.encodeToString((enc(it.first) + ":" + enc(it.second)).toByteArray(), Base64.NO_WRAP)) }
        c.outputStream.use { it.write(body.toByteArray()) }
        val txt = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (c.responseCode !in 200..299) error("HTTP " + c.responseCode + " " + txt.take(160))
        return if (txt.isBlank()) JSONObject() else JSONObject(txt)
    }
    private fun origin(u: String) = Uri.parse(u).let { it.scheme + "://" + it.authority }

    /** Dynamic client registration. Some servers (Hugging Face, Miro, GitLab) do not accept the
     *  public-client method "none" and issue a client secret instead, so the method follows what
     *  the authorization server advertises. A strict registration schema that rejects the full
     *  payload gets one retry with the minimal RFC 7591 fields. */
    private fun register(regEp: String, redirect: String, authMethod: String): JSONObject {
        fun body(full: Boolean) = JSONObject().put("client_name", Brand.NAME).put("redirect_uris", JSONArray().put(redirect))
            .put("grant_types", JSONArray().put("authorization_code").put("refresh_token")).put("response_types", JSONArray().put("code"))
            .put("token_endpoint_auth_method", authMethod).also { if (full) it.put("application_type", "native") }.toString()
        return runCatching { post(regEp, body(true), false) }.getOrElse { post(regEp, body(false), false) }
    }

    /** Opens a URL in a Custom Tab when a browser supports it (no library needed: the session extra marks it), else the default browser. */
    fun openTab(url: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        i.putExtras(android.os.Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        i.putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFF1A1918.toInt())
        runCatching { S.app.startActivity(i) }.onFailure { S.app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Discovers endpoints, registers Kairo as a client, and opens the sign-in page. */
    suspend fun begin(s: McpServer, metadata: String?, log: LiveLog): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val o = origin(s.url); val path = Uri.parse(s.url).path.orEmpty().trimEnd('/')
            log.add("step", "OAuth: reading protected-resource metadata")
            val meta = metadata ?: runCatching { probe(s.url) }.getOrNull()
            val prm = meta?.let { get(it) } ?: get(o + "/.well-known/oauth-protected-resource" + path) ?: get(o + "/.well-known/oauth-protected-resource")
            val issuer = prm?.optJSONArray("authorization_servers")?.optString(0)?.trimEnd('/') ?: o
            val ip = Uri.parse(issuer).path.orEmpty().trimEnd('/'); val io = origin(issuer)
            log.add("step", "OAuth: authorization server " + issuer)
            val asm = get(io + "/.well-known/oauth-authorization-server" + ip) ?: get(issuer + "/.well-known/oauth-authorization-server")
                ?: get(io + "/.well-known/openid-configuration" + ip) ?: get(issuer + "/.well-known/openid-configuration") ?: JSONObject()
            val authEp = asm.optString("authorization_endpoint").ifBlank { io + "/authorize" }
            val tokenEp = asm.optString("token_endpoint").ifBlank { io + "/token" }
            val regEp = asm.optString("registration_endpoint").ifBlank { null } ?: error("this service does not allow automatic sign-in registration, so " + Brand.NAME + " cannot authorize it yet")
            log.add("step", "OAuth: registering Kairo as a client")
            val authMethods = asm.optJSONArray("token_endpoint_auth_methods_supported")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val authMethod = when { authMethods.isEmpty() || "none" in authMethods -> "none"; "client_secret_post" in authMethods -> "client_secret_post"; else -> authMethods.first() }
            var redirect = REDIRECT; var server: ServerSocket? = null
            fun tryLoopback(): JSONObject {
                server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")); redirect = "http://127.0.0.1:" + server!!.localPort + "/cb"
                log.add("step", "OAuth: using a loopback redirect; listening on " + redirect)
                return register(regEp, redirect, authMethod)
            }
            // Native-app redirects: try the preferred form first, and on ANY registration refusal
            // try the other (custom scheme <-> loopback). Servers differ on which they accept,
            // and the refusal wording is not a reliable signal.
            val reg2 = if (OneClick.loopback(s.url)) runCatching { tryLoopback() }.getOrElse { e ->
                    runCatching { server?.close() }; server = null; redirect = REDIRECT
                    log.add("info", "OAuth: loopback registration refused (" + (e.message ?: "") + "), trying the app redirect")
                    register(regEp, REDIRECT, authMethod) }
                else runCatching { register(regEp, REDIRECT, authMethod) }.getOrElse { e ->
                    log.add("info", "OAuth: app-redirect registration refused (" + (e.message ?: "") + "), trying loopback")
                    tryLoopback() }
            val clientId = reg2.getString("client_id")
            val verifier = b64(ByteArray(48).also { rnd.nextBytes(it) })
            val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            val state = b64(ByteArray(18).also { rnd.nextBytes(it) })
            // Request the resource's own scopes, minus scopes that belong to another named
            // client (Netlify advertises "claudeai" next to read/write; asking for it as Kairo
            // breaks the authorize page) and minus dangerous account scopes. offline_access is
            // added when the server offers it, so the sign-in can refresh instead of expiring
            // (Vercel's resource metadata lists only "openid").
            val dropScopes = setOf("claudeai", "chatgpt", "openai", "cursor", "vscode", "windsurf", "ema_issuer:manage", "sudo", "admin_mode")
            fun scopeList(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.optString(i) } }.orEmpty().filter { it.isNotBlank() && it !in dropScopes }
            val wanted = scopeList(prm?.optJSONArray("scopes_supported")).ifEmpty { scopeList(asm.optJSONArray("scopes_supported")) }.toMutableList()
            if ("offline_access" in scopeList(asm.optJSONArray("scopes_supported")) && "offline_access" !in wanted) wanted.add("offline_access")
            val scopes = wanted.distinct().joinToString(" ")
            val p = JSONObject().put("id", s.id).put("token", tokenEp).put("client_id", clientId).put("client_secret", reg2.optString("client_secret"))
                .put("auth", authMethod).put("verifier", verifier).put("resource", s.url).put("redirect", redirect).put("revoke", asm.optString("revocation_endpoint")).put("at", System.currentTimeMillis())
            Vault.setSecret("mcppend_" + state, p.toString()); S.choice["mcppend"] = state
            val url = authEp + (if (authEp.contains('?')) "&" else "?") + "response_type=code&client_id=" + enc(clientId) + "&redirect_uri=" + enc(redirect) +
                "&code_challenge=" + challenge + "&code_challenge_method=S256&state=" + state + "&resource=" + enc(s.url) + (if (scopes.isNotBlank()) "&scope=" + enc(scopes) else "")
            server?.let { listen(it) }
            log.add("info", "Opening the sign-in page. Approve access, then you return to Kairo automatically.")
            withContext(Dispatchers.Main) { openTab(url) }
            true
        }.getOrElse { log.add("err", "Sign-in setup failed: " + (it.message ?: "error")); false }
    }

    private fun probe(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 10000; c.readTimeout = 12000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", "application/json, text/event-stream")
        c.outputStream.use { it.write("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"Kairo\",\"version\":\"2.9\"}}}".toByteArray()) }
        val h = c.getHeaderField("WWW-Authenticate") ?: return null; c.disconnect()
        return Regex("resource_metadata=\"([^\"]+)\"").find(h)?.groupValues?.get(1)
    }

    /** One-shot loopback listener: reads GET /cb?code&state, answers a small page that returns to the app, then finishes the sign-in. */
    private fun listen(ss: ServerSocket) {
        runCatching { loop?.close() }; loop = ss
        Thread {
            runCatching {
                ss.soTimeout = 10 * 60 * 1000
                while (!ss.isClosed) {
                    val sock = ss.accept()
                    val line = sock.getInputStream().bufferedReader().readLine().orEmpty()
                    val target = line.split(' ').getOrNull(1).orEmpty()
                    if (!target.startsWith("/cb")) { sock.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); sock.close(); continue }
                    val u = Uri.parse("http://127.0.0.1" + target)
                    val ok = u.getQueryParameter("code") != null
                    val html = "<!doctype html><meta name=viewport content='width=device-width'><meta http-equiv=refresh content='0;url=kairo://oauth/done'><body style='font-family:sans-serif;background:#1a1918;color:#eee;display:grid;place-items:center;height:90vh'><div style='text-align:center'><h2>" +
                        (if (ok) "Connected" else "Sign-in cancelled") + "</h2><p>You can return to Kairo.</p><p><a style='color:#e8875f' href='kairo://oauth/done'>Open Kairo</a></p></div>"
                    val b = html.toByteArray()
                    sock.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.size + "\r\nConnection: close\r\n\r\n").toByteArray() + b)
                    sock.close(); ss.close()
                    android.os.Handler(android.os.Looper.getMainLooper()).post { finish(u.getQueryParameter("state"), u.getQueryParameter("code"), u.getQueryParameter("error")) }
                }
            }
            runCatching { ss.close() }
        }.apply { isDaemon = true; name = "kairo-oauth-loopback" }.start()
    }

    /** Handles kairo://oauth/mcp?code=...&state=... from the browser (also kairo://oauth/done after a loopback sign-in). */
    fun handle(uri: Uri?) {
        if (uri == null || uri.scheme != "kairo" || uri.host != "oauth") return
        if (uri.path == "/done") return
        finish(uri.getQueryParameter("state"), uri.getQueryParameter("code"), uri.getQueryParameter("error"))
    }

    private fun finish(state: String?, code: String?, err: String?) {
        if (state == null) return
        val raw = Vault.secret("mcppend_" + state) ?: run { Toasts.show("Sign-in expired. Try again."); return }
        Vault.setSecret("mcppend_" + state, null)
        val p = JSONObject(raw)
        if (code == null) { Toasts.show("Sign-in cancelled" + (err?.let { ": $it" } ?: "")); return }
        Llm.bg.launch {
            val ok = withContext(Dispatchers.IO) { runCatching {
                val form = "grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(p.getString("redirect")) + "&client_id=" + enc(p.getString("client_id")) +
                    "&code_verifier=" + enc(p.getString("verifier")) + "&resource=" + enc(p.getString("resource")) +
                    (if (p.optString("auth") == "client_secret_basic") "" else p.optString("client_secret").takeIf { it.isNotBlank() }?.let { "&client_secret=" + enc(it) } ?: "")
                store(p.getString("id"), post(p.getString("token"), form, true, if (p.optString("auth") == "client_secret_basic") p.getString("client_id") to p.optString("client_secret") else null), p)
            } }.onFailure { Toasts.show("Token exchange failed: " + (it.message ?: "")) }.isSuccess
            if (ok && !signedIn(p.getString("id"))) { Toasts.show("Sign-in token could not be saved on this device."); return@launch }
            if (ok) { val s = Mcp.servers.firstOrNull { it.id == p.getString("id") }
                // Non-interactive here: if the fresh token is still refused, say so honestly
                // instead of reopening the sign-in page in a loop.
                if (s != null) { s.enabled = true; val log = LiveLog(); val c = Mcp.connect(s, log, interactive = false)
                    Toasts.show(if (c) s.name + " connected (" + s.tools.length() + " tools)" else s.name + ": signed in, but tools could not be listed. " + (log.lines.lastOrNull { it.first == "err" }?.second ?: "Tap Connect to retry.")) } }
        }
    }

    private fun store(id: String, tok: JSONObject, p: JSONObject) {
        val at = tok.getString("access_token")
        val hdr = runCatching { JSONObject(Vault.secret("mcp_" + id) ?: "{}") }.getOrDefault(JSONObject()).put("Authorization", "Bearer " + at)
        Vault.setSecret("mcp_" + id, hdr.toString())
        val old = runCatching { JSONObject(Vault.secret("mcpoauth_" + id) ?: "{}") }.getOrDefault(JSONObject())
        val rec = JSONObject().put("token", p.getString("token")).put("client_id", p.getString("client_id")).put("client_secret", p.optString("client_secret"))
            .put("auth", p.optString("auth").ifBlank { old.optString("auth") }).put("resource", p.optString("resource")).put("revoke", p.optString("revoke").ifBlank { old.optString("revoke") }).put("access", at)
            .put("refresh", tok.optString("refresh_token").ifBlank { old.optString("refresh") })
            .put("exp", if (tok.has("expires_in")) System.currentTimeMillis() + tok.optLong("expires_in") * 1000 else 0L)
        Vault.setSecret("mcpoauth_" + id, rec.toString())
        Mcp.drop(id)
    }

    /** Uses a stored refresh token; true when a fresh access token was saved. */
    fun refresh(id: String): Boolean = runCatching {
        val r = JSONObject(Vault.secret("mcpoauth_" + id) ?: return false); val rt = r.optString("refresh"); if (rt.isBlank()) return false
        val form = "grant_type=refresh_token&refresh_token=" + enc(rt) + "&client_id=" + enc(r.getString("client_id")) + "&resource=" + enc(r.optString("resource")) +
            (if (r.optString("auth") == "client_secret_basic") "" else r.optString("client_secret").takeIf { it.isNotBlank() }?.let { "&client_secret=" + enc(it) } ?: "")
        store(id, post(r.getString("token"), form, true, if (r.optString("auth") == "client_secret_basic") r.getString("client_id") to r.optString("client_secret") else null), r.put("id", id)); true
    }.getOrDefault(false)

    /** Refreshes ahead of expiry (60 s margin) so tool calls do not hit a 401 first. */
    fun fresh(id: String) { runCatching { val r = JSONObject(Vault.secret("mcpoauth_" + id) ?: return); val e = r.optLong("exp"); if (e > 0 && System.currentTimeMillis() > e - 60_000) refresh(id) } }

    /** Revokes the refresh and access tokens where the server supports RFC 7009, then forgets them. */
    fun revoke(id: String) {
        val r = runCatching { JSONObject(Vault.secret("mcpoauth_" + id) ?: "{}") }.getOrDefault(JSONObject())
        val ep = r.optString("revoke")
        if (ep.isNotBlank()) listOf("refresh" to "refresh_token", "access" to "access_token").forEach { (k, hint) ->
            val t = r.optString(k); if (t.isNotBlank()) runCatching { post(ep, "token=" + enc(t) + "&token_type_hint=" + hint + "&client_id=" + enc(r.optString("client_id")) +
                (if (r.optString("auth") == "client_secret_basic") "" else r.optString("client_secret").takeIf { it.isNotBlank() }?.let { "&client_secret=" + enc(it) } ?: ""), true, if (r.optString("auth") == "client_secret_basic") r.optString("client_id") to r.optString("client_secret") else null) } }
        Vault.setSecret("mcpoauth_" + id, null); Vault.setSecret("mcp_" + id, null); Mcp.drop(id)
    }

    /** True only when a usable token is stored: an expired access token with no refresh token is
     *  NOT signed in, however long its record has been sitting in the vault. */
    fun signedIn(id: String): Boolean {
        val r = runCatching { JSONObject(Vault.secret("mcpoauth_" + id) ?: return false) }.getOrNull() ?: return false
        if (r.optString("access").isBlank()) return false
        val exp = r.optLong("exp")
        return exp <= 0 || System.currentTimeMillis() < exp || r.optString("refresh").isNotBlank()
    }

    /** Whether this server's tools may be offered: public servers (no OAuth record) always,
     *  OAuth servers only while signedIn — cached tools of an expired sign-in are not offered. */
    fun usable(id: String): Boolean = Vault.secret("mcpoauth_" + id) == null || signedIn(id)
}

/**
 * One-click connectors: remote MCP servers that authorize with OAuth (dynamic client registration
 * + PKCE) — no token or key is ever pasted for these. Metadata (protected-resource + authorization
 * server, registration endpoint, PKCE) was re-checked live on Dec 14, 2026; Trello added then.
 * "loop" prefers a loopback redirect; registration falls back to the other redirect form on refusal.
 * Services whose MCP has no dynamic registration (Asana, Slack, HubSpot), is catalog-only
 * (Figma), or has no official user OAuth MCP (Discord, Telegram) are deliberately NOT listed:
 * they cannot be authorized by Kairo yet, and a Connect button for them would be fake.
 */
data class OneSvc(val slug: String, val name: String, val url: String, val desc: String, val loop: Boolean = false)

object OneClick {
    val list = listOf(
        OneSvc("notion", "Notion", "https://mcp.notion.com/mcp", "Pages, databases and search"),
        OneSvc("linear", "Linear", "https://mcp.linear.app/mcp", "Issues, projects and cycles"),
        OneSvc("atlassian", "Atlassian", "https://mcp.atlassian.com/v1/mcp", "Jira and Confluence"),
        OneSvc("gitlab", "GitLab", "https://gitlab.com/api/v4/mcp", "Projects, issues and merge requests"),
        OneSvc("sentry", "Sentry", "https://mcp.sentry.dev/mcp", "Errors and performance"),
        OneSvc("vercel", "Vercel", "https://mcp.vercel.com", "Projects, deployments and logs", loop = true),
        OneSvc("cloudflare", "Cloudflare", "https://bindings.mcp.cloudflare.com/mcp", "Workers, KV, R2 and D1", loop = true),
        OneSvc("supabase", "Supabase", "https://mcp.supabase.com/mcp", "Projects, databases and SQL"),
        OneSvc("netlify", "Netlify", "https://netlify-mcp.netlify.app/mcp", "Sites, deploys and build logs", loop = true),
        OneSvc("trello", "Trello", "https://mcp.trello.com/v1", "Boards, lists and cards", loop = true),
        OneSvc("neon", "Neon", "https://mcp.neon.tech/mcp", "Serverless Postgres"),
        OneSvc("prisma", "Prisma", "https://mcp.prisma.io/mcp", "Postgres databases"),
        OneSvc("huggingface", "Hugging Face", "https://huggingface.co/mcp", "Models, datasets, Spaces and papers"),
        OneSvc("posthog", "PostHog", "https://mcp.posthog.com/mcp", "Product analytics and flags"),
        OneSvc("canva", "Canva", "https://mcp.canva.com/mcp", "Designs and assets"),
        OneSvc("webflow", "Webflow", "https://mcp.webflow.com/mcp", "Sites, CMS and pages"),
        OneSvc("wix", "Wix", "https://mcp.wix.com/mcp", "Sites, stores and bookings"),
        OneSvc("cloudinary", "Cloudinary", "https://asset-management.mcp.cloudinary.com/sse", "Images and video assets"),
        OneSvc("airtable", "Airtable", "https://mcp.airtable.com/mcp", "Bases and records", loop = true),
        OneSvc("monday", "monday.com", "https://mcp.monday.com/mcp", "Boards and items", loop = true),
        OneSvc("clickup", "ClickUp", "https://mcp.clickup.com/mcp", "Tasks and docs"),
        OneSvc("todoist", "Todoist", "https://ai.todoist.net/mcp", "Tasks and projects"),
        OneSvc("miro", "Miro", "https://mcp.miro.com/", "Boards and diagrams"),
        OneSvc("intercom", "Intercom", "https://mcp.intercom.com/mcp", "Conversations and contacts", loop = true),
        OneSvc("zapier", "Zapier", "https://mcp.zapier.com/api/mcp/mcp", "Actions across thousands of apps", loop = true),
        OneSvc("granola", "Granola", "https://mcp.granola.ai/mcp", "Meeting notes"),
        OneSvc("jam", "Jam", "https://mcp.jam.dev/mcp", "Bug reports and recordings"),
    )
    fun loopback(url: String) = list.any { it.loop && it.url.trimEnd('/') == url.trimEnd('/') }
    fun server(o: OneSvc): McpServer? = Mcp.servers.firstOrNull { it.url.trimEnd('/') == o.url.trimEnd('/') }
    /** Connected means: enabled, signed in with a usable token AND tools were really listed.
     *  The last background re-check's status deliberately does NOT veto this: one transient
     *  network failure while the Connectors page re-listed tools used to flip a working
     *  connector to "not connected" in the system prompt while its tools were still offered,
     *  and the agent then refused the work. An actually-expired sign-in is caught by
     *  signedIn() here and by the 401 refresh/retry in the tool call path. */
    fun connected(o: OneSvc) = server(o)?.let { it.enabled && McpOAuth.signedIn(it.id) && it.tools.length() > 0 } ?: false

    /** Connect: create (or reuse) the MCP server entry and start the browser sign-in, where the
     *  service's own login / sign-up page and authorize screen appear. If a sign-in already
     *  exists but tools are missing or the last check failed, re-list tools first (re-authorizing
     *  only if the service refuses the stored sign-in) instead of starting over. */
    fun connect(o: OneSvc, log: LiveLog = LiveLog()) {
        val s = server(o) ?: McpServer("m" + System.currentTimeMillis().toString(36), o.name, o.url, if (o.url.endsWith("/sse")) "sse" else "auto").also { Mcp.servers.add(it); Mcp.save() }
        val openedAt = S.choice["ocopen:" + o.slug]?.toLongOrNull() ?: 0L
        if (s.status == "Opening sign-in" && System.currentTimeMillis() - openedAt < 120_000) return
        if (McpOAuth.signedIn(s.id)) {
            // A server toggled off in the MCP page must not stay invisible to the agent while
            // this page says Connected: tapping Connect re-enables it.
            s.enabled = true; Mcp.save()
            s.status = "Checking sign-in"
            Llm.bg.launch { if (!Mcp.connect(s, log, interactive = true)) android.os.Handler(android.os.Looper.getMainLooper()).post { Toasts.show(o.name + ": " + (log.lines.lastOrNull { it.first == "err" }?.second ?: "could not list tools")) } }
            return
        }
        s.status = "Opening sign-in"; S.choice["ocopen:" + o.slug] = System.currentTimeMillis().toString(); S.save()
        Llm.bg.launch { if (!McpOAuth.begin(s, null, log)) { s.status = "Sign-in failed"; android.os.Handler(android.os.Looper.getMainLooper()).post { Toasts.show(o.name + ": " + (log.lines.lastOrNull()?.second ?: "sign-in failed")) } } }
    }

    fun disconnect(o: OneSvc) {
        val s = server(o) ?: return
        // Forget it locally first so the UI stops saying Connected at once; revoking at the
        // service happens in the background and must not keep a dead entry looking alive.
        Mcp.servers.remove(s); Mcp.save(); Toasts.show(o.name + " disconnected")
        Llm.bg.launch { withContext(Dispatchers.IO) { McpOAuth.revoke(s.id) } }
    }
}
