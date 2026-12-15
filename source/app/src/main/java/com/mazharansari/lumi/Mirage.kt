package com.mazharansari.lumi

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Mirage (Cactus Compute, Apache-2.0): 51.3M-param, ~22 MB on-device vision
 * model inbuilt in the APK (assets/mirage/mirage.cact + Cactus runtime).
 * One pass over an image returns structured JSON: scene description, objects,
 * OCR text lines (Latin script), relations. Runs fully offline on the phone,
 * so image/document reading works even when no vision API model is connected:
 * Attach feeds this reading to whatever model answers.
 * Honest limits: Latin OCR only, small model — a cloud vision model still
 * sees the image itself when one is connected.
 */
object Mirage {
    @Volatile private var loaded = false
    @Volatile private var failed = false

    private external fun nativeLoad(buf: ByteBuffer, n: Int): Boolean
    private external fun nativeDescribe(rgb: ByteArray, w: Int, h: Int): String?

    @Synchronized
    fun ensure(ctx: Context): Boolean {
        if (loaded) return true
        if (failed) return false
        return try {
            System.loadLibrary("mirage_jni")
            val bytes = ctx.assets.open("mirage/mirage.cact").use { it.readBytes() }
            val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buf.put(bytes); buf.rewind()
            loaded = nativeLoad(buf, bytes.size)
            if (!loaded) failed = true
            Diag.log("mirage load=" + loaded + " bytes=" + bytes.size)
            loaded
        } catch (e: Throwable) {
            failed = true; Diag.log("mirage load failed: " + e.message); false
        }
    }

    /** Structured reading of one bitmap, or null when Mirage cannot run here. */
    @Synchronized
    fun read(ctx: Context, bmp: Bitmap): String? {
        if (!ensure(ctx)) return null
        return try {
            val max = 512
            val s = minOf(1f, max.toFloat() / maxOf(bmp.width, bmp.height))
            val b = if (s < 1f) Bitmap.createScaledBitmap(bmp,
                (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true) else bmp
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            val rgb = ByteArray(px.size * 3)
            for (i in px.indices) {
                rgb[i * 3] = (px[i] shr 16).toByte()
                rgb[i * 3 + 1] = (px[i] shr 8).toByte()
                rgb[i * 3 + 2] = px[i].toByte()
            }
            val raw = nativeDescribe(rgb, b.width, b.height) ?: return null
            summarize(raw)
        } catch (e: Throwable) { Diag.log("mirage read failed: " + e.message); null }
    }

    /** JSON record -> compact text the answering model can use. */
    private fun summarize(raw: String): String? {
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return raw.take(4000).ifBlank { null }
        val sb = StringBuilder()
        o.optJSONObject("scene")?.let { sc ->
            val d = sc.optString("description").ifBlank { sc.optString("caption") }
            if (d.isNotBlank()) sb.append("Scene: ").append(d).append('\n')
        }
        val objs = o.optJSONArray("objects")
        if (objs != null && objs.length() > 0) {
            val names = LinkedHashSet<String>()
            for (i in 0 until objs.length()) objs.optJSONObject(i)?.optString("name")
                ?.takeIf { it.isNotBlank() }?.let { names.add(it) }
            if (names.isNotEmpty()) sb.append("Objects: ").append(names.joinToString(", ")).append('\n')
        }
        val text = o.optJSONArray("text")
        if (text != null && text.length() > 0) {
            val lines = ArrayList<String>()
            for (i in 0 until text.length()) {
                val t = text.optJSONObject(i)?.let {
                    it.optString("text").ifBlank { it.optString("content") }
                } ?: text.optString(i)
                if (t.isNotBlank()) lines.add(t.trim())
            }
            if (lines.isNotEmpty()) sb.append("Text read from image (OCR):\n")
                .append(lines.joinToString("\n")).append('\n')
        }
        val reasoning = o.optString("reasoning")
        if (reasoning.isNotBlank()) sb.append("Note: ").append(reasoning.take(500)).append('\n')
        return sb.toString().trim().ifBlank { raw.take(4000) }
    }
}
