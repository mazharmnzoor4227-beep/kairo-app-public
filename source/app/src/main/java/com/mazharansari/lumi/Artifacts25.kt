package com.mazharansari.lumi

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 2.5: code blocks in replies become artifact cards (like ChatGPT / Claude / Grok artifacts). */
const val FENCE25 = "\u0060\u0060\u0060"

class CodePart(val lang: String, val file: String, val code: String, val closed: Boolean, val text: String = "")
class ReplyParts(val parts: List<CodePart>)

/** Splits a reply into text and fenced code blocks. A fence info string like "html index.html" or "index.html" gives the file name. */
fun splitReply25(src: String): List<CodePart> {
    val out = ArrayList<CodePart>(); val lines = src.split("\n")
    val text = StringBuilder(); var i = 0
    while (i < lines.size) {
        val l = lines[i]
        if (l.trimStart().startsWith(FENCE25)) {
            if (text.isNotBlank()) out.add(CodePart("", "", "", true, text.toString().trim('\n')))
            text.setLength(0)
            val info = l.trimStart().removePrefix(FENCE25).trim()
            val toks = info.split(Regex("[\\s:]+")).filter { it.isNotBlank() }
            var lang = toks.firstOrNull() ?: ""; var file = toks.getOrNull(1) ?: ""
            if (lang.contains('.') && file.isEmpty()) { file = lang; lang = lang.substringAfterLast('.') }
            if (file.isEmpty()) file = toks.firstOrNull { it.contains('.') } ?: ""
            val sb = StringBuilder(); i++
            var closed = false
            while (i < lines.size) { if (lines[i].trimStart().startsWith(FENCE25)) { closed = true; break }; sb.appendLine(lines[i]); i++ }
            out.add(CodePart(lang.ifBlank { file.substringAfterLast('.', "code") }, file, sb.toString().trimEnd('\n'), closed))
        } else text.appendLine(l)
        i++
    }
    if (text.isNotBlank()) out.add(CodePart("", "", "", true, text.toString().trim('\n')))
    return out
}

fun lineCount25(code: String) = if (code.isEmpty()) 0 else code.trimEnd('\n').split("\n").size

fun defaultName25(lang: String, file: String): String {
    if (file.isNotBlank()) return file
    return when (lang.lowercase()) { "html" -> "index.html"; "css" -> "style.css"; "js", "javascript" -> "script.js"; "" , "code" -> "snippet"; else -> "snippet." + lang.lowercase() }
}

fun isWeb25(lang: String, file: String): Boolean {
    val l = lang.lowercase(); val f = file.lowercase()
    return l in listOf("html", "htm", "css", "js", "javascript") || f.endsWith(".html") || f.endsWith(".htm") || f.endsWith(".css") || f.endsWith(".js")
}

object ArtifactView25 {
    var title by mutableStateOf("")
    var lang by mutableStateOf("")
    var code by mutableStateOf("")
    var previewUrl by mutableStateOf<String?>(null)
    var fullScreen by mutableStateOf(false)
}

/** Writes the web files of one reply into a preview folder and returns its local URL. */
object ArtifactPreview25 {
    fun prepare(parts: List<CodePart>, key: String): String? {
        val web = parts.filter { it.text.isEmpty() && isWeb25(it.lang, it.file) }
        if (web.isEmpty()) return null
        val name = "artifact-" + key.replace(Regex("[^A-Za-z0-9]"), "")
        val dir = File(Projects.root, name).apply { deleteRecursively(); mkdirs() }
        val used = HashSet<String>()
        for (c in web) {
            var n = defaultName25(c.lang, c.file).substringAfterLast('/')
            var k = 2; while (n in used) { n = k.toString() + "-" + n; k++ }; used.add(n)
            File(dir, n).writeText(c.code)
        }
        if (!File(dir, "index.html").exists()) {
            val html = web.firstOrNull { it.lang.lowercase() in listOf("html", "htm") || it.code.contains("<html", true) || it.code.contains("<canvas", true) || it.code.contains("<body", true) }
            if (html != null) File(dir, "index.html").writeText(html.code)
            else {
                val css = dir.listFiles()?.filter { it.name.endsWith(".css") }?.joinToString("") { "<link rel=\"stylesheet\" href=\"" + it.name + "\">" } ?: ""
                val js = dir.listFiles()?.filter { it.name.endsWith(".js") }?.joinToString("") { "<script src=\"" + it.name + "\"></script>" } ?: ""
                File(dir, "index.html").writeText("<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">$css</head><body>$js</body></html>")
            }
        }
        Projects.ensureServer(); Projects.current = name; Projects.publicUrl = null
        return Projects.localUrl + "?t=" + System.currentTimeMillis()
    }
}

/**
 * Auto-save: everything the user has made lands in the Artifacts tab by itself, with its real
 * preview/link/file, deduplicated by [S.registerArtifact]. Sources, in order of truth:
 * the present_file/present_pdf/present_video/preview_artifact/live_link tools below, every finished
 * reply (hooked in Data.respond), and a backfill scan of old chats + the projects folder when the
 * Artifacts tab opens, so things made before this existed show up too.
 */
object ArtifactAuto {
    fun kindForFile(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "pdf" -> "pdf"
        "mp4", "m4v", "webm", "mov", "mkv", "3gp", "avi" -> "video"
        "png", "jpg", "jpeg", "webp", "gif", "svg" -> "image"
        "apk" -> "apk"
        "glb", "gltf", "obj", "stl" -> "3d"
        "html", "htm" -> "web"
        else -> "file"
    }

    /** The real file behind an artifact, or null when it has none / it was deleted from disk. */
    fun fileOf(a: Artifact): File? {
        if (a.path.isBlank()) return null
        val f = if (a.project.isNotBlank()) File(File(Projects.root, ProjectMeta.key(a.project)), a.path) else File(a.path)
        return f.takeIf { it.isFile }
    }

    fun registerFile(project: String, rel: String, chatId: String = S.currentChat ?: ""): Artifact? {
        val proj = ProjectMeta.key(project); val cleanRel = rel.trimStart('/')
        val f = File(File(Projects.root, proj), cleanRel)
        if (!f.isFile || f.length() == 0L) return null
        return S.registerArtifact(f.name, kindForFile(f.name), chatId = chatId, project = proj,
            path = cleanRel, size = f.length())
    }

    /** A made project/website/app folder. Only registered when the folder really exists. */
    fun registerProject(project: String, chatId: String = S.currentChat ?: "", url: String = ""): Artifact? {
        val proj = ProjectMeta.key(project)
        // artifact-* folders are throwaway preview sandboxes for reply code, not made projects;
        // that code is saved as a web artifact with its body instead, so it never duplicates.
        if (proj.isBlank() || proj.startsWith("artifact-") || !File(Projects.root, proj).isDirectory) return null
        val title = proj.replace('-', ' ').replace('_', ' ')
            .replaceFirstChar { it.uppercase() }.ifBlank { proj }
        return S.registerArtifact(title, "project", chatId = chatId, project = proj, url = url)
    }

    /** A live/preview link. With a project, a fresh tunnel URL replaces the old entry's dead link. */
    fun registerLink(url: String, project: String = "", chatId: String = S.currentChat ?: "", title: String = ""): Artifact? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val proj = if (project.isBlank()) "" else ProjectMeta.key(project)
        val t = title.ifBlank {
            if (proj.isNotBlank()) proj.replace('-', ' ').replaceFirstChar { it.uppercase() } + " · live link"
            else runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull() ?: "Live link"
        }
        return S.registerArtifact(t, "link", chatId = chatId, project = proj, url = url)
    }

    private fun webTitle(parts: List<CodePart>): String {
        for (part in parts) Regex("(?is)<title>(.*?)</title>").find(part.code)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")?.trim()?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
        return parts.firstOrNull { it.file.isNotBlank() }?.file?.substringAfterLast('/') ?: "Web preview"
    }

    /** The web code of one reply (HTML/CSS/JS/game) as one reopenable artifact; body keeps the fences. */
    fun registerWeb(parts: List<CodePart>, chatId: String): Artifact? {
        val web = parts.filter { it.text.isEmpty() && isWeb25(it.lang, it.file) && it.code.isNotBlank() }
        if (web.isEmpty()) return null
        val body = web.joinToString("\n\n") { FENCE25 + it.lang + " " + defaultName25(it.lang, it.file) + "\n" + it.code + "\n" + FENCE25 }
        return S.registerArtifact(webTitle(web), "web", body = body, chatId = chatId)
    }

    fun registerCode(part: CodePart, chatId: String): Artifact =
        S.registerArtifact(defaultName25(part.lang, part.file), "code", body = part.code, chatId = chatId)

    /**
     * Scans one finished reply and saves everything made in it: tool steps (project writes,
     * presented files, preview/live links, GitHub/connector pages, APK downloads), real files the
     * reply points at, big code/web blocks, trycloudflare links, and a doc the user asked to write.
     * Idempotent: the same reply scanned again updates the same entries, never duplicates.
     */
    fun fromReply(c: Chat, m: Msg?) {
        if (m == null || m.streaming || c.id == "incognito") return
        val chatId = c.id
        var made = 0
        for (st in Activity26.parse(m.steps)) {
            if (st.status != "done") continue
            when (st.kind) {
                "write" -> if (st.project.isNotBlank() && registerProject(st.project, chatId) != null) made++
                "file" -> if (st.project.isNotBlank() && st.path.isNotBlank() &&
                    registerFile(st.project, st.path, chatId) != null) made++
                "preview" -> {
                    if (st.url.isNotBlank()) { if (registerLink(st.url, st.project, chatId) != null) made++ }
                    else if (st.detail.isNotBlank() && registerProject(st.detail, chatId) != null) made++
                }
                "download" -> GitAgent.lastApk?.takeIf { it.isFile }?.let { f ->
                    S.registerArtifact(f.name, "apk", chatId = chatId, path = f.absolutePath, size = f.length()); made++ }
                "mcp" -> if (st.url.startsWith("https://") &&
                    registerLink(st.url, "", chatId, st.rtitle.ifBlank { st.title }) != null) made++
            }
        }
        val text = m.text
        if (text.isBlank() || text.startsWith("Couldn't get a reply") || text.startsWith("No model is connected") ||
            text.startsWith("The model returned an empty")) return
        // Real files the reply mentions (present_* already registered theirs; dedupe merges them).
        for (f in findFileRefs25(text)) {
            val root = runCatching { Projects.root.canonicalFile }.getOrNull() ?: break
            val rel = runCatching { f.canonicalFile.relativeTo(root).path }.getOrNull() ?: continue
            val proj = rel.substringBefore(File.separator, "")
            val inner = rel.substringAfter(File.separator, "")
            if (proj.isNotBlank() && inner.isNotBlank() && registerFile(proj, inner, chatId) != null) made++
        }
        Regex("https://[a-z0-9-]+\\.trycloudflare\\.com[^\\s)\\]]*").findAll(text).forEach { hit ->
            if (registerLink(hit.value.trimEnd('.', ','), Projects.current ?: "", chatId) != null) made++
        }
        val parts = splitReply25(text)
        val web = parts.filter { it.text.isEmpty() && isWeb25(it.lang, it.file) && lineCount25(it.code) > 5 }
        if (web.isNotEmpty() && registerWeb(parts, chatId) != null) made++
        parts.filter { it.text.isEmpty() && !isWeb25(it.lang, it.file) && lineCount25(it.code) > 15 }
            .forEach { registerCode(it, chatId); made++ }
        if (made == 0 && text.length > 500) {
            // A written doc/deck/report the user asked for, with no file or code to show for it.
            val idx = c.msgs.indexOfFirst { it.id == m.id }
            val prompt = if (idx > 0) c.msgs.subList(0, idx).lastOrNull { it.role == Role.USER }?.text ?: "" else ""
            if (Regex("(?i)\\b(doc|document|deck|report|resume|letter|essay|notes|proposal|invoice|likho)\\b").containsMatchIn(prompt)) {
                val title = text.lineSequence().firstOrNull { it.startsWith("# ") }?.drop(2)?.trim()
                    ?: prompt.replace(Regex("(?i)^write a doc:\\s*"), "").trim().take(60)
                if (title.isNotBlank()) S.registerArtifact(title, "doc", body = text, chatId = chatId)
            }
        }
    }

    private var backfilledFor = ""
    /**
     * One scan of old chats + the projects folder (+ downloaded APKs) so things made before
     * auto-save existed also appear. Runs off the main thread, registers on it, and re-runs only
     * when the chat count/message count changed. Dedupe makes repeats harmless.
     */
    suspend fun backfill() {
        val stamp = S.chats.size.toString() + ":" + S.chats.sumOf { it.msgs.size }
        if (stamp == backfilledFor) return
        backfilledFor = stamp
        val chats = S.chats.toList()
        withContext(Dispatchers.IO) {
            for (c in chats) runCatching { for (m in c.msgs.toList()) if (m.role == Role.AI) runCatching { fromReply(c, m) } }
            val root = Projects.root
            root.listFiles()?.filter { it.isDirectory && it.name != "node_modules" && it.name != ".git" &&
                !it.name.startsWith("artifact-") }?.forEach { dir ->
                if (File(dir, "index.html").isFile || File(dir, "package.json").isFile) registerProject(dir.name, "")
                dir.walkTopDown().maxDepth(3)
                    .filter { it.isFile && it.length() > 0 && !it.path.contains("/node_modules/") && !it.path.contains("/.git/") &&
                        (isDeliverable26(it.name) || isVideo26(it.name) || isImage26(it.name)) }
                    .take(60).forEach { f -> registerFile(dir.name, f.relativeTo(dir).path, "") }
            }
            File(S.app.cacheDir, "apk").listFiles()?.filter { it.isFile && it.name.endsWith(".apk", true) }?.forEach { f ->
                S.registerArtifact(f.name, "apk", path = f.absolutePath, size = f.length())
            }
        }
    }

    /**
     * Opens an artifact for real: file in its in-app viewer, project/web in the Preview page
     * (dev server when it is a Node project), link in the in-app browser, code in the code viewer,
     * doc in the reader. Returns false when the thing behind it is gone, so the UI can say so.
     */
    suspend fun open(a: Artifact): Boolean {
        when (a.kind) {
            "project", "web" -> {
                if (a.project.isNotBlank() && File(Projects.root, ProjectMeta.key(a.project)).isDirectory) {
                    val proj = ProjectMeta.key(a.project)
                    val url = withContext(Dispatchers.IO) {
                        Projects.ensureServer(); val dev = LinuxPreview.startDev(proj)
                        Projects.current = proj
                        if (dev != null) "http://127.0.0.1:" + dev + "/" else Projects.localUrl
                    }
                    withContext(Dispatchers.Main) {
                        PreviewState.url = url + "?t=" + System.currentTimeMillis()
                        PreviewState.title = "Preview · " + a.title; ArtifactView25.fullScreen = true
                        S.push(Screen.Page("preview"))
                    }
                    return true
                }
                if (a.body.isNotBlank()) {
                    val url = withContext(Dispatchers.IO) { ArtifactPreview25.prepare(splitReply25(a.body), a.id) }
                        ?: return false
                    withContext(Dispatchers.Main) {
                        PreviewState.url = url; PreviewState.title = "Preview · " + a.title
                        ArtifactView25.fullScreen = true; S.push(Screen.Page("preview"))
                    }
                    return true
                }
                return false
            }
            "link" -> {
                if (a.url.isBlank()) return false
                withContext(Dispatchers.Main) { Web.open(a.url) }
                return true
            }
            "code" -> {
                withContext(Dispatchers.Main) {
                    ArtifactView25.title = a.title
                    ArtifactView25.lang = a.title.substringAfterLast('.', "")
                    ArtifactView25.code = a.body; S.push(Screen.Page("codeview"))
                }
                return true
            }
            "doc" -> { withContext(Dispatchers.Main) { S.push(Screen.ArtifactView(a.id)) }; return true }
            else -> {
                val f = fileOf(a) ?: return false
                withContext(Dispatchers.Main) { openFile26(S.app, f) }
                return true
            }
        }
    }
}

@Composable
fun ArtifactCard25(part: CodePart, siblings: List<CodePart>, key: String, streaming: Boolean) {
    val p = pal; val ctx = LocalContext.current
    val name = defaultName25(part.lang, part.file)
    val n = lineCount25(part.code)
    val web = isWeb25(part.lang, part.file)
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card).border(0.8.dp, p.line, RoundedCornerShape(16.dp))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Code, null, tint = Coral, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(name, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(if (streaming && !part.closed) "Writing " + name + "… " + n + " lines" else n.toString() + " lines · " + part.lang.ifBlank { "code" },
                    color = if (streaming && !part.closed) Coral else p.muted, fontSize = 12.sp)
            }
            if (!(streaming && !part.closed)) {
                Text("Copy", color = p.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { copyText(ctx, part.code, "Code copied") }.padding(horizontal = 8.dp, vertical = 6.dp))
                Text("Open", color = p.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    if (web) ArtifactAuto.registerWeb(siblings, S.currentChat ?: "") else ArtifactAuto.registerCode(part, S.currentChat ?: "")
                    ArtifactView25.title = name; ArtifactView25.lang = part.lang; ArtifactView25.code = part.code; S.push(Screen.Page("codeview")) }.padding(horizontal = 8.dp, vertical = 6.dp))
                if (web) Text("Preview", color = Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    ArtifactAuto.registerWeb(siblings, S.currentChat ?: "")
                    ArtifactPreview25.prepare(siblings, key)?.let { PreviewState.url = it; PreviewState.title = "Preview · " + name; ArtifactView25.fullScreen = true; S.push(Screen.Page("preview")) } }.padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
        if (streaming && !part.closed) {
            val tail = part.code.split("\n").takeLast(6)
            Column(Modifier.fillMaxWidth().background(Color(0xFF0D1117)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                tail.forEach { Text(it.ifEmpty { " " }, color = Color(0xFFC9D1D9), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1, softWrap = false) }
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp).height(2.dp), color = Coral, trackColor = Color(0xFF21262D))
            }
        }
    }
}

@Composable
private fun SmallCode25(part: CodePart) {
    CodeBlock(part.lang.ifBlank { "code" }, defaultName25(part.lang, part.file), part.code)
}

/** Finds real made files a reply points at (video, PDF, document, image, zip...). Only files that exist under the projects folder count, so a made-up name never becomes a card. */
fun findFileRefs25(text: String): List<File> {
    val root = runCatching { Projects.root.canonicalFile }.getOrNull() ?: return emptyList()
    val re = Regex("""[A-Za-z0-9_./~-]+\.(?:mp4|webm|mov|m4v|mkv|3gp|avi|pdf|docx|xlsx|pptx|csv|zip|apk|epub|png|jpg|jpeg|webp|gif|mp3|wav|m4a|ogg|glb|gltf|obj|stl)""", RegexOption.IGNORE_CASE)
    val out = LinkedHashMap<String, File>()
    for (m in re.findAll(text)) {
        val raw = m.value.trim('.', ',', ')', ']', '>', '"', '\'')
        val rel = when {
            raw.contains("/projects/") -> raw.substringAfter("/projects/")
            raw.startsWith("projects/") -> raw.removePrefix("projects/")
            raw.startsWith("/") -> continue
            // A bare deliverable name (report.pdf) is only trusted when it is not a code/asset word; existence below is the real guard.
            else -> raw
        }
        if (rel.isBlank() || rel.contains("..")) continue
        val candidates = ArrayList<File>()
        candidates.add(File(root, rel))
        if (!rel.contains('/')) root.listFiles()?.filter { it.isDirectory }?.forEach { d ->
            candidates.add(File(d, rel)); d.listFiles()?.filter { it.isDirectory }?.forEach { candidates.add(File(it, rel)) } }
        for (c in candidates) {
            val cf = runCatching { c.canonicalFile }.getOrNull() ?: continue
            if (cf.isFile && cf.length() > 0 && cf.path.startsWith(root.path + File.separator)) { out[cf.path] = cf; break }
        }
        if (out.size >= 4) break
    }
    return out.values.toList()
}

fun findVideoFiles25(text: String): List<File> = findFileRefs25(text).filter { isVideo26(it.name) }

/** Real cards for every made file mentioned in a reply: video player, PDF first-page preview, image preview, document Open/Share/Save. */
@Composable
fun FileRefs25(text: String) {
    val files = remember(text) { findFileRefs25(text) }
    files.forEach { MadeFileCard26(it) }
}

/** Back-compat name: now renders every made-file card, not only video. */
@Composable
fun VideoRefs25(text: String) = FileRefs25(text)

@Composable
fun ReplyBody25(text: String, color: Color, family: androidx.compose.ui.text.font.FontFamily, streaming: Boolean, key: String) {
    val parts = remember(text) { splitReply25(text) }
    Column(Modifier.fillMaxWidth()) {
        parts.forEach { part ->
            if (part.text.isNotEmpty()) { if (streaming) Text(part.text, color = color, fontSize = Tok.msgSp.sp, lineHeight = (Tok.msgSp * 1.56f).sp, fontFamily = family) else Markdown(part.text, color, family, videos = false) }
            else if (lineCount25(part.code) > 15 || (streaming && !part.closed && lineCount25(part.code) > 15)) ArtifactCard25(part, parts, key, streaming)
            else if (streaming && !part.closed) ArtifactCard25(part, parts, key, streaming)
            else SmallCode25(part)
        }
        if (!streaming) FileRefs25(text)
    }
}

@Composable
fun StreamReply25(m: Msg, color: Color, family: androidx.compose.ui.text.font.FontFamily) = ReplyBody25(m.text, color, family, true, m.id.toString())

/** Full-screen code viewer with syntax highlighting. */
@Composable
fun CodeViewerPage25() {
    val p = pal; val ctx = LocalContext.current
    val lines = ArtifactView25.code.split("\n")
    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Back") { S.pop() }
            Column(Modifier.weight(1f)) { Text(ArtifactView25.title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(lines.size.toString() + " lines", color = p.muted, fontSize = 12.sp) }
            PillButton("Copy", solid = false) { copyText(ctx, ArtifactView25.code, "Code copied") }
        }
        val mono = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp, color = Color(0xFFE6EDF3))
        Row(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0D1117)).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp), horizontalAlignment = Alignment.End) { lines.indices.forEach { Text((it + 1).toString(), style = mono.copy(color = Color(0xFF484F58))) } }
            Column(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp, end = 16.dp)) { lines.forEach { Text(highlight(it), style = mono, softWrap = false) } }
        }
    }
}

/** 2.5 agent tools: preview / live link for code artifacts, and installing npm packages or skills on request. */
object AgentTools25 {
    private fun latestParts(): List<CodePart> {
        val chats = listOfNotNull(S.chat(S.currentChat)) + S.chats.toList()
        for (c in chats) { val m = c.msgs.lastOrNull { it.role == Role.AI && it.text.contains(FENCE25) } ?: continue; return splitReply25(m.text) }
        return emptyList()
    }
    private suspend fun ensureLinux(log: (String) -> Unit): Boolean {
        Linux.refresh()
        if (!Linux.installed) { log("Setting up Kairo Linux…"); if (!Linux.setup()) return false }
        if (Linux.exec("command -v npm", 30).first != 0) { log("Installing Node.js and npm…"); Linux.exec("apk add nodejs npm 2>&1", 900) { log(it) } }
        return Linux.exec("command -v npm", 30).first == 0
    }
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9@/._-]"), "")

    /** Shared body of present_file / present_pdf: verifies the real file, opens it, and tells the model the exact path to repeat so the chat card renders. */
    private suspend fun presentFile25(a: org.json.JSONObject, pdfOnly: Boolean): String {
        val proj = ProjectMeta.key(a.optString("project").trim())
        val rel = a.optString("file").trim().trimStart('/')
        if (proj.isBlank() || rel.isBlank()) return "Give the project folder and the file name, e.g. project=reports file=monthly.pdf."
        if (pdfOnly && !rel.endsWith(".pdf", true)) return "present_pdf needs a .pdf file name."
        val root = File(Projects.root, proj).canonicalFile
        val f = File(root, rel).canonicalFile
        if (!f.path.startsWith(root.path + File.separator)) return "That path is outside the project folder."
        if (!f.isFile || f.length() == 0L) {
            val have = if (root.isDirectory) root.walkTopDown().maxDepth(3).filter { it.isFile && (isDeliverable26(it.name) || isImage26(it.name) || isVideo26(it.name)) }
                .map { it.relativeTo(root).path }.take(8).toList() else emptyList()
            return "No file at /projects/" + proj + "/" + rel + " yet. Create the real file first (linux_shell), then call this again." +
                (if (have.isEmpty()) "" else " Files in this project: " + have.joinToString(", "))
        }
        val isPdf = f.extension.equals("pdf", true)
        if (isPdf) {
            val head = withContext(Dispatchers.IO) { runCatching { f.inputStream().use { val b = ByteArray(5); val n = it.read(b); String(b, 0, maxOf(n, 0)) } }.getOrDefault("") }
            if (!head.startsWith("%PDF")) return f.name + " is not a real PDF (it does not start with %PDF). Render a real PDF first, then call present_pdf again."
        }
        val pages = if (isPdf) withContext(Dispatchers.IO) { pdfPages26(f) } else 0
        val shown = "/projects/" + proj + "/" + f.relativeTo(root).path
        ArtifactAuto.registerFile(proj, f.relativeTo(root).path) // auto-save into the Artifacts tab
        withContext(Dispatchers.Main) { ProjectFiles.open(proj, f.relativeTo(root).path) }
        return "Opened " + f.name + " (" + sizeLabel26(f.length()) + (if (pages > 0) ", " + pages + (if (pages == 1) " page" else " pages") else "") +
            ") for the user with " + (if (isPdf) "a first-page preview, in-app reader, Share and Save" else "Open, Share and Save") +
            ". In your final reply you MUST mention the exact path " + shown +
            " on its own line so the file card also appears inside the chat message. Never just say the file is ready without that path."
    }

    fun tools(): List<ToolDef> = listOf(
        ToolDef("preview_artifact", "Open an in-app preview of the web code (HTML/CSS/JS/game) from the latest reply, or of a project folder. Use when the user asks to see or play a preview (e.g. 'preview dikhao').",
            ToolRun.schema("project" to "str:Optional project folder name; empty = latest reply's code", required = emptyList()), "Preview") { a ->
            val proj = a.optString("project").trim()
            val url = withContext(Dispatchers.IO) {
                if (proj.isNotEmpty()) { val n = proj.replace(Regex("[^A-Za-z0-9._-]"), "-"); if (!File(Projects.root, n).isDirectory) null else { Projects.ensureServer(); val dev = LinuxPreview.startDev(n); Projects.current = n; Projects.publicUrl = null; if (dev != null) "http://127.0.0.1:" + dev + "/" else Projects.localUrl } }
                else ArtifactPreview25.prepare(latestParts(), "latest")
            } ?: return@ToolDef "There is no web code to preview yet."
            // Auto-save into the Artifacts tab: the project, or the reply's web code itself.
            if (proj.isNotEmpty()) ArtifactAuto.registerProject(proj) else ArtifactAuto.registerWeb(latestParts(), S.currentChat ?: "")
            withContext(Dispatchers.Main) { PreviewState.url = url; PreviewState.title = "Preview"; ArtifactView25.fullScreen = true; S.push(Screen.Page("preview")) }
            "Opened the preview. It is also saved in the Artifacts tab."
        },
        ToolDef("live_link", "Create a public live link (cloudflared) for the current preview, latest web artifact, or a project folder. Use when the user asks for a link (e.g. 'link do').",
            ToolRun.schema("project" to "str:Optional project folder name", required = emptyList()), "Preview") { a ->
            val proj = a.optString("project").trim()
            val port = withContext(Dispatchers.IO) {
                if (proj.isNotEmpty()) { val n = proj.replace(Regex("[^A-Za-z0-9._-]"), "-"); Projects.ensureServer(); Projects.current = n; LinuxPreview.startDev(n) ?: Projects.PORT }
                else if (Projects.current?.startsWith("artifact-") == true && LinuxPreview.devPort == null) Projects.PORT
                else { ArtifactPreview25.prepare(latestParts(), "latest"); Projects.PORT }
            }
            val r = withContext(Dispatchers.IO) { LinuxPreview.startTunnel(port) }
            if (r.startsWith("https://")) {
                withContext(Dispatchers.Main) { Projects.publicUrl = r }
                // Auto-save into the Artifacts tab (one entry per project; a new tunnel replaces the old link).
                val owner = if (proj.isNotEmpty()) proj else (Projects.current ?: "")
                if (owner.isNotBlank()) ArtifactAuto.registerProject(owner)
                ArtifactAuto.registerLink(r, owner)
                "Live link: " + r + " (also saved in the Artifacts tab)"
            } else "Could not create the live link. " + r
        },
        ToolDef("npm_install", "Install an npm package inside Kairo Linux (sets up Linux and Node.js first if needed). Use when the user says 'install X npm package'. Global install by default.",
            ToolRun.schema("package" to "str:npm package name, e.g. typescript or @scope/name"), "Linux", "ask") { a ->
            val pkg = safe(a.getString("package")); if (pkg.isBlank()) return@ToolDef "No package name."
            val log = StringBuilder()
            withContext(Dispatchers.IO) {
                if (!ensureLinux { log.append(it).append('\n') }) return@withContext "Could not prepare Kairo Linux. " + log.takeLast(300)
                val r = Linux.exec("npm install -g " + pkg + " 2>&1", 900) { log.append(it).append('\n') }
                if (r.first == 0) "Installed " + pkg + " in Kairo Linux.\n" + r.second.takeLast(600) else "npm install failed (exit " + r.first + ").\n" + r.second.takeLast(800)
            }
        },
        ToolDef("install_skill", "Install an agent skill from a GitHub URL (repo, folder or SKILL.md). Use when the user says 'install X skill'. The skill is registered and available to you afterwards.",
            ToolRun.schema("url" to "str:GitHub URL of the skill"), "Skills", "ask") { a ->
            val log = LiveLog()
            val ok = Skills.install(a.getString("url"), log)
            withContext(Dispatchers.Main) { Skills.load() }
            (if (ok) "Skill installed and registered. " else "Skill install failed. ") + log.lines.takeLast(6).joinToString(" | ") { it.second }
        },
        ToolDef("present_pdf", "Show a finished PDF to the user inside the chat: first-page preview card, tap to read all pages in-app, Share and Save buttons. PDF WORKFLOW: when the user asks for a PDF (report, invoice, resume, notes, certificate...), create a REAL PDF file yourself with linux_shell inside Kairo Linux (Alpine): mkdir -p /projects/<project>, then 'apk add python3 py3-reportlab font-dejavu' once if needed and write a Python script using reportlab (platypus: SimpleDocTemplate, Paragraph, Spacer, Table, PageBreak; register DejaVu for Urdu/Unicode text) that builds /projects/<project>/<name>.pdf with a proper title, headings, tables and page numbers - a good-looking document, not plain dumped text. Alternative: 'apk add typst' or pandoc+typst if available. Verify the file exists, is non-empty and starts with %PDF (head -c 5), then call present_pdf, and in your final reply mention the exact path /projects/<project>/<name>.pdf on its own line so the PDF card appears in the chat. Never claim a PDF is ready without a real rendered file, and never send only text saying it is done.",
            ToolRun.schema("project" to "str:Project folder name under /projects", "file" to "str:PDF file name inside the project, e.g. report.pdf"), "Preview") { a -> presentFile25(a, true) },
        ToolDef("present_file", "Show ANY finished file to the user inside the chat as a card they can open, share and save: PDF (first-page preview + reader), image (preview), video (player), or document/sheet/zip/audio/APK (Open/Share/Save). ALWAYS call this after you create a deliverable file for the user (with linux_shell, project_write_files or any other tool) - a file the user cannot see in the chat does not count as delivered. Then mention the exact path /projects/<project>/<file> on its own line in your final reply so the card renders in the message. Never only write that the file is ready.",
            ToolRun.schema("project" to "str:Project folder name under /projects", "file" to "str:File name inside the project, e.g. report.pdf or data.xlsx"), "Preview") { a -> presentFile25(a, false) },
        ToolDef("present_video", "Show a finished video file to the user with an in-app player plus Share and Save buttons. MOTION GRAPHIC / VIDEO WORKFLOW: when the user asks for a motion design, motion graphic, promo, reel or any video, render a REAL mp4 file yourself with linux_shell inside Kairo Linux (Alpine): run 'apk add ffmpeg font-dejavu' once if ffmpeg is missing, build the animation with ffmpeg filters (drawtext, zoompan, xfade, overlay, drawbox) or rendered frames, and encode H.264: ffmpeg -y -i <input> -c:v libx264 -pix_fmt yuv420p -movflags +faststart -r 30 /projects/<project>/<name>.mp4 (9:16 reel = 1080x1920, 16:9 = 1920x1080, 1:1 = 1080x1080). Create the project folder first (mkdir -p /projects/<project>). Verify with ffprobe that the file exists and has a duration, then call present_video, and in your final reply mention the exact path /projects/<project>/<name>.mp4 so the video card also appears in the chat for Play, Share and Save. Never claim a video is ready without a real rendered file, and never invent a download or share link.",
            ToolRun.schema("project" to "str:Project folder name under /projects", "file" to "str:Video file name inside the project, e.g. promo.mp4"), "Preview") { a ->
            val proj = ProjectMeta.key(a.optString("project").trim())
            val rel = a.optString("file").trim().trimStart('/')
            if (proj.isBlank() || rel.isBlank() || !isVideo26(rel)) return@ToolDef "Give the project folder and a video file name like promo.mp4."
            val root = File(Projects.root, proj).canonicalFile
            val f = File(root, rel).canonicalFile
            if (!f.path.startsWith(root.path + File.separator)) return@ToolDef "That path is outside the project folder."
            if (!f.isFile || f.length() == 0L) {
                val have = root.walkTopDown().maxDepth(3).filter { it.isFile && isVideo26(it.name) }.map { it.relativeTo(root).path }.take(8).toList()
                return@ToolDef "No video file at /projects/" + proj + "/" + rel + " yet. Render it first with ffmpeg in linux_shell." +
                    (if (have.isEmpty()) "" else " Videos in this project: " + have.joinToString(", "))
            }
            val meta = videoMeta26(f)
            ArtifactAuto.registerFile(proj, f.relativeTo(root).path) // auto-save into the Artifacts tab
            withContext(Dispatchers.Main) { ProjectFiles.open(proj, f.relativeTo(root).path) }
            "Opened " + f.name + " (" + sizeLabel26(f.length()) + (if (meta.first > 0) ", " + fmtDur26(meta.first) else "") +
                ") in the video player with Share and Save buttons. In your final reply mention the exact path /projects/" + proj + "/" + f.relativeTo(root).path +
                " so the video card also appears in the chat."
        },
    )
}
