package com.mazharansari.lumi

import java.io.ByteArrayInputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/**
 * Pure (no Android) attachment-text logic, so the JVM harness in
 * tests/attachtext can compile and run the REAL code.
 *
 * The bug this fixes: a file-only message is stored trimmed, so it is
 * "[Master prompt (2).txt]" with NO leading newline. The old parser required
 * "\n[...]$", never matched, and the model only ever saw the file name.
 */
object AttachText {
    const val TEXT_LIMIT = 60000

    class Suffix(val body: String, val names: List<String>)

    /**
     * Parses the trailing "[name1, name2]" attachment marker the composer
     * appends, with or without a leading newline, and with or without typed
     * text before it. Returns null when there is no marker.
     * A marker must look like file names (contain a dot or be a known
     * pseudo-attachment) so ordinary bracketed text is not eaten.
     */
    fun parseSuffix(text: String): Suffix? {
        val t = text.trimEnd()
        if (!t.endsWith("]")) return null
        val open = t.lastIndexOf('[')
        if (open < 0) return null
        // Marker is either the whole message or on its own last line.
        if (open > 0 && t[open - 1] != '\n') return null
        val inside = t.substring(open + 1, t.length - 1).trim()
        if (inside.isEmpty() || inside.contains('\n')) return null
        val names = inside.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return null
        val looksLikeFiles = names.all { n ->
            n.startsWith("Location") || n.startsWith("Web") || n == "Camera photo" ||
                Regex(""".+\.[A-Za-z0-9]{1,10}( \(\d+\))?$""").matches(n)
        }
        if (!looksLikeFiles) return null
        return Suffix(t.substring(0, open).trimEnd(), names)
    }

    private val TEXT_EXT = listOf(
        ".txt", ".text", ".md", ".markdown", ".csv", ".tsv", ".json", ".jsonl",
        ".xml", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".conf", ".log", ".sql",
        ".kt", ".kts", ".java", ".py", ".js", ".mjs", ".ts", ".tsx", ".jsx",
        ".html", ".htm", ".css", ".scss", ".sh", ".bash", ".zsh", ".bat", ".ps1",
        ".c", ".h", ".cpp", ".hpp", ".cs", ".go", ".rs", ".rb", ".php", ".swift",
        ".dart", ".vue", ".svelte", ".gradle", ".properties", ".gitignore", ".srt", ".vtt"
    )

    fun isTextFile(name: String, mime: String): Boolean {
        val ln = name.lowercase(); val m = mime.lowercase()
        return m.startsWith("text/") || m.contains("json") || m.contains("xml") ||
            m.contains("csv") || m.contains("javascript") || m.contains("x-sh") ||
            TEXT_EXT.any { ln.endsWith(it) }
    }

    /** Truncates with a clear note the model (and user) can see. */
    fun capped(text: String, limit: Int = TEXT_LIMIT): String =
        if (text.length <= limit) text
        else text.take(limit) + "\n\n[File truncated: showing first " + limit +
            " of " + text.length + " characters. Ask the user for a specific part if you need the rest.]"

    fun stripXml(x: String): String = x
        .replace(Regex("</w:p>|</a:p>|</si>|</row>|<w:br[^>]*/>|<a:br[^>]*/>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("[ \t]+"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").trim()

    /** Extracts matching zip entries as text (docx/xlsx/pptx are zips). */
    fun zipText(bytes: ByteArray, want: (String) -> Boolean): String {
        val sb = StringBuilder()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    if (want(e.name)) sb.append(z.readBytes().toString(Charsets.UTF_8)).append('\n')
                    e = z.nextEntry
                }
            }
        }
        return sb.toString()
    }

    fun officeText(name: String, bytes: ByteArray): String? {
        val ln = name.lowercase()
        return when {
            ln.endsWith(".docx") -> stripXml(zipText(bytes) { it == "word/document.xml" })
            ln.endsWith(".xlsx") -> stripXml(zipText(bytes) {
                it == "xl/sharedStrings.xml" || (it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml"))
            })
            ln.endsWith(".pptx") -> stripXml(zipText(bytes) {
                it.startsWith("ppt/slides/slide") && it.endsWith(".xml")
            })
            else -> null
        }
    }

    /**
     * Best-effort PDF text: inflates FlateDecode streams and pulls the
     * strings out of Tj / TJ text-showing operators. Scanned/image PDFs
     * yield little here; those still go as page images + Mirage reading.
     */
    fun pdfText(bytes: ByteArray, limit: Int = TEXT_LIMIT): String {
        val raw = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var idx = 0
        while (true) {
            val s = raw.indexOf("stream", idx); if (s < 0) break
            var start = s + 6
            if (start < raw.length && raw[start] == '\r') start++
            if (start < raw.length && raw[start] == '\n') start++
            val e = raw.indexOf("endstream", start); if (e < 0) break
            idx = e + 9
            val chunk = bytes.copyOfRange(start, e)
            val decoded = runCatching {
                InflaterInputStream(ByteArrayInputStream(chunk)).readBytes()
            }.getOrNull() ?: chunk
            val content = String(decoded, Charsets.ISO_8859_1)
            if (!content.contains("Tj") && !content.contains("TJ")) continue
            // ( ... ) Tj  and  [ (a) -10 (b) ] TJ
            val strRe = Regex("""\((?:\\.|[^()\\])*\)""")
            for (line in content.lines()) {
                if (!line.contains("Tj") && !line.contains("TJ") && !line.contains("T*")) continue
                val parts = strRe.findAll(line).map { unescapePdf(it.value.drop(1).dropLast(1)) }.toList()
                if (parts.isNotEmpty()) out.append(parts.joinToString("")).append('\n')
                if (out.length > limit) return capped(out.toString().trim(), limit)
            }
        }
        return capped(out.toString().trim(), limit)
    }

    private fun unescapePdf(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r', 't', 'b', 'f' -> { sb.append(' '); i += 2 }
                    '(', ')', '\\' -> { sb.append(n); i += 2 }
                    in '0'..'7' -> {
                        var j = i + 1; var v = 0; var k = 0
                        while (j < s.length && k < 3 && s[j] in '0'..'7') { v = v * 8 + (s[j] - '0'); j++; k++ }
                        sb.append(v.toChar()); i = j
                    }
                    else -> { sb.append(n); i += 2 }
                }
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    /** Safe on-disk name for a copied attachment: no path separators or shell-hostile chars. */
    fun safeFileName(name: String): String {
        val clean = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._() -]"), "_").trim().trim('.')
        return clean.ifBlank { "attachment" }.take(120)
    }

    /** mm:ss.s clock for transcript timestamps, e.g. 00:02.4 (hours shown only when present). */
    fun clock(seconds: Double): String {
        val total = seconds.coerceAtLeast(0.0)
        val h = (total / 3600).toInt(); val m = ((total % 3600) / 60).toInt(); val sec = total % 60
        val ss = String.format(java.util.Locale.US, "%05.1f", sec)
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%s", h, m, ss)
        else String.format(java.util.Locale.US, "%02d:%s", m, ss)
    }

    /** Human duration, e.g. "1m 23s" / "45s" — always stated in attachment summaries. */
    fun durationLabel(seconds: Long): String = when {
        seconds < 60 -> seconds.toString() + "s"
        seconds < 3600 -> (seconds / 60).toString() + "m " + (seconds % 60) + "s"
        else -> (seconds / 3600).toString() + "h " + ((seconds % 3600) / 60) + "m"
    }

    /**
     * A PDF whose extracted text averages under ~40 chars/page is scanned/image-only:
     * local extraction cannot read it, so it goes to Gemini Files API or page images.
     */
    fun looksScanned(text: String, pages: Int): Boolean =
        pages > 0 && text.trim().length < pages * 40
}
