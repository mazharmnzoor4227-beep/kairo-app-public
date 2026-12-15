package com.mazharansari.lumi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Live install / connect log shown while it runs. */
class LiveLog { val lines = mutableStateListOf<Pair<String, String>>(); var busy by mutableStateOf(false)
    fun add(kind: String, t: String) { android.os.Handler(android.os.Looper.getMainLooper()).post { lines.add(kind to t) } } }

// ======================= MCP =======================
class McpServer(val id: String, var name: String, var url: String, var transport: String = "auto", enabled: Boolean = true, tools: JSONArray = JSONArray(), var stdio: String = "") {
    var enabled by mutableStateOf(enabled); var status by mutableStateOf(""); var tools by mutableStateOf(tools)
    fun json() = JSONObject().put("id", id).put("name", name).put("url", url).put("transport", transport).put("enabled", enabled).put("tools", tools).put("stdio", stdio)
}

/** Remote MCP client: Streamable HTTP (2025-06-18) with legacy HTTP+SSE fallback. JSON-RPC initialize, tools/list, tools/call. */
object Mcp {
    val servers = mutableStateListOf<McpServer>()
    private val file get() = File(S.app.filesDir, "mcp.json")
    private val sessions = ConcurrentHashMap<String, Session>()
    private val ids = AtomicLong(1)

    private val removedHosts = listOf("stripe.com", "paypal.com", "squareup.com", "plaid.com")
    /** Drops connectors that were removed from the app (payment/finance) together with their stored credentials. */
    fun purge() { runCatching { val bad = servers.filter { s -> removedHosts.any { s.url.contains(it) } }
        if (bad.isNotEmpty()) { bad.forEach { b -> Vault.setSecret("mcp_" + b.id, null); Vault.setSecret("mcpoauth_" + b.id, null) }; servers.removeAll(bad); save() } } }
    fun load() { loadRaw(); purge() }
    fun loadRaw() { runCatching { val a = JSONArray(file.readText()); servers.clear(); for (i in 0 until a.length()) a.getJSONObject(i).let { servers.add(McpServer(it.getString("id"), it.getString("name"), it.getString("url"), it.optString("transport", "auto"), it.optBoolean("enabled", true), it.optJSONArray("tools") ?: JSONArray(), it.optString("stdio"))) } } }
    // Crash guard: save() is also called from a main-thread handler (server rename in init);
    // a disk/serialization failure there must never crash the app.
    fun save() { runCatching { file.writeText(JSONArray().also { a -> servers.forEach { a.put(it.json()) } }.toString()) } }
    fun headers(s: McpServer): Map<String, String> = runCatching { val o = JSONObject(Vault.secret("mcp_" + s.id) ?: "{}"); o.keys().asSequence().associateWith { o.getString(it) } }.getOrDefault(emptyMap())

    class Session(val s: McpServer, val hdr: Map<String, String>) {
        var sid: String? = null; var mode = "http"; var endpoint: String? = null
        private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
        private var sseConn: HttpURLConnection? = null

        private fun conn(url: String, post: String?): HttpURLConnection {
            val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 8000; c.readTimeout = if (post == null) 0 else 45000
            hdr.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Accept", if (post == null) "text/event-stream" else "application/json, text/event-stream")
            c.setRequestProperty("User-Agent", Brand.NAME)
            sid?.let { c.setRequestProperty("Mcp-Session-Id", it) }
            if (sid != null) c.setRequestProperty("MCP-Protocol-Version", "2025-06-18")
            if (post != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(post.toByteArray()) } }
            return c
        }
        private fun fail(c: HttpURLConnection): Nothing { val code = c.responseCode
            val b = runCatching { readCapped(c.errorStream, 200) }.getOrDefault("")
            if (code == 401) throw McpAuthNeeded(c.getHeaderField("WWW-Authenticate")?.let { Regex("resource_metadata=\"([^\"]+)\"").find(it)?.groupValues?.get(1) })
            error(if (code == 403) "The server refused access (HTTP 403). The sign-in may not include the scopes this needs; disconnect and authorize again." else "HTTP $code " + b) }

        private fun readSse(c: HttpURLConnection, want: Long?): JSONObject? {
            c.inputStream.bufferedReader().use { rd -> var ev = ""; val data = StringBuilder()
                while (true) { val line = rd.readLine() ?: break
                    // Crash guard: cap one SSE event at 2M chars; an oversized reply is a clean
                    // error for the chat, not an OOM crash.
                    if (line.length > 2_000_000 || data.length > 2_000_000) error("The MCP server sent an oversized response.")
                    if (line.startsWith("event:")) ev = line.substringAfter(':').trim()
                    else if (line.startsWith("data:")) data.append(line.substringAfter(':').trimStart())
                    else if (line.isEmpty() && data.isNotEmpty()) { val d = data.toString(); data.clear()
                        if (want == null && ev == "endpoint") { endpoint = URL(URL(s.url), d).toString(); return null }
                        val o = runCatching { JSONObject(d) }.getOrNull()
                        if (o != null && o.has("id") && !o.has("method")) { val id = o.optLong("id"); if (want != null && id == want) return o; pending.remove(id)?.complete(o) }
                        ev = "" } } }
            return null
        }

        private fun startSse() {
            val c = conn(s.url, null); if (c.responseCode !in 200..299) fail(c); sseConn = c; mode = "sse"
            readSse(c, null) ?: Unit
            if (endpoint == null) error("SSE server sent no endpoint")
            // Crash guard: when the SSE stream dies, fail every waiting call at once instead of
            // leaving approvals/tool calls hanging until the 120s timeout.
            Thread { runCatching { readSse(c, -1) }
                pending.values.forEach { it.completeExceptionally(IllegalStateException("The MCP server connection closed.")) }; pending.clear() }
                .apply { isDaemon = true }.start()
        }

        suspend fun rpc(method: String, params: JSONObject?, notify: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
            val id = ids.getAndIncrement()
            val msg = JSONObject().put("jsonrpc", "2.0").put("method", method); if (params != null) msg.put("params", params); if (!notify) msg.put("id", id)
            if (mode == "sse") {
                val d = CompletableDeferred<JSONObject>(); if (!notify) pending[id] = d
                val ep = endpoint ?: run { pending.remove(id); error("The MCP server connection is not ready. Reconnect it and try again.") }
                val c = try { conn(ep, msg.toString()) } catch (e: Throwable) { pending.remove(id); throw e }
                if (c.responseCode !in 200..299) { pending.remove(id); fail(c) }; c.disconnect()
                if (notify) return@withContext JSONObject()
                val r = try { withTimeout(45000) { d.await() } } finally { pending.remove(id) }
                r.optJSONObject("error")?.let { error(it.optString("message", "MCP error")) }; return@withContext r.optJSONObject("result") ?: JSONObject()
            }
            val c = conn(s.url, msg.toString()); val code = c.responseCode
            c.getHeaderField("Mcp-Session-Id")?.let { sid = it }
            if (code == 202 || notify) { c.disconnect(); return@withContext JSONObject() }
            if (code !in 200..299) fail(c)
            // Crash guard: capped read + safe parse — a huge or non-JSON reply (HTML error page,
            // truncated body) is a clean chat error, never a crash/OOM.
            val r = if ((c.contentType ?: "").contains("event-stream")) readSse(c, id) ?: error("No response on the stream")
                else runCatching { JSONObject(readCapped(c.inputStream, 2_000_000)) }
                    .getOrElse { error("The MCP server sent an unreadable or oversized response.") }
            r.optJSONObject("error")?.let { error(it.optString("message", "MCP error")) }
            r.optJSONObject("result") ?: JSONObject()
        }

        suspend fun init(log: LiveLog?) {
            val p = JSONObject().put("protocolVersion", "2025-06-18").put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", Brand.NAME).put("version", "2.8"))
            val r = runCatching { if (s.transport == "sse") error("sse") else rpc("initialize", p) }.getOrElse { e ->
                if (s.transport == "http") throw e
                log?.add("info", "Streamable HTTP failed (" + (e.message ?: "") + "), trying HTTP+SSE…")
                withContext(Dispatchers.IO) { startSse() }; rpc("initialize", p) }
            r.optJSONObject("serverInfo")?.let { si -> si.optString("title").ifBlank { si.optString("name") } }?.trim()?.takeIf { it.isNotBlank() && it.length <= 40 }?.let { nm -> if (s.name.contains('.') || s.name == "server" || s.name.equals(Mcp.hostName(s.url), true)) android.os.Handler(android.os.Looper.getMainLooper()).post { s.name = nm; Mcp.save() } }
            log?.add("ok", "Initialized: " + r.optJSONObject("serverInfo")?.optString("name", "server") + " (protocol " + r.optString("protocolVersion") + ", " + (if (mode == "sse") "SSE" else "Streamable HTTP") + ")")
            rpc("notifications/initialized", null, notify = true)
        }
    }

    suspend fun session(s: McpServer, log: LiveLog? = null): Session = sessions[s.id] ?: Session(s, headers(s).let { h -> if (McpOAuth.signedIn(s.id)) { runCatching { withContext(Dispatchers.IO) { McpOAuth.fresh(s.id) } }; headers(s) } else h }).also { it.init(log); sessions[s.id] = it }
    fun drop(id: String) { sessions.remove(id) }
    /** Friendly name from a URL until the server reports its own: mcp.deepwiki.com -> Deepwiki, api.githubcopilot.com/mcp -> Githubcopilot. */
    fun hostName(url: String): String = runCatching { URL(url).host.split('.').dropLast(1).filter { it !in setOf("mcp", "www", "api", "server", "app") }.lastOrNull()?.replaceFirstChar { it.uppercase() } }.getOrNull() ?: "Server"

    suspend fun connect(s: McpServer, log: LiveLog, retried: Boolean = false, interactive: Boolean = true): Boolean = runCatching {
        drop(s.id); log.add("step", "Connecting to " + s.url); log.add("step", "initialize")
        val ss = session(s, log)
        log.add("step", "tools/list")
        val all = JSONArray(); var cursor: String? = null
        // Crash guard: cap the stored tool list and skip malformed entries instead of trusting
        // the server's tools/list shape (a bad entry later crashed tools() via getString).
        for (page in 0 until 10) { val r = ss.rpc("tools/list", cursor?.let { JSONObject().put("cursor", it) } ?: JSONObject()); val t = r.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until t.length()) { if (all.length() >= 500) break; t.optJSONObject(i)?.takeIf { it.optString("name").isNotBlank() }?.let { all.put(it) } }
            cursor = r.optString("nextCursor").ifBlank { null }; if (cursor == null || all.length() >= 500) break }
        // Never let an empty tools/list wipe a working cached list: the agent would silently
        // lose every tool of a connector the UI still shows as connected.
        if (all.length() == 0 && s.tools.length() > 0) { log.add("err", "Server listed 0 tools; keeping the " + s.tools.length() + " cached tools"); s.status = s.tools.length().toString() + " tools"; save(); return@runCatching true }
        s.tools = all; s.status = all.length().toString() + " tools"; save()
        OneClick.list.firstOrNull { it.url.trimEnd('/') == s.url.trimEnd('/') }?.let { OneClick.verified[it.slug] = all.length() > 0 }
        log.add("ok", all.length().toString() + " tools: " + (0 until all.length()).joinToString(", ") { all.optJSONObject(it)?.optString("name") ?: "?" }.take(600)); true
    }.getOrElse { e ->
        if (e is McpAuthNeeded && !retried) {
            drop(s.id)
            if (McpOAuth.signedIn(s.id) && withContext(Dispatchers.IO) { McpOAuth.refresh(s.id) }) { log.add("step", "OAuth: token refreshed"); return connect(s, log, true, interactive) }
            log.add("info", "This server uses OAuth sign-in."); s.status = "Sign-in needed"
            // A background re-check (Connectors page opening) must never pop the browser open;
            // only a user-tapped connect starts the sign-in page.
            if (interactive) McpOAuth.begin(s, e.metadata, log); return false
        }
        log.add("err", e.message ?: "Connection failed")
        // A failed background re-check must not mark a connector with cached tools as broken:
        // its tools stay offered and the call path refreshes the token itself.
        OneClick.list.firstOrNull { it.url.trimEnd('/') == s.url.trimEnd('/') }?.let { OneClick.verified[it.slug] = false }
        s.status = "Needs reconnect"; false }

    /** Tool-name prefix for a server. One-click connectors use their slug (mcp_notion_*,
     *  mcp_huggingface_*) so the names the system prompt promises are the names that exist;
     *  deriving it from the display name broke that after a server renamed itself
     *  ("monday.com" -> mcp_monday_com_mcp_* while the prompt said mcp_monday_*). */
    fun prefixOf(s: McpServer): String {
        val slug = OneClick.list.firstOrNull { it.url.trimEnd('/') == s.url.trimEnd('/') }?.slug
        val base = slug ?: s.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20)
        return "mcp_" + base + "_"
    }
    fun toolName(s: McpServer, tname: String) = (prefixOf(s) + tname).replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)

    /** Re-list tools for connected servers whose cache is empty (connect finished but the
     *  first tools/list failed, or the cache was lost). Called at the start of every agent
     *  run so a connected connector can never silently contribute zero tools. */
    suspend fun refreshConnected() = coroutineScope {
        // Parallel + hard 8s budget: connector refresh must never hold the first
        // reply hostage (sequential 120s connects were the 2-minute silence).
        servers.filter { it.enabled && it.stdio.isEmpty() && it.tools.length() == 0 && runCatching { McpOAuth.usable(it.id) }.getOrDefault(true) }
            .map { s -> async { runCatching { withTimeoutOrNull(8000) { connect(s, LiveLog(), interactive = false) } } } }
            .awaitAll()
        Unit
    }

    /**
     * Every enabled, usable server's tools, in EVERY chat and EVERY bot. There is deliberately
     * no per-bot kit filter here: a kit saved before a connector was connected used to hide
     * that connector from the bot forever, and the agent then truthfully reported its tools
     * as "not exposed". Signed-in servers sort first so a duplicate unauthenticated entry
     * for the same service can never shadow the connected one in name dedupe.
     */
    fun tools(botId: String?): List<ToolDef> {
        val seen = HashSet<String>()
        return servers.filter { it.enabled && it.stdio.isEmpty() && runCatching { McpOAuth.usable(it.id) }.getOrDefault(true) }
            .sortedByDescending { runCatching { McpOAuth.signedIn(it.id) }.getOrDefault(false) }
            .flatMap { s ->
        // Crash guard: skip malformed stored tool entries instead of getJSONObject/getString throwing.
        (0 until s.tools.length()).mapNotNull { s.tools.optJSONObject(it) }.mapNotNull { t ->
            val tname = t.optString("name").ifBlank { return@mapNotNull null }
            val nm = toolName(s, tname)
            if (!seen.add(nm)) return@mapNotNull null
            // Reads run freely, writes ask first: the server's own readOnlyHint wins, else the
            // tool name decides. Asking approval for every search/fetch made multi-step
            // connector work (search a parent page, then create under it) stall and fail.
            val hint = t.optJSONObject("annotations")?.let { if (it.has("readOnlyHint")) it.optBoolean("readOnlyHint") else null }
            val writeVerb = Regex("(?i)(create|update|delete|remove|write|edit|send|post|add|set|move|archive)").containsMatchIn(tname)
            val readOnly = hint ?: (!writeVerb &&
                Regex("(?i)(^|[-_])(search|get|list|fetch|read|query|find|view|describe|check|status|whoami)([-_]|$)").containsMatchIn(tname))
            ToolDef(nm, "[" + s.name + "] " + t.optString("description", tname), t.optJSONObject("inputSchema") ?: JSONObject().put("type", "object"), "mcp:" + s.name, if (readOnly) "never" else "ask") { a ->
                val call = JSONObject().put("name", tname).put("arguments", a)
                // Retry ONCE only for failures that provably did not run the tool: an expired
                // session (HTTP 404 per the MCP spec) or a 401 before execution. On 401 the
                // stored refresh token is used first; if that fails the sign-in is honestly
                // reported as expired instead of a vague tool error. Retrying any other
                // failure could run an approved write tool twice.
                val r = runCatching { session(s).rpc("tools/call", call) }.getOrElse { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    val m = (e.message ?: "").lowercase()
                    when {
                        e is McpAuthNeeded -> {
                            drop(s.id)
                            if (withContext(Dispatchers.IO) { McpOAuth.refresh(s.id) }) session(s).rpc("tools/call", call)
                            else error(s.name + " sign-in has expired. Tell the user to open Settings > Connectors > " + s.name + " > Connect and authorize again, then retry. Do not claim the work was done.")
                        }
                        m.contains("404") || m.contains("session") -> { drop(s.id); session(s).rpc("tools/call", call) }
                        else -> throw e
                    } }
                val c = r.optJSONArray("content") ?: JSONArray()
                // Crash guard: build the result with a hard cap and tolerate non-object content
                // items; a huge text/resource payload is truncated, never held whole.
                val sb = StringBuilder()
                for (i in 0 until c.length()) { if (sb.length >= 20000) break; val p = c.optJSONObject(i) ?: continue
                    val part = when (p.optString("type")) { "text" -> p.optString("text"); "resource" -> p.optJSONObject("resource")?.optString("text") ?: ""; else -> "[" + p.optString("type") + "]" }
                    if (sb.isNotEmpty()) sb.append("\n"); sb.append(part.take(20000 - sb.length)) }
                val txt = sb.toString()
                val body = (if (r.optBoolean("isError")) "Tool error: " else "") + txt.ifBlank { r.optJSONObject("structuredContent")?.toString()?.take(20000) ?: "(no output)" }
                // Surface the created thing's real link first, so the result card in the chat
                // (and the model's final reply) carries it even when the raw result is long.
                val link = Regex("""https?://[^\s"'<>\\)\]]+""").findAll(body).map { it.value.trimEnd('.', ',', ';') }
                    .firstOrNull { val h = host26(it); !h.startsWith("api.") && !h.startsWith("mcp.") && !h.contains("example.") }
                if (link != null && !r.optBoolean("isError")) "Result link: $link\n$body" else body
            }
        }
            }
    }

    /** Parses what the user pasted: URL, mcpServers JSON, or a GitHub repo URL. Returns servers to add (stdio ones carry their command). */
    suspend fun parse(input: String, log: LiveLog): List<McpServer> = withContext(Dispatchers.IO) {
        val t = input.trim(); fun nid() = "m" + System.currentTimeMillis().toString(36) + (0..99).random()
        if (t.startsWith("{")) {
            val o = JSONObject(t); val m = o.optJSONObject("mcpServers") ?: o.optJSONObject("servers") ?: o
            m.keys().asSequence().map { k -> val c = m.getJSONObject(k)
                val url = c.optString("url").ifBlank { c.optString("serverUrl") }
                if (url.isNotBlank()) McpServer(nid(), k, url, if (c.optString("type") == "sse" || c.optString("transport") == "sse") "sse" else "auto").also { s ->
                    c.optJSONObject("headers")?.let { h -> Vault.setSecret("mcp_" + s.id, h.toString()) } }
                else McpServer(nid(), k, "", stdio = (c.optString("command") + " " + (c.optJSONArray("args")?.let { a -> (0 until a.length()).joinToString(" ") { a.getString(it) } } ?: "")).trim())
            }.toList().also { log.add("ok", "Found " + it.size + " server(s) in the config") }
        } else if (Regex("https?://github\\.com/[^/]+/[^/]+").containsMatchIn(t)) {
            val (o, r) = Regex("github\\.com/([^/]+)/([^/#?]+)").find(t)!!.destructured
            log.add("step", "Reading $o/$r on GitHub")
            val readme = runCatching { val c = URL("https://api.github.com/repos/$o/$r/readme").openConnection() as HttpURLConnection; c.setRequestProperty("Accept", "application/vnd.github.raw+json"); c.inputStream.bufferedReader().readText() }.getOrDefault("")
            val remote = Regex("https://[A-Za-z0-9./_-]+/(mcp|sse)\\b").find(readme)?.value
            if (remote != null) { log.add("ok", "README lists a remote endpoint: $remote"); listOf(McpServer(nid(), r, remote)) }
            else { val pkg = runCatching { JSONObject((URL("https://raw.githubusercontent.com/$o/$r/HEAD/package.json").openConnection() as HttpURLConnection).inputStream.bufferedReader().readText()).optString("name") }.getOrNull()
                log.add("info", "No remote URL found; this looks like a local (stdio) server" + (pkg?.let { " (npm package $it)" } ?: ""))
                listOf(McpServer(nid(), r, "", stdio = if (pkg.isNullOrBlank()) "npx -y github:$o/$r" else "npx -y $pkg")) }
        } else if (t.startsWith("http")) listOf(McpServer(nid(), hostName(t), t, if (t.trimEnd('/').endsWith("/sse")) "sse" else "auto"))
        else error("Paste a server URL (https://…/mcp), an mcpServers JSON config, or a GitHub repo URL.")
    }

    /** Termux command that exposes a stdio server as Streamable HTTP on localhost via supergateway. */
    fun bridge(cmd: String, port: Int) = "pkg install -y nodejs-lts >/dev/null 2>&1; npx -y supergateway --stdio \"" + cmd.replace("\"", "\\\"") + "\" --outputTransport streamableHttp --port $port"
}

// ======================= Skills =======================
class Skill(val name: String, val desc: String, val source: String, val dir: File, enabled: Boolean) { var enabled by mutableStateOf(enabled) }

/** Agent skills (SKILL.md with name/description frontmatter + helper files). Names and descriptions go into the system prompt;
 *  the body and files are loaded on demand through the skill tools (progressive disclosure). */
object Skills {
    val list = mutableStateListOf<Skill>()
    val root: File get() = File(S.app.filesDir, "skills").apply { mkdirs() }

    /** YAML frontmatter: plain, quoted, and multi-line values (folded ">" or literal "|", or indented continuation lines). */
    fun front(md0: String): Pair<Map<String, String>, String> {
        val md = md0.replace("\r\n", "\n").removePrefix("\uFEFF")
        val m = Regex("(?s)^\\s*---\\s*\\n(.*?)\\n---\\s*\\n?(.*)$").find(md) ?: return emptyMap<String, String>() to md
        val map = LinkedHashMap<String, String>(); val lines = m.groupValues[1].lines(); var i = 0
        while (i < lines.size) {
            val l = lines[i]; val c = l.indexOf(':')
            if (c <= 0 || l.startsWith(" ") || l.startsWith("\t")) { i++; continue }
            val key = l.substring(0, c).trim(); var v = l.substring(c + 1).trim(); val cont = ArrayList<String>(); i++
            while (i < lines.size && (lines[i].startsWith(" ") || lines[i].startsWith("\t") || (lines[i].isBlank() && i + 1 < lines.size && lines[i + 1].startsWith(" ")))) { cont.add(lines[i].trim()); i++ }
            if (v.startsWith(">") || v.startsWith("|")) {
                val literal = v.startsWith("|")
                v = if (literal) cont.joinToString("\n") else cont.joinToString(" ").replace(Regex("\\s+"), " ")
            } else if (cont.isNotEmpty()) v = (v + " " + cont.joinToString(" ")).trim()
            if (v.length >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) v = v.substring(1, v.length - 1)
            map[key] = v.trim()
        }
        return map to m.groupValues[2]
    }

    /** Self-test of one installed skill: parsing, description, instructions and helper files. */
    fun test(s: Skill): String = runCatching {
        val md = File(s.dir, "SKILL.md"); if (!md.isFile) return "Fail: SKILL.md is missing"
        val (f, body) = front(md.readText())
        val files = s.dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".vela") }.toList()
        val unreadable = files.count { !it.canRead() }
        val problems = ArrayList<String>()
        if (f["name"].isNullOrBlank()) problems.add("no name in frontmatter")
        if (f["description"].isNullOrBlank()) problems.add("no description (the agent uses it to pick the skill)")
        if (body.isBlank()) problems.add("instructions are empty")
        if (unreadable > 0) problems.add(unreadable.toString() + " file(s) unreadable")
        val words = (f["description"] ?: "").lowercase().split(Regex("[^a-z0-9.]+")).filter { it.length > 3 }.distinct().size
        if (problems.isEmpty()) "Pass: name " + f["name"] + ", description " + (f["description"] ?: "").length + " chars (" + words + " keywords), instructions " + body.length + " chars, " + (files.size - 1).coerceAtLeast(0) + " helper file(s): " + files.filter { it.name != "SKILL.md" }.take(8).joinToString(", ") { it.relativeTo(s.dir).path }.ifBlank { "none" } + (if (s.enabled) "" else ". Skill is switched off")
        else "Fail: " + problems.joinToString("; ")
    }.getOrElse { "Fail: " + (it.message ?: "could not read the skill") }
    /** Bundled default skills (assets/skills) seed once into filesDir so a fresh install starts with real skills, not an empty list. */
    private fun seedDefaults() { runCatching {
        // Seed any bundled skill that is missing (not just on first install), so a
        // newly bundled default skill reaches existing installs too. User edits to
        // an already-seeded skill are never overwritten.
        val marker = File(root, ".defaults-seeded")
        S.app.assets.list("skills")?.forEach { name ->
            val dir = File(root, name); if (File(dir, "SKILL.md").isFile) return@forEach
            dir.mkdirs()
            S.app.assets.open("skills/$name/SKILL.md").use { input -> File(dir, "SKILL.md").outputStream().use { input.copyTo(it) } }
            File(dir, ".vela.json").writeText(JSONObject().put("source", "bundled-default").put("enabled", true).toString())
        }
        marker.writeText("1")
    } }
    fun load() { seedDefaults(); list.clear(); root.listFiles()?.filter { File(it, "SKILL.md").isFile }?.sortedBy { it.name }?.forEach { d ->
        val (f, _) = front(File(d, "SKILL.md").readText()); val meta = runCatching { JSONObject(File(d, ".vela.json").readText()) }.getOrDefault(JSONObject())
        list.add(Skill(f["name"] ?: d.name, f["description"] ?: "", meta.optString("source"), d, meta.optBoolean("enabled", true))) } }
    /** Full instructions of one skill by name (slash-menu pick), or null. */
    fun body(name: String): String? = list.firstOrNull { it.name.equals(name, true) }?.let { s ->
        runCatching { front(File(s.dir, "SKILL.md").readText()).second.trim().take(12000) }.getOrNull()?.takeIf { it.isNotBlank() } }
    fun setEnabled(s: Skill, on: Boolean) { s.enabled = on; File(s.dir, ".vela.json").writeText(JSONObject().put("source", s.source).put("enabled", on).toString()) }
    fun delete(s: Skill) { s.dir.deleteRecursively(); list.remove(s) }

    private fun get(url: String, raw: Boolean = false): String { val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("User-Agent", Brand.NAME)
        if (url.contains("api.github.com")) { GitAgent.token()?.let { c.setRequestProperty("Authorization", "Bearer $it") }; c.setRequestProperty("Accept", if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json") }
        if (c.responseCode !in 200..299) error("HTTP " + c.responseCode + " for " + url.take(120)); return c.inputStream.bufferedReader().readText() }

    private fun write(name: String, files: Map<String, String>, source: String): String {
        val n = name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank { "skill" }
        val d = File(root, n); d.deleteRecursively(); d.mkdirs()
        files.forEach { (p, c) -> val f = File(d, p).canonicalFile; if (f.path.startsWith(d.canonicalPath + "/")) { f.parentFile?.mkdirs(); f.writeText(c) } }
        File(d, ".vela.json").writeText(JSONObject().put("source", source).put("enabled", true).toString())
        // Workstream 8: auto-route to matching bots by name + description.
        files["SKILL.md"]?.let { val (f, _) = front(it); SkillRoute.route(f["name"]?.ifBlank { null } ?: n, f["description"] ?: "") }
        return n
    }

    private fun writeBytes(name: String, files: Map<String, ByteArray>, source: String): String {
        val n = name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank { "skill" }
        val d = File(root, n); d.deleteRecursively(); d.mkdirs()
        files.forEach { (pp, c) -> val f = File(d, pp).canonicalFile; if (f.path.startsWith(d.canonicalPath + "/")) { f.parentFile?.mkdirs(); f.writeBytes(c) } }
        File(d, ".vela.json").writeText(JSONObject().put("source", source).put("enabled", true).toString())
        // Workstream 8: auto-route to matching bots by name + description.
        files["SKILL.md"]?.let { val (f, _) = front(it.toString(Charsets.UTF_8)); SkillRoute.route(f["name"]?.ifBlank { null } ?: n, f["description"] ?: "") }
        return n
    }

    /** Installs from a GitHub repo, folder (tree URL), blob/raw SKILL.md URL, or any raw SKILL.md URL, logging every step. */
    suspend fun install(url0: String, log: LiveLog): Boolean = withContext(Dispatchers.IO) { runCatching {
        val url = url0.trim(); log.add("step", "Resolving " + url)
        val gh = Regex("github\\.com/([^/]+)/([^/#?]+)(?:/(tree|blob)/([^/]+)/?(.*))?").find(url)
        val rawGh = Regex("raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.*)").find(url)
        if (gh == null && rawGh == null) {
            log.add("step", "Downloading SKILL.md"); val md = get(url); val (f, _) = front(md)
            val n = f["name"] ?: error("No name in the frontmatter"); log.add("ok", "Parsed frontmatter: $n"); write(n, mapOf("SKILL.md" to md), url); log.add("ok", "Installed $n"); return@runCatching
        }
        val owner: String; val repo: String; var ref: String?; var path: String
        if (rawGh != null) { owner = rawGh.groupValues[1]; repo = rawGh.groupValues[2]; ref = rawGh.groupValues[3]; path = rawGh.groupValues[4] }
        else { owner = gh!!.groupValues[1]; repo = gh.groupValues[2].removeSuffix(".git"); ref = gh.groupValues[4].ifBlank { null }; path = gh.groupValues[5] }
        if (path.endsWith("SKILL.md")) path = path.removeSuffix("SKILL.md").trimEnd('/')
        if (ref == null) { ref = JSONObject(get("https://api.github.com/repos/$owner/$repo")).optString("default_branch", "main"); log.add("info", "Default branch: $ref") }
        log.add("step", "Listing files in $owner/$repo@$ref" + (if (path.isNotBlank()) "/$path" else ""))
        val tree = JSONObject(get("https://api.github.com/repos/$owner/$repo/git/trees/$ref?recursive=1")).getJSONArray("tree")
        val blobs = (0 until tree.length()).map { tree.getJSONObject(it) }.filter { it.optString("type") == "blob" }.map { it.getString("path") to it.optLong("size") }
        val pre = if (path.isBlank()) "" else "$path/"
        val skillDirs = blobs.map { it.first }.filter { it.startsWith(pre) && it.endsWith("SKILL.md") }.map { it.removeSuffix("SKILL.md").trimEnd('/') }
        if (skillDirs.isEmpty()) error("No SKILL.md found there")
        log.add("info", "Found " + skillDirs.size + " skill(s)")
        // 2.8.1: one zip download of the repository (fast, keeps binary helper files such as fonts, images and templates intact).
        val zipFiles: Map<String, ByteArray>? = runCatching {
            log.add("step", "Downloading $owner/$repo@$ref as one zip")
            val c = URL("https://codeload.github.com/$owner/$repo/zip/$ref").openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 60000; c.setRequestProperty("User-Agent", Brand.NAME)
            if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
            val out = LinkedHashMap<String, ByteArray>()
            java.util.zip.ZipInputStream(c.inputStream.buffered()).use { z -> var e = z.nextEntry
                while (e != null) { if (!e.isDirectory) out[e.name.substringAfter('/', "")] = z.readBytes(); e = z.nextEntry } }
            out
        }.onFailure { log.add("info", "Zip download failed (" + (it.message ?: "") + "), downloading files one by one") }.getOrNull()
        for (sd in skillDirs.take(30)) {
            val p2 = if (sd.isBlank()) "" else "$sd/"
            val files = blobs.filter { it.first.startsWith(p2) && (sd.isNotBlank() || !it.first.contains('/') || it.first.startsWith(".")) && it.second < 400_000 }.take(60)
                .filter { f -> skillDirs.none { o -> o != sd && o.startsWith(p2) && f.first.startsWith("$o/") } }
            val got = LinkedHashMap<String, ByteArray>()
            for ((fp, _) in files) {
                val b = zipFiles?.get(fp) ?: get("https://raw.githubusercontent.com/$owner/$repo/$ref/$fp").toByteArray()
                if (zipFiles == null) log.add("dl", fp)
                got[fp.removePrefix(p2)] = b
            }
            val md = got["SKILL.md"]?.toString(Charsets.UTF_8) ?: continue; val (f, _) = front(md)
            val n = f["name"] ?: sd.substringAfterLast('/').ifBlank { repo }
            log.add("ok", "Parsed frontmatter: $n — " + (f["description"] ?: "no description").take(120))
            writeBytes(n, got, "https://github.com/$owner/$repo/tree/$ref/$sd"); log.add("ok", "Installed $n (" + got.size + " files)")
        }
    }.fold({ withContext(Dispatchers.Main) { load() }; log.add("done", "Done"); true }, { log.add("err", it.message ?: "Install failed"); false }) }

    fun custom(name: String, desc: String, body: String) { write(name, mapOf("SKILL.md" to "---\nname: $name\ndescription: $desc\n---\n\n$body\n"), "custom"); load() }

    fun active(botId: String?) = list.filter { it.enabled && (botId == null || S.choice["bot.skills:" + botId]?.split(",")?.contains(it.name) ?: true) }
    fun prompt(botId: String?): String { val a = active(botId); if (a.isEmpty()) return ""
        return "Available skills. Before answering, check whether the request matches a skill's description (including when the user attaches or mentions a file type such as PDF, DOCX, XLSX or PPTX). If it matches, call load_skill with that name first and follow its instructions; read its helper files with read_skill_file. Do not claim to have used a skill without loading it.\n" + a.joinToString("\n") { "- " + it.name + ": " + it.desc } }
    /** Without tool support: the bodies of skills whose name or description words match the prompt. */
    fun inline(botId: String?, prompt: String): String { val t = prompt.lowercase()
        return active(botId).filter { s -> s.name.lowercase().split('-', ' ').any { it.length > 3 && t.contains(it) } }.take(2).joinToString("\n\n") { "Skill " + it.name + ":\n" + front(File(it.dir, "SKILL.md").readText()).second.take(8000) } }

    fun tools(botId: String?): List<ToolDef> { if (active(botId).isEmpty()) return emptyList(); val g = "Skills"
        return listOf(
            ToolDef("load_skill", "Load the full SKILL.md instructions of an installed skill and list its files.", ToolRun.schema("name" to "str:Skill name"), g) { a ->
                val s = active(botId).firstOrNull { it.name == a.getString("name") } ?: error("No enabled skill " + a.getString("name"))
                front(File(s.dir, "SKILL.md").readText()).second.take(20000) + "\n\nFiles: " + s.dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".vela") }.joinToString(", ") { it.relativeTo(s.dir).path } },
            ToolDef("read_skill_file", "Read a helper file of a skill.", ToolRun.schema("name" to "str:Skill name", "path" to "str:Relative file path"), g) { a ->
                val s = active(botId).firstOrNull { it.name == a.getString("name") } ?: error("No enabled skill"); val f = File(s.dir, a.getString("path")).canonicalFile
                require(f.path.startsWith(s.dir.canonicalPath + "/") && f.isFile) { "No such file" }; f.readText().take(30000) })
    }
}
