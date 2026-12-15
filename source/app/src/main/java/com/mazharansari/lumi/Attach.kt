package com.mazharansari.lumi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * Real attachment analysis (workstream 5, 2026-12-15):
 * - Every attachment is copied at once into cacheDir/attachments and, when Axion Linux is
 *   installed, into the /projects bind mount (filesDir/projects/attachments — /projects is
 *   bind-mounted from there, see Linux24; rootfs/projects would be shadowed and invisible),
 *   so Motion/Video bots can use the real file with ffmpeg. The summary always carries the
 *   /projects/attachments/<file> path when that copy exists.
 * - Audio: Groq Whisper (whisper-large-v3-turbo, verbose_json segment timestamps, 25 MB cap)
 *   first; Gemini inline_data fallback. Duration always stated.
 * - Video: audio track -> Whisper transcript with timestamps; Gemini Files API analysis when
 *   a Gemini key exists and the file is <= 50 MB (MEDIA_RESOLUTION_LOW over 60 s); otherwise
 *   16 keyframes at 768 px + transcript. Duration and the 50 MB / ~5 min fast limit stated.
 * - PDF: PDFBox extracts text from ALL pages on-device; scanned/image PDFs go to Gemini
 *   Files API, or up to 16 rendered page JPEGs when no Gemini key / upload fails.
 * Network work here runs on the caller's IO dispatcher (Data.respond builds on Dispatchers.IO)
 * and results are cached by attachment name so history rebuilds never re-upload.
 */
object Attach {
    val uris = HashMap<String, Uri>()
    val bitmaps = HashMap<String, Bitmap>()
    // Extracted document text / media summaries, cached by attachment name so follow-up turns
    // ("ab banao") still carry the file even if the Uri grant is gone.
    val cache = HashMap<String, String>()
    private val files = HashMap<String, File>()          // name -> cacheDir/attachments copy
    private val linuxPaths = HashMap<String, String>()   // name -> /projects/attachments/<file>
    private val addedAt = HashMap<String, Long>()
    @Volatile private var pdfBoxReady = false

    private const val GROQ_MAX = 25L * 1024 * 1024       // Groq Whisper upload cap
    private const val GEMINI_FILE_MAX = 50L * 1024 * 1024 // fast-path video/PDF cap stated to the model
    private const val GEMINI_INLINE_MAX = 20L * 1024 * 1024

    fun nameOf(ctx: Context, u: Uri): String = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: (u.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "File")

    private fun unique(n: String): String { var k = n.replace(",", " ").replace("[", "(").replace("]", ")"); var i = 2; while (uris.containsKey(k) || bitmaps.containsKey(k)) { k = n + " (" + i + ")"; i++ }; return k }

    fun add(ctx: Context, u: Uri): String {
        val n = unique(nameOf(ctx, u)); uris[n] = u; addedAt[n] = System.currentTimeMillis()
        // Copy immediately (off the UI thread) so the file survives the Uri grant and is
        // already in /projects/attachments when a bot is delegated the task.
        val app = ctx.applicationContext
        Llm.bg.launch { withContext(Dispatchers.IO) { runCatching { ensureCopied(app, n) } } }
        return n
    }

    fun addBitmap(b: Bitmap): String {
        val n = unique("Camera photo"); bitmaps[n] = b; addedAt[n] = System.currentTimeMillis()
        return n
    }

    /** /projects path of a copied attachment, or null when Linux is not set up / not copied yet. */
    fun linuxPathOf(name: String): String? = linuxPaths[name]

    /**
     * Attachment paths a delegated bot task should carry: files named in the task, else files
     * attached in the last 15 minutes (the ones the user just sent with this request).
     */
    fun attachmentPathsFor(task: String): List<String> {
        val named = linuxPaths.entries.filter { (n, p) -> task.contains(n, true) || task.contains(p) }
        if (named.isNotEmpty()) return named.map { it.value }
        val cutoff = System.currentTimeMillis() - 15 * 60_000L
        return linuxPaths.entries.filter { (addedAt[it.key] ?: 0L) >= cutoff }.map { it.value }
    }

    private fun mime(ctx: Context, n: String): String = uris[n]?.let { ctx.contentResolver.getType(it) } ?: if (bitmaps.containsKey(n)) "image/jpeg" else ""

    private fun jpeg(b: Bitmap, max: Int = 1024): String {
        val s = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
        val sb = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true) else b
        val out = ByteArrayOutputStream(); sb.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun readBytes(ctx: Context, u: Uri, limit: Int = 12 * 1024 * 1024): ByteArray =
        runCatching { ctx.contentResolver.openInputStream(u)?.use { it.readBytes().take(limit).toByteArray() } ?: ByteArray(0) }.getOrDefault(ByteArray(0))

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name); var i = 2
        val dot = name.lastIndexOf('.')
        while (f.exists()) {
            f = if (dot > 0) File(dir, name.substring(0, dot) + "-" + i + name.substring(dot)) else File(dir, name + "-" + i)
            i++
        }
        return f
    }

    /**
     * Copies the attachment into cacheDir/attachments (+ /projects/attachments when Linux is
     * installed). Idempotent; safe to call again from build() if the async copy has not landed.
     */
    @Synchronized
    private fun ensureCopied(ctx: Context, n: String): File? {
        files[n]?.takeIf { it.isFile && it.length() > 0 }?.let { existing ->
            if (linuxPaths[n] == null) copyToProjects(ctx, n, existing)
            return existing
        }
        val dir = File(ctx.cacheDir, "attachments").apply { mkdirs() }
        val safe = AttachText.safeFileName(if (bitmaps.containsKey(n) && !n.contains('.')) n + ".jpg" else n)
        val dest = uniqueFile(dir, safe)
        val ok = runCatching {
            val b = bitmaps[n]; val u = uris[n]
            when {
                b != null -> dest.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                u != null -> ctx.contentResolver.openInputStream(u)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out, 64 * 1024) } } ?: error("no stream")
                else -> error("no source")
            }
            dest.isFile && dest.length() > 0
        }.getOrDefault(false)
        if (!ok) { runCatching { dest.delete() }; return null }
        files[n] = dest
        copyToProjects(ctx, n, dest)
        return dest
    }

    private fun copyToProjects(ctx: Context, n: String, src: File) {
        runCatching { Linux.refresh() }
        if (!Linux.installed) return
        runCatching {
            val dir = File(ctx.filesDir, "projects/attachments").apply { mkdirs() }
            val dest = File(dir, src.name)
            if (!dest.isFile || dest.length() != src.length()) src.copyTo(dest, overwrite = true)
            linuxPaths[n] = "/projects/attachments/" + dest.name
        }.onFailure { Diag.log("attach projects copy: " + it.message) }
    }

    /** Summary line with the real file locations; never claims a /projects path that was not copied. */
    private fun pathNote(ctx: Context, n: String): String {
        val f = ensureCopied(ctx, n)
        val lp = linuxPaths[n]
        return when {
            lp != null -> "\n[Attachment file " + n + " is saved at " + lp + " inside Axion Linux" +
                (f?.let { " (" + (it.length() / 1024) + " KB)" } ?: "") +
                " — bots/tools can open that exact path (ffmpeg etc.).]"
            f != null -> "\n[Attachment file " + n + " is saved in the app cache (" + (f.length() / 1024) +
                " KB). Axion Linux is not set up, so there is no /projects copy yet.]"
            else -> ""
        }
    }

    private fun durationSec(ctx: Context, n: String, f: File?): Long {
        val r = MediaMetadataRetriever()
        return try {
            if (f != null && f.isFile) r.setDataSource(f.absolutePath)
            else uris[n]?.let { r.setDataSource(ctx, it) } ?: return 0L
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000
        } catch (e: Throwable) { 0L } finally { runCatching { r.release() } }
    }

    // ---------- Groq Whisper ----------

    /** Multipart POST to Groq Whisper; returns "[mm:ss.s-mm:ss.s] text" lines, or null on any failure. */
    private fun groqWhisper(file: File, mimeType: String): String? {
        val key = Vault.keys("groq").firstOrNull() ?: return null
        if (!file.isFile || file.length() == 0L || file.length() > GROQ_MAX) return null
        return runCatching {
            val boundary = "axion" + System.currentTimeMillis().toString(36)
            val c = URL("https://api.groq.com/openai/v1/audio/transcriptions").openConnection() as HttpURLConnection
            c.connectTimeout = 20000; c.readTimeout = 180000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.outputStream.use { out ->
                fun field(name: String, value: String) {
                    out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n").toByteArray())
                }
                field("model", "whisper-large-v3-turbo")
                field("response_format", "verbose_json")
                out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" +
                    file.name.replace("\"", "") + "\"\r\nContent-Type: " + mimeType.ifBlank { "application/octet-stream" } + "\r\n\r\n").toByteArray())
                file.inputStream().use { it.copyTo(out, 64 * 1024) }
                out.write(("\r\n--$boundary--\r\n").toByteArray())
            }
            val code = c.responseCode
            val txt = runCatching { readCapped(if (code in 200..299) c.inputStream else c.errorStream, 400_000) }.getOrDefault("")
            c.disconnect()
            if (code !in 200..299) { Diag.log("groq whisper HTTP $code"); return@runCatching null }
            val o = JSONObject(txt)
            val segs = o.optJSONArray("segments")
            val lines = ArrayList<String>()
            if (segs != null) for (i in 0 until segs.length()) {
                val s = segs.optJSONObject(i) ?: continue
                val t = s.optString("text").trim(); if (t.isEmpty()) continue
                lines.add("[" + AttachText.clock(s.optDouble("start", 0.0)) + "-" +
                    AttachText.clock(s.optDouble("end", 0.0)) + "] " + t)
            }
            lines.joinToString("\n").ifBlank { o.optString("text").trim() }.ifBlank { null }
        }.onFailure { Diag.log("groq whisper: " + it.message) }.getOrNull()
    }

    /** Copies the video's audio track into an .m4a (no re-encode) for Whisper; null when no audio track. */
    private fun extractAudioTrack(ctx: Context, src: File): File? {
        val ex = MediaExtractor(); var mux: MediaMuxer? = null
        return try {
            ex.setDataSource(src.absolutePath)
            var track = -1; var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            val outFile = File(ctx.cacheDir, "attachments/" + src.nameWithoutExtension + "-audio.m4a")
            outFile.parentFile?.mkdirs(); if (outFile.exists()) outFile.delete()
            ex.selectTrack(track)
            mux = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dst = mux.addTrack(format); mux.start()
            val buf = ByteBuffer.allocate(512 * 1024); val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0; info.size = ex.readSampleData(buf, 0)
                if (info.size < 0) break
                info.presentationTimeUs = ex.sampleTime
                info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                mux.writeSampleData(dst, buf, info)
                if (!ex.advance()) break
            }
            mux.stop(); mux.release(); mux = null
            if (outFile.isFile && outFile.length() > 0) outFile else null
        } catch (e: Throwable) { Diag.log("audio extract: " + e.message); null }
        finally { runCatching { mux?.release() }; runCatching { ex.release() } }
    }

    // ---------- Gemini (inline audio + Files API) ----------

    private fun geminiGenerate(key: String, parts: JSONArray, lowRes: Boolean): String? {
        fun attempt(withRes: Boolean): Pair<Int, String> {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            if (withRes) body.put("generationConfig", JSONObject().put("mediaResolution", "MEDIA_RESOLUTION_LOW"))
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent")
                .openConnection() as HttpURLConnection
            c.connectTimeout = 20000; c.readTimeout = 240000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("x-goog-api-key", key); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val txt = runCatching { readCapped(if (code in 200..299) c.inputStream else c.errorStream, 600_000) }.getOrDefault("")
            c.disconnect(); return code to txt
        }
        return runCatching {
            var (code, txt) = attempt(lowRes)
            if (code == 400 && lowRes) { val r = attempt(false); code = r.first; txt = r.second } // older keys/models: retry plain
            if (code !in 200..299) { Diag.log("gemini generate HTTP $code"); return@runCatching null }
            val ps = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: return@runCatching null
            val sb = StringBuilder()
            for (i in 0 until ps.length()) sb.append(ps.optJSONObject(i)?.optString("text").orEmpty())
            sb.toString().trim().ifBlank { null }
        }.onFailure { Diag.log("gemini generate: " + it.message) }.getOrNull()
    }

    /** Gemini inline_data transcription fallback for audio when Groq is absent/fails. */
    private fun geminiAudio(file: File, mimeType: String): String? {
        val key = Vault.keys("gemini").firstOrNull() ?: return null
        if (!file.isFile || file.length() == 0L || file.length() > GEMINI_INLINE_MAX) return null
        val parts = JSONArray()
            .put(JSONObject().put("text", "Transcribe this audio exactly, in its own language. " +
                "Start each segment with its [mm:ss-mm:ss] timestamp. Output only the timestamped transcript."))
            .put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", mimeType.ifBlank { "audio/mpeg" })
                .put("data", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))))
        return geminiGenerate(key, parts, lowRes = false)
    }

    /**
     * Gemini Files API: resumable upload, poll until ACTIVE, then one generateContent analysis
     * with file_data. Returns the analysis text, or null (caller falls back honestly).
     */
    private fun geminiFileAnalysis(file: File, mimeType: String, prompt: String, lowRes: Boolean): String? {
        val key = Vault.keys("gemini").firstOrNull() ?: return null
        if (!file.isFile || file.length() == 0L || file.length() > GEMINI_FILE_MAX) return null
        return runCatching {
            // 1) start resumable upload
            val start = URL("https://generativelanguage.googleapis.com/upload/v1beta/files")
                .openConnection() as HttpURLConnection
            start.connectTimeout = 20000; start.readTimeout = 60000; start.requestMethod = "POST"; start.doOutput = true
            start.setRequestProperty("x-goog-api-key", key)
            start.setRequestProperty("X-Goog-Upload-Protocol", "resumable")
            start.setRequestProperty("X-Goog-Upload-Command", "start")
            start.setRequestProperty("X-Goog-Upload-Header-Content-Length", file.length().toString())
            start.setRequestProperty("X-Goog-Upload-Header-Content-Type", mimeType)
            start.setRequestProperty("Content-Type", "application/json")
            start.outputStream.use {
                it.write(JSONObject().put("file", JSONObject().put("display_name", file.name)).toString().toByteArray())
            }
            if (start.responseCode !in 200..299) { Diag.log("gemini upload start HTTP " + start.responseCode); start.disconnect(); return@runCatching null }
            val uploadUrl = start.getHeaderField("X-Goog-Upload-URL"); start.disconnect()
            if (uploadUrl.isNullOrBlank()) return@runCatching null
            // 2) upload + finalize
            val up = URL(uploadUrl).openConnection() as HttpURLConnection
            up.connectTimeout = 20000; up.readTimeout = 240000; up.requestMethod = "POST"; up.doOutput = true
            up.setRequestProperty("Content-Length", file.length().toString())
            up.setRequestProperty("X-Goog-Upload-Offset", "0")
            up.setRequestProperty("X-Goog-Upload-Command", "upload, finalize")
            up.outputStream.use { out -> file.inputStream().use { it.copyTo(out, 64 * 1024) } }
            val upCode = up.responseCode
            val upTxt = runCatching { readCapped(if (upCode in 200..299) up.inputStream else up.errorStream, 100_000) }.getOrDefault("")
            up.disconnect()
            if (upCode !in 200..299) { Diag.log("gemini upload HTTP $upCode"); return@runCatching null }
            val fo = JSONObject(upTxt).optJSONObject("file") ?: return@runCatching null
            val fileUri = fo.optString("uri"); val fileName = fo.optString("name")
            if (fileUri.isBlank()) return@runCatching null
            // 3) poll until ACTIVE (video/PDF processing)
            var state = fo.optString("state")
            var tries = 0
            while (state != "ACTIVE" && state != "FAILED" && tries < 30) {
                Thread.sleep(2000); tries++
                val pc = URL("https://generativelanguage.googleapis.com/v1beta/" + fileName)
                    .openConnection() as HttpURLConnection
                pc.connectTimeout = 15000; pc.readTimeout = 30000
                pc.setRequestProperty("x-goog-api-key", key)
                val pTxt = runCatching { readCapped(pc.inputStream, 100_000) }.getOrDefault("")
                pc.disconnect()
                state = runCatching { JSONObject(pTxt).optString("state") }.getOrDefault(state)
            }
            if (state == "FAILED") { Diag.log("gemini file processing FAILED"); return@runCatching null }
            // 4) analyse
            val parts = JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(JSONObject().put("file_data", JSONObject().put("mime_type", mimeType).put("file_uri", fileUri)))
            geminiGenerate(key, parts, lowRes)
        }.onFailure { Diag.log("gemini file: " + it.message) }.getOrNull()
    }

    // ---------- PDF ----------

    /** PDFBox text from ALL pages; returns (text, pageCount). Empty text = scanned/failed. */
    private fun pdfBoxText(ctx: Context, f: File?): Pair<String, Int> {
        if (f == null || !f.isFile) return "" to 0
        return runCatching {
            if (!pdfBoxReady) { PDFBoxResourceLoader.init(ctx.applicationContext); pdfBoxReady = true }
            PDDocument.load(f).use { doc ->
                val stripper = PDFTextStripper(); stripper.sortByPosition = true
                stripper.startPage = 1; stripper.endPage = doc.numberOfPages
                (stripper.getText(doc) ?: "") to doc.numberOfPages
            }
        }.onFailure { Diag.log("pdfbox: " + it.message) }.getOrDefault("" to 0)
    }

    /** Document text for one attachment, cached. Empty when unreadable. */
    private fun docText(ctx: Context, n: String, u: Uri): String {
        cache[n]?.let { return it }
        val ln = n.lowercase()
        val t = when {
            ln.endsWith(".docx") || ln.endsWith(".xlsx") || ln.endsWith(".pptx") ->
                AttachText.officeText(n, readBytes(ctx, u)).orEmpty()
            ln.endsWith(".pdf") -> {
                val (text, pages) = pdfBoxText(ctx, ensureCopied(ctx, n))
                if (text.isNotBlank() && !AttachText.looksScanned(text, pages)) text
                else AttachText.pdfText(readBytes(ctx, u)).ifBlank { text }
            }
            else -> readBytes(ctx, u, 2 * 1024 * 1024).toString(Charsets.UTF_8)
        }
        val capped = AttachText.capped(t)
        if (capped.isNotBlank()) cache[n] = capped
        return capped
    }

    class Built(val content: Any, val images: Int, val notes: List<String>)

    /** Builds an OpenAI-style user content (string, or parts array with image_url items) from the message text and its attachment names. */
    fun build(ctx: Context, body: String, names: List<String>, older: Boolean = false): Built {
        val parts = JSONArray(); val texts = StringBuilder(body); var images = 0; val notes = ArrayList<String>()
        fun img(url: String) { parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url))); images++ }
        for (n in names) {
            val b = bitmaps[n]; val u = uris[n]
            if (older && (b != null || mime(ctx, n).startsWith("image/") || mime(ctx, n).startsWith("video/") || mime(ctx, n).startsWith("audio/"))) {
                cache[n]?.let { texts.append("\n\n[Earlier attachment " + n + " reading:\n" + it + "]") }
                    ?: texts.append("\n\n[Earlier attachment: " + n + "]")
                texts.append(pathNote(ctx, n))
                continue
            }
            if (b != null) { img(jpeg(b)); Mirage.read(ctx, b)?.let { cache[n] = it; texts.append("\n\n[Mirage on-device reading of " + n + ":\n" + it + "]") }; texts.append(pathNote(ctx, n)); continue }
            if (u == null) { val cached = cache[n]
                if (cached != null) texts.append("\n\n[File " + n + "]\n" + cached)
                else if (n.startsWith("Location") || n.startsWith("Web")) texts.append("\n\n[" + n + "]")
                else notes.add(n + " is no longer available; attach it again.")
                texts.append(pathNote(ctx, n)); continue }
            val m = mime(ctx, n).lowercase(); val ln = n.lowercase()
            when {
                m.startsWith("image/") -> {
                    runCatching { ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                        ?.let { bm -> img(jpeg(bm)); Mirage.read(ctx, bm)?.let { cache[n] = it; texts.append("\n\n[Mirage on-device reading of " + n + ":\n" + it + "]") } }
                        ?: notes.add("Couldn't read the image " + n)
                    texts.append(pathNote(ctx, n))
                }
                m.startsWith("audio/") -> {
                    val f = ensureCopied(ctx, n)
                    val dur = durationSec(ctx, n, f)
                    val summary = cache[n] ?: run {
                        val groq = f?.let { groqWhisper(it, m) }
                        val gem = if (groq == null) f?.let { geminiAudio(it, m) } else null
                        val transcript = groq ?: gem
                        val sb = StringBuilder()
                        sb.append("[Audio " + n + ": duration " + AttachText.durationLabel(dur) + " (" + dur + "s)")
                        if (f != null && f.length() > GROQ_MAX) sb.append(", file is over the 25 MB Whisper limit")
                        sb.append(".")
                        if (transcript != null) sb.append(" Transcript (" + (if (groq != null) "Groq Whisper, timestamped" else "Gemini") + "):\n" + transcript + "]")
                        else sb.append(" It could not be transcribed: " + when {
                            Vault.keys("groq").isEmpty() && Vault.keys("gemini").isEmpty() ->
                                "add a Groq or Gemini key in Settings, Providers, then attach it again."
                            f != null && f.length() > GEMINI_INLINE_MAX -> "the file is too large for the transcription limits (Whisper 25 MB)."
                            else -> "transcription failed, attach it again to retry."
                        } + "]")
                        sb.toString().also { if (transcript != null) cache[n] = it }
                    }
                    texts.append("\n\n" + summary)
                    texts.append(pathNote(ctx, n))
                }
                m.startsWith("video/") -> {
                    val f = ensureCopied(ctx, n)
                    val dur = durationSec(ctx, n, f)
                    val sizeMb = (f?.length() ?: 0L) / (1024 * 1024)
                    val cachedSummary = cache[n]
                    if (cachedSummary != null) {
                        texts.append("\n\n" + cachedSummary)
                    } else {
                        // Audio track -> Whisper (whole file only when extraction fails and it fits 25 MB).
                        val audioFile = f?.let { extractAudioTrack(ctx, it) }
                        val transcript = audioFile?.let { groqWhisper(it, "audio/mp4") }
                            ?: f?.takeIf { it.length() <= GROQ_MAX }?.let { groqWhisper(it, m) }
                        // Gemini Files API fast path: <= 50 MB (~5 min), low resolution over 60 s.
                        val gemini = if (f != null && f.length() <= GEMINI_FILE_MAX && Vault.keys("gemini").isNotEmpty())
                            geminiFileAnalysis(f, m.ifBlank { "video/mp4" },
                                "Watch this video carefully. Describe what happens in order with [mm:ss] timestamps, " +
                                "read any on-screen text, and note cuts, camera moves and anything a video editor " +
                                "must sync to. Be specific and complete.", lowRes = dur > 60)
                        else null
                        val sb = StringBuilder()
                        sb.append("[Video " + n + ": duration " + AttachText.durationLabel(dur) + " (" + dur + "s), " +
                            sizeMb + " MB. Fast Gemini path limit is 50 MB / about 5 min" +
                            (if (dur > 60) "; analysed at MEDIA_RESOLUTION_LOW to save tokens" else "") + ".")
                        if (gemini != null) sb.append("\nGemini video analysis:\n" + gemini)
                        if (transcript != null) sb.append("\nAudio transcript (Groq Whisper, timestamped for cut/animation sync):\n" + transcript)
                        else sb.append("\nAudio track was not transcribed" + when {
                            Vault.keys("groq").isEmpty() -> " (no Groq key saved)."
                            audioFile == null -> " (no readable audio track, or it is over the 25 MB Whisper limit)."
                            else -> " (Whisper failed; retry by attaching again)."
                        })
                        if (gemini == null) {
                            // 16 adaptive keyframes at 768 px + transcript.
                            var got = 0
                            runCatching {
                                val r = MediaMetadataRetriever()
                                if (f != null && f.isFile) r.setDataSource(f.absolutePath) else r.setDataSource(ctx, u)
                                val durUs = dur * 1_000_000L
                                for (k in 0 until 16) {
                                    val at = if (durUs > 0) durUs * (2L * k + 1) / 32 else 0L
                                    r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { fr ->
                                        img(jpeg(fr, 768)); got++
                                        if (got == 1) Mirage.read(ctx, fr)?.let { sb.append("\nMirage on-device reading of first frame:\n" + it) }
                                    }
                                }
                                r.release()
                            }.onFailure { notes.add("Couldn't read the video " + n) }
                            sb.append("\n" + got + " keyframes attached in order (768 px)" +
                                (if (f != null && f.length() > GEMINI_FILE_MAX) " because the file is over the 50 MB Gemini fast limit." else "."))
                        }
                        sb.append("]")
                        val summary = sb.toString()
                        if (gemini != null || transcript != null) cache[n] = summary
                        texts.append("\n\n" + summary)
                    }
                    texts.append(pathNote(ctx, n))
                }
                m == "application/pdf" || ln.endsWith(".pdf") -> {
                    val f = ensureCopied(ctx, n)
                    val (boxText, pages) = pdfBoxText(ctx, f)
                    val scanned = boxText.isBlank() || AttachText.looksScanned(boxText, pages)
                    if (!scanned) {
                        val capped = AttachText.capped(boxText)
                        cache[n] = capped
                        texts.append("\n\n[PDF " + n + ": " + pages + " pages, full text extracted on-device with PDFBox]\n" + capped)
                    } else {
                        // Scanned/image PDF: Gemini Files API OCR first, else 16 page JPEGs.
                        val gemini = if (f != null && f.length() <= GEMINI_FILE_MAX && Vault.keys("gemini").isNotEmpty())
                            geminiFileAnalysis(f, "application/pdf",
                                "Read this PDF completely, every page in order. Transcribe all text, tables and " +
                                "numbers exactly; describe images/diagrams briefly where they carry meaning.",
                                lowRes = false)
                        else null
                        if (gemini != null) {
                            val capped = AttachText.capped(gemini)
                            cache[n] = capped
                            texts.append("\n\n[PDF " + n + ": " + pages + " pages, scanned/image PDF read with Gemini]\n" + capped)
                        } else if (!older) {
                            var rendered = 0
                            runCatching {
                                ctx.contentResolver.openFileDescriptor(u, "r")?.use { fd -> PdfRenderer(fd).use { pr ->
                                    val count = minOf(pr.pageCount, 16)
                                    for (i in 0 until count) pr.openPage(i).use { pg ->
                                        val sc = 1400f / maxOf(pg.width, pg.height)
                                        val bm = Bitmap.createBitmap((pg.width * sc).toInt().coerceAtLeast(1), (pg.height * sc).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                        bm.eraseColor(android.graphics.Color.WHITE)
                                        pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        img(jpeg(bm, 1400)); rendered++
                                        if (i == 0) Mirage.read(ctx, bm)?.let { texts.append("\n\n[Mirage on-device reading of PDF first page:\n" + it + "]") }
                                    }
                                } }
                            }.onFailure { notes.add("Couldn't open the PDF " + n) }
                            texts.append("\n\n[PDF " + n + ": " + pages + " pages, scanned/image PDF with little extractable text; " +
                                rendered + " page images attached in order" +
                                (if (Vault.keys("gemini").isEmpty()) " (add a Gemini key for full OCR of scanned PDFs)" else "") + ".]")
                            if (boxText.isNotBlank()) texts.append("\n[Partial extracted text]\n" + AttachText.capped(boxText))
                        } else {
                            val t = docText(ctx, n, u)
                            if (t.isNotBlank()) texts.append("\n\n[PDF " + n + " text]\n" + t)
                        }
                    }
                    texts.append(pathNote(ctx, n))
                }
                ln.endsWith(".docx") || ln.endsWith(".xlsx") || ln.endsWith(".pptx") -> {
                    val t = docText(ctx, n, u)
                    if (t.isBlank()) notes.add("Couldn't read the document " + n)
                    else texts.append("\n\n[Document " + n + "]\n" + t)
                    texts.append(pathNote(ctx, n))
                }
                AttachText.isTextFile(n, m) -> {
                    val t = docText(ctx, n, u)
                    if (t.isBlank()) notes.add("The file " + n + " was empty or couldn't be read.")
                    else texts.append("\n\n[File " + n + "]\n" + t)
                    texts.append(pathNote(ctx, n))
                }
                else -> { notes.add("Unsupported file type: " + n); texts.append(pathNote(ctx, n)) }
            }
        }
        if (images == 0) return Built(texts.toString(), 0, notes)
        val arr = JSONArray().put(JSONObject().put("type", "text").put("text", texts.toString().ifBlank { "Describe the attachment." }))
        for (i in 0 until parts.length()) arr.put(parts.get(i))
        return Built(arr, images, notes)
    }

    private val VISION = listOf("vision", "gemini", "gemma-3", "gemma3", "llama-4", "llama4", "pixtral", "-vl", "vl-", "qwen2.5-vl", "qwen-vl", "gpt-4o", "gpt-4.1", "gpt-5", "claude", "grok-4", "llava", "internvl", "kimi-vl", "mistral-small-3", "mistral-medium", "nemotron-nano", "molmo", "phi-4-multimodal", "scout", "maverick", "llama-3.2-11b", "llama-3.2-90b", "qwen2-vl", "glm-4v", "deepseek-vl", "command-a-vision", "mistral-small-3.1", "gemma-3n", "aya-vision", "minicpm-v", "moondream")
    fun vision(modelId: String) = VISION.any { modelId.lowercase().contains(it) }
}
