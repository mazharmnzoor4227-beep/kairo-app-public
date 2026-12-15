package com.mazharansari.lumi

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** 2.6: reply style rules (no cartoon output) and agent-mode rules for building things. */
object Style26 {
    fun prompt(tools: Boolean): String {
        // Web tools are only offered when the Web search setting is on (AgentTools26.tools); the prompt must
        // not claim a web_search tool exists when the user has switched it off.
        val web = tools && S.flag("websearch", true)
        return "Formatting: lead with the answer, use short paragraphs and clean headings only when useful, and avoid \"Label: value\" bullet dumps (Title:, Creator:, Views:) unless the data is a table. Links: only give real URLs that a tool actually returned in this conversation (for example the real watch or page URL from search or fetch results); never invent, guess or construct URLs such as search-result URLs, and if the real link is not known, say so plainly. Put links at the end of the reply in a short Sources list, each as a markdown link with the page or site name; never write raw long URLs inline. Never recommend piracy, torrent, or download or ripper sites that redistribute copyrighted content.\n\n" + "Style: write like a professional engineer. Never use emoji, emoticons, keycap numbers or decorative symbols. Never use horizontal-rule separators (---). Use plain markdown: short paragraphs, headings only when useful, numbered lists written as 1. 2. 3." +
        (if (tools) (if (web) "\n\nBrowsing and research: you CAN browse and search the web in this chat through your web_search, web_fetch and browser_scrape tools. Never say you cannot browse, cannot access the internet, cannot open YouTube or any other site, or that your knowledge is cut off, as a reason to refuse a research request - that is false here, the tools are your browser. Nothing has been searched for you yet. When the user wants information you do not reliably know, anything current or trending (news, prices, releases, what is trending on YouTube or social media), or asks you to search or research, you MUST call web_search yourself first with a short, focused query that YOU write (keywords, usually in English, never the user's whole message), then call web_fetch (or browser_scrape for JavaScript-heavy pages) on the one to three most relevant result URLs and answer from what you actually read, with the real links the tools returned. For YouTube trending specifically: search for it and also web_fetch https://www.youtube.com/feed/trending?gl=PK&hl=en (change gl to the country the user means), then list the actual trending videos with their real watch links. If the first results are poor, search again with a better query before answering. The one honest limit: you cannot download or rip copyrighted videos or files for the user; say that plainly if asked, but still do the research part - find, list, summarise and link the real videos or pages. Never claim to have searched, and never describe results, unless a tool returned them in this conversation. Cite the sites you used by name. Understand the user's real intent first (Hermes-style): 'trending' means what is popular right now on the named platform, never trains or transport unless they say so. Research/current/trending questions go to web_search + web_fetch FIRST — connected connectors (Notion, Hugging Face, etc.) are only for work inside that named service, never a substitute for web research, and never search them for a general question. Pick the right tool for the job, read its result, then answer in the user's language, simply."
            else "\n\nSearching: web search is switched off by the user in Settings, so you have no web_search or web_fetch tool in this chat. Do not claim to have searched or to have read any page; answer from what you know and say plainly when current information would need a search.") +
            "\n\nSelf-setup: if the user tells you who you are or what you will do (for example \"you are a researcher\", \"from now on you do X\", \"set yourself up\"), call update_self FIRST with the matching fields, then carry out the request in the same turn (searching if they asked for it), or ask exactly one focused question if the task is unclear. Do not say you updated yourself unless update_self returned success." +
            "\n\nAgent mode: when the user asks you to build or change an app, site, game or script, do NOT tell them to create folders or copy code. Create the project yourself with project_write_files (all files in one call, index.html at the root for web projects, a short kebab-case project name), run commands with linux_shell when needed, then call project_preview. " +
            "Do not paste the full source into the reply. Finish with two or three sentences: what you built, how to use it, and what to ask for next. " +
            "After creating any file or PDF, call present_file (present_pdf for a PDF) and put the exact /projects/<project>/<file> path on its own line in your reply. " +
            "When you create or deploy something on a connected service, put the real URL the tool returned in your reply. " +
            "Trained agent brain (Hermes-style): understand what the user really wants in their own language, pick the right tool for that job, do the whole job yourself end to end, read tool errors and fix/retry another way, verify the result, and deliver the real thing in chat. Never stop at a plan, never ask the user to do manual steps a tool can do, never refuse work a tool can do. If an APK/Android build is refused or fails, still deliver the working web version with a live link in the same turn. GitHub work means the full chain yourself: repo, commit files, Actions workflow, run, logs, fix, APK or live link. " +
            "Connected connectors (Notion, GitHub, Netlify, Supabase and the rest) are real tools in this chat: when the user asks for work in one of them — even without naming it, for example 'workflow banao' right after connecting Notion — call its mcp_* or github_* tools and do the work, searching first for existing ids and approving writes as usual. Never say a connected connector's tools are not exposed or unavailable." +
            (if (web) " Use web_search and web_fetch when current information or documentation is needed." else "") else "")
    }
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{2190}-\\x{21FF}\\x{2300}-\\x{23FF}\\x{25A0}-\\x{25FF}\\x{FE0F}\\x{200D}\\x{3030}\\x{303D}\\x{3297}\\x{3299}]+ ?")
    private val keycap = Regex("([0-9])\\x{FE0F}?\\x{20E3}")
    private val rule = Regex("^ {0,3}([-*_])( ?\\1){2,}\\s*$")
    /** Strips emoji, keycap numbers and horizontal rules from assistant text; code blocks are left alone. */
    fun clean(t: String): String {
        if (t.isEmpty()) return t
        var fence = false; val sb = StringBuilder()
        for (line in t.split("\n")) {
            if (line.trimStart().startsWith("```")) { fence = !fence; sb.append(line).append('\n'); continue }
            if (fence) { sb.append(line).append('\n'); continue }
            if (rule.matches(line)) continue
            sb.append(emoji.replace(keycap.replace(line, "$1."), "")).append('\n')
        }
        return sb.toString().removeSuffix("\n").replace(Regex("\n{3,}"), "\n\n")
    }
}
fun clean26(t: String) = Style26.clean(t)

fun dur26(ms: Long) = when { ms < 1000 -> ms.toString() + " ms"; ms < 60_000 -> "%.1f s".format(ms / 1000.0); else -> (ms / 60000).toString() + " min " + (ms / 1000 % 60) + " s" }

/** Favicons for search results and read pages. */
object Favicon {
    private val cache = HashMap<String, ImageBitmap?>()
    @Composable fun Icon(domain: String, size: Dp = 14.dp) {
        val bmp by produceState<ImageBitmap?>(cache[domain], domain) {
            if (!cache.containsKey(domain)) { val b = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeStream(URL("https://www.google.com/s2/favicons?sz=64&domain=" + URLEncoder.encode(domain, "UTF-8")).openStream())?.asImageBitmap() }.getOrNull() }; cache[domain] = b; value = b } }
        val b = bmp
        if (b != null) Image(b, null, Modifier.size(size).clip(RoundedCornerShape(3.dp))) else Box(Modifier.size(size).clip(CircleShape).background(pal.line))
    }
}
fun host26(u: String) = runCatching { URI(u).host?.removePrefix("www.") }.getOrNull() ?: u

/** Compact project card under the reply: name, files, Preview, Files, Live link. */
@Composable
fun ProjectCard26(m: Msg) {
    if (m.streaming || m.steps.isBlank()) return
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val w = remember(m.steps) { Activity26.parse(m.steps).filter { it.kind == "write" && it.project.isNotBlank() } }
    if (w.isEmpty()) return
    val proj = w.first().project; val files = w.map { it.path }.distinct()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).border(0.6.dp, p.line, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Folder, null, tint = p.muted, modifier = Modifier.size(18.dp))
            Text(proj, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(files.size.toString() + (if (files.size == 1) " file" else " files"), color = p.muted, fontSize = 12.sp)
        }
        Column(Modifier.padding(top = 8.dp)) {
            files.take(7).forEach { f -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { ProjectFiles.open(proj, f) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Description, null, tint = p.muted, modifier = Modifier.size(14.dp)); Text(f, color = p.text, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            if (files.size > 7) Text("+" + (files.size - 7) + " more", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Preview", icon = Ic.PlayArrow) { scope.launch { previewProject26(proj) } }
            PillButton("Open in Files", solid = false, icon = Ic.FolderOpen) { ProjectFiles.open(proj, null) }
            PillButton(if (busy) "Starting…" else "Live link", solid = false, icon = Ic.Globe) { if (!busy) { busy = true; scope.launch { val r = liveLink26(proj); if (r.startsWith("https://")) { copyText(ctx, r, "Live link copied") } else Toasts.show(r.take(160)); busy = false } } }
        }
        val pub = Projects.publicUrl
        if (pub != null && Projects.current == ProjectMeta.key(proj)) Text(pub, color = Coral, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).clickable { copyText(ctx, pub, "Live link copied") })
    }
}

suspend fun previewProject26(proj: String) {
    val p = ProjectMeta.key(proj)
    Projects.ensureServer()
    val dev = withContext(Dispatchers.IO) { LinuxPreview.startDev(p) }
    val url = if (dev != null) "http://127.0.0.1:" + dev + "/" else Projects.localUrl
    Projects.current = p; Projects.publicUrl = null
    PreviewState.url = url + "?t=" + System.currentTimeMillis(); PreviewState.title = "Preview · " + p; S.push(Screen.Page("preview"))
    runCatching { ArtifactAuto.registerProject(p) }
}

suspend fun liveLink26(proj: String): String = withContext(Dispatchers.IO) {
    val p = ProjectMeta.key(proj)
    Projects.ensureServer(); Projects.current = p
    val port = LinuxPreview.startDev(p) ?: Projects.PORT
    val r = LinuxPreview.startTunnel(port)
    if (r.startsWith("https://")) { Projects.publicUrl = r; runCatching { ArtifactAuto.registerLink(r, p) } }
    r
}

/** Web tools for the agent: real search results and page reading.
 *  Search tries DuckDuckGo HTML, then DuckDuckGo Lite, then Bing - one engine being
 *  blocked or empty must never turn into "I can't browse". web_fetch understands
 *  YouTube pages (trending / search / watch) and returns real video titles + watch
 *  links instead of the JavaScript shell. browser_scrape renders JS-heavy pages with
 *  Obscura (h4ckf0r0day's headless browser) inside Axion Linux when it can. */
object AgentTools26 {
    private val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()

    private fun httpGet(url: String, timeoutMs: Int = 20000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = timeoutMs; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept-Language", "en-PK,en;q=0.9,ur;q=0.8")
        c.setRequestProperty("Cookie", "CONSENT=YES+cb.20240101-00-p0.en+FX+1; SOCS=CAI")
        if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
        return readCapped(c.inputStream, 1_500_000)
    }

    private fun ddgLink(link: String): String {
        var l = link.replace("&amp;", "&")
        Regex("uddg=([^&]+)").find(l)?.let { l = URLDecoder.decode(it.groupValues[1], "UTF-8") }
        if (l.startsWith("//")) l = "https:" + l
        return l
    }

    private fun searchDdgHtml(q: String): List<Triple<String, String, String>> {
        val html = httpGet("https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8"))
        val titles = Regex("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        val snips = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { clean(it.groupValues[1]) }.toList()
        return titles.take(8).mapIndexed { i, m -> Triple(clean(m.groupValues[2]), ddgLink(m.groupValues[1]), snips.getOrNull(i) ?: "") }
    }

    private fun searchDdgLite(q: String): List<Triple<String, String, String>> {
        val html = httpGet("https://lite.duckduckgo.com/lite/?q=" + URLEncoder.encode(q, "UTF-8"))
        val titles = Regex("class='result-link'[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
            .ifEmpty { Regex("href=\"([^\"]+)\"[^>]*class='result-link'[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).toList() }
        val snips = Regex("class='result-snippet'[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { clean(it.groupValues[1]) }.toList()
        return titles.take(8).mapIndexed { i, m -> Triple(clean(m.groupValues[2]), ddgLink(m.groupValues[1]), snips.getOrNull(i) ?: "") }
    }

    private fun searchBing(q: String): List<Triple<String, String, String>> {
        val html = httpGet("https://www.bing.com/search?q=" + URLEncoder.encode(q, "UTF-8") + "&setlang=en")
        return Regex("<li class=\"b_algo\".*?<h2[^>]*><a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?(?:<p[^>]*>(.*?)</p>)?", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).take(8).map { m -> Triple(clean(m.groupValues[2]), m.groupValues[1].replace("&amp;", "&"), clean(m.groupValues[3])) }.toList()
    }

    fun search(q: String): List<Triple<String, String, String>> {
        var lastErr = ""
        for (engine in listOf(::searchDdgHtml, ::searchDdgLite, ::searchBing)) {
            val r = runCatching { engine(q) }.getOrElse { e -> lastErr = e.message ?: e.javaClass.simpleName; emptyList() }
            if (r.isNotEmpty()) return r
        }
        if (lastErr.isNotBlank()) error("All search engines failed (" + lastErr + "). Try again in a moment.")
        return emptyList()
    }

    /** Unescape a JSON string fragment from YouTube's embedded data. */
    private fun unesc(s: String): String = runCatching { JSONObject("{\"x\":\"" + s + "\"}").optString("x") }
        .getOrDefault(s.replace("\\u0026", "&").replace("\\\"", "\"").replace("\\/", "/"))

    /** YouTube list pages (trending, search results, channel): real titles + watch links from ytInitialData. */
    private fun youtubeList(html: String): List<String> {
        val out = ArrayList<String>(); val seen = HashSet<String>()
        for (m in Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").findAll(html)) {
            val id = m.groupValues[1]; if (!seen.add(id)) continue
            val seg = html.substring(m.range.first, minOf(html.length, m.range.first + 3000))
            val title = Regex("\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
                ?: Regex("\"title\":\\{\"simpleText\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1) ?: continue
            val channel = Regex("\"(?:longBylineText|shortBylineText|ownerText)\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
            val views = Regex("\"viewCountText\":\\{\"simpleText\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
            out.add(unesc(title) + (channel?.let { " - " + unesc(it) } ?: "") + (views?.let { " (" + unesc(it) + ")" } ?: "") +
                "\n   https://www.youtube.com/watch?v=" + id)
            if (out.size >= 20) break
        }
        return out
    }

    private fun meta(html: String, prop: String): String =
        Regex("<meta[^>]+(?:property|name)=\"" + prop + "\"[^>]+content=\"([^\"]*)\"").find(html)?.groupValues?.get(1)?.let { clean(it) }
            ?: Regex("<meta[^>]+content=\"([^\"]*)\"[^>]+(?:property|name)=\"" + prop + "\"").find(html)?.groupValues?.get(1)?.let { clean(it) } ?: ""

    fun fetch(url0: String): String {
        var url = url0.trim()
        val host = runCatching { URI(url).host ?: "" }.getOrDefault("")
        val youtube = host.contains("youtube.com") || host == "youtu.be"
        if (youtube && url.contains("/feed/trending") && !url.contains("gl="))
            url += (if (url.contains('?')) "&" else "?") + "gl=PK&hl=en"
        val html = httpGet(url, 25000)
        if (youtube) {
            val videos = youtubeList(html)
            if (videos.size >= 3) return "YouTube page: " + url + "\nVideos found on this page (" + videos.size + "):\n" +
                videos.mapIndexed { i, v -> (i + 1).toString() + ". " + v }.joinToString("\n")
            val t = meta(html, "og:title"); val d = meta(html, "og:description")
            if (t.isNotBlank()) return "Title: " + t + "\nURL: " + url + (if (d.isNotBlank()) "\nDescription: " + d.take(1200) else "") +
                (if (videos.isNotEmpty()) "\nRelated videos:\n" + videos.take(8).joinToString("\n") else "")
        }
        val body = html.replace(Regex("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>"), " ").replace(Regex("(?i)<(br|/p|/div|/h[1-6]|/li|/tr)[^>]*>"), "\n")
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { clean(it) }?.replace(Regex("\\s+"), " ")?.take(140).orEmpty()
        val text = clean(body).replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n").take(9000)
        if (text.length < 200) return (if (title.isNotBlank()) "Title: " + title + "\n" else "") +
            "This page returned almost no readable text (it likely needs JavaScript). Use browser_scrape on this URL to render it: " + url +
            (if (text.isNotBlank()) "\n" + text else "")
        return (if (title.isNotBlank()) "Title: " + title + "\n" else "") + text
    }

    /**
     * Obscura (github.com/h4ckf0r0day/obscura) inside Axion Linux: the aarch64 release
     * tarball is a glibc binary, Alpine is musl, so gcompat + libgcc go in first.
     * First use downloads ~70 MB - the tool asks approval, and the user can tap Always.
     * If Obscura cannot run on this phone, the plain fetch result is returned with an
     * honest note instead of a fake scrape.
     */
    fun scrape(url: String, links: Boolean): String {
        Linux.refresh()
        if (!Linux.installed) return "Axion Linux is not set up yet, so Obscura cannot run. Plain fetch result instead:\n\n" + fetch(url)
        val q = "'" + url.replace("'", "'\\''") + "'"
        val install = "if ! command -v obscura >/dev/null 2>&1; then " +
            "case \"\\$(uname -m)\" in aarch64) ;; *) echo KAIRO_OBSCURA_UNSUPPORTED_ARCH; exit 3;; esac; " +
            "apk add --no-cache gcompat libgcc ca-certificates curl >/dev/null 2>&1; " +
            "mkdir -p /usr/local/lib/obscura && curl -fsSL https://github.com/h4ckf0r0day/obscura/releases/latest/download/obscura-aarch64-linux.tar.gz | tar xz -C /usr/local/lib/obscura && " +
            "chmod +x /usr/local/lib/obscura/obscura /usr/local/lib/obscura/obscura-worker && " +
            "ln -sf /usr/local/lib/obscura/obscura /usr/local/bin/obscura && ln -sf /usr/local/lib/obscura/obscura-worker /usr/local/bin/obscura-worker; fi; "
        val cmd = install + "obscura fetch " + q + " --dump " + (if (links) "links" else "text") + " --timeout 30 2>&1"
        val (code, out) = Linux.exec(cmd, 600) { ToolRun.live(it) }
        val body = out.trim()
        if (code == 0 && body.length >= 80) return "Scraped with Obscura (headless browser in Axion Linux): " + url + "\n\n" + body.take(12000)
        val why = when {
            body.contains("KAIRO_OBSCURA_UNSUPPORTED_ARCH") -> "no Obscura build for this CPU"
            else -> "exit " + code + (if (body.isNotBlank()) ": " + body.takeLast(300) else "")
        }
        Diag.log("browser_scrape obscura failed: " + why)
        return "Obscura could not scrape this page (" + why + "). Plain fetch result instead:\n\n" + fetch(url)
    }

    /** Web search setting (Settings > Capabilities, and the chat More sheet) is the gate: off = none of these tools is offered to the model. */
    fun tools(): List<ToolDef> = listOf(
        ToolDef("web_search", "Search the web for current information, trending topics or documentation. Returns numbered results with title, URL and snippet. Use this whenever the user asks about anything current or asks you to research - you can browse, never refuse research.",
            ToolRun.schema("query" to "str:Search query"), "Web") { a ->
            val r = withContext(Dispatchers.IO) { search(a.getString("query")) }
            if (r.isEmpty()) "No results. Search again with different keywords before answering." else r.mapIndexed { i, t -> (i + 1).toString() + ". " + t.first + " - " + t.second + (if (t.third.isNotBlank()) "\n   " + t.third.take(240) else "") }.joinToString("\n").take(3500) },
        ToolDef("web_fetch", "Fetch a web page and return its readable text (first ~3500 characters). Use after web_search to read a result. YouTube trending/search/watch URLs return the real video titles with watch links.",
            ToolRun.schema("url" to "str:Full https URL"), "Web") { a -> withContext(Dispatchers.IO) { fetch(a.getString("url")).take(3500) } },
        ToolDef("open_browser", "Open a page or search in the user's own " + Brand.NAME + " Browser inside the app, so the user sees it. Use when the user asks to open/show a website or search in the browser. For reading pages yourself use web_fetch/browser_scrape instead.",
            ToolRun.schema("url_or_search" to "str:Full https URL, a domain, or search words"), "Web") { a ->
            withContext(Dispatchers.Main) { Web.open(a.getString("url_or_search")) }
            "Opened in " + Brand.NAME + " Browser: " + Web.resolve(a.getString("url_or_search")) },
        ToolDef("browser_scrape", "Render a JavaScript-heavy page with Obscura, a real headless browser inside Axion Linux, and return its text (or its links). Use when web_fetch returns almost nothing or the page needs JavaScript. First use installs Obscura into Axion Linux (about 70 MB download).",
            ToolRun.schema("url" to "str:Full https URL", "links" to "bool:true to return the page links instead of text", required = listOf("url")), "Web", "ask") { a ->
            withContext(Dispatchers.IO) { scrape(a.getString("url"), a.optBoolean("links")) } },
    )
}
