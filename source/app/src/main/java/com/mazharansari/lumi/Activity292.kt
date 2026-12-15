package com.mazharansari.lumi

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * One row of the activity box (live from a ToolStep, or restored from the saved message).
 * 2.9.2 fields: group = display name of the service (MCP server, connector), project = brand slug for write steps and
 * services, path = file path for writes or the service's web host for the favicon fallback.
 */
class StepRec(val kind: String, val title: String, val detail: String = "", val out: String = "", val status: String = "done", val ms: Long = 0,
              val project: String = "", val path: String = "", val group: String = "", val url: String = "", val rtitle: String = "")

/** Plain-English action labels from tool names: search_pages -> "Searching pages" / "Searched pages". */
object Human292 {
    private val verbs = mapOf("search" to ("Searching" to "Searched"), "list" to ("Listing" to "Listed"), "get" to ("Reading" to "Read"), "fetch" to ("Fetching" to "Fetched"),
        "read" to ("Reading" to "Read"), "create" to ("Creating" to "Created"), "add" to ("Adding" to "Added"), "update" to ("Updating" to "Updated"), "edit" to ("Editing" to "Edited"),
        "delete" to ("Deleting" to "Deleted"), "remove" to ("Removing" to "Removed"), "send" to ("Sending" to "Sent"), "post" to ("Posting" to "Posted"), "comment" to ("Commenting" to "Commented"),
        "query" to ("Querying" to "Queried"), "run" to ("Running" to "Ran"), "execute" to ("Running" to "Ran"), "find" to ("Finding" to "Found"), "write" to ("Writing" to "Wrote"),
        "upload" to ("Uploading" to "Uploaded"), "download" to ("Downloading" to "Downloaded"), "move" to ("Moving" to "Moved"), "merge" to ("Merging" to "Merged"), "close" to ("Closing" to "Closed"),
        "open" to ("Opening" to "Opened"), "set" to ("Setting" to "Set"), "view" to ("Viewing" to "Viewed"), "show" to ("Showing" to "Showed"), "retrieve" to ("Reading" to "Read"),
        "analyze" to ("Analysing" to "Analysed"), "check" to ("Checking" to "Checked"), "duplicate" to ("Duplicating" to "Duplicated"), "archive" to ("Archiving" to "Archived"),
        "assign" to ("Assigning" to "Assigned"), "invite" to ("Inviting" to "Invited"), "publish" to ("Publishing" to "Published"), "deploy" to ("Deploying" to "Deployed"),
        "trigger" to ("Triggering" to "Triggered"), "install" to ("Installing" to "Installed"), "export" to ("Exporting" to "Exported"), "import" to ("Importing" to "Imported"),
        "generate" to ("Generating" to "Generated"), "describe" to ("Describing" to "Described"), "inspect" to ("Inspecting" to "Inspected"), "enable" to ("Enabling" to "Enabled"), "disable" to ("Disabling" to "Disabled"))
    fun action(raw: String, running: Boolean): String {
        val t = raw.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase().split('_', '-', '.', ' ').filter { it.isNotBlank() }
        if (t.isEmpty()) return if (running) "Working" else "Done"
        val v = verbs[t.first()]
        val rest = t.drop(1).joinToString(" ")
        return if (v != null) (if (running) v.first else v.second) + (if (rest.isNotBlank()) " " + rest else "")
        else t.joinToString(" ").replaceFirstChar { it.uppercase() }
    }
    fun file(path: String) = path.substringAfterLast('/')
    fun lang(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "Kotlin"; "java" -> "Java"; "js", "mjs", "jsx" -> "JavaScript"; "ts", "tsx" -> "TypeScript"; "py" -> "Python"; "html", "htm" -> "HTML"; "css" -> "CSS"; "json" -> "JSON"
        "md" -> "Markdown"; "xml" -> "XML"; "yml", "yaml" -> "YAML"; "sh" -> "Shell"; "sql" -> "SQL"; "go" -> "Go"; "rs" -> "Rust"; "c", "h" -> "C"; "cpp", "cc" -> "C++"; "swift" -> "Swift"
        "php" -> "PHP"; "rb" -> "Ruby"; "svg" -> "SVG"; "txt" -> "Text"; "gradle" -> "Gradle"; "toml" -> "TOML"; "" -> "Text"; else -> path.substringAfterLast('.').uppercase()
    }
    /** Up to two short "key: value" pairs from tool arguments. */
    fun shortArgs(a: JSONObject): String {
        val pri = listOf("query", "q", "title", "name", "path", "url", "repo", "command", "text", "message", "id", "project", "page", "database", "issue", "key")
        val ks = a.keys().asSequence().toList().sortedBy { k -> pri.indexOf(k).let { if (it < 0) 99 else it } }
        return ks.filter { k -> val v = a.opt(k); (v is String && v.isNotBlank()) || v is Number || v is Boolean }.take(2).joinToString("  ·  ") { k ->
            val v = a.optString(k).replace('\n', ' ')
            when (k) { "title", "name", "query", "q" -> v.take(56); "url" -> host26(v); else -> k + ": " + v.take(48) } }
    }
    fun summary(result: String, failed: Boolean): String {
        val t = result.trim(); if (t.isEmpty()) return ""
        val flat = t.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val n = runCatching { val j = JSONArray(t); j.length().toString() + (if (j.length() == 1) " item" else " items") }.getOrNull()
        return (if (failed) flat.removePrefix("Error: ") else n ?: flat).take(110)
    }
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    /** Bundled brand slug for a service name, or "" if none (then the favicon of the service's domain is used). */
    fun slug(name: String): String {
        OneClick.list.firstOrNull { it.name.equals(name, true) || it.slug == norm(name) }?.let { if (Logos[it.slug] != null || BrandMarks.all[it.slug] != null) return it.slug }
        return brandSlug(name).ifBlank { brandSlug(name.substringBefore(' ')) }
            .ifBlank { brandSlug(name.removeSuffix(" MCP").removeSuffix(" mcp")) }
            .ifBlank { brandSlugInText(name) }
    }
    fun hostOf(serverName: String): String = Mcp.servers.firstOrNull { it.name == serverName }?.url?.let { host26(it) }?.removePrefix("mcp.")?.removePrefix("api.") ?: ""
}

/**
 * 2.9.4: what a connector/MCP tool just made (Notion page/workflow, n8n workflow, Netlify deploy, GitHub PR...):
 * pull the real URL and title out of the tool result so the chat shows a card with brand logo + Open,
 * instead of only text saying it was created.
 */
object Result292 {
    private val urlKeys = listOf("public_url", "html_url", "web_url", "permalink", "deploy_url", "preview_url", "url", "link", "href")
    private val writeVerbs = listOf("create", "add", "update", "edit", "deploy", "publish", "upload", "trigger", "execute", "run", "duplicate", "archive", "merge", "post", "send", "write", "import", "invite", "assign", "close")

    fun isWrite(tool: String): Boolean {
        val t = tool.lowercase()
        return writeVerbs.any { t.contains(it) }
    }

    private fun walk(o: Any?, depth: Int, urls: MutableList<Pair<Int, String>>, titles: MutableList<String>) {
        if (depth > 6 || o == null) return
        when (o) {
            is JSONObject -> {
                // Notion page title: properties.<any>.title[].plain_text ; database title: title[].plain_text
                o.optJSONArray("title")?.let { arr ->
                    val t = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("plain_text")?.takeIf { x -> x.isNotBlank() } }.joinToString("")
                    if (t.isNotBlank()) titles.add(t)
                }
                o.optJSONObject("child_page")?.optString("title")?.takeIf { it.isNotBlank() }?.let { titles.add(it) }
                o.optJSONObject("child_database")?.optString("title")?.takeIf { it.isNotBlank() }?.let { titles.add(it) }
                for (k in o.keys()) {
                    val v = o.opt(k)
                    val pri = urlKeys.indexOf(k.lowercase())
                    if (pri >= 0 && v is String && (v.startsWith("https://") || v.startsWith("http://"))) urls.add(pri to v)
                    if ((k == "title" || k == "name") && v is String && v.isNotBlank() && v.length <= 140 && !v.startsWith("http")) titles.add(v)
                    walk(v, depth + 1, urls, titles)
                }
            }
            is JSONArray -> for (i in 0 until minOf(o.length(), 12)) walk(o.opt(i), depth + 1, urls, titles)
        }
    }

    /** (url, title) of the thing a tool result created/changed, or ("","") when the result carries no usable link. */
    fun extract(result: String): Pair<String, String> {
        val t = result.trim(); if (t.isBlank()) return "" to ""
        val urls = ArrayList<Pair<Int, String>>(); val titles = ArrayList<String>()
        runCatching { walk(JSONObject(t), 0, urls, titles) }
            .onFailure { runCatching { walk(JSONArray(t), 0, urls, titles) } }
        if (urls.isEmpty()) {
            // Plain-text results (and JSON embedded in text): first real link, API/MCP endpoints last.
            Regex("""https?://[^\s"'<>\\)\]]+""").findAll(t).forEach { m ->
                val u = m.value.trimEnd('.', ',', ';')
                val h = host26(u)
                if (!h.contains("example.") && u.length > 12) urls.add((if (h.startsWith("api.") || h.startsWith("mcp.")) 90 else 50) to u)
            }
        }
        val url = urls.sortedBy { it.first }.firstOrNull()?.second ?: return "" to ""
        val title = titles.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return url to title
    }
}

object Activity26 {
    private val diffCache = HashMap<String, String>()
    fun toJson(l: List<StepRec>): String = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("k", it.kind).put("t", it.title).put("d", it.detail)
        .put("o", it.out.take(if (it.kind == "write" || it.kind == "cmd") 9000 else 3000)).put("s", it.status).put("ms", it.ms).put("p", it.project).put("f", it.path).put("g", it.group).put("u", it.url).put("rt", it.rtitle)) } }.toString()
    fun parse(s: String): List<StepRec> = if (s.isBlank()) emptyList() else runCatching { val a = JSONArray(s)
        (0 until a.length()).map { val o = a.getJSONObject(it); StepRec(o.optString("k"), o.optString("t"), o.optString("d"), o.optString("o"), o.optString("s"), o.optLong("ms"), o.optString("p"), o.optString("f"), o.optString("g"), o.optString("u"), o.optString("rt")) } }.getOrDefault(emptyList())

    /** Arguments, salvaged from still-streaming partial JSON so the live step can already say
     *  which site/query/file it is about before the model finishes writing the call. */
    private fun argsOf(st: ToolStep): JSONObject {
        runCatching { return JSONObject(st.args) }
        val o = JSONObject()
        for (k in listOf("url", "url_or_search", "query", "q", "command", "path", "title", "name", "project", "package", "file", "method", "repo", "text", "message", "prompt")) {
            val m = Regex("\"" + k + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)").find(st.args) ?: continue
            val v = runCatching { JSONObject("{\"v\":\"" + m.groupValues[1] + "\"}").optString("v") }.getOrDefault(m.groupValues[1])
            if (v.isNotBlank()) o.put(k, v)
        }
        return o
    }

    fun recs(st: ToolStep): List<StepRec> {
        val a = argsOf(st); val s = st.status; val run = s == "running" || s == "approve"; val failed = s == "error" || s == "denied"
        val ms = if (st.end > 0) (st.end - st.id) / 1_000_000 else (System.nanoTime() - st.id) / 1_000_000
        val n = st.name
        return when {
            n == "__think" -> listOf(StepRec("think", if (run) "Thinking" else "Thought for " + dur26(ms), if (run && st.result.isBlank()) "Planning the next step" else "", st.result, s, ms))
            // Research about a known brand shows that brand's real logo on the card, not a generic glyph.
            n == "web_search" -> { val q = a.optString("query"); val slug = brandSlugInText(q)
                listOf(StepRec("search", if (run) "Searching the web" else "Searched the web", q, st.result, s, ms, slug, "", slug)) }
            n == "web_fetch" || n == "browser_scrape" -> { val u = a.optString("url"); val host = host26(u)
                val title = st.result.lineSequence().firstOrNull()?.takeIf { it.startsWith("Title: ") }?.removePrefix("Title: ")?.take(120).orEmpty()
                val slug = brandSlug(host.substringBefore('.')).ifBlank { brandSlugInText(title + " " + u) }
                listOf(StepRec("read", (if (run) "Opening " else "Read ") + host.ifBlank { "page" }, u, title, s, ms, slug, host, slug)) }
            n == "open_browser" -> { val u = a.optString("url_or_search"); val isUrl = u.contains('.') && !u.contains(' ')
                val host = if (isUrl) host26(if (u.startsWith("http")) u else "https://" + u) else ""
                val slug = if (host.isNotBlank()) brandSlug(host.substringBefore('.')) else ""
                listOf(StepRec("read", if (isUrl) (if (run) "Opening " else "Opened ") + host + " in browser" else (if (run) "Searching browser" else "Searched browser"),
                    if (isUrl) (if (u.startsWith("http")) u else "https://" + u) else u, "", s, ms, slug, host, slug)) }
            n == "sculta_render" || n == "present_3d" -> listOf(StepRec("tool", if (run) "Making 3D model" else "Made 3D model", Human292.shortArgs(a), Human292.summary(st.result, failed), s, ms))
            n == "github_connect_card" -> listOf(StepRec("mcp", "Showing GitHub connect card", "", "", s, ms, "github", "github.com", "GitHub"))
            n == "linux_shell" -> listOf(StepRec("cmd", if (run) "Running command" else "Ran command", a.optString("command"), st.result, s, ms))
            n == "project_write_files" -> { val fs = a.optJSONArray("files"); val proj = a.optString("project")
                if (fs == null) listOf(StepRec("tool", if (run) "Writing files" else "Wrote files", "", st.result, s, ms))
                else (0 until fs.length()).map { val o = fs.getJSONObject(it); val path = o.optString("path"); val content = o.optString("content")
                    val diff = if (s == "done") diffCache.getOrPut(proj + "/" + path + "/" + st.id) { ProjectMeta.diffOf(proj, path) } else ""
                    StepRec("write", if (run) "Writing " + Human292.file(path) else "Wrote " + Human292.file(path), "+" + content.lines().size + " lines", diff.ifBlank { content.lines().take(300).joinToString("\n") { l -> "+ " + l } }, s, ms, proj, path) } }
            n == "npm_install" -> listOf(StepRec("install", (if (run) "Installing " else "Installed ") + a.optString("package"), "", st.result, s, ms))
            n == "install_skill" -> listOf(StepRec("install", if (run) "Installing skill" else "Installed skill", a.optString("url").removePrefix("https://"), st.result, s, ms))
            n == "load_skill" || n == "read_skill_file" -> listOf(StepRec("skill", (if (run) "Loading skill " else "Loaded skill ") + a.optString("name"), a.optString("path"), "", s, ms))
            n == "github_download_apk" -> listOf(StepRec("download", if (run) "Downloading APK" else "Downloaded APK", "", st.result, s, ms))
            n == "project_preview" || n == "preview_artifact" -> listOf(StepRec("preview", "Opened preview", a.optString("project"), "", s, ms))
            n == "live_link" -> { val (u, _) = if (s == "done") Result292.extract(st.result) else "" to ""
                listOf(StepRec("preview", "Created live link", st.result.take(80), "", s, ms, "", "", "", u, "Live preview")) }
            n == "present_pdf" || n == "present_file" || n == "present_video" -> {
                val proj = a.optString("project"); val file = a.optString("file")
                listOf(StepRec("file", (if (run) "Preparing " else "Shared ") + Human292.file(file).ifBlank { "file" },
                    "/projects/" + proj + "/" + file, st.result, s, ms, proj, file)) }
            n == "memory" -> { val act = a.optString("action"); val self = a.optString("target") != "user"
                listOf(StepRec("memory", when (act) { "add" -> if (run) "Saving to memory" else "Saved to memory"; "replace" -> if (run) "Updating memory" else "Updated memory"; "remove" -> if (run) "Removing from memory" else "Removed from memory"; else -> "Memory" },
                    a.optString("text").ifBlank { a.optString("old_text") }.take(90).ifBlank { if (self) "its own notes" else "about you" }, st.result, s, ms)) }
            n == "update_self" -> listOf(StepRec("self", if (run) "Updating my setup" else "Updated my setup", listOf("role", "name", "tools", "add_instruction", "persona", "style", "replace_instructions").filter { a.optString(it).isNotBlank() }.joinToString(", ").replace("add_instruction", "instruction").replace("replace_instructions", "instructions"), st.result, s, ms))
            st.group.startsWith("mcp:") -> { val server = st.group.removePrefix("mcp:")
                val prefix = "mcp_" + server.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20) + "_"
                val (u, rt) = if (s == "done" && Result292.isWrite(n)) Result292.extract(st.result) else "" to ""
                listOf(StepRec("mcp", Human292.action(n.removePrefix(prefix), run), Human292.shortArgs(a), Human292.summary(st.result, failed), s, ms, Human292.slug(server), Human292.hostOf(server), server, u, rt)) }
            n.startsWith("github_") -> { val (u, rt) = if (s == "done" && Result292.isWrite(n)) Result292.extract(st.result) else "" to ""
                listOf(StepRec("mcp", Human292.action(n.removePrefix("github_"), run), Human292.shortArgs(a), Human292.summary(st.result, failed), s, ms, "github", "github.com", "GitHub", u, rt)) }
            ConnectorAgent.apis.keys.any { n == it + "_read" || n == it + "_write" } -> { val slug = n.substringBeforeLast('_')
                val cat = connectorCatalog.firstOrNull { it.slug == slug }; val name = cat?.name ?: slug.replaceFirstChar { it.uppercase() }
                val read = n.endsWith("_read")
                val (u, rt) = if (s == "done" && !read) Result292.extract(st.result) else "" to ""
                listOf(StepRec("mcp", when { read && run -> "Reading from " + name; read -> "Read from " + name; run -> "Writing to " + name; else -> "Wrote to " + name },
                    (a.optString("method").takeIf { !read && it.isNotBlank() }?.let { "$it " } ?: "") + a.optString("path").take(70),
                    Human292.summary(st.result, failed), s, ms, slug, cat?.let { host26(it.url) } ?: "", name, u, rt)) }
            else -> {
                // Still-streaming MCP call: the group is not set until execution, but the tool
                // name already carries the service (mcp_notion_create_page), so show that
                // service and its real logo from the first moment, not a generic tool row.
                val rest = n.removePrefix("mcp_")
                val known = (OneClick.list.map { it.slug to it.name } + connectorCatalog.map { it.slug to it.name })
                    .filter { n.startsWith("mcp_") && rest.startsWith(it.first + "_") }.maxByOrNull { it.first.length }
                if (known != null) {
                    val host = connectorCatalog.firstOrNull { it.slug == known.first }?.let { host26(it.url) } ?: Human292.hostOf(known.second)
                    listOf(StepRec("mcp", Human292.action(rest.removePrefix(known.first + "_"), run), Human292.shortArgs(a),
                        Human292.summary(st.result, failed), s, ms, known.first, host, known.second))
                } else { val slug = brandSlugInText(n.replace('_', ' ') + " " + Human292.shortArgs(a))
                    listOf(StepRec("tool", Human292.action(n, run), Human292.shortArgs(a), Human292.summary(st.result, failed), s, ms, slug, "", slug)) }
            }
        }
    }

    /** Saves the steps (and any <think> reasoning) with the message so the box survives restarts. */
    fun finish(c: Chat, id: Long, raw: String) {
        val l = ArrayList<StepRec>()
        if (ToolRun.steps[id]?.any { it.name == "__think" } != true) Regex("(?s)<think>(.*?)</think>").find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { l.add(StepRec("think", "Thinking", "", it.take(2800), "done")) }
        ToolRun.steps[id]?.toList()?.forEach { st -> l.addAll(recs(st).map { r -> if (r.status == "running" || r.status == "approve")
            StepRec(r.kind, r.title, r.detail, r.out.ifBlank { "Stopped before this finished." }, "error", r.ms, r.project, r.path, r.group, r.url, r.rtitle) else r }) }
        if (l.isEmpty()) return
        val i = c.msgs.indexOfFirst { it.id == id }; if (i >= 0) c.msgs[i] = c.msgs[i].copy(steps = toJson(l))
    }
}

private val CodeBg = Color(0xFF0D1117); private val CodeHead = Color(0xFF161B22); private val CodeInk = Color(0xFFC9D1D9)

@Composable
fun ActivityTimeline(m: Msg) {
    val p = pal
    val live = ToolRun.steps[m.id]
    val saved = remember(m.steps) { Activity26.parse(m.steps) }
    val useLive = live != null && live.isNotEmpty() && (m.streaming || saved.isEmpty())
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val t = tick
    val items: List<Pair<StepRec, ToolStep?>> = if (useLive) live!!.toList().flatMap { st -> Activity26.recs(st).map { it to st } } else saved.map { it to null }
    if (items.isEmpty()) return
    val running = items.any { it.first.status == "running" || it.first.status == "approve" }
    LaunchedEffect(running) { while (running) { delay(1000); tick++ } }
    var open by remember { mutableStateOf(m.streaming) }
    var was by remember { mutableStateOf(m.streaming) }
    var all by remember { mutableStateOf(false) }
    val hasError = items.any { it.first.status == "error" }
    // Auto-collapse when the reply lands, but never hide a failure: that stays open to read.
    LaunchedEffect(m.streaming) { if (was && !m.streaming && !hasError) open = false; was = m.streaming }
    val total = items.sumOf { it.first.ms }
    val cap = if (running) 10 else 30
    val from = if (all || items.size <= cap) 0 else items.size - cap
    val cur = items.lastOrNull { it.first.status == "running" || it.first.status == "approve" }?.first
    // ---- ReactBits BranchedMenu, faithful Compose port ----
    // Original source: https://reactbits.dev/micro/branched-menu , shadcn registry
    // @react-bits/BranchedMenu-TS-TW (https://reactbits.dev/r/BranchedMenu-TS-TW.json,
    // BranchedMenu/BranchedMenu.tsx). Licence: ReactBits MIT + Commons Clause.
    // Original defaults kept as values below: no card surface, nav padding-left 14,
    // outer trunk 2dp at left 0 from top 8 fading line -> transparent at 55%->100%,
    // marker 2x16 rounded 1 in accent gliding 220ms cubic-bezier(0.23,1,0.32,1)
    // (opacity 150ms), header padding-y 9, 15sp medium, muted ink 55% -> ink when
    // open (200ms), fold 300ms same easing, body PAD 6 top/bottom, indent 40,
    // trunk x 14, branch radius r = min(10, rowHeight/2 - 2) = 10 drawn as
    // M trunk rowY-r A r r 0 0 0 trunk+r rowY H indent-8, line #3f3f46 width 1.5
    // round cap/join, svg opacity 0 -> 1 in 250ms after 100ms delay when open
    // (200ms out), accent reach path from the top of the trunk to the active row
    // tracing in drawDuration 400ms same easing, child rows 36dp, padding-left 40,
    // gap 8, 14sp, muted -> ink, active medium in accent (#f5f5f5 = ink here).
    // App mapping: the Working header is the one section, the steps are its
    // children; the active row is the step running now (else the last step), so
    // the accent line traces to what the agent is doing. Step rows keep their
    // real variable height (details, code, approval buttons), so rowY is the
    // measured head centre (PAD + rows above + 18) instead of PAD + k*36 + 18;
    // brand logo tiles stay in place of the original 16dp child icons. The old
    // guessed node circles (tick/ring/cross) and card surface are gone: the
    // original has neither.
    val lineC = if (p.dark) Color(0xFF3F3F46) else androidx.compose.ui.graphics.lerp(p.line, p.text, 0.25f)
    val accent = p.text
    val dens = LocalDensity.current
    val heights = remember { mutableStateMapOf<Int, Int>() }
    val visible = (from until items.size).toList()
    fun rowH(i: Int) = heights[i] ?: with(dens) { 42.dp.roundToPx() }
    val bodyHpx = with(dens) { 12.dp.roundToPx() } + visible.sumOf { rowH(it) }
    fun rowYpx(pos: Int): Float {
        var y = with(dens) { 6.dp.toPx() }
        for (j in 0 until pos) y += rowH(visible[j])
        return y + with(dens) { 18.dp.toPx() }
    }
    val activePos = visible.indexOfLast { items[it].first.status == "running" || items[it].first.status == "approve" }
        .let { if (it >= 0) it else visible.lastIndex }
    fun reachLen(pos: Int): Float = with(dens) {
        (rowYpx(pos) - 10.dp.toPx()) + (Math.PI * 10.dp.toPx() / 2).toFloat() + (32.dp.toPx() - 14.dp.toPx() - 10.dp.toPx())
    }
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(activePos, open, bodyHpx) {
        if (open && visible.isNotEmpty()) drawn.animateTo(reachLen(activePos), tween(400, easing = BmEase))
    }
    val headerC by animateColorAsState(if (open) p.text else p.text.copy(alpha = 0.55f), tween(200), label = "bmHead")
    val markerA by animateFloatAsState(if (open) 1f else 0f, tween(150), label = "bmMarker")
    val branchA by animateFloatAsState(if (open) 1f else 0f,
        if (open) tween(250, delayMillis = 100) else tween(200), label = "bmBranch")
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Box(Modifier.fillMaxWidth()) {
            // Outer trunk (gradient fade) + active-section marker, behind the content.
            Canvas(Modifier.matchParentSize()) {
                val top = 8.dp.toPx()
                drawRoundRect(Brush.verticalGradient(0f to lineC, 0.55f to lineC, 1f to Color.Transparent,
                    startY = top, endY = size.height),
                    Offset(0f, top), androidx.compose.ui.geometry.Size(2.dp.toPx(), maxOf(0f, size.height - top)),
                    CornerRadius(1.dp.toPx()))
                if (markerA > 0f) drawRoundRect(accent.copy(alpha = markerA), Offset(0f, 10.dp.toPx()),
                    androidx.compose.ui.geometry.Size(2.dp.toPx(), 16.dp.toPx()), CornerRadius(1.dp.toPx()))
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().clickable { open = !open }
                    .padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when {
                            cur != null && cur.status == "approve" -> "Waiting for your approval"
                            running || m.streaming -> "Working... " + branchDur(total)
                            hasError -> "Finished with an error"
                            else -> "Worked for " + branchDur(total)
                        }, color = headerC, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when {
                            cur != null && !open -> (cur.group.takeIf { it.isNotBlank() && cur.kind == "mcp" }?.let { it + " · " } ?: "") + cur.title
                            running || m.streaming -> "Live steps, as they happen"
                            else -> items.size.toString() + (if (items.size == 1) " step" else " steps") + "  ·  tap to " + if (open) "hide" else "see what was done"
                        }, color = p.text.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (running || m.streaming) CircularProgressIndicator(Modifier.size(16.dp), color = Coral, strokeWidth = 1.8.dp)
                    Icon(if (open) Ic.KeyboardArrowDown else Ic.KeyboardArrowRight, null, tint = p.text.copy(alpha = 0.55f), modifier = Modifier.size(18.dp).padding(start = 4.dp))
                }
                AnimatedVisibility(open,
                    enter = expandVertically(tween(300, easing = BmEase)),
                    exit = shrinkVertically(tween(300, easing = BmEase))) {
                    Column {
                        if (from > 0) Text("Show " + from + " earlier steps", color = Coral, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 54.dp).clip(RoundedCornerShape(8.dp)).clickable { all = true }.padding(horizontal = 4.dp, vertical = 4.dp))
                        Box(Modifier.padding(start = 14.dp)) {
                            Canvas(Modifier.width(40.dp).height(with(dens) { bodyHpx.toDp() }).alpha(branchA)) {
                                val trunk = 14.dp.toPx(); val r = 10.dp.toPx(); val endX = 32.dp.toPx()
                                val w = 1.5.dp.toPx()
                                val stroke = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                fun branchPath(y: Float, fromTop: Boolean) = Path().apply {
                                    if (fromTop) { moveTo(trunk, 0f); lineTo(trunk, y - r) } else moveTo(trunk, y - r)
                                    arcTo(Rect(trunk, y - 2 * r, trunk + 2 * r, y), 180f, -90f, false)
                                    lineTo(endX, y)
                                }
                                if (visible.isNotEmpty()) {
                                    drawPath(Path().apply { moveTo(trunk, 0f); lineTo(trunk, rowYpx(visible.lastIndex) - r) }, lineC, style = stroke)
                                    visible.indices.forEach { pos -> drawPath(branchPath(rowYpx(pos), false), lineC, style = stroke) }
                                    val reach = branchPath(rowYpx(activePos), true)
                                    val pm = PathMeasure(); pm.setPath(reach, false)
                                    val seg = Path()
                                    if (pm.getSegment(0f, drawn.value.coerceIn(0f, pm.length), seg, true))
                                        drawPath(seg, accent, style = stroke)
                                }
                            }
                            Column(Modifier.padding(start = 40.dp, top = 6.dp, bottom = 6.dp)) {
                                visible.forEach { i -> key(i) {
                                    Box(Modifier.fillMaxWidth().onSizeChanged { heights[i] = it.height }) {
                                        StepCard(items[i].first, items[i].second) }
                                } }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** BranchedMenu easing: cubic-bezier(0.23, 1, 0.32, 1) for fold, marker and trace. */
private val BmEase = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/** Short step time for the branched list: 420ms, 18s, 1m 5s. */
private fun branchDur(ms: Long): String = when {
    ms < 1000 -> ms.toString() + "ms"
    ms < 60_000 -> (ms / 1000).toString() + "s"
    else -> (ms / 60000).toString() + "m " + (ms / 1000 % 60).toString() + "s"
}

/** Card for a thing a connector just made (Notion page, n8n workflow, Netlify deploy...): brand logo, real title, Open. */
@Composable
fun ConnectorResultCard292(r: StepRec) {
    if (r.url.isBlank()) return
    val p = pal; val ctx = LocalContext.current
    val host = host26(r.url)
    val slug = r.project.ifBlank { brandSlug(host.substringBefore('.')) }
    val name = r.group.ifBlank { host.substringBefore('.').replaceFirstChar { it.uppercase() } }
    val title = r.rtitle.ifBlank { name }
    Row(Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 10.dp).clip(RoundedCornerShape(14.dp))
        .background(p.card2).border(0.6.dp, p.line, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (slug.isNotBlank() && (Logos[slug] != null || BrandMarks.all[slug] != null)) LogoTile(slug, name, 40.dp)
        else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.card), contentAlignment = Alignment.Center) { Favicon.Icon(host, 22.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(name + " · " + host, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PillButton("Open", icon = Ic.OpenInNew) {
            runCatching { Web.open(r.url) }.onFailure {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(r.url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
    }
}

@Composable
private fun Mark(r: StepRec, size: androidx.compose.ui.unit.Dp = 26.dp) {
    when {
        r.project.isNotBlank() && (Logos[r.project] != null || BrandMarks.all[r.project] != null) && r.kind != "write" -> LogoTile(r.project, r.group, size)
        r.path.isNotBlank() && r.kind != "write" && r.kind != "cmd" && r.path.contains('.') && !r.path.contains('/') ->
            Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(pal.card2), contentAlignment = Alignment.Center) { Favicon.Icon(r.path, size * 0.62f) }
        else -> Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(pal.card2), contentAlignment = Alignment.Center) {
            Icon(when (r.kind) { "search" -> Ic.Search; "cmd" -> Ic.Terminal; "write" -> Ic.Code; "install", "download" -> Ic.Download; "think" -> Ic.Brain; "memory" -> Ic.Notes; "self" -> Ic.SmartToy
                "skill" -> Ic.AutoAwesome; "preview" -> Ic.Globe; "file" -> Ic.Description; "mcp" -> Ic.Blocks; "read" -> Ic.Language; else -> Ic.Build }, null, tint = pal.muted, modifier = Modifier.size(size * 0.62f)) }
    }
}

@Composable
private fun StatusMark(r: StepRec) {
    val p = pal
    when (r.status) { "running" -> CircularProgressIndicator(Modifier.size(14.dp), color = Coral, strokeWidth = 1.5.dp)
        "approve" -> Text("Approve", color = Coral, fontSize = 11.sp)
        else -> Unit }
}

@Composable
private fun CardHead(r: StepRec, lead: @Composable () -> Unit, title: String, sub: String, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    val p = pal
    val pending = r.status !in listOf("done", "running", "approve", "error", "denied")
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(end = 4.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.alpha(if (pending) 0.45f else 1f)) { lead() }
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 8.dp)) {
            Text(title, color = when { pending -> p.text.copy(alpha = 0.4f); r.status == "running" || r.status == "approve" -> p.text; r.status == "error" || r.status == "denied" -> p.danger; else -> p.text.copy(alpha = 0.55f) }, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = if (r.status == "running" || r.status == "approve") FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = p.text.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = if (r.kind == "cmd") FontFamily.Monospace else FontFamily.Default)
        }
        extra()
        if (r.ms > 0) Text(branchDur(r.ms), color = p.text.copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
        StatusMark(r)
    }
}

@Composable
private fun StepCard(r: StepRec, st: ToolStep?) {
    val p = pal; val ctx = LocalContext.current
    var open by remember { mutableStateOf(r.kind == "cmd" && r.status == "running" || r.kind == "think" && r.status == "running") }
    LaunchedEffect(r.status) { if (r.kind == "think" && r.status != "running") open = false }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        when (r.kind) {
            "write" -> CodeBody(r, open) { open = !open }
            "cmd" -> CmdBody(r, open) { open = !open }
            "search" -> SearchBody(r)
            "read" -> {
                val host = host26(r.detail)
                CardHead(r, { Mark(r) }, r.title,
                    r.out.ifBlank { host + (runCatching { java.net.URI(r.detail).path.orEmpty() }.getOrDefault("").takeIf { it.length > 1 }?.let { it.take(40) } ?: "") },
                    { if (r.detail.startsWith("http")) runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(r.detail)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } })
            }
            "mcp" -> {
                val title = (r.group.takeIf { it.isNotBlank() }?.let { it + " · " } ?: "") + r.title
                CardHead(r, { Mark(r) }, title, r.detail, { open = !open })
                if (r.out.isNotBlank() && r.status != "running") Text(r.out, color = if (r.status == "error") p.danger else p.muted, fontSize = 11.5.sp, maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 8.dp))
                if (open && st != null) Text("Input: " + st.args.take(900), color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 8.dp))
                if (r.url.isNotBlank() && r.status == "done") ConnectorResultCard292(r)
            }
            "think" -> {
                CardHead(r, { Mark(r) }, r.title, r.detail, { open = !open }, { Icon(if (open) Ic.KeyboardArrowDown else Ic.KeyboardArrowRight, null, tint = p.muted, modifier = Modifier.size(16.dp)) })
                if (open && r.out.isNotBlank()) Text(if (r.status == "running") r.out.takeLast(1400) else r.out, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 10.dp))
            }
            "file" -> {
                CardHead(r, { Mark(r) }, r.title, r.detail, { open = !open })
                if (r.status == "done") {
                    val f = remember(r.project, r.path) { java.io.File(Projects.root, ProjectMeta.key(r.project) + "/" + r.path) }
                    if (f.isFile) Box(Modifier.padding(end = 8.dp, bottom = 10.dp)) { MadeFileCard26(f) }
                    else if (r.out.isNotBlank()) Text(Human292.summary(r.out, false), color = p.muted, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 8.dp))
                }
            }
            else -> {
                CardHead(r, { Mark(r) }, r.title, r.detail, { open = !open })
                if (r.url.isNotBlank() && r.status == "done") ConnectorResultCard292(r)
                if ((r.kind == "install" || r.kind == "download") && r.status == "running") LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), color = Coral)
                if (r.out.isNotBlank() && r.status != "running") Text(Human292.summary(r.out, r.status == "error").let { if (open) r.out.take(1500) else it }, color = if (r.status == "error") p.danger else p.muted, fontSize = 11.5.sp,
                    fontFamily = if (open) FontFamily.Monospace else FontFamily.Default, maxLines = if (open) 30 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 8.dp))
            }
        }
        // A failed/declined step always says why, in plain words, whatever its kind.
        if ((r.status == "error" || r.status == "denied") && r.out.isNotBlank() && r.kind in listOf("search", "read", "write", "cmd", "think", "skill", "preview", "install", "download"))
            Text(Human292.summary(r.out, true).ifBlank { r.out.take(140) }, color = p.danger, fontSize = 11.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 8.dp))
        if (st != null && st.status == "approve") Row(Modifier.padding(start = 34.dp, top = 0.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Allow") { if (st.gate?.complete(1) == true) st.status = "running" }
            PillButton("Always", solid = false) { if (st.gate?.complete(2) == true) st.status = "running" }
            PillButton("Deny", solid = false) { if (st.gate?.complete(0) == true) st.status = "denied" }
        }
    }
}

@Composable
private fun CodeBody(r: StepRec, open: Boolean, toggle: () -> Unit) {
    val p = pal; val ctx = LocalContext.current
    val lines = remember(r.out) { r.out.lines().filter { it.isNotEmpty() } }
    val isNew = lines.isNotEmpty() && lines.all { it.startsWith("+ ") || it == "+" }
    val added = lines.count { it.startsWith("+") }; val removed = lines.count { it.startsWith("-") }
    val code = remember(r.out) { if (isNew) lines.joinToString("\n") { it.removePrefix("+ ").removePrefix("+") } else r.out }
    val sub = Human292.lang(r.path) + (if (r.status == "running") "" else if (isNew) "  ·  new file  ·  +" + added else "  ·  +" + added + " -" + removed)
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    CardHead(r, { Mark(r) }, r.path.ifBlank { r.title }, sub, { toggle() }) {
        if (code.isNotBlank()) Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).clickable { copySilent(ctx, "code", code); copied = true }, contentAlignment = Alignment.Center) {
            Icon(if (copied) Ic.Check else Ic.ContentCopy, "Copy code", tint = p.muted, modifier = Modifier.size(16.dp)) }
    }
    if (code.isBlank()) return
    val total = if (isNew) lines.size else r.out.lines().size
    val shown = if (open) 120 else 8
    Column(Modifier.padding(end = 8.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CodeBg)) {
        val mono = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp, color = Color(0xFFE6EDF3))
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            if (isNew) {
                val text = remember(code, open) { highlight(code.lines().take(shown).joinToString("\n")) }
                Text(text, style = mono, softWrap = false, modifier = Modifier.padding(horizontal = 10.dp))
            } else code.lines().take(shown).forEach { l ->
                val bg = when { l.startsWith("+") -> Color(0x302EA043); l.startsWith("-") -> Color(0x30F85149); else -> Color.Transparent }
                Text(l, style = mono, softWrap = false, modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 10.dp)) }
        }
        if (total > 8) Row(Modifier.fillMaxWidth().background(CodeHead).clickable { toggle() }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (open) "Show less" else "Show all " + total + " lines", color = CodeInk, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (r.project.isNotBlank() && r.status == "done") Text("Open file", color = Coral, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { ProjectFiles.open(r.project, r.path) })
        }
    }
}

@Composable
private fun CmdBody(r: StepRec, open: Boolean, toggle: () -> Unit) {
    val p = pal; val ctx = LocalContext.current
    CardHead(r, { Mark(r) }, r.title, "$ " + r.detail.replace('\n', ' '), toggle) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).clickable { copySilent(ctx, "command", r.detail); if (android.os.Build.VERSION.SDK_INT < 33) Toasts.show("Command copied") }, contentAlignment = Alignment.Center) { Icon(Ic.ContentCopy, "Copy command", tint = p.muted, modifier = Modifier.size(16.dp)) }
    }
    if ((open || r.status == "running") && r.out.isNotBlank()) Box(Modifier.padding(end = 8.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CodeBg).padding(8.dp)) {
        Text(r.out.takeLast(1800), color = CodeInk, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.horizontalScroll(rememberScrollState())) }
}

@Composable
private fun SearchBody(r: StepRec) {
    val p = pal; val ctx = LocalContext.current
    val hits = remember(r.out) { Regex("(?m)^\\d+\\. (.*) - (https?://\\S+)$").findAll(r.out).map { it.groupValues[1] to it.groupValues[2] }.toList() }
    var more by remember { mutableStateOf(false) }
    CardHead(r, { Mark(r) }, r.title, r.detail, { more = !more })
    if (hits.isNotEmpty() && r.status != "running") Column(Modifier.padding(end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        hits.take(if (more) 8 else 4).forEach { (t, u) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }.padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Favicon.Icon(host26(u), 16.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(t, color = p.text, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(host26(u), color = p.muted, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        if (hits.size > 4) Text(if (more) "Show fewer" else "Show " + (minOf(hits.size, 8) - 4) + " more", color = Coral, fontSize = 11.5.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more }.padding(4.dp))
    }
}
