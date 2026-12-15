package com.mazharansari.lumi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Real attachment analysis: images and video keyframes go to vision models, PDFs as page images (vision) plus text, documents as text. */
object Attach {
    val uris = HashMap<String, Uri>()
    val bitmaps = HashMap<String, Bitmap>()
    // Extracted document text, cached by attachment name so follow-up turns
    // ("ab banao") still carry the file even if the Uri grant is gone.
    val cache = HashMap<String, String>()

    fun nameOf(ctx: Context, u: Uri): String = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: (u.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "File")

    private fun unique(n: String): String { var k = n.replace(",", " ").replace("[", "(").replace("]", ")"); var i = 2; while (uris.containsKey(k) || bitmaps.containsKey(k)) { k = n + " (" + i + ")"; i++ }; return k }
    fun add(ctx: Context, u: Uri): String { val n = unique(nameOf(ctx, u)); uris[n] = u; return n }
    fun addBitmap(b: Bitmap): String { val n = unique("Camera photo"); bitmaps[n] = b; return n }

    private fun mime(ctx: Context, n: String): String = uris[n]?.let { ctx.contentResolver.getType(it) } ?: if (bitmaps.containsKey(n)) "image/jpeg" else ""

    private fun jpeg(b: Bitmap, max: Int = 1024): String {
        val s = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
        val sb = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true) else b
        val out = ByteArrayOutputStream(); sb.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun readBytes(ctx: Context, u: Uri, limit: Int = 12 * 1024 * 1024): ByteArray =
        runCatching { ctx.contentResolver.openInputStream(u)?.use { it.readBytes().take(limit).toByteArray() } ?: ByteArray(0) }.getOrDefault(ByteArray(0))

    /** Document text for one attachment, cached. Empty when unreadable. */
    private fun docText(ctx: Context, n: String, u: Uri): String {
        cache[n]?.let { return it }
        val ln = n.lowercase()
        val t = when {
            ln.endsWith(".docx") || ln.endsWith(".xlsx") || ln.endsWith(".pptx") ->
                AttachText.officeText(n, readBytes(ctx, u)).orEmpty()
            ln.endsWith(".pdf") -> AttachText.pdfText(readBytes(ctx, u))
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
            if (older && (b != null || mime(ctx, n).startsWith("image/") || mime(ctx, n).startsWith("video/"))) {
                cache[n]?.let { texts.append("\n\n[Earlier attachment " + n + " reading:\n" + it + "]") }
                    ?: texts.append("\n\n[Earlier attachment: " + n + "]")
                continue
            }
            if (b != null) { img(jpeg(b)); Mirage.read(ctx, b)?.let { cache[n] = it; texts.append("\n\n[Mirage on-device reading of " + n + ":\n" + it + "]") }; continue }
            if (u == null) { val cached = cache[n]
                if (cached != null) texts.append("\n\n[File " + n + "]\n" + cached)
                else if (n.startsWith("Location") || n.startsWith("Web")) texts.append("\n\n[" + n + "]")
                else notes.add(n + " is no longer available; attach it again."); continue }
            val m = mime(ctx, n).lowercase(); val ln = n.lowercase()
            when {
                m.startsWith("image/") -> runCatching { ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()?.let { bm -> img(jpeg(bm)); Mirage.read(ctx, bm)?.let { cache[n] = it; texts.append("\n\n[Mirage on-device reading of " + n + ":\n" + it + "]") } } ?: notes.add("Couldn't read the image " + n)
                m.startsWith("video/") -> runCatching {
                    val r = MediaMetadataRetriever(); r.setDataSource(ctx, u)
                    val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
                    var got = 0
                    for (k in 0 until 6) { r.getFrameAtTime(if (dur > 0) dur * (2 * k + 1) / 12 else 0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { fr -> img(jpeg(fr, 768)); got++; if (got == 1) Mirage.read(ctx, fr)?.let { texts.append("\n\n[Mirage on-device reading of video frame:\n" + it + "]") } } }
                    r.release(); texts.append("\n\n[Video " + n + ": " + got + " keyframes attached in order, duration " + (dur / 1_000_000) + " s. The audio track is not transcribed.]")
                }.onFailure { notes.add("Couldn't read the video " + n) }
                m == "application/pdf" || ln.endsWith(".pdf") -> {
                    val pdfT = docText(ctx, n, u)
                    if (pdfT.isNotBlank()) texts.append("\n\n[PDF " + n + " text]\n" + pdfT)
                    if (!older) runCatching {
                    ctx.contentResolver.openFileDescriptor(u, "r")?.use { fd -> PdfRenderer(fd).use { pr ->
                        val pages = minOf(pr.pageCount, 6)
                        for (i in 0 until pages) pr.openPage(i).use { pg ->
                            val sc = 1400f / maxOf(pg.width, pg.height); val bm = Bitmap.createBitmap((pg.width * sc).toInt(), (pg.height * sc).toInt(), Bitmap.Config.ARGB_8888)
                            bm.eraseColor(android.graphics.Color.WHITE); pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); img(jpeg(bm, 1400)); if (i == 0) Mirage.read(ctx, bm)?.let { texts.append("\n\n[Mirage on-device reading of PDF first page:\n" + it + "]") } }
                        texts.append("\n\n[PDF " + n + ": " + pr.pageCount + " pages; the first " + pages + " are attached as page images.]")
                    } }
                    }.onFailure { if (pdfT.isBlank()) notes.add("Couldn't open the PDF " + n) }
                }
                ln.endsWith(".docx") || ln.endsWith(".xlsx") || ln.endsWith(".pptx") -> {
                    val t = docText(ctx, n, u)
                    if (t.isBlank()) notes.add("Couldn't read the document " + n)
                    else texts.append("\n\n[Document " + n + "]\n" + t)
                }
                AttachText.isTextFile(n, m) -> {
                    val t = docText(ctx, n, u)
                    if (t.isBlank()) notes.add("The file " + n + " was empty or couldn't be read.")
                    else texts.append("\n\n[File " + n + "]\n" + t)
                }
                m.startsWith("audio/") -> notes.add("Audio files can't be transcribed yet (" + n + ").")
                else -> notes.add("Unsupported file type: " + n)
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
