package com.mazharansari.lumi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/** A skill generated from a document, shown for review before it is saved. */
class SkillDraft(name: String, desc: String, md: String) {
    var name by androidx.compose.runtime.mutableStateOf(name)
    var desc by androidx.compose.runtime.mutableStateOf(desc)
    var md by androidx.compose.runtime.mutableStateOf(md)
    var keep by androidx.compose.runtime.mutableStateOf(true)
}

/** 2.4 skill import: files (SKILL.md, .md, .txt, a .zip skill folder, JSON) and skills written by the model from a PDF, DOCX or TXT. */
object SkillImport {
    private const val FENCE = "FENCEMARK"
    fun displayName(ctx: Context, u: Uri): String = runCatching {
        ctx.contentResolver.query(u, null, null, null, null)?.use { c -> val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0 && c.moveToFirst()) c.getString(i) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "file"

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(64).ifBlank { "skill" }

    private fun save(name: String, md: String, files: Map<String, ByteArray>, source: String) {
        val d = File(Skills.root, slug(name)); d.deleteRecursively(); d.mkdirs()
        File(d, "SKILL.md").writeText(md)
        files.forEach { (p, b) -> if (!p.equals("SKILL.md", true)) { val f = File(d, p).canonicalFile; if (f.path.startsWith(d.canonicalPath + "/")) { f.parentFile?.mkdirs(); f.writeBytes(b) } } }
        File(d, ".vela.json").writeText(JSONObject().put("source", source).put("enabled", true).toString())
        // Workstream 8: auto-route to matching bots by name + description.
        val (front, _) = Skills.front(md)
        SkillRoute.route(front["name"]?.ifBlank { null } ?: slug(name), front["description"] ?: "")
    }

    /** Ensures SKILL.md frontmatter with name and description (Agent Skills convention). */
    private fun normalize(md0: String, fallbackName: String): Pair<String, String> {
        val md = md0.replace("\r\n", "\n")
        val (f, body) = Skills.front(md)
        val name = f["name"]?.ifBlank { null } ?: Regex("(?m)^#\\s+(.+)$").find(body)?.groupValues?.get(1)?.trim() ?: fallbackName
        if (f["name"] != null && f["description"] != null) return name to md
        val desc = f["description"]?.ifBlank { null } ?: body.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }?.take(300) ?: ("Use the " + name + " skill")
        val rest = if (f.isEmpty() && !md.trimStart().startsWith("---")) md else body
        return name to ("---\nname: " + slug(name) + "\ndescription: " + desc.replace("\n", " ") + "\n---\n\n" + rest.trim() + "\n")
    }

    /** Imports one file. Returns the names of the skills installed. */
    suspend fun importFile(ctx: Context, u: Uri, log: LiveLog): List<String> = withContext(Dispatchers.IO) {
        val fname = displayName(ctx, u); val lower = fname.lowercase()
        log.add("step", "Reading " + fname)
        val done = ArrayList<String>()
        try {
            val bytes = ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: error("Could not open the file")
            when {
                lower.endsWith(".zip") -> {
                    val entries = LinkedHashMap<String, ByteArray>()
                    ZipInputStream(bytes.inputStream()).use { z -> var e = z.nextEntry
                        while (e != null) { if (!e.isDirectory && !e.name.contains("__MACOSX") && !e.name.substringAfterLast('/').startsWith(".")) entries[e.name] = z.readBytes(); e = z.nextEntry } }
                    val skills = entries.keys.filter { it.substringAfterLast('/').equals("SKILL.md", true) }
                    log.add("info", entries.size.toString() + " files, " + skills.size + " SKILL.md found")
                    if (skills.isEmpty()) {
                        val mds = entries.filterKeys { it.endsWith(".md", true) }
                        if (mds.isEmpty()) error("No SKILL.md or .md files in the zip")
                        mds.forEach { (p, b) -> val (n, md) = normalize(b.toString(Charsets.UTF_8), p.substringAfterLast('/').substringBeforeLast('.')); save(n, md, emptyMap(), "import:" + fname); done.add(n); log.add("ok", "Imported " + n) }
                    } else for (sk in skills.take(50)) {
                        val dir = sk.substringBeforeLast('/', "")
                        val pre = if (dir.isEmpty()) "" else dir + "/"
                        val files = entries.filterKeys { k -> k.startsWith(pre) && skills.none { o -> val od = o.substringBeforeLast('/', ""); o != sk && od.length > dir.length && od.startsWith(pre) && k.startsWith(od + "/") } }
                            .mapKeys { it.key.removePrefix(pre) }
                        val raw = entries[sk]!!.toString(Charsets.UTF_8)
                        val (n, md) = normalize(raw, dir.substringAfterLast('/').ifBlank { fname.substringBeforeLast('.') })
                        save(n, md, files, "import:" + fname); done.add(n)
                        log.add("ok", "Imported " + n + " (" + files.size + " files)")
                    }
                }
                lower.endsWith(".json") -> {
                    val txt = bytes.toString(Charsets.UTF_8).trim()
                    val items = ArrayList<JSONObject>()
                    if (txt.startsWith("[")) { val a = JSONArray(txt); for (i in 0 until a.length()) (a.optJSONObject(i))?.let { items.add(it) } }
                    else { val o = JSONObject(txt); val arr = o.optJSONArray("skills"); if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(it) } else items.add(o) }
                    for (o in items) {
                        val content = o.optString("content").ifBlank { o.optString("skill_md") }.ifBlank { o.optString("markdown") }
                        val name = o.optString("name").ifBlank { "skill" }
                        val md = if (content.trimStart().startsWith("---")) content else {
                            val body = content.ifBlank { o.optString("instructions").ifBlank { o.optString("body") } }
                            if (body.isBlank()) error("JSON skill \"" + name + "\" has no content or instructions")
                            "---\nname: " + slug(name) + "\ndescription: " + o.optString("description").replace("\n", " ").ifBlank { "Use the " + name + " skill" } + "\n---\n\n" + body
                        }
                        val files = HashMap<String, ByteArray>()
                        o.optJSONObject("files")?.let { fo -> fo.keys().forEach { k -> files[k] = fo.getString(k).toByteArray() } }
                        val (n, nmd) = normalize(md, name)
                        save(n, nmd, files, "import:" + fname); done.add(n); log.add("ok", "Imported " + n)
                    }
                }
                lower.endsWith(".md") || lower.endsWith(".txt") || lower.endsWith(".markdown") || !lower.contains('.') -> {
                    val (n, md) = normalize(bytes.toString(Charsets.UTF_8), fname.substringBeforeLast('.'))
                    save(n, md, emptyMap(), "import:" + fname); done.add(n); log.add("ok", "Imported " + n)
                }
                else -> error("Unsupported file type: " + fname + ". Use SKILL.md, .md, .txt, .zip or .json.")
            }
            withContext(Dispatchers.Main) { Skills.load() }
            log.add("done", "Imported " + done.size + " skill(s)")
        } catch (e: Exception) { log.add("err", e.message ?: "Import failed") }
        done
    }

    class Doc(val pages: List<String>, val paged: Boolean)

    private fun stripXml(x: String) = x.replace(Regex("</w:p>"), "\n").replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").trim()

    private fun jpeg(bm: Bitmap): String { val o = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.JPEG, 80, o); return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP) }

    /** Extracts text per page. PDF: the text layer is parsed from the content streams; pages without text are rendered for a vision model. */
    suspend fun readDoc(ctx: Context, u: Uri, progress: (String) -> Unit): Pair<Doc, List<String>> = withContext(Dispatchers.IO) {
        val name = displayName(ctx, u).lowercase()
        val images = ArrayList<String>()
        if (name.endsWith(".pdf")) {
            val bytes = ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: error("Could not open the PDF")
            val texts = runCatching { PdfText.pages(bytes) }.getOrDefault(emptyList())
            val pages = ArrayList<String>()
            ctx.contentResolver.openFileDescriptor(u, "r")?.use { fd -> PdfRenderer(fd).use { pr ->
                for (i in 0 until pr.pageCount) {
                    withContext(Dispatchers.Main) { progress("Reading page " + (i + 1) + "/" + pr.pageCount) }
                    val t = texts.getOrElse(i) { "" }
                    pages.add(t)
                    if (t.length < 40 && images.size < 12) pr.openPage(i).use { pg ->
                        val sc = 1100f / maxOf(pg.width, pg.height)
                        val bm = Bitmap.createBitmap((pg.width * sc).toInt().coerceAtLeast(1), (pg.height * sc).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bm.eraseColor(android.graphics.Color.WHITE); pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); images.add(jpeg(bm)); bm.recycle()
                    }
                }
            } }
            Doc(pages, true) to images
        } else if (name.endsWith(".docx")) {
            withContext(Dispatchers.Main) { progress("Reading document…") }
            var xml = ""
            ctx.contentResolver.openInputStream(u)?.use { inp -> ZipInputStream(inp).use { z -> var e = z.nextEntry
                while (e != null) { if (e.name == "word/document.xml") xml = z.readBytes().toString(Charsets.UTF_8); e = z.nextEntry } } }
            Doc(stripXml(xml).chunked(3000), false) to images
        } else {
            withContext(Dispatchers.Main) { progress("Reading document…") }
            val t = ctx.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } ?: ""
            Doc(t.chunked(3000), false) to images
        }
    }

    private fun parseSkills(out: String): List<SkillDraft> {
        val t = Llm.stripThink(out)
        val fence = FENCE.replace("FENCEMARK", "\u0060\u0060\u0060")
        val blocks = Regex("(?s)===SKILL===\\s*(.*?)\\s*===END===").findAll(t).map { it.groupValues[1].trim() }.toList()
            .ifEmpty { Regex("(?s)(---\\s*\\nname:.*?)(?=\\n---\\s*\\nname:|$)").findAll(t).map { it.groupValues[1].trim() }.toList() }
        return blocks.mapNotNull { b ->
            var md = b.trim()
            if (md.startsWith(fence)) md = md.substringAfter('\n', "")
            md = md.trim().removeSuffix(fence).trim()
            val (f, _) = Skills.front(md)
            val n = f["name"] ?: return@mapNotNull null
            SkillDraft(n, f["description"] ?: "", if (md.startsWith("---")) md + "\n" else "---\nname: " + slug(n) + "\ndescription: " + (f["description"] ?: "") + "\n---\n\n" + md + "\n")
        }
    }

    /** Asks the connected model (Auto/Manual router) to turn the document into skills. */
    suspend fun generate(doc: Doc, images: List<String>, sourceName: String, progress: (String) -> Unit): List<SkillDraft> {
        val cands = Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.detect("", ""), "generate skills from document", false, ToolFix29.Route.HEAVY)
        if (cands.isEmpty()) error("No model is connected. Add an API key in Settings, Providers.")
        val text = doc.pages.mapIndexed { i, p -> (if (doc.paged) "\n[Page " + (i + 1) + "]\n" else "\n") + p }.joinToString("")
        val chunks = text.chunked(14000).take(8)
        val notes = StringBuilder()
        var lastErr = ""
        suspend fun ask(system: String, user: Any): String? {
            for (sel in cands) {
                val prov = sel.substringBefore(":"); val mid = sel.substringAfter(":")
                if (user is JSONArray && !Attach.vision(mid)) continue
                try { val r = Llm.stream(prov, mid, system, listOf("user" to user)) {}; if (r.isNotBlank()) return r } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { lastErr = e.message ?: "error" }
            }
            return null
        }
        if (text.replace(Regex("\\[Page \\d+\\]"), "").isBlank() && images.isNotEmpty()) {
            withContext(Dispatchers.Main) { progress("Reading " + images.size + " scanned page(s) with a vision model…") }
            val parts = JSONArray().put(JSONObject().put("type", "text").put("text", "Transcribe all text on these document pages, in order."))
            images.forEach { parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", it))) }
            notes.append(ask("You transcribe document pages exactly.", parts) ?: error("This PDF has no text layer and no connected vision model could read it. " + lastErr))
        } else {
            if (text.isBlank()) error("No text could be read from this document.")
            for ((i, c) in chunks.withIndex()) {
                withContext(Dispatchers.Main) { progress(if (chunks.size > 1) "Reading part " + (i + 1) + "/" + chunks.size + " with the model…" else "Reading the document…") }
                if (chunks.size == 1) { notes.append(c); break }
                notes.append(ask("You extract the reusable know-how from part of a document: procedures, rules, formats, examples. Keep concrete details. Plain text, at most 500 words.", c) ?: c.take(3000)).append("\n\n")
            }
        }
        withContext(Dispatchers.Main) { progress("Generating skills…") }
        val sys = "You create Agent Skills (the SKILL.md format used by Claude, Codex and other agent apps). From the document, write one skill, or several if it covers clearly separate tasks (at most 4). " +
            "Each skill: YAML frontmatter with a short lowercase-hyphenated 'name' and a 'description' that says what it does and WHEN to use it (this is how an agent decides to load it); then Markdown with sections: '# Title', '## When to use', '## Instructions' (numbered steps), '## Examples'. Use only what the document supports. " +
            "Output each skill between a line ===SKILL=== and a line ===END===, nothing else."
        val out = ask(sys, "Document: " + sourceName + "\n\n" + notes.toString().take(60000)) ?: error("The model did not answer. " + lastErr)
        val drafts = parseSkills(out)
        if (drafts.isEmpty()) error("The model did not return a skill in the expected format. Try again.")
        return drafts
    }

    fun keep(d: SkillDraft) {
        var md = d.md.replace("\r\n", "\n")
        md = if (Regex("(?m)^name:").containsMatchIn(md)) md.replace(Regex("(?m)^name:.*$"), "name: " + slug(d.name)) else md
        md = if (Regex("(?m)^description:").containsMatchIn(md)) md.replace(Regex("(?m)^description:.*$"), "description: " + d.desc.replace("\n", " ")) else md
        save(d.name, md, emptyMap(), "document"); Skills.load()
    }
}

/** Minimal PDF text-layer extraction: inflates FlateDecode content streams and reads Tj / TJ / ' / " text operators, with ToUnicode maps when present. */
object PdfText {
    private val L1 = Charsets.ISO_8859_1
    fun pages(bytes: ByteArray): List<String> {
        val s = bytes.toString(L1)
        val objects = HashMap<Int, Pair<String, ByteArray?>>()
        Regex("(?s)(\\d+)\\s+\\d+\\s+obj(.*?)endobj").findAll(s).forEach { m ->
            val body = m.groupValues[2]
            val st = body.indexOf("stream")
            var data: ByteArray? = null
            if (st >= 0) {
                var a = st + 6; if (body.startsWith("\r\n", a)) a += 2 else if (a < body.length && (body[a] == '\n' || body[a] == '\r')) a += 1
                val end = body.indexOf("endstream", a)
                if (end > a) {
                    val off = m.range.first + m.value.indexOf(body)
                    val raw = bytes.copyOfRange(off + a, off + end)
                    data = if (body.substring(0, st).contains("FlateDecode")) inflate(raw) else raw
                }
            }
            objects[m.groupValues[1].toInt()] = body to data
        }
        val cmaps = HashMap<Int, Map<Int, String>>()
        for ((n, o) in objects) { val d = o.second ?: continue; val t = d.toString(L1); if (t.contains("begincmap")) cmaps[n] = parseCMap(t) }
        val fontCMap = HashMap<Int, Map<Int, String>>()
        val fontType0 = HashMap<Int, Boolean>()
        for ((n, o) in objects) {
            val tu = Regex("/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R").find(o.first)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            cmaps[tu]?.let { fontCMap[n] = it }; fontType0[n] = Regex("/Subtype\\s*/Type0").containsMatchIn(o.first)
        }
        val out = ArrayList<String>()
        val pageObjs = objects.entries.filter { Regex("/Type\\s*/Page[^s]").containsMatchIn(it.value.first) }.sortedBy { it.key }
        // page order is not guaranteed by object number; good enough for text gathering
        for ((_, pg) in pageObjs) {
            val body = pg.first
            val contents = Regex("/Contents\\s*(\\[.*?\\]|\\d+\\s+\\d+\\s+R)", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1) ?: ""
            val ids = Regex("(\\d+)\\s+\\d+\\s+R").findAll(contents).map { it.groupValues[1].toInt() }.toList()
            val fontsDict = Regex("/Font\\s*<<(.*?)>>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1) ?: ""
            val fontIds = Regex("(\\d+)\\s+\\d+\\s+R").findAll(fontsDict).map { it.groupValues[1].toInt() }.toList()
            val maps = fontIds.mapNotNull { fontCMap[it] }
            val cmap = if (maps.isNotEmpty() && maps.distinct().size == 1) maps[0] else null
            val twoByte = cmap != null && fontIds.any { fontType0[it] == true }
            val sb = StringBuilder()
            for (id in ids) { val d = objects[id]?.second ?: continue; extract(d.toString(L1), cmap, twoByte, sb); sb.append('\n') }
            out.add(sb.toString().replace(Regex("[ \\t]+"), " ").trim())
        }
        if (out.isEmpty()) {
            val sb = StringBuilder()
            objects.toSortedMap().values.forEach { o -> o.second?.let { d -> val t = d.toString(L1); if (t.contains("Tj") || t.contains("TJ")) extract(t, null, false, sb) } }
            if (sb.isNotBlank()) out.add(sb.toString())
        }
        return out
    }

    private fun inflate(raw: ByteArray): ByteArray? = runCatching {
        val inf = java.util.zip.Inflater(); inf.setInput(raw)
        val buf = ByteArray(65536); val o = ByteArrayOutputStream()
        while (!inf.finished()) { val n = inf.inflate(buf); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; o.write(buf, 0, n) }
        inf.end(); o.toByteArray()
    }.getOrNull()

    private fun parseCMap(t: String): Map<Int, String> {
        val m = HashMap<Int, String>()
        Regex("(?s)beginbfchar(.*?)endbfchar").findAll(t).forEach { b -> Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(b.groupValues[1]).forEach { m[it.groupValues[1].toInt(16)] = hexUtf16(it.groupValues[2]) } }
        Regex("(?s)beginbfrange(.*?)endbfrange").findAll(t).forEach { b ->
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<([0-9A-Fa-f]+)>|\\[.*?\\])", RegexOption.DOT_MATCHES_ALL).findAll(b.groupValues[1]).forEach { r ->
                val lo = r.groupValues[1].toInt(16); val hi = r.groupValues[2].toInt(16)
                if (r.groupValues[4].isNotEmpty()) { val base = r.groupValues[4].toInt(16); for (c in lo..minOf(hi, lo + 65535)) m[c] = String(Character.toChars(base + c - lo)) }
                else Regex("<([0-9A-Fa-f]+)>").findAll(r.groupValues[3]).forEachIndexed { i, x -> m[lo + i] = hexUtf16(x.groupValues[1]) }
            }
        }
        return m
    }
    private fun hexUtf16(h: String): String = h.chunked(4).map { it.toInt(16).toChar() }.joinToString("")

    private fun extract(c: String, cmap: Map<Int, String>?, twoByte: Boolean, sb: StringBuilder) {
        var i = 0; val n = c.length
        fun decode(b: ByteArray): String {
            if (cmap == null) return String(b, L1).map { if (it.code in 32..126 || it.code in 160..255) it else ' ' }.joinToString("")
            val o = StringBuilder()
            if (twoByte) { var k = 0; while (k + 1 < b.size) { o.append(cmap[((b[k].toInt() and 255) shl 8) or (b[k + 1].toInt() and 255)] ?: ""); k += 2 } }
            else for (x in b) o.append(cmap[x.toInt() and 255] ?: String(byteArrayOf(x), L1))
            return o.toString()
        }
        fun hexBytes(h: String) = runCatching { h.replace(Regex("\\s"), "").chunked(2).map { it.padEnd(2, '0').toInt(16).toByte() }.toByteArray() }.getOrDefault(ByteArray(0))
        fun readLiteral(): ByteArray {
            val o = ByteArrayOutputStream(); var depth = 1; i++
            while (i < n && depth > 0) {
                val ch = c[i]
                if (ch == '\\') { i++; if (i >= n) break; val e = c[i]
                    when (e) { 'n' -> o.write(10); 'r' -> o.write(13); 't' -> o.write(9); 'b' -> o.write(8); 'f' -> o.write(12)
                        in '0'..'7' -> { var v = e - '0'; var k = 0; while (k < 2 && i + 1 < n && c[i + 1] in '0'..'7') { i++; v = v * 8 + (c[i] - '0'); k++ }; o.write(v) }
                        '\n' -> {}
                        '\r' -> { if (i + 1 < n && c[i + 1] == '\n') i++ }
                        else -> o.write(e.code) } }
                else if (ch == '(') { depth++; o.write(ch.code) }
                else if (ch == ')') { depth--; if (depth > 0) o.write(ch.code) }
                else o.write(ch.code)
                i++
            }
            return o.toByteArray()
        }
        while (i < n) {
            val ch = c[i]
            if (ch == '(') {
                val b = readLiteral()
                val rest = c.substring(i, minOf(n, i + 12)).trimStart()
                if (rest.startsWith("Tj") || rest.startsWith("'") || rest.startsWith("\"")) sb.append(decode(b))
                continue
            }
            if (ch == '[') {
                val close = c.indexOf(']', i)
                val after = if (close > 0) c.substring(close + 1, minOf(n, close + 6)).trimStart() else ""
                if (close > 0 && after.startsWith("TJ")) {
                    i++
                    while (i < close) {
                        val x = c[i]
                        when {
                            x == '(' -> sb.append(decode(readLiteral()))
                            x == '<' -> { val e = c.indexOf('>', i); if (e in 0 until close) { sb.append(decode(hexBytes(c.substring(i + 1, e)))); i = e + 1 } else i++ }
                            x == '-' || x.isDigit() -> { val m = Regex("-?\\d+(\\.\\d+)?").find(c, i); if (m != null && m.range.first == i) { if ((m.value.toFloatOrNull() ?: 0f) < -180f) sb.append(' '); i = m.range.last + 1 } else i++ }
                            else -> i++
                        }
                    }
                    i = close + 1; continue
                }
                i++; continue
            }
            if (ch == '<' && i + 1 < n && c[i + 1] != '<') {
                val e = c.indexOf('>', i)
                if (e > 0) { val rest = c.substring(e + 1, minOf(n, e + 12)).trimStart(); if (rest.startsWith("Tj")) sb.append(decode(hexBytes(c.substring(i + 1, e)))); i = e + 1; continue }
            }
            if (ch == 'T' && i + 1 < n && (c[i + 1] == 'd' || c[i + 1] == 'D' || c[i + 1] == '*')) { sb.append('\n'); i += 2; continue }
            i++
        }
    }
}
