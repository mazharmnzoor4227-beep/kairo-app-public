package com.mazharansari.lumi.yachiyo

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kokoro: an offline English voice on the device (sherpa-onnx). The model (about 100 MB) downloads once, with
 * progress, into app storage and is reused afterwards. It sits in the voice chain before the phone voice.
 */
object Kokoro {
    const val URL_MODEL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2"
    var progress by mutableFloatStateOf(-1f)      // -1 idle, 0..1 downloading, 2 unpacking
    var status by mutableStateOf("")
    @Volatile var stopFlag = false
    private var tts: OfflineTts? = null

    fun dir(ctx: Context) = File(ctx.filesDir, "kokoro")
    private fun modelDir(ctx: Context): File? = dir(ctx).walkTopDown().maxDepth(2).firstOrNull { it.isDirectory && File(it, "voices.bin").exists() && File(it, "tokens.txt").exists() }
    fun ready(ctx: Context) = modelDir(ctx)?.let { d -> d.listFiles()?.any { it.name.endsWith(".onnx") } == true } == true

    @Synchronized private fun engine(ctx: Context): OfflineTts? {
        tts?.let { return it }
        val d = modelDir(ctx) ?: return null
        val onnx = d.listFiles()?.filter { it.name.endsWith(".onnx") }?.minByOrNull { if (it.name.contains("int8")) 0 else 1 } ?: return null
        val kc = OfflineTtsKokoroModelConfig(model = onnx.absolutePath, voices = File(d, "voices.bin").absolutePath, tokens = File(d, "tokens.txt").absolutePath,
            dataDir = File(d, "espeak-ng-data").absolutePath)
        val cfg = OfflineTtsConfig(model = OfflineTtsModelConfig(kokoro = kc, numThreads = 2, debug = false, provider = "cpu"))
        tts = runCatching { OfflineTts(assetManager = null, config = cfg) }.onFailure { status = "Kokoro failed to load: " + it.message }.getOrNull()
        return tts
    }

    fun rate(ctx: Context): Int = engine(ctx)?.sampleRate() ?: 24000

    /** Generates [text] and streams it into [p] chunk by chunk as the model produces audio. */
    fun speak(ctx: Context, text: String, p: PcmPlayer): Boolean {
        val e = engine(ctx) ?: return false
        val sid = S_VOICE.indexOf(com.mazharansari.lumi.S.ch("kokoroVoice", "af_bella")).coerceAtLeast(0)
        return runCatching {
            e.generateWithCallback(text, sid, com.mazharansari.lumi.S.ch("kokoroSpeed", "1.0").toFloatOrNull() ?: 1f) { chunk ->
                if (stopFlag || p.stopped) 0 else { p.writeFloats(chunk); 1 } }
            !stopFlag
        }.getOrDefault(false)
    }

    /** Voices in kokoro-en-v0_19, in speaker-id order. */
    val S_VOICE = listOf("af", "af_bella", "af_nicole", "af_sarah", "af_sky", "am_adam", "am_michael", "bf_emma", "bf_isabella", "bm_george", "bm_lewis")

    /** Downloads and unpacks the model once. Progress is shown through [progress] and [status]. */
    suspend fun download(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (ready(ctx)) return@withContext true
        val tmp = File(ctx.cacheDir, "kokoro.part"); val root = dir(ctx)
        try {
            progress = 0f; status = "Downloading Kokoro voice…"
            val c = URL(URL_MODEL).openConnection() as HttpURLConnection
            c.connectTimeout = 20000; c.readTimeout = 60000; c.instanceFollowRedirects = true
            if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
            val total = c.contentLengthLong.takeIf { it > 0 } ?: 103_248_205L
            c.inputStream.use { inp -> tmp.outputStream().use { out ->
                val b = ByteArray(65536); var got = 0L
                while (true) { val n = inp.read(b); if (n < 0) break; out.write(b, 0, n); got += n; progress = (got.toFloat() / total).coerceAtMost(0.999f) } } }
            progress = 2f; status = "Unpacking…"
            root.deleteRecursively(); root.mkdirs()
            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(tmp.inputStream(), 1 shl 16))).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    val f = File(root, e.name).canonicalFile
                    if (!f.path.startsWith(root.canonicalPath)) continue
                    if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { tar.copyTo(it) } }
                }
            }
            val ok = ready(ctx); status = if (ok) "Kokoro is ready (offline)" else "The download did not contain a Kokoro model"; ok
        } catch (e: Exception) { status = "Kokoro download failed: " + (e.message ?: e.javaClass.simpleName); root.deleteRecursively(); false }
        finally { tmp.delete(); progress = -1f }
    }

    fun delete(ctx: Context) { tts?.release(); tts = null; dir(ctx).deleteRecursively(); status = "" }
}
