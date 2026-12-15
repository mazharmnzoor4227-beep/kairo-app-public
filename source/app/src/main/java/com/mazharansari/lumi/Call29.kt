package com.mazharansari.lumi

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mazharansari.lumi.yachiyo.CallLog
import com.mazharansari.lumi.yachiyo.GeminiLive
import kotlinx.coroutines.*
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/** 2.9: live audio levels for the call visual. Mic = what you say, out = what Axion plays. Both 0..1. */
object CallLevels {
    @Volatile var mic = 0f
    @Volatile var out = 0f
    @Volatile var outAt = 0L
    @Volatile var state = "listening"
    /** dBFS mapped to 0..1 (-55 dB = 0, -10 dB = 1). */
    fun of(s: ShortArray, n: Int): Float {
        if (n <= 0) return 0f
        var sum = 0.0; for (i in 0 until n) { val v = s[i].toDouble(); sum += v * v }
        val rms = sqrt(sum / n); if (rms < 1.0) return 0f
        return ((20 * log10(rms / 32768.0) + 55) / 45).toFloat().coerceIn(0f, 1f)
    }
    fun ofBytes(b: ByteArray, n: Int): Float { val c = n / 2; val s = ShortArray(c) { ((b[2 * it].toInt() and 0xFF) or (b[2 * it + 1].toInt() shl 8)).toShort() }; return of(s, c) }
    fun pushOut(v: Float) { out = v; outAt = System.currentTimeMillis() }
    fun outRecent() = System.currentTimeMillis() - outAt < 260 && out > 0.02f
    /** What the visual shows: output level while audio plays, the mic while listening, a gentle idle while thinking. */
    fun level(): Float {
        val now = System.currentTimeMillis()
        return when {
            outRecent() -> out
            state == "speaking" -> 0.30f + 0.22f * sin(now / 140.0).toFloat().absoluteValue   // phone voice: no PCM to measure
            state == "listening" -> mic
            else -> 0.12f
        }
    }
    fun reset() { mic = 0f; out = 0f; outAt = 0L; state = "listening" }
}

class CallJs(private val onEvent: (String, String) -> Unit) {
    @JavascriptInterface fun level(): Float = CallLevels.level()
    @JavascriptInterface fun event(t: String, d: String) { android.os.Handler(android.os.Looper.getMainLooper()).post { onEvent(t, d) } }
}

/**
 * The call centrepiece: voice-ring 0.2.0 (MIT, Jakub Antalik, libraries.dev) running in a transparent WebView on its 2D
 * canvas painter, driven by the live levels. If the page reports a blank canvas or an error, the renderer dies, or nothing
 * is drawn within 6 s, it switches to the native Compose ring (no WebView, no WebGL).
 */
@Composable
fun CallRing(state: CallState, size: Dp, modifier: Modifier = Modifier) {
    var native by remember { mutableStateOf(S.ch("callVisual", "Auto") == "Native") }
    var drawn by remember { mutableStateOf(false) }
    val holder = remember { arrayOfNulls<android.webkit.WebView>(1) }
    val js = when (state) { CallState.LISTENING -> "listening"; CallState.THINKING -> "processing"; CallState.SPEAKING -> "speaking" }
    LaunchedEffect(js) { CallLevels.state = when (state) { CallState.LISTENING -> "listening"; CallState.THINKING -> "thinking"; CallState.SPEAKING -> "speaking" }
        holder[0]?.evaluateJavascript("window.kairoState&&window.kairoState('" + js + "')", null) }
    LaunchedEffect(native) { if (!native) { delay(6000); if (!drawn) { Diag.log("call ring: nothing drawn in 6 s, using the native ring"); native = true } } }
    DisposableEffect(Unit) { onDispose { holder[0]?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v); v.destroy() }; holder[0] = null } }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (native) NativeCallRing(state, size)
        else androidx.compose.ui.viewinterop.AndroidView(factory = { c ->
            android.webkit.WebView(c).apply {
                setBackgroundColor(0); isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false; overScrollMode = android.webkit.WebView.OVER_SCROLL_NEVER
                settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                val assets = c.applicationContext.assets
                addJavascriptInterface(CallJs { t, d -> when (t) {
                    "drawn" -> drawn = true
                    "blank", "error" -> { Diag.log("call ring " + t + ": " + d.take(200)); if (!drawn || t == "error") native = true }
                } }, "AxionCall")
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldInterceptRequest(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                        val u = r.url
                        if (u.host != "appassets.androidplatform.net" || u.path?.startsWith("/assets/ring/") != true) return android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Blocked", emptyMap(), "".byteInputStream())
                        return runCatching { android.webkit.WebResourceResponse("text/html", "utf-8", assets.open(u.path!!.removePrefix("/assets/"))) }.getOrNull()
                    }
                    override fun onReceivedError(v: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) { if (r.isForMainFrame) native = true }
                    override fun onRenderProcessGone(v: android.webkit.WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { native = true; return true }
                    override fun onPageFinished(v: android.webkit.WebView, url: String) { v.evaluateJavascript("window.kairoState&&window.kairoState('" + CallLevels.state.let { if (it == "thinking") "processing" else it } + "')", null) }
                }
                loadUrl("https://appassets.androidplatform.net/assets/ring/index.html"); holder[0] = this
            } }, modifier = Modifier.fillMaxSize())
    }
}

/** Native fallback: the Compose port of the same ring, plus an orbit of dots while thinking. */
@Composable
fun NativeCallRing(state: CallState, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        VoiceRing(size, { CallLevels.level() }, speaking = state == CallState.SPEAKING)
        if (state == CallState.THINKING) {
            val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "cr")
            val tt = inf.animateFloat(0f, 1000f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_000_000, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
            Canvas(Modifier.size(size)) { val t = tt.value
                val c = center; val rr = this.size.minDimension * 0.44f
                for (k in 0 until 16) { val a = t * 1.6f + k * (2f * PI.toFloat() / 16f); val tw = 0.3f + 0.7f * (0.5f + 0.5f * sin(t * 4f - k * 0.7f))
                    drawCircle(Color.White.copy(alpha = 0.55f * tw), (1.4f + 1.4f * tw).dp.toPx(), c + Offset(cos(a) * rr, sin(a) * rr)) }
            }
        }
    }
}

/**
 * Speech-to-text for the voice route. Order: the phone's recognizer (Google or OEM), Android's on-device recognizer
 * (API 33+), then cloud speech with our own recorder and energy VAD: Groq Whisper, OpenAI, Mistral Voxtral, Gemini.
 */
object CallStt {
    val CLOUD = listOf("groq", "openai", "mistral", "gemini")
    fun cloud(): List<String> = CLOUD.filter { Vault.keys(it).isNotEmpty() }
    fun systemOk(ctx: Context) = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)
    fun onDeviceOk(ctx: Context) = Build.VERSION.SDK_INT >= 33 && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)
    fun errName(e: Int) = when (e) { 1 -> "network timeout"; 2 -> "network"; 3 -> "audio"; 4 -> "server"; 5 -> "client"; 6 -> "no speech"; 7 -> "no match"; 8 -> "busy"; 9 -> "no permission for the recognizer app"
        10 -> "too many requests"; 11 -> "server disconnected"; 12 -> "language not supported"; 13 -> "language unavailable"; 14 -> "cannot check support"; else -> "error $e" }

    /** One utterance with the system or on-device recognizer. Returns text ("" = heard nothing) or throws with the error code. */
    suspend fun system(ctx: Context, onDevice: Boolean): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val sr = if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
            var partial = ""; var done = false
            fun end(r: Result<String>) { if (done) return; done = true; CallLevels.mic = 0f; runCatching { sr.destroy() }; if (cont.isActive) cont.resumeWith(r) }
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) { CallLevels.mic = ((rms + 2f) / 12f).coerceIn(0f, 1f) }
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { CallLevels.mic = 0f }
                override fun onError(e: Int) { if (e == 6 || e == 7) end(Result.success(partial)) else end(Result.failure(SttError(e))) }
                override fun onResults(b: Bundle?) { end(Result.success(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: partial)) }
                override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) partial = it } }
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            val lang = S.ch("dictLang", "Auto")
            runCatching { sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
                .apply { if (lang != "Auto") putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang.startsWith("Urdu")) "ur-PK" else if (lang.startsWith("Hindi")) "hi-IN" else "en-GB") }) }
                .onFailure { end(Result.failure(SttError(5))) }
            cont.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { sr.cancel(); sr.destroy() } } }
        }
    }
    class SttError(val code: Int) : Exception("speech recognizer: " + errName(code))

    /** Records one utterance: waits up to waitMs for speech, ends after 0.8 s of silence or 20 s. Null = nothing said. */
    @SuppressLint("MissingPermission")
    fun record(waitMs: Long, alive: () -> Boolean): ShortArray? {
        val rate = 16000; val frame = 320
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); error("the microphone is unavailable") }
        val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val all = ArrayList<Short>(rate * 6); val pre = ArrayDeque<ShortArray>()
        try {
            rec.startRecording()
            val buf = ShortArray(frame); var floor = 0.0; var frames = 0; var hot = 0; var talking = false; var quiet = 0; var spoke = 0
            val t0 = System.currentTimeMillis()
            while (alive()) {
                val n = rec.read(buf, 0, frame); if (n <= 0) continue
                frames++
                var s = 0.0; for (i in 0 until n) s += buf[i].toDouble() * buf[i]; val rms = sqrt(s / n)
                CallLevels.mic = CallLevels.of(buf, n)
                if (frames <= 15) { floor = if (frames == 1) rms else floor * 0.8 + rms * 0.2; continue }
                val th = maxOf(floor * 3.0, 700.0)
                if (!talking) {
                    pre.addLast(buf.copyOf(n)); if (pre.size > 15) pre.removeFirst()
                    if (rms > th) hot++ else { hot = 0; floor = floor * 0.97 + rms * 0.03 }
                    if (hot >= 3) { talking = true; pre.forEach { a -> a.forEach { all.add(it) } }; pre.clear() }
                    else if (System.currentTimeMillis() - t0 > waitMs) return null
                } else {
                    for (i in 0 until n) all.add(buf[i]); spoke++
                    if (rms < th * 0.7) quiet++ else quiet = 0
                    if ((quiet >= 40 && spoke > 15) || all.size > rate * 20) break
                }
            }
            return if (all.size > rate / 3) ShortArray(all.size) { all[it] } else null
        } finally { CallLevels.mic = 0f; runCatching { rec.stop() }; rec.release(); aec?.release(); ns?.release() }
    }

    fun wav(pcm: ShortArray, rate: Int = 16000): ByteArray {
        val data = ByteArray(pcm.size * 2); pcm.forEachIndexed { i, v -> data[2 * i] = (v.toInt() and 0xFF).toByte(); data[2 * i + 1] = (v.toInt() shr 8).toByte() }
        val o = ByteArrayOutputStream()
        fun i32(v: Int) { o.write(v and 0xFF); o.write(v shr 8 and 0xFF); o.write(v shr 16 and 0xFF); o.write(v shr 24 and 0xFF) }
        fun i16(v: Int) { o.write(v and 0xFF); o.write(v shr 8 and 0xFF) }
        o.write("RIFF".toByteArray()); i32(36 + data.size); o.write("WAVEfmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
        o.write("data".toByteArray()); i32(data.size); o.write(data); return o.toByteArray()
    }

    private fun multipart(url: String, key: String, model: String, wav: ByteArray): String {
        val b = "----kairo" + System.nanoTime()
        val c = URL(url).openConnection() as HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 45000
        c.setRequestProperty("Authorization", "Bearer " + key); c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b)
        c.outputStream.use { o ->
            fun field(n: String, v: String) = o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + n + "\"\r\n\r\n" + v + "\r\n").toByteArray())
            field("model", model); field("response_format", "json")
            o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n").toByteArray()); o.write(wav)
            o.write(("\r\n--" + b + "--\r\n").toByteArray())
        }
        val txt = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (c.responseCode !in 200..299) error("HTTP " + c.responseCode + " " + txt.take(140))
        return JSONObject(txt).optString("text").trim()
    }

    private fun gemini(key: String, wav: ByteArray): String {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
            .put(JSONObject().put("text", "Transcribe this speech exactly, in the language spoken. Reply with only the transcript. If there is no speech, reply with nothing."))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", Base64.encodeToString(wav, Base64.NO_WRAP)))))))
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/" + (Llm.DEFAULTS["gemini"] ?: "gemini-2.5-flash") + ":generateContent?key=" + key).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 45000; c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val txt = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (c.responseCode !in 200..299) error("HTTP " + c.responseCode + " " + txt.take(140))
        val parts = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
    }

    /** Transcribes a WAV with the first cloud provider that answers. Returns text to provider. */
    fun transcribe(wav: ByteArray, only: String? = null): Pair<String, String> {
        var last: Throwable? = null
        for (p in (only?.let { listOf(it) } ?: cloud())) for (k in Vault.keys(p)) {
            try {
                val t = when (p) {
                    "groq" -> multipart("https://api.groq.com/openai/v1/audio/transcriptions", k, "whisper-large-v3-turbo", wav)
                    "openai" -> multipart("https://api.openai.com/v1/audio/transcriptions", k, "gpt-4o-mini-transcribe", wav)
                    "mistral" -> multipart("https://api.mistral.ai/v1/audio/transcriptions", k, "voxtral-mini-latest", wav)
                    else -> gemini(k, wav)
                }
                return t to p
            } catch (e: Exception) { last = e; CallLog.add("cloud speech " + p + " failed: " + e.message) }
        }
        throw last ?: IllegalStateException("no cloud speech key (add a free Groq key)")
    }
}

/** Diagnostics: runs every stage of the call pipeline and reports pass or fail. */
object CallTest {
    var running by mutableStateOf(false)
    val log = LiveLog()
    private fun ok(t: String) = log.add("ok", "PASS  " + t)
    private fun bad(t: String) = log.add("err", "FAIL  " + t)
    private fun info(t: String) = log.add("info", t)

    @SuppressLint("MissingPermission")
    suspend fun run(ctx: Context) {
        if (running) return; running = true; log.lines.clear()
        try { withContext(Dispatchers.IO) {
            // 1. microphone
            if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) bad("Microphone: permission not granted")
            else runCatching {
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val r = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
                if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); error("recorder did not initialize (another app may hold the mic)") }
                r.startRecording(); val buf = ShortArray(320); var peak = 0f; var got = 0
                val end = System.currentTimeMillis() + 1500
                while (System.currentTimeMillis() < end) { val n = r.read(buf, 0, 320); if (n > 0) { got += n; peak = max(peak, CallLevels.of(buf, n)) } }
                r.stop(); r.release()
                if (got == 0) error("no audio samples") else ok("Microphone: " + got + " samples in 1.5 s, peak level " + "%.2f".format(peak) + ", echo canceller " + (if (AcousticEchoCanceler.isAvailable()) "available" else "not available"))
            }.onFailure { bad("Microphone: " + it.message) }
            // 2. keys and route
            info("Keys seen: " + CallRoute.seen())
            val route = CallRoute.pick(); if (route == "none") bad("Route: no AI key, the call cannot start") else ok("Route: " + (if (route == "gemini") "Gemini Live" else "voice route (speech, chat model, voice)"))
            // 3. Gemini Live
            val gk = Vault.keys("gemini")
            if (gk.isEmpty()) info("Gemini Live: skipped (no Gemini key)") else runCatching {
                val models = runCatching {
                    val c = URL(GeminiLive.MODELS_URL + gk.first()).openConnection() as HttpURLConnection; c.connectTimeout = 12000; c.readTimeout = 15000
                    if (c.responseCode != 200) error("model list HTTP " + c.responseCode)
                    val a = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("models") ?: JSONArray()
                    (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optJSONArray("supportedGenerationMethods")?.toString()?.contains("bidiGenerateContent") == true }.map { it.optString("name").removePrefix("models/") }
                }.getOrElse { bad("Gemini models: " + it.message); emptyList() }
                if (models.isNotEmpty()) info("Gemini Live models for this key: " + models.filter { it.contains("live") || it.contains("native-audio") }.joinToString().ifBlank { models.take(4).joinToString() })
                val pick = (S.ch("geminiLiveModel", "").ifBlank { null }?.let { listOf(it) } ?: emptyList()) + GeminiLive.DOC_MODELS.filter { models.isEmpty() || it in models } + models.filter { it.contains("live") || it.contains("native-audio") }
                var passed = false
                for (m in pick.distinct().take(3)) {
                    val res = CompletableDeferred<String>()
                    val t0 = System.currentTimeMillis()
                    val ws = GeminiLive.http.newWebSocket(Request.Builder().url(GeminiLive.WS_URL + gk.first()).build(), object : WebSocketListener() {
                        override fun onOpen(w: WebSocket, r: Response) { w.send(GeminiLive.setupJson(m, "", "Kore").toString()) }
                        override fun onMessage(w: WebSocket, text: String) { if (text.contains("setupComplete")) res.complete("ok") else if (text.contains("\"error\"")) res.complete(text.take(160)) }
                        override fun onMessage(w: WebSocket, bytes: okio.ByteString) { val s = bytes.utf8(); if (s.contains("setupComplete")) res.complete("ok") }
                        override fun onClosing(w: WebSocket, code: Int, reason: String) { res.complete("closed " + code + " " + reason.take(140)) }
                        override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { res.complete("failed " + (r?.code ?: "") + " " + (t.message ?: "")) }
                    })
                    val r = withTimeoutOrNull(12000) { res.await() } ?: "setup timed out after 12 s"
                    runCatching { ws.close(1000, null) }
                    if (r == "ok") { ok("Gemini Live: " + m + " connected (setupComplete in " + (System.currentTimeMillis() - t0) + " ms)"); passed = true; break }
                    else bad("Gemini Live " + m + ": " + r)
                }
                if (!passed && pick.isEmpty()) bad("Gemini Live: no live model for this key")
            }.onFailure { bad("Gemini Live: " + it.message) }
            // 4. speech recognizers
            val sys = CallStt.systemOk(ctx); val od = CallStt.onDeviceOk(ctx)
            val comp = runCatching { android.provider.Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service") }.getOrNull().orEmpty()
            if (sys) ok("Phone speech recognizer: available" + (if (comp.isNotBlank()) " (" + comp.substringBefore('/') + ")" else "")) else bad("Phone speech recognizer: not available on this phone")
            info("On-device recognizer (Android 13+): " + (if (od) "available" else "not available"))
            if (sys) runCatching {
                val heard = withContext(Dispatchers.Main) { withTimeoutOrNull(9000) { CallStt.system(ctx, false) } }
                ok("Phone recognizer started and returned" + (if (heard.isNullOrBlank()) " (no speech, that is fine in a test)" else ": \"" + heard.take(60) + "\""))
            }.onFailure { bad("Phone recognizer: " + it.message + " - calls will switch to cloud speech") }
            // 5. cloud speech round trip with a phone-voice sample
            val clouds = CallStt.cloud()
            if (clouds.isEmpty()) info("Cloud speech: no Groq, OpenAI, Mistral or Gemini key" + (if (!sys) " - add a free Groq key so calls can hear you" else ""))
            else {
                val sample = synth(ctx, "Testing the call pipeline, one two three.")
                val wav = sample ?: CallStt.wav(ShortArray(16000) { (sin(it * 2 * PI * 300 / 16000) * 3000).toInt().toShort() })
                for (p in clouds) runCatching { val t0 = System.currentTimeMillis(); val (txt, _) = CallStt.transcribe(wav, p)
                    ok("Cloud speech " + p + ": \"" + txt.take(60) + "\" in " + (System.currentTimeMillis() - t0) + " ms" + (if (sample == null) " (tone sample)" else "")) }
                    .onFailure { bad("Cloud speech " + p + ": " + it.message) }
            }
            // 6. chat model first token
            val cands = Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.general, "voice chat", false, ToolFix29.Route.CHAT).ifEmpty { Llm.connected().map { p -> p + ":" + (Llm.DEFAULTS[p] ?: "") }.filterNot { it.endsWith(":") } }
            if (cands.isEmpty()) bad("Chat model: none connected")
            else for (sel in cands.take(3)) { val t0 = System.currentTimeMillis(); var first = 0L
                val r = runCatching { Llm.stream(sel.substringBefore(":"), sel.substringAfter(":"), "Reply with one short sentence.", listOf("user" to "Say hello.")) { if (first == 0L) first = System.currentTimeMillis() - t0 } }
                if (r.isSuccess && r.getOrNull().orEmpty().isNotBlank()) { ok("Chat model " + sel + ": first token " + first + " ms, total " + (System.currentTimeMillis() - t0) + " ms"); break }
                else bad("Chat model " + sel + ": " + (r.exceptionOrNull()?.message ?: "empty reply")) }
            // 7. voices
            info("Voices: Boson AI " + (if (com.mazharansari.lumi.yachiyo.Higgs.usable()) "ready" else "no key") + ", ElevenLabs " + (if (com.mazharansari.lumi.yachiyo.Eleven.usable()) "ready" else "no key"))
            val tts = phoneTts(ctx); if (tts.first) ok("Phone voice: " + tts.second) else bad("Phone voice: " + tts.second)
            // 8. playback
            runCatching {
                val rate = 24000; val n = rate / 4; val s = ShortArray(n) { (sin(it * 2 * PI * 440 / rate) * 1800 * (1 - it.toDouble() / n)).toInt().toShort() }
                val tr = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STREAM).build()
                tr.play(); val w = tr.write(s, 0, n); delay(350); tr.stop(); tr.release()
                if (w > 0) ok("Playback: 24 kHz audio played (" + w + " samples, a short beep)") else error("write returned " + w)
            }.onFailure { bad("Playback: " + it.message) }
            info("Done. Share the call log from the call menu if something still fails.")
        } } finally { running = false }
    }

    private suspend fun phoneTts(ctx: Context): Pair<Boolean, String> = withContext(Dispatchers.Main) {
        val d = CompletableDeferred<Int>(); var t: android.speech.tts.TextToSpeech? = null
        t = android.speech.tts.TextToSpeech(ctx) { d.complete(it) }
        val st = withTimeoutOrNull(6000) { d.await() } ?: -99
        val eng = runCatching { t.engines.joinToString { it.label } }.getOrDefault("")
        runCatching { t.shutdown() }
        (st == android.speech.tts.TextToSpeech.SUCCESS) to (if (st == 0) "ready (" + eng.ifBlank { "default engine" } + ")" else if (st == -99) "engine did not answer" else "init failed ($st)")
    }

    /** Speaks a phrase into a WAV with the phone's TTS so cloud speech can be tested without talking. */
    private suspend fun synth(ctx: Context, text: String): ByteArray? = withContext(Dispatchers.Main) {
        val d = CompletableDeferred<Int>(); var t: android.speech.tts.TextToSpeech? = null
        t = android.speech.tts.TextToSpeech(ctx) { d.complete(it) }
        if ((withTimeoutOrNull(6000) { d.await() } ?: -1) != 0) { runCatching { t.shutdown() }; return@withContext null }
        val f = File(ctx.cacheDir, "calltest.wav"); f.delete()
        val done = CompletableDeferred<Boolean>()
        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.complete(true) }
            @Deprecated("") override fun onError(id: String?) { done.complete(false) }
        })
        t.synthesizeToFile(text, Bundle(), f, "ct")
        val okk = withTimeoutOrNull(10000) { done.await() } ?: false
        runCatching { t.shutdown() }
        if (okk && f.length() > 1000) f.readBytes() else null
    }
}
