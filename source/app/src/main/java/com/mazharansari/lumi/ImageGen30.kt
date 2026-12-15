package com.mazharansari.lumi

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

/**
 * Workstream 7 (2026-12-15): watermark-free generate_image.
 * Step A: Gemini image models when a Gemini key is saved
 * (gemini-2.5-flash-image, fallback gemini-2.0-flash-exp-image-generation).
 * Step B: zero-key Pollinations flux with nologo=true (no watermark/logo),
 * enhance=true and a random seed. The file lands in filesDir/artifacts AND
 * in projects/attachments — that folder is the /projects bind mount inside
 * Axion Linux (rootfs/projects would be shadowed, see Attach.kt), so
 * Motion/Video bots can reuse it with ffmpeg, and the reply path
 * /projects/attachments/<file> renders the inline image card in chat
 * (FileRefs25/MadeFileCard26) with save/share.
 * Offered ONLY to Main Chat, Designer, Motion Graphic and Video Editor.
 */
object ImageGen {
    val BOTS = setOf("expert-designer", "expert-motion", "expert-video")
    fun allowed(botId: String?) = botId == null || botId in BOTS

    private val SIZES = mapOf(
        "1:1" to (1024 to 1024), "16:9" to (1280 to 720), "9:16" to (720 to 1280),
        "4:3" to (1024 to 768), "3:4" to (768 to 1024))

    fun tools(botId: String?): List<ToolDef> {
        if (!allowed(botId)) return emptyList()
        return listOf(ToolDef("generate_image",
            "Generate a real image (logo, banner, poster, thumbnail, illustration, product visual, background) from a text prompt and show it in the chat as an image card. " +
                "Use this whenever the user asks for an image, logo, banner, poster or visual — never refuse image work and never claim you cannot make images. " +
                "Write a detailed English prompt (subject, style, colours, composition, lighting, exact text if any). aspect_ratio: 1:1 (default), 16:9, 9:16, 4:3 or 3:4. " +
                "The tool returns the saved path; put that exact /projects/attachments/<file> path on its own line in your final reply so the image card renders.",
            ToolRun.schema("prompt" to "string:Detailed image prompt in English",
                "aspect_ratio" to "string:1:1, 16:9, 9:16, 4:3 or 3:4 (default 1:1)",
                required = listOf("prompt")), "Image") { a ->
            val prompt = a.optString("prompt").trim()
            if (prompt.isBlank()) error("generate_image needs a prompt describing the image.")
            val aspect = a.optString("aspect_ratio").trim().takeIf { it in SIZES } ?: "1:1"
            withContext(Dispatchers.IO) { generate(prompt, aspect) }
        })
    }

    /** Returns the tool result text for the model (real path + how to show it). */
    private fun generate(prompt: String, aspect: String): String {
        val errors = ArrayList<String>()
        var bytes: ByteArray? = null
        var mime = "image/png"
        var source = ""
        // Step A: Gemini (each saved key, both models) when a key exists.
        val keys = runCatching { Vault.keys("gemini") }.getOrDefault(emptyList())
        outer@ for (model in listOf("gemini-2.5-flash-image", "gemini-2.0-flash-exp-image-generation")) {
            for (key in keys) {
                val r = runCatching { gemini(model, key, prompt, aspect) }
                val got = r.getOrNull()
                if (got != null) { bytes = got.first; mime = got.second; source = "Gemini " + model; break@outer }
                errors.add(model + ": " + (r.exceptionOrNull()?.message ?: "failed").take(160))
            }
        }
        // Step B: Pollinations, zero key, nologo=true so no watermark is added.
        if (bytes == null) {
            val r = runCatching { pollinations(prompt, aspect) }
            val got = r.getOrNull()
            if (got != null) { bytes = got.first; mime = got.second; source = "Pollinations flux (nologo)" }
            else errors.add("pollinations: " + (r.exceptionOrNull()?.message ?: "failed").take(160))
        }
        val data = bytes ?: error("Image generation failed on every route. " + errors.joinToString(" | "))
        if (data.size < 1024) error("Image generation returned an empty image (" + data.size + " bytes) via " + source + ". Try again with a clearer prompt.")
        val ext = when {
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "jpg"
            else -> "png"
        }
        val slug = prompt.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            .split('-').filter { it.length > 2 }.take(5).joinToString("-").ifBlank { "image" }
        val name = slug + "-" + (System.currentTimeMillis() / 1000) + "." + ext
        val artDir = File(S.app.filesDir, "artifacts").apply { mkdirs() }
        File(artDir, name).writeBytes(data)
        // /projects/attachments inside Axion Linux (bind mount of filesDir/projects).
        val attachDir = File(Projects.root, "attachments").apply { mkdirs() }
        val dest = File(attachDir, name); dest.writeBytes(data)
        runCatching { ArtifactAuto.registerFile("attachments", name) }
        Diag.log("generate_image: " + name + " via " + source + " " + data.size + " bytes")
        return "Image generated with " + source + " (" + aspect + ", " + (data.size / 1024) + " KB), saved as " + name +
            " in artifacts and at /projects/attachments/" + name + " (Motion/Video bots can reuse that Linux path). " +
            "In your final reply you MUST put this exact path on its own line so the inline image card renders in the chat:\n" +
            "/projects/attachments/" + name
    }

    private fun gemini(model: String, key: String, prompt: String, aspect: String): Pair<ByteArray, String> {
        fun body(withImageConfig: Boolean): String {
            val gen = JSONObject().put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
            if (withImageConfig) gen.put("imageConfig", JSONObject().put("aspectRatio", aspect))
            return JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", gen).toString()
        }
        var lastErr = ""
        // imageConfig is supported by gemini-2.5-flash-image; the exp model may
        // reject it with 400, so retry once without it before giving up.
        for (withCfg in listOf(true, false)) {
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 20000; c.readTimeout = 90000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", key)
                c.outputStream.use { it.write(body(withCfg).toByteArray()) }
                val code = c.responseCode
                val txt = readCapped(if (code in 200..299) c.inputStream else c.errorStream, 24_000_000)
                if (code !in 200..299) { lastErr = "HTTP " + code + " " + txt.take(200); if (code == 400 && withCfg) continue else error(lastErr) }
                val parts = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                    ?: error("Gemini returned no image parts")
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                    val b64 = inline.optString("data")
                    if (b64.isNotBlank()) return Base64.decode(b64, Base64.DEFAULT) to
                        inline.optString("mimeType", inline.optString("mime_type", "image/png"))
                }
                error("Gemini answered without an image (prompt may have been filtered)")
            } finally { runCatching { c.disconnect() } }
        }
        error(lastErr.ifBlank { "Gemini image failed" })
    }

    private fun pollinations(prompt: String, aspect: String): Pair<ByteArray, String> {
        val (w, h) = SIZES[aspect] ?: (1024 to 1024)
        val enc = URLEncoder.encode(prompt.take(1500), "UTF-8").replace("+", "%20")
        val url = "https://image.pollinations.ai/prompt/" + enc +
            "?width=" + w + "&height=" + h + "&model=flux&nologo=true&enhance=true&seed=" +
            Random.nextInt(1, 1_000_000)
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20000; c.readTimeout = 45000
            c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
            val code = c.responseCode
            if (code !in 200..299) error("HTTP " + code + " " +
                readCapped(c.errorStream, 400).take(200))
            val mime = c.contentType?.substringBefore(';')?.trim() ?: ""
            val data = c.inputStream.use { inp ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(65536)
                while (true) { val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); if (out.size() > 20_000_000) error("Image too large") }
                out.toByteArray()
            }
            val isImage = mime.startsWith("image/") ||
                (data.size > 8 && data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte()) ||
                (data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte())
            if (!isImage) error("Pollinations did not return an image (" + mime + ", " + data.size + " bytes)")
            return data to mime.ifBlank { "image/jpeg" }
        } finally { runCatching { c.disconnect() } }
    }
}
