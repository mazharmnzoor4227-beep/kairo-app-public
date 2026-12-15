package com.mazharansari.lumi

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/** Crash guard: reads at most [max] chars from a response stream, so a huge tool/connector/MCP
 *  reply can never OOM the app before the downstream take() caps get a chance to run. */
fun readCapped(input: java.io.InputStream?, max: Int): String {
    if (input == null) return ""
    val rd = input.bufferedReader(); val sb = StringBuilder(); val buf = CharArray(8192)
    while (sb.length < max) { val n = rd.read(buf, 0, minOf(buf.size, max - sb.length)); if (n < 0) break; sb.append(buf, 0, n) }
    return sb.toString()
}

class ToolStep(val id: Long, group0: String, val name: String, args0: String) {
    // group/args are state: a step is created live while the model is still streaming the
    // tool call (group unknown, arguments partial), then completed in place at execution.
    var group by mutableStateOf(group0); var args by mutableStateOf(args0)
    var status by mutableStateOf("running"); var result by mutableStateOf(""); @Volatile var end = 0L
    var gate: CompletableDeferred<Int>? = null
    var key: String = ""   // "c<round>:<index>" linking the streamed call to its execution step
}

object ToolRun {
    val steps = mutableStateMapOf<Long, androidx.compose.runtime.snapshots.SnapshotStateList<ToolStep>>()
    fun schema(vararg props: Pair<String, String>, required: List<String> = props.map { it.first }): JSONObject {
        val p = JSONObject(); props.forEach { (k, d) -> val t = d.substringBefore(":"); val ds = d.substringAfter(":")
            p.put(k, when (t) { "int" -> JSONObject().put("type", "integer"); "bool" -> JSONObject().put("type", "boolean")
                "files" -> JSONObject().put("type", "array").put("items", JSONObject().put("type", "object").put("properties", JSONObject().put("path", JSONObject().put("type", "string")).put("content", JSONObject().put("type", "string"))).put("required", JSONArray().put("path").put("content")))
                else -> JSONObject().put("type", "string") }.put("description", ds)) }
        return JSONObject().put("type", "object").put("properties", p).put("required", JSONArray(required))
    }
    /** Antigravity (agy -p) is a plain chat route: Axion's tool/agent loop cannot run through it,
     *  so it is excluded here and Data.respond falls back to a direct Llm.stream reply. */
    fun supports(p: String) = p != "perplexity" && p != "cohere" && p != Llm.AGY

    /** All tools for this chat: GitHub (when connected), project preview, skills, and the selected MCP servers. */
    @Volatile var liveStep: ToolStep? = null
    @Volatile var lastMcpRefresh = 0L
    /** Streams a line of tool output into the running step (the timeline shows it live). */
    fun live(line: String) { liveStep?.let { it.result = (it.result + line + "\n").takeLast(6000) } }
    private var toolsCache: Pair<Long, List<ToolDef>>? = null
    private var toolsCacheBot: String? = null
    /** PDF workstream 1: a research turn carries ONLY these schemas. Dumping all
     *  30+ MCP/connector/Linux schemas into every call is what made Groq answer
     *  400 tool_use_failed and free models reject the whole request. */
    val RESEARCH_TOOLS = setOf("web_search", "web_fetch", "memory", "update_self")
    private val RESEARCH_WORDS = listOf("research", "tahqeeq", "trending", "trend", "latest",
        "news", "youtube", "viral", "web search", "search karo", "dhundo", "dhoondo",
        "current", "aaj kal", "abhi kya", "report banao")
    private val PROJECT_WORDS = listOf("project", "file banao", "file bana", "save karo",
        "save kar", "pdf banao", "present_file", "present_pdf", "/projects/")
    fun toolsFor(botId: String?, route: ToolFix29.Route? = null, prompt: String = ""): List<ToolDef> {
        val pl = prompt.lowercase()
        // Web-research turn: the Researcher bot always, or a research ask that is
        // not build/connector work. A connector/project the user explicitly
        // names is added back below — only that one, never the whole catalog.
        val researchTurn = botId == "expert-researcher" ||
            (route != ToolFix29.Route.BUILD && route != ToolFix29.Route.CONNECTOR &&
                RESEARCH_WORDS.any { pl.contains(it) })
        val namedConnectors = if (!researchTurn) emptySet() else
            (OneClick.list.map { it.slug to it.name } + listOf("github" to "GitHub"))
                .filter { (slug, name) -> pl.contains(slug) || pl.contains(name.lowercase()) }
                .map { it.first }.toSet()
        val projectNamed = researchTurn && PROJECT_WORDS.any { pl.contains(it) }
        val scopeKey = (botId ?: "") + "|" + route + "|" +
            if (researchTurn) "research:" + namedConnectors.sorted().joinToString(",") +
                if (projectNamed) "+project" else "" else "full"
        // Building the full catalog every message made replies stick; 30s cache.
        // The cache key carries the scope, so a scoped research list can never
        // poison the next full-tool turn (or the other way round).
        toolsCache?.let { (at, list) ->
            if (toolsCacheBot == scopeKey && System.currentTimeMillis() - at < 30_000) return list }
        // Crash guard: one broken source (malformed stored MCP tool, connector catalog, ...) must
        // not kill the whole chat; it is dropped and the rest still work.
        fun safe(src: String, f: () -> List<ToolDef>): List<ToolDef> = runCatching { f() }
            .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e; Diag.log("toolsFor: $src dropped: " + (e.message ?: e.javaClass.simpleName)); emptyList() }
        val all = safe("agent26") { AgentTools26.tools() } + safe("agent25") { AgentTools25.tools() } + safe("github") { GitAgent.tools() } +
            safe("projects") { Projects.tools() } + safe("linux") { LinuxAgent.tools() } + safe("skills") { Skills.tools(botId) } +
            safe("mcp") { Mcp.tools(botId) } + safe("bots") { BotBrain.tools(botId) } + safe("connectors") { ConnectorAgent.tools() } +
            safe("image") { ImageGen.tools(botId) }
        // Every tool reaches the model on a normal turn (no kit/group filter may
        // hide tools — that made the agent refuse work it could do); a research
        // turn is scoped below. Duplicates are dropped and
        // schemas are sanitized, because one malformed MCP/connector schema used to make the
        // provider reject the whole request and the reply silently fell back to plain chat.
        // Names are made provider-safe (^[A-Za-z0-9_-]{1,64}$) and deduplicated AFTER
        // sanitizing/truncation, connector tools first so a collision can never drop a
        // connected connector's tool in favour of a built-in one.
        val renamed = all.filter { it.name.isNotBlank() }
            .map { ToolDef(ToolFix29.safeName(it.name), it.desc.take(900), cleanSchema(it.schema), it.group, it.approval, it.keyBack, it.run) }
        val seen = HashSet<String>(); val keep = HashSet<Int>()
        renamed.withIndex().sortedBy { if (ToolFix29.isConnectorTool(it.value)) 0 else 1 }
            .forEach { if (seen.add(it.value.name)) keep.add(it.index) }
        val deduped = renamed.filterIndexed { i, _ -> i in keep }
        // Scope per bot/route (PDF workstream 1): Researcher / web-research gets
        // web_search, web_fetch, memory and self (update_self) only, plus the
        // tools of a connector the user explicitly named in this message, plus
        // project file tools when a project/file deliverable is explicitly asked.
        val out = if (!researchTurn) deduped else deduped.filter { t ->
            t.name in RESEARCH_TOOLS ||
                (namedConnectors.isNotEmpty() && ToolFix29.isConnectorTool(t) &&
                    namedConnectors.any { slug ->
                        t.name.startsWith("mcp_" + slug + "_") ||
                            t.name.startsWith(slug + "_") }) ||
                (projectNamed && t.name in setOf("project_write_files", "project_preview",
                    "present_file", "present_pdf"))
        }
        toolsCache = System.currentTimeMillis() to out; toolsCacheBot = scopeKey
        return out
    }

    /** Provider-safe JSON schema (see ToolFix29.cleanSchema: $ref/allOf resolved,
     *  string-only capped enums, root always an object, free-form maps described). */
    fun cleanSchema(s: JSONObject, maxDepth: Int = 6): JSONObject =
        ToolFix29.cleanSchema(s, maxDepth).first

    val CORE_TOOLS = ToolFix29.CORE_TOOLS
    fun isConnectorTool(t: ToolDef) = ToolFix29.isConnectorTool(t)

    /** Tools sized for this provider/model (count budget, connectors kept first), so
     *  the catalog in the system prompt and the function list always agree. */
    fun forProvider(tools: List<ToolDef>, provider: String, model: String): List<ToolDef> =
        ToolFix29.prioritize(tools, ToolFix29.toolBudget(provider, model))

    /** Plain-words catalog for the system prompt, so the model knows exactly what it can do.
     *  Connected connectors are named explicitly with their real tool names: a model that is
     *  told "Notion IS connected, these mcp_notion_* tools are yours" does not refuse with
     *  "not exposed in my toolset" — and if a provider ever drops the functions anyway, the
     *  last sentence makes it say so honestly and suggest another model instead. */
    fun catalog(tools: List<ToolDef>): String {
        val sb = StringBuilder()
        sb.append("You are a full agent inside " + Brand.NAME + " with REAL tools, listed below. Choose and call the right tool yourself whenever the task needs it; never say you cannot do something a tool below can do, never ask the user to do it manually, and never claim a tool does not exist. If a tool errors, read the error, fix the arguments or setup, and retry another way. Tools available in this chat (" + tools.size + "): " +
            tools.groupBy { it.group }.entries.joinToString("; ") { (g, ts) -> g + ": " + ts.joinToString(", ") { it.name } } + ".")
        // Catalog agrees with the function list actually sent (scoped research
        // turns must not be told connector/3D/project tools exist in this reply).
        val names0 = tools.map { it.name }.toSet()
        val conn = OneClick.list.filter { o -> OneClick.connected(o) &&
            tools.any { it.name.startsWith("mcp_" + o.slug + "_") } }
        val ghHere = GitAgent.token() != null && tools.any { it.name.startsWith("github_") }
        if (conn.isNotEmpty() || ghHere) {
            sb.append("\nConnected connectors (already authorized by the user, usable right now in this chat and in bots):")
            conn.forEach { o ->
                val names = tools.filter { it.name.startsWith("mcp_" + o.slug + "_") }.map { it.name }
                sb.append("\n- " + o.name + ": " + names.joinToString(", ") +
                    ". When the user asks for " + o.name + " work (create or update pages, databases, records, deploys, sites, issues — whatever these tools cover), CALL these tools and do it for real; reads run freely, writes ask the user's approval in the chat, which is expected. Search/fetch first when you need an existing page, database or project id. Put the real Result link a tool returns in your final reply so its card shows in the chat.")
            }
            if (ghHere) sb.append("\n- GitHub: connected" + (S.choice["connName:github"]?.let { " as " + it } ?: "") +
                ". Use the github_* tools for real work: github_create_repo, github_commit_files, github_setup_android_build, github_run_workflow, github_wait_run, github_run_logs, github_download_apk. Writes ask approval. If a GitHub call fails with 403/404, call github_check_access and follow its guidance (usually the GitHub App must be installed on the repositories).")
            sb.append("\nNever say a connected connector's tools are not exposed, unavailable or missing from your toolset, and never ask the user to switch model — if a model cannot run these tools the app automatically retries with another model. Do not pretend the connector is disconnected.")
        }
        val hints = ArrayList<String>()
        if ("sculta_render" in names0) hints.add("For any 3D model, object, product mockup or render, use sculta_render (it builds the model, exports GLB, renders a PNG and shows a rotatable 3D preview card in the chat), then present_3d if needed.")
        if ("project_write_files" in names0) hints.add("For code/apps use project_write_files + project_preview.")
        if ("linux_shell" in names0) hints.add("Use linux_shell for commands/packages.")
        if (ghHere) hints.add("Use GitHub tools for repos/APK builds.")
        if ("generate_image" in names0) hints.add("For ANY image, logo, banner, poster, thumbnail or visual, call generate_image with a detailed prompt (never refuse image work, never say you cannot make images), then put the returned /projects/attachments/<file> path on its own line in your reply so the image card shows.")
        if ("web_search" in names0) hints.add("Use web_search + web_fetch for research and current information.")
        if ("open_browser" in names0) hints.add("Use open_browser to show pages.")
        if (listOf("present_file", "present_pdf", "present_video").any { it in names0 })
            hints.add("Use present_file/present_pdf/present_video for deliverables.")
        if (hints.isNotEmpty()) sb.append(" " + hints.joinToString(" ") +
            " This app is for every kind of work: do it, then show the result in the chat.")
        return sb.toString()
    }

    private suspend fun gate(msgId: Long, t: ToolDef, args: JSONObject, st: ToolStep): Boolean {
        // Crash guard: approval bookkeeping (flags/save) failing must never crash the resume path;
        // worst case the user is asked again.
        val auto = t.approval == "ask" && runCatching { Approvals.allowed(t) }.getOrDefault(false)
        if (t.approval == "never" || auto) return true
        // The exact step, not lastOrNull: streamed calls are all created up front, so the
        // last step may be a later parallel call, not the one asking for approval.
        val d = CompletableDeferred<Int>(); st.gate = d; st.status = "approve"
        val approvalId = runCatching { ApprovalNotify29.register(msgId, st, t.name, t.group, args) }.getOrDefault(st.id)
        // If the chat is stopped while approval is pending, await() is cancelled: clear the gate and
        // the "approve" status so no live Allow/Deny buttons are left hanging on a dead step.
        val v = try { kotlinx.coroutines.withTimeoutOrNull(300_000) { d.await() } ?: 0 } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { ApprovalNotify29.unregister(approvalId) }
            st.gate = null; if (st.status == "approve") st.status = "denied"; throw e
        } catch (e: Throwable) {
            runCatching { ApprovalNotify29.unregister(approvalId) }
            st.gate = null; if (st.status == "approve") st.status = "error"
            Diag.log("approval gate failed for " + t.name + ": " + (e.message ?: e.javaClass.simpleName)); return false
        }
        runCatching { ApprovalNotify29.unregister(approvalId) }
        st.gate = null
        if (v == 2 && t.approval == "ask") runCatching { Approvals.allow(t) }
        return v > 0
    }

    private fun post(p: String, url: String, body: JSONObject): JSONObject {
        val keys = Vault.keys(p).ifEmpty { listOf("") }; var last = ""
        // Several keys for one provider share the load: start after the last key that
        // worked, move to the next key on limit/auth/quota errors, and retry a
        // server-side hiccup (502/503/504) once instead of failing the reply.
        var transientRetried = false
        val order = ToolFix29.keyOrder(keys.size, Llm.keyIdx[p] ?: 0)
        var oi = 0
        while (oi < order.size) {
            val i = order[oi]; val k = keys[i]
            val c = Llm.conn(url, k, p, body.toString(), "application/json")
            c.readTimeout = 45000
            val code = try { c.responseCode } catch (e: java.net.SocketTimeoutException) {
                error("Provider timed out waiting for a reply") }
            if (code in 200..299) { Llm.keyIdx[p] = i + 1; return runCatching { JSONObject(readCapped(c.inputStream, 2_000_000)) }
                .getOrElse { error("The model returned an unreadable or oversized response. Please send again.") } }
            last = runCatching { Llm.errText(c) }.getOrDefault("HTTP $code")
            if (ToolFix29.isTransient(last) && !transientRetried) {
                transientRetried = true; Thread.sleep(1200); continue
            }
            val rotate = code == 429 || code == 401 || code == 403 || code == 402 ||
                last.contains("quota", true) || last.contains("rate limit", true)
            if (!rotate) break
            Llm.keyIdx[p] = i + 1; oi++
        }
        error(last)
    }

    /** With up to 60 rounds, old tool outputs would blow the context (60 x 20k chars). The newest
     *  16 tool results stay whole; older ones shrink to a short stub the model can still follow. */
    private fun pruneToolHistory(msgs: JSONArray) {
        val toolIdx = ArrayList<Int>()
        for (i in 0 until msgs.length()) {
            val m = msgs.optJSONObject(i) ?: continue
            val role = m.optString("role")
            val anthTool = role == "user" && (m.optJSONArray("content")?.let { c ->
                (0 until c.length()).any { c.optJSONObject(it)?.optString("type") == "tool_result" } } == true)
            if (role == "tool" || anthTool) toolIdx.add(i)
        }
        if (toolIdx.size <= 16) return
        for (i in toolIdx.dropLast(16)) {
            val m = msgs.optJSONObject(i) ?: continue
            if (m.optString("role") == "tool") {
                val c = m.optString("content")
                if (c.length > 700) m.put("content", c.take(600) + "\n[older tool output trimmed]")
            } else {
                val c = m.optJSONArray("content") ?: continue
                for (j in 0 until c.length()) {
                    val item = c.optJSONObject(j) ?: continue
                    if (item.optString("type") != "tool_result") continue
                    val t = item.optString("content")
                    if (t.length > 700) item.put("content", t.take(600) + "\n[older tool output trimmed]")
                }
            }
        }
    }

    /** Gemini tool calling on the NATIVE REST endpoint (generateContent +
     *  functionDeclarations/functionCall/functionResponse), never the
     *  OpenAI-compatible route — AQ. auth keys and Gemini tool schemas work
     *  reliably only here. Same steps/gate/caps as the OpenAI loop. */
    private fun geminiSchema(s: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = s.keys()
        while (keys.hasNext()) { val k = keys.next()
            if (k in setOf("additionalProperties", "\$schema", "\$defs", "definitions", "strict")) continue
            when (val v = s.opt(k)) {
                is JSONObject -> out.put(k, geminiSchema(v))
                is JSONArray -> { val a = JSONArray(); for (i in 0 until v.length()) {
                    val e = v.opt(i); a.put(if (e is JSONObject) geminiSchema(e) else e) }; out.put(k, a) }
                else -> out.put(k, v)
            }
        }
        if (out.optString("type") == "object" && !out.has("properties"))
            out.put("properties", JSONObject())
        return out
    }

    private suspend fun geminiNativeRun(model: String, system: String,
        hist: List<Pair<String, Any>>, tools: List<ToolDef>, msgId: Long,
        onText: (String) -> Unit): String = withContext(Dispatchers.IO) {
        if (Mcp.servers.any { it.enabled } && System.currentTimeMillis() - lastMcpRefresh > 60_000) {
            lastMcpRefresh = System.currentTimeMillis()
            runCatching { Mcp.refreshConnected() }
        }
        val contents = JSONArray()
        for ((role, content) in hist) {
            val parts = JSONArray()
            when (content) {
                is String -> if (content.isNotBlank()) parts.put(JSONObject().put("text", content))
                is JSONArray -> for (i in 0 until content.length()) {
                    val o = content.optJSONObject(i) ?: continue
                    when (o.optString("type")) {
                        "text" -> o.optString("text").takeIf { it.isNotBlank() }
                            ?.let { parts.put(JSONObject().put("text", it)) }
                        "image_url" -> { val url = o.optJSONObject("image_url")?.optString("url").orEmpty()
                            val b64 = url.substringAfter("base64,", "")
                            if (b64.isNotBlank()) parts.put(JSONObject().put("inline_data", JSONObject()
                                .put("mime_type", url.substringAfter("data:").substringBefore(";").ifBlank { "image/jpeg" })
                                .put("data", b64))) }
                    }
                }
                else -> parts.put(JSONObject().put("text", content.toString()))
            }
            if (parts.length() > 0) contents.put(JSONObject()
                .put("role", if (role == "assistant") "model" else "user").put("parts", parts))
        }
        val decls = JSONArray()
        tools.forEach { t -> decls.put(JSONObject().put("name", t.name)
            .put("description", t.desc.take(1000)).put("parameters", geminiSchema(t.schema))) }
        val list = steps.getOrPut(msgId) { mutableStateListOf() }
        withContext(Dispatchers.Main) { Think29.start(msgId) }
        var text = ""; var round = 0; var repeats = 0; var lastSig = ""
        val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
            model.removePrefix("models/") + ":generateContent"
        while (round < 60) {
            val body = JSONObject().put("contents", contents)
                .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)))
                .put("toolConfig", JSONObject().put("functionCallingConfig",
                    JSONObject().put("mode", "AUTO")))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 8192))
            if (system.isNotBlank()) body.put("systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            val o = post("gemini", url, body)
            val content = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?: error("Gemini returned an unreadable response. Please send again.")
            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = ArrayList<Pair<String, JSONObject>>()
            val sb = StringBuilder()
            for (i in 0 until parts.length()) { val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought")) continue
                part.optString("text").takeIf { it.isNotEmpty() }?.let { sb.append(it) }
                part.optJSONObject("functionCall")?.let { fc ->
                    calls.add(fc.optString("name") to (fc.optJSONObject("args") ?: JSONObject())) }
            }
            text = sb.toString()
            withContext(Dispatchers.Main) { Think29.done(msgId) }
            if (text.isNotBlank()) withContext(Dispatchers.Main) { onText(text) }
            if (calls.isEmpty()) return@withContext text
            // Preserve the model turn exactly (incl. thoughtSignature parts).
            contents.put(content)
            val respParts = JSONArray()
            for ((name, rawArgs) in calls) {
                val t = tools.firstOrNull { it.name == name }
                val args = if (t != null) ToolFix29.translateArgs(rawArgs, t.keyBack) else rawArgs
                val st = ToolStep(System.nanoTime(), t?.group ?: "tool", name, args.toString().take(60000))
                withContext(Dispatchers.Main) { list.add(st) }
                liveStep = st
                val out = try {
                    if (t == null) { st.status = "error"; "Unknown tool $name. Use exact names only." }
                    else if (!withContext(Dispatchers.Main) { gate(msgId, t, args, st) }) {
                        st.status = "denied"; "The user declined this action." }
                    else { val r = t.run(args); st.status = "done"
                        if (r.length > 20000) r.take(20000) + "\n[output truncated]" else r }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    if (st.status == "running" || st.status == "approve") st.status = "denied"; throw e
                } catch (e: Throwable) {
                    st.status = "error"; Diag.log("tool $name failed: " + (e.message ?: e.javaClass.simpleName))
                    "Error: " + (e.message?.take(500) ?: e.javaClass.simpleName)
                } finally {
                    liveStep = null; st.gate = null; st.end = System.nanoTime()
                    if (st.status == "running" || st.status == "approve") st.status = "error"
                }
                val capped = if (name in setOf("web_search", "web_fetch", "browser_scrape") && out.length > 3500)
                    out.take(3430) + "\n[truncated at 3500 chars]" else out
                st.result = capped.take(6000)
                respParts.put(JSONObject().put("functionResponse", JSONObject()
                    .put("name", name).put("response", JSONObject().put("result", capped))))
            }
            contents.put(JSONObject().put("role", "user").put("parts", respParts))
            val sig = calls.joinToString("|") { it.first + ":" + it.second.toString() }
            if (sig == lastSig) repeats++ else repeats = 0
            lastSig = sig
            if (repeats >= 3) break
            round++
            if (round < 60) withContext(Dispatchers.Main) { Think29.next(msgId, round) }
        }
        if (text.isBlank()) "Stopped after repeated tool steps. Everything done so far is saved above."
        else text
    }

    /** Tool-calling loop (OpenAI-compatible tools for Groq/Gemini/OpenRouter/etc., Anthropic tool_use). Returns the final text. */
    suspend fun run(p: String, model: String, system: String, hist: List<Pair<String, Any>>, tools: List<ToolDef>, msgId: Long, onText: (String) -> Unit): String {
        // Gemini tools always on the native REST endpoint, never OpenAI route.
        if (p == "gemini") return geminiNativeRun(model, system, hist, tools, msgId, onText)
        return withContext(Dispatchers.IO) {
        val b = Llm.base(p) ?: error("Unknown provider")
        val anth = p == "anthropic"
        val msgs = JSONArray()
        if (!anth) msgs.put(JSONObject().put("role", "system").put("content", system))
        hist.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", t)) }
        // Last-moment connector refresh: a connector connected (or re-authorized) after this
        // chat's tool list was built, or one whose cached tool list was empty, must still
        // reach the model in THIS reply. Merge fresh MCP + GitHub tools by name.
        // Refresh at most once a minute: re-listing every connector on every
        // reply made even "Hi" wait on the network.
        if (Mcp.servers.any { it.enabled } && System.currentTimeMillis() - lastMcpRefresh > 60_000) {
            lastMcpRefresh = System.currentTimeMillis()
            runCatching { Mcp.refreshConnected() }
        }
        // NO re-merge here (audit P0): Data already filtered connector tools by
        // relevance and budgeted them; merging ALL MCP/GitHub tools back in
        // crowded out core tools and broke the catalog/function-list agreement.
        val allTools = tools
        // Rejection ladder (round 0 only): full list -> slim schemas/descriptions ->
        // core + ALL connected-connector tools. A provider that chokes on size or one schema
        // must never silently cost the user their Notion/GitHub tools.
        // Ladder: full -> slim -> core+connectors -> connectors+essential ->
        // connectors+web_search. Connector tools survive every variant.
        val variants = ToolFix29.variants(allTools)
        var variantIdx = 0
        var activeTools = variants[0]
        fun toolJson(list: List<ToolDef>): JSONArray { val tj = JSONArray(); list.forEach { t -> tj.put(if (anth) JSONObject().put("name", t.name).put("description", t.desc.take(1000)).put("input_schema", t.schema)
            else JSONObject().put("type", "function").put("function", JSONObject().put("name", t.name).put("description", t.desc.take(1000)).put("parameters", t.schema))) }; return tj }
        var tj = toolJson(activeTools)
        // Transient 5xx is retried once inside Sse/post; it must not burn the ladder.
        fun looksLikeToolRejection(e: Throwable): Boolean =
            ToolFix29.looksLikeToolRejection(e.message)
        val list = steps.getOrPut(msgId) { mutableStateListOf() }
        withContext(Dispatchers.Main) { Think29.start(msgId) }
        var text = ""
        // Smart limit: a real builder task needs far more than 10 rounds (23 steps in 10 rounds,
        // work left half-done), so the cap is 60 and the loop only stops early on a real loop —
        // the exact same tool call(s) returning the exact same result again and again. Progress
        // (different calls, or changing results while polling) always continues.
        var loopNote = ""; var lastSig = ""; var lastResultSig = ""; var repeats = 0; var nudged = false
        var round = 0
        while (round < 60) {
            pruneToolHistory(msgs)
            val body = JSONObject().put("model", model).put("messages", msgs).put("tools", tj).also { if (!anth) it.put("tool_choice", "auto") }
            if (anth) body.put("system", system).put("max_tokens", 4096)
            if (p != "gemini") Llm.thoughts(p, model, body, false) // PDF: extra_body breaks Gemini tool endpoint
            val url = if (anth) "$b/messages" else "$b/chat/completions"
            val calls = ArrayList<Triple<String, String, JSONObject>>()
            var streamed = false
            // 2.9: stream every round so text, reasoning and tool calls appear as they are generated.
            var streamErr: Throwable? = null
            val turn = runCatching { Sse.turn(p, url, JSONObject(body.toString()), { s -> streamed = true; onText(s); Think29.fromContent(msgId, round, s); if (Llm.stripThink(s).isNotBlank()) Think29.done(msgId) }, { r -> streamed = true; Think29.update(msgId, round, r) },
                    { ix, n, a -> streamed = true; Think29.call(msgId, round, ix, n, a) }) }
                .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException || streamed) throw e; streamErr = e; null }
            // Provider rejected the tool list before anything streamed: walk the ladder
            // (slim, then core+connectors) instead of falling back to a tool-less reply in
            // which the model reports connected connectors as "not exposed".
            if (turn == null && round == 0 && variantIdx < variants.lastIndex && streamErr != null && looksLikeToolRejection(streamErr!!)) {
                variantIdx++; activeTools = variants[variantIdx]; tj = toolJson(activeTools)
                Diag.log("tool list rejected (" + (streamErr!!.message ?: "") + "); ladder variant " + variantIdx + " with " + activeTools.size + " tools")
                continue
            }
            withContext(Dispatchers.Main) { Think29.done(msgId) }
            if (turn != null) {
                text = turn.text
                if (anth) msgs.put(JSONObject().put("role", "assistant").put("content", turn.anthContent ?: JSONArray()))
                else {
                    val am = JSONObject().put("role", "assistant").put("content", if (text.isEmpty()) JSONObject.NULL else Llm.stripThink(text))
                    if (turn.calls.isNotEmpty()) am.put("tool_calls", JSONArray().also { a -> turn.calls.forEach { (id, n, ar) -> a.put(JSONObject().put("id", id).put("type", "function").put("function", JSONObject().put("name", n).put("arguments", ar))) } })
                    msgs.put(am)
                }
                turn.calls.forEach { (id, n, ar) -> calls.add(Triple(id, n, runCatching { JSONObject(ar) }.getOrDefault(JSONObject()))) }
            } else {
            // No duplicate non-streaming black hole (Hermes lesson): timeouts,
            // rate limits and 5xx go straight to the next candidate. The plain
            // request is only for providers that refuse streaming itself.
            val sm = (streamErr?.message ?: "").lowercase()
            val streamRefused = listOf("stream", "400", "404", "405", "422").any { it in sm } &&
                listOf("timed out", "timeout", "429", "500", "502", "503", "504").none { it in sm }
            if (!streamRefused && streamErr != null) throw streamErr!!
            // Fallback: the provider refused a streamed tool request; one plain request.
            body.remove("stream"); body.remove("tool_choice")
            val o = try { post(p, url, body) } catch (e: Throwable) {
                // Same ladder on the plain-request path. The old core-only retry dropped every
                // mcp_*/github_* tool, so a connected connector vanished mid-chat.
                if (round != 0 || variantIdx >= variants.lastIndex || !looksLikeToolRejection(e)) throw e
                variantIdx++; activeTools = variants[variantIdx]; tj = toolJson(activeTools)
                Diag.log("tool list rejected (" + (e.message ?: "") + "); ladder variant " + variantIdx + " with " + activeTools.size + " tools")
                continue
            }
            // Crash guard: a malformed provider reply (missing choices/content, non-object entries)
            // becomes a clean chat error, never a JSONException crash.
            if (anth) {
                val content = o.optJSONArray("content") ?: error("The model returned an unreadable response. Please send again.")
                msgs.put(JSONObject().put("role", "assistant").put("content", content))
                for (i in 0 until content.length()) { val c = content.optJSONObject(i) ?: continue
                    if (c.optString("type") == "text") text = c.optString("text")
                    if (c.optString("type") == "tool_use" && c.optString("name").isNotBlank())
                        calls.add(Triple(c.optString("id", "call_" + i), c.optString("name"), c.optJSONObject("input") ?: JSONObject())) }
            } else {
                val m = o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                    ?: error("The model returned an unreadable response. Please send again.")
                text = if (m.isNull("content")) "" else m.optString("content")
                val tc = m.optJSONArray("tool_calls")
                val am = JSONObject().put("role", "assistant").put("content", if (text.isEmpty()) JSONObject.NULL else text)
                if (tc != null && tc.length() > 0) am.put("tool_calls", tc)
                msgs.put(am)
                if (tc != null) for (i in 0 until tc.length()) { val c = tc.optJSONObject(i) ?: continue; val f = c.optJSONObject("function") ?: continue
                    if (f.optString("name").isBlank()) continue
                    calls.add(Triple(c.optString("id", "call_" + i), f.optString("name"), runCatching { JSONObject(f.optString("arguments").ifBlank { "{}" }) }.getOrDefault(JSONObject()))) }
            }
            }
            if (text.isNotBlank() && turn == null) withContext(Dispatchers.Main) { onText(text) }
            if (calls.isEmpty()) return@withContext text
            val results = JSONArray(); val outs = ArrayList<String>()
            for ((ci2, call) in calls.withIndex()) {
                val (cid, name, rawArgs) = call
                val t = activeTools.firstOrNull { it.name == name } ?: allTools.firstOrNull { it.name == name }
                val args = if (t != null) ToolFix29.translateArgs(rawArgs, t.keyBack) else rawArgs
                // Reuse the live step created while this call was streaming (same key), so the
                // user watches one step go from "writing the call" to running to done.
                val found = list.firstOrNull { it.key == "c" + round + ":" + ci2 }
                val st = if (found != null) found else { val ns = ToolStep(System.nanoTime(), t?.group ?: "tool", name, args.toString().take(60000))
                    withContext(Dispatchers.Main) { list.add(ns) }; ns }
                st.group = t?.group ?: "tool"; st.args = args.toString().take(60000); st.result = ""; st.end = 0; st.status = "running"
                liveStep = st
                // Crash guard: approval resume + the tool/connector/MCP call itself are one guarded
                // unit. Any failure (null, network, oversized or unserializable response, Error)
                // becomes a clean tool error the model can report in chat — never an app crash,
                // and the step never stays stuck on "approve"/"running".
                val out = try {
                    if (t == null) { st.status = "error"; "Unknown tool $name. Use exact names only. Web/research tools: web_search, web_fetch, browser_scrape. Available connector tools: " +
                        allTools.filter { isConnectorTool(it) }.joinToString(", ") { it.name }.ifBlank { "none" } +
                        ". Call one of these exact names instead; do not tell the user the connector is unavailable." }
                    else if (!withContext(Dispatchers.Main) { gate(msgId, t, args, st) }) { st.status = "denied"; "The user declined this action." }
                    else { val r = t.run(args); st.status = "done"
                        if (r.length > 20000) r.take(20000) + "\n[output truncated: " + r.length + " chars total]" else r }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    if (st.status == "running" || st.status == "approve") st.status = "denied"; throw e
                } catch (e: Throwable) {
                    st.status = "error"; Diag.log("tool $name failed: " + (e.message ?: e.javaClass.simpleName))
                    "Error: " + (e.message?.take(500) ?: e.javaClass.simpleName)
                } finally {
                    liveStep = null; st.gate = null; st.end = System.nanoTime()
                    if (st.status == "running" || st.status == "approve") st.status = "error"
                }
                // Research results capped at 3500 chars so a long page cannot
                // blow the next model round into a rate limit mid-search.
                val capped = if (name in setOf("web_search", "web_fetch", "browser_scrape") && out.length > 3500)
                    out.take(3430) + "\n[truncated at 3500 chars]" else out
                st.result = capped.take(6000); outs.add(capped)
                if (anth) results.put(JSONObject().put("type", "tool_result").put("tool_use_id", cid).put("content", capped.take(20000)))
                else msgs.put(JSONObject().put("role", "tool").put("tool_call_id", cid).put("content", capped.take(20000)))
            }
            if (anth) msgs.put(JSONObject().put("role", "user").put("content", results))
            val sig = calls.joinToString("|") { it.second + ":" + it.third.toString() }.let { it.length.toString() + ":" + it.hashCode() }
            val resultSig = outs.joinToString("|").let { it.length.toString() + ":" + it.hashCode() }
            if (sig == lastSig && resultSig == lastResultSig) repeats++ else { repeats = 0; nudged = false }
            lastSig = sig; lastResultSig = resultSig
            if (repeats >= 3) {
                loopNote = "Stopped here: the same tool step repeated 4 times with the same result, so I stopped instead of looping. Everything done so far is saved above — tell me how you want to continue."
                break
            }
            if (repeats == 1 && !nudged) {
                nudged = true
                msgs.put(JSONObject().put("role", "user").put("content",
                    "[System note: you just repeated the exact same tool call(s) and got the exact same result. Do not repeat them again. Change your approach — different tool, different arguments — or finish with a final answer.]"))
            }
            round++
            if (round < 60) withContext(Dispatchers.Main) { Think29.next(msgId, round) }
        }
        val endNote = loopNote.ifEmpty {
            "Reached the 60 tool-round limit for one reply. Everything done so far is saved above — send \"continue\" and I will carry on from there."
        }
        if (text.isBlank()) endNote else text + "\n\n" + endNote
        }
    }
}

/** Tool steps under an AI message: name, live status, approval buttons, and expandable input/output. */
@Composable
fun ToolSteps(msgId: Long) {
    val list = ToolRun.steps[msgId] ?: return
    val p = pal
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { st -> var open by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(0.6.dp, p.line, RoundedCornerShape(14.dp)).clickable { open = !open }.padding(horizontal = 12.dp, vertical = 9.dp).animateContentSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (st.status) { "running" -> CircularProgressIndicator(Modifier.size(14.dp), color = Coral, strokeWidth = 1.6.dp)
                        else -> Box(Modifier.size(8.dp).clip(CircleShape).background(when (st.status) { "done" -> p.green; "error", "denied" -> p.danger; else -> Coral })) }
                    Text("  " + st.group + " · " + st.name, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(when (st.status) { "approve" -> "Needs approval"; "denied" -> "Declined"; "error" -> "Failed"; "done" -> "Done"; else -> "Running" }, color = p.muted, fontSize = 12.sp)
                }
                if (st.status == "approve") Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Crash/race guard: only the tap that actually completes the gate changes status,
                    // so a double-tap or a tap after Deny cannot resurrect a dead step as "running".
                    PillButton("Allow") { if (st.gate?.complete(1) == true) st.status = "running" }
                    PillButton("Always", solid = false) { if (st.gate?.complete(2) == true) st.status = "running" }
                    PillButton("Deny", solid = false) { if (st.gate?.complete(0) == true) st.status = "denied" }
                }
                if (open || st.status == "approve") Text("Input: " + st.args.take(1200), color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 6.dp))
                if (open && st.result.isNotEmpty()) Text("Output: " + st.result.take(2000), color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** 2.8.1 "Always allow": remembered per tool and per tool group (connector, MCP server, Linux...), saved immediately. */
object Approvals {
    private fun keys(t: ToolDef) = listOf("allow:tool:" + t.name, "allow:group:" + t.group, "auto:" + t.group)
    fun allowed(t: ToolDef) = keys(t).any { S.flag(it) }
    fun allow(t: ToolDef) { S.flags["allow:tool:" + t.name] = true; S.flags["allow:group:" + t.group] = true; S.save(); Diag.log("always allow: " + t.name + " (" + t.group + ")") }
    fun entries(): List<String> = S.flags.filter { (k, v) -> v && (k.startsWith("allow:") || k.startsWith("auto:")) }.keys.sorted()
    fun revoke(k: String) {
        S.flags.remove(k)
        // Revoking a group also revokes the per-tool entries of that group, and revoking a tool clears its group's blanket allow.
        if (k.startsWith("allow:group:") || k.startsWith("auto:")) { val g = k.substringAfter("allow:group:").substringAfter("auto:"); S.flags.remove("allow:group:" + g); S.flags.remove("auto:" + g) }
        S.save()
    }
    fun revokeAll() { entries().forEach { S.flags.remove(it) }; S.save() }
    fun label(k: String) = when { k.startsWith("allow:tool:") -> k.removePrefix("allow:tool:"); k.startsWith("allow:group:") -> k.removePrefix("allow:group:") + " (whole group)"; else -> k.removePrefix("auto:") + " (whole group)" }
}
