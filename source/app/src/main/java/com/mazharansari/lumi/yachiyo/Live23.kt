package com.mazharansari.lumi.yachiyo

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Base64
import android.util.Log
import com.mazharansari.lumi.S
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** Shared audio settings for live speech. In a call, playback uses the voice-communication path so the
 *  platform echo canceller has a reference signal and the barge-in detector does not hear Axion itself. */
object Audio23 {
    @Volatile var callMode = false
    val http: OkHttpClient by lazy { OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build() }
    /** Read-aloud speed (0.75 to 2.0), applied to streamed playback. */
    val speed = MutableStateFlow(1f)
    /** Characters spoken so far and total, for the read-aloud progress bar. */
    val progress = MutableStateFlow(0f)
    @Volatile var paused = false
    private var savedMode = AudioManager.MODE_NORMAL
    private var savedSpeaker = false

    /** Enters communication mode for a call and routes to the loudspeaker when [speaker] is on. */
    @Suppress("DEPRECATION")
    fun beginCall(ctx: Context, speaker: Boolean) {
        callMode = true
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            savedMode = am.mode; savedSpeaker = am.isSpeakerphoneOn
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            route(ctx, speaker)
        }
    }

    @Suppress("DEPRECATION")
    fun route(ctx: Context, speaker: Boolean) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                if (speaker) am.availableCommunicationDevices.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { am.setCommunicationDevice(it) }
                else am.clearCommunicationDevice()
            } else am.isSpeakerphoneOn = speaker
        }
    }

    @Suppress("DEPRECATION")
    fun endCall(ctx: Context) {
        callMode = false
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else am.isSpeakerphoneOn = savedSpeaker; am.mode = savedMode }
    }
}

/** Streams 16-bit mono PCM to an AudioTrack as it arrives, publishing the lip-sync mouth per 20 ms. */
class PcmPlayer(val rate: Int) {
    private val track: AudioTrack
    @Volatile var stopped = false
    private var carry: Int = -1
    private var frames = 0L
    init {
        val usage = if (Audio23.callMode) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min * 2, rate / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        if (!Audio23.callMode) runCatching { track.playbackParams = track.playbackParams.setSpeed(Audio23.speed.value) }
        track.play()
        current = this
    }

    /** Writes raw little-endian PCM bytes; an odd trailing byte is carried to the next call. */
    fun write(bytes: ByteArray) {
        if (stopped || bytes.isEmpty()) return
        val src = if (carry >= 0) byteArrayOf(carry.toByte()) + bytes else bytes
        carry = if (src.size % 2 == 1) src.last().toInt() and 0xFF else -1
        val n = src.size / 2
        val s = ShortArray(n) { ((src[2 * it].toInt() and 0xFF) or (src[2 * it + 1].toInt() shl 8)).toShort() }
        writeShorts(s)
    }

    fun writeShorts(s: ShortArray) {
        val step = rate / 50
        var i = 0
        while (i < s.size && !stopped) {
            while (Audio23.paused && !stopped) Thread.sleep(40)
            val n = minOf(step, s.size - i)
            val piece = s.copyOfRange(i, i + n)
            track.write(piece, 0, n)
            frames += n
            com.mazharansari.lumi.CallLevels.pushOut(com.mazharansari.lumi.CallLevels.of(piece, n))
            LipSync.track(piece, 1, rate).firstOrNull()?.let { YachiyoVoice.publishMouth(it) }
            i += n
        }
    }

    fun writeFloats(f: FloatArray) = writeShorts(ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() })

    /** Waits until everything written has played (or [stop]). */
    suspend fun drain() {
        var last = -1; var same = 0
        while (!stopped && track.playbackHeadPosition.toLong() < frames) {
            val h = track.playbackHeadPosition
            if (h == last && !Audio23.paused) { if (++same > 50) break } else same = 0
            last = h; delay(20)
        }
        YachiyoVoice.publishMouth(MouthFrame.SILENT)
    }

    fun speed(v: Float) { runCatching { track.playbackParams = track.playbackParams.setSpeed(v) } }

    fun flush() { runCatching { track.pause(); track.flush(); track.play() }; frames = track.playbackHeadPosition.toLong() }

    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { track.pause(); track.flush(); track.stop() }
        runCatching { track.release() }
        if (current === this) current = null
        YachiyoVoice.publishMouth(MouthFrame.SILENT)
    }

    companion object { @Volatile var current: PcmPlayer? = null }
}

/**
 * Speech that starts while the reply is still streaming. Engine order: Higgs live WebSocket, then ElevenLabs
 * streaming per sentence, then Kokoro on device, then the phone voice. [stopAll] cuts everything (barge-in).
 */
object StreamTts {
    private const val TAG = "StreamTts"
    @Volatile private var cancelled = false
    /** Live call: the named call voices are phone-TTS presets, so cloud voices must not override the pick. */
    @Volatile var forcePhone = false
    @Volatile private var ws: WebSocket? = null
    val speaking = MutableStateFlow(false)
    var lastEngine = ""

    fun stopAll() {
        cancelled = true
        runCatching { ws?.send("{\"type\":\"cancel\"}"); ws?.close(1000, null) }
        ws = null
        PcmPlayer.current?.stop()
        Kokoro.stopFlag = true
    }

    private fun clean(t: String) = t.replace(Regex("[*_#>]"), "").replace(Regex("\\(https?://[^)]*\\)"), "")

    /** Speaks text pieces from [deltas] (closed when the reply ends). Returns true when it finished uninterrupted. */
    suspend fun speak(ctx: Context, deltas: ReceiveChannel<String>, total: Int = 0): Boolean {
        cancelled = false; Kokoro.stopFlag = false; speaking.value = true; Audio23.progress.value = 0f
        val pre = StringBuilder()
        try {
            val eng = S.ch("voiceEngine", "Auto")
            if (!forcePhone && (eng == "Auto" || eng == "Higgs") && Higgs.usable()) {
                val r = higgsLive(deltas, pre, total)
                if (r != 0 || cancelled) return r == 1 && !cancelled
                Log.w(TAG, "Higgs live failed before audio; falling back")
            }
            return sentences(ctx, deltas, pre, total) && !cancelled
        } catch (e: Exception) {
            Log.w(TAG, "stream speak failed", e); return false
        } finally {
            speaking.value = false; YachiyoVoice.publishMouth(MouthFrame.SILENT)
        }
    }

    /** 1 = spoken, 0 = failed before any audio (caller falls back with [pre]), -1 = cancelled. */
    private suspend fun higgsLive(deltas: ReceiveChannel<String>, pre: StringBuilder, total: Int): Int = withContext(Dispatchers.IO) {
        val key = Higgs.key() ?: return@withContext 0
        val player = PcmPlayer(24000)
        val done = CompletableDeferred<Boolean>()
        var gotAudio = false
        val req = Request.Builder().url("wss://api.boson.ai/v1/audio/speech/live").header("Authorization", "Bearer " + key).build()
        val sock = Audio23.http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (o.optString("type")) {
                    "audio" -> { gotAudio = true; player.write(Base64.decode(o.optString("data"), Base64.DEFAULT)) }
                    "flushed", "finish" -> done.complete(true)
                    "error" -> { Higgs.lastError = o.optString("message").ifBlank { o.optString("code") }
                        if (o.optString("code").contains("credit") || o.optString("code").contains("quota") || o.optString("code").contains("billing")) Higgs.quotaBlocked = true
                        done.complete(gotAudio) }
                }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { gotAudio = true; player.write(bytes.toByteArray()) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { done.complete(gotAudio) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { done.complete(gotAudio) }
        })
        ws = sock
        val lang = when (S.ch("higgsLang", "Auto")) { "English" -> "eng"; "Hindi" -> "hin"; "Urdu" -> "urd"; else -> null }
        val start = JSONObject().put("model", "higgs-tts-3.1").put("voice", S.ch("higgsVoice", "louise")).put("normalize", true)
        if (lang != null) start.put("language", lang)
        sock.send(JSONObject().put("type", "start").put("request", start).toString())
        lastEngine = "Higgs live"
        try {
            for (d in deltas) {
                if (cancelled) return@withContext -1
                pre.append(d)
                if (done.isCompleted && !gotAudio) { sock.cancel(); return@withContext 0 }
                sock.send(JSONObject().put("type", "text").put("text", clean(d)).toString())
                if (total > 0) Audio23.progress.value = pre.length.toFloat() / total
            }
            sock.send("{\"type\":\"flush\"}")
            val ok = withTimeoutOrNull(120_000) { while (!done.isCompleted && !cancelled) delay(30); done.await() } ?: gotAudio
            if (cancelled) return@withContext -1
            if (!ok && !gotAudio) { sock.cancel(); return@withContext 0 }
            player.drain()
            runCatching { sock.send("{\"type\":\"stop\"}"); sock.close(1000, null) }
            if (cancelled) -1 else 1
        } finally { player.stop(); if (ws === sock) ws = null }
    }

    /** Splits the stream into sentences and speaks each one as soon as it is complete. */
    private suspend fun sentences(ctx: Context, deltas: ReceiveChannel<String>, pre: StringBuilder, total: Int): Boolean {
        val buf = StringBuilder(pre)
        var spoken = 0
        suspend fun say(s: String): Boolean { val ok = sentence(ctx, s); spoken += s.length; if (total > 0) Audio23.progress.value = spoken.toFloat() / total; return ok }
        val end = Regex("(?<=[.!?\u0964\u06d4\u061f\n])\\s+")
        while (true) {
            val r = deltas.receiveCatching()
            val d = r.getOrNull()
            if (d != null) buf.append(d)
            while (true) {
                val m = end.find(buf) ?: break
                val s = buf.substring(0, m.range.first + 1); buf.delete(0, m.range.last + 1)
                if (s.isNotBlank() && !say(s)) return false
                if (cancelled) return false
            }
            if (r.isClosed) break
        }
        if (buf.isNotBlank() && !say(buf.toString())) return false
        return !cancelled
    }

    /** One sentence: ElevenLabs streaming, then Kokoro, then the phone voice (through YachiyoVoice). */
    suspend fun sentence(ctx: Context, raw: String): Boolean = withContext(Dispatchers.IO) {
        val s = clean(raw).trim(); if (s.isEmpty()) return@withContext true
        val eng = S.ch("voiceEngine", "Auto")
        if (!forcePhone && (eng == "Auto" || eng == "ElevenLabs") && Eleven.usable() && elevenStream(s)) { lastEngine = "ElevenLabs"; return@withContext !cancelled }
        if (cancelled) return@withContext false
        if (!forcePhone && (eng == "Auto" || eng == "Kokoro") && Kokoro.ready(ctx)) {
            val p = PcmPlayer(Kokoro.rate(ctx))
            try { if (Kokoro.speak(ctx, s, p)) { lastEngine = "Kokoro"; p.drain(); return@withContext !cancelled } } finally { p.stop() }
        }
        if (cancelled) return@withContext false
        lastEngine = "Phone voice"
        YachiyoVoice.speakPhone(ctx, s)
    }

    private fun elevenStream(text: String): Boolean {
        val k = Eleven.key() ?: return false
        return runCatching {
            val vid = S.ch("elevenVoice", "21m00Tcm4TlvDq8ikWAM")
            val c = URL("https://api.elevenlabs.io/v1/text-to-speech/" + vid + "/stream?output_format=pcm_24000&optimize_streaming_latency=3").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 60000
            c.setRequestProperty("xi-api-key", k); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(JSONObject().put("text", text.take(4800)).put("model_id", S.ch("elevenModel", "eleven_flash_v2_5")).toString().toByteArray()) }
            if (c.responseCode !in 200..299) { Eleven.lastError = "ElevenLabs " + c.responseCode; if (c.responseCode == 401 || c.responseCode == 429) Eleven.blocked = true; return@runCatching false }
            val p = PcmPlayer(24000)
            try {
                val b = ByteArray(4800)
                c.inputStream.use { inp -> while (!cancelled) { val n = inp.read(b); if (n < 0) break; p.write(b.copyOf(n)) } }
                kotlinx.coroutines.runBlocking { p.drain() }
            } finally { p.stop(); c.disconnect() }
            true
        }.getOrDefault(false)
    }
}

/**
 * Barge-in: while Axion speaks in a call, a voice-communication mic (with the platform echo canceller and noise
 * suppressor) runs a simple energy VAD. About a quarter second of speech above the adaptive floor calls [onSpeech].
 */
class BargeIn(private val onSpeech: () -> Unit) {
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        thread = Thread {
            val rate = 16000
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 3200)) }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { running = false; rec?.release(); return@Thread }
            val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
            val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
            try {
                rec.startRecording()
                val buf = ShortArray(320)
                var floor = 0.0; var n = 0; var hot = 0
                while (running) {
                    val r = rec.read(buf, 0, buf.size); if (r <= 0) continue
                    var sum = 0.0; for (i in 0 until r) sum += buf[i].toDouble() * buf[i]
                    val rms = sqrt(sum / r)
                    if (n < 15) { floor += rms / 15; n++; continue }          // first 300 ms: learn the floor (residual echo + room)
                    val thr = maxOf(floor * 3.2, 1100.0)
                    if (rms > thr) hot++ else { hot = maxOf(0, hot - 1); floor = floor * 0.98 + rms * 0.02 }
                    if (hot >= 12) { running = false; onSpeech() }
                }
            } catch (e: Exception) { Log.w("BargeIn", "vad", e) }
            finally { runCatching { rec.stop() }; rec.release(); aec?.release(); ns?.release() }
        }.apply { isDaemon = true; start() }
    }

    fun stop() { running = false; runCatching { thread?.join(400) }; thread = null }
}
