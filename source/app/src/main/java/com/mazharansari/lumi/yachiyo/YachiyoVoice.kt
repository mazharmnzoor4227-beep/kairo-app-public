package com.mazharansari.lumi.yachiyo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.mazharansari.lumi.Toasts
import com.mazharansari.lumi.Vault
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Yachiyo's voice. Message read-aloud ([speak], and the streaming path through [speakPhone] outside a call)
 * uses natural neural voices ONLY, in this order: Gemini TTS (the user's Gemini key; Urdu/Hindi/English),
 * Kokoro local (English, when downloaded), Higgs, ElevenLabs. If none is available it shows a toast instead
 * of ever playing Android's robotic system TextToSpeech (Workstream 3B).
 *
 * The ONE exception is the Antigravity-account live call (Mazhar's order, v2.9.51): that route has no API key
 * and its 9 named voice chips are phone-TTS voice/pitch/rate presets, so inside a call [speakPhone] tries the
 * natural chain first when a Gemini key exists and otherwise keeps the minimal phone TTS for that call route
 * only, so the call never goes silent. [stop] cuts playback at once (barge-in); the avatar gets a real vowel
 * lip-sync track ([mouth], 50 fps) from the rendered WAV while it plays.
 */
object YachiyoVoice {
    private const val TAG = "YachiyoVoice"
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private val waits = HashMap<String, CompletableDeferred<Boolean>>()

    private val _mouth = MutableStateFlow(MouthFrame.SILENT)
    val mouth: StateFlow<MouthFrame> = _mouth.asStateFlow()
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    /** The realtime call's player publishes its lip-sync here too, so every avatar follows one source. */
    fun publishMouth(f: MouthFrame) { _mouth.value = f }

    @Volatile private var track: AudioTrack? = null
    @Volatile private var cancelled = false

    private suspend fun engine(context: Context): TextToSpeech? {
        tts?.let { if (ready?.await() == true) return it }
        val d = CompletableDeferred<Boolean>()
        ready = d
        withContext(Dispatchers.Main) {
            tts = TextToSpeech(context.applicationContext) { status -> d.complete(status == TextToSpeech.SUCCESS) }
        }
        val ok = withTimeoutOrNull(8000) { d.await() } ?: false
        if (!ok) return null
        tts!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { synchronized(waits) { waits.remove(id) }?.complete(true) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) { synchronized(waits) { waits.remove(id) }?.complete(false) }
            override fun onError(id: String, errorCode: Int) { synchronized(waits) { waits.remove(id) }?.complete(false) }
        })
        return tts
    }

    /** Picks a voice for [tag] (BCP-47): Urdu → Hindi → device language. */
    fun chooseLocale(engine: TextToSpeech, tag: String?): Locale {
        val wanted = tag?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
        val chain = buildList {
            add(wanted)
            if (wanted.language == "ur") { add(Locale("ur", "IN")); add(Locale("hi", "IN")) }
            add(Locale.getDefault())
            add(Locale.US)
        }
        return chain.firstOrNull { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: Locale.US
    }

    /**
     * Speaks [text] and returns when it ended: true when it played to the end, false when [stop] cut it or the
     * engine failed.
     */
    suspend fun speak(context: Context, text: String, languageTag: String?): Boolean {
        val plain = text.replace(Regex("[*_`#>\\[\\]]"), "").replace(Regex("\\(https?://[^)]*\\)"), "").trim()
        if (plain.isEmpty()) return true
        cancelled = false
        _speaking.value = true
        try {
            for (chunk in chunks(plain, 1200)) {
                if (cancelled || !coroutineContext.isActive) return false
                if (!naturalSpeak(context, chunk)) {
                    if (!cancelled) noVoiceToast()
                    return false
                }
            }
            return !cancelled
        } catch (e: Exception) {
            Log.w(TAG, "speak failed", e)
            return false
        } finally {
            _speaking.value = false
            _mouth.value = MouthFrame.SILENT
        }
    }

    /**
     * Streaming-path sentence voice (called by StreamTts.sentence, which has already tried ElevenLabs and
     * Kokoro outside a call). Name kept for that caller; the behaviour is no longer "phone voice":
     *  - Outside a call (message read-aloud): Gemini TTS, then Higgs, then the no-voice toast. Android
     *    TextToSpeech is never used.
     *  - Inside a call (Antigravity-account / classic route): the natural chain first when a Gemini key
     *    exists; otherwise the minimal phone TTS below, ONLY for this account call route, because its
     *    9 voice chips are phone-TTS presets and the call must not break or go silent without a key.
     */
    suspend fun speakPhone(context: Context, text: String): Boolean {
        cancelled = false
        if (!Audio23.callMode) {
            val ok = geminiSpeak(context, text) || higgsSpeak(context, text)
            if (!ok && !cancelled) noVoiceToast()
            return ok
        }
        if (Vault.key("gemini") != null && geminiSpeak(context, text)) return true
        if (cancelled) return false
        return phoneCallSpeak(context, text)
    }

    /** One chunk through the natural chain: Gemini TTS -> Kokoro (English) -> Higgs -> ElevenLabs. */
    private suspend fun naturalSpeak(context: Context, chunk: String): Boolean {
        val eng = com.mazharansari.lumi.S.ch("voiceEngine", "Auto")
        // "Phone" is a legacy Settings choice: read-aloud never uses Android TTS, so it behaves as Auto here.
        if ((eng == "Auto" || eng == "Gemini" || eng == "Phone") && geminiSpeak(context, chunk)) return true
        if (cancelled) return false
        if ((eng == "Auto" || eng == "Kokoro" || eng == "Phone") && Kokoro.ready(context) && Higgs.detectLang(chunk) == "en") {
            val p = withContext(Dispatchers.IO) { PcmPlayer(Kokoro.rate(context)) }
            val ok = try { withContext(Dispatchers.IO) { Kokoro.speak(context, chunk, p) }.also { if (it) p.drain() } } finally { p.stop() }
            if (ok) return true
        }
        if (cancelled) return false
        if ((eng == "Auto" || eng == "Higgs" || eng == "Phone") && higgsSpeak(context, chunk)) return true
        if (cancelled) return false
        if ((eng == "Auto" || eng == "ElevenLabs" || eng == "Phone") && Eleven.usable()) {
            val ef = File(context.cacheDir, "eleven_tts.wav")
            val ok = withContext(Dispatchers.IO) { Eleven.synth(chunk, ef) }
            if (!cancelled && ok && play(ef)) return true
        }
        return false
    }

    private suspend fun higgsSpeak(context: Context, chunk: String): Boolean {
        if (!Higgs.usable()) return false
        val hf = File(context.cacheDir, "higgs_tts.wav")
        val ok = withContext(Dispatchers.IO) { Higgs.synth(chunk, hf) }
        return !cancelled && ok && play(hf)
    }

    @Volatile private var lastNoVoiceToast = 0L
    private suspend fun noVoiceToast() {
        val now = System.currentTimeMillis()
        if (now - lastNoVoiceToast < 30_000) return
        lastNoVoiceToast = now
        withContext(Dispatchers.Main) { Toasts.show("Download Kokoro local voice or add a Gemini key for natural voice") }
    }

    /**
     * Gemini TTS: gemini-2.5-flash-preview-tts via generateContent with AUDIO modality and a prebuilt voice
     * (the same voice picked for Gemini Live calls). Speaks natural Urdu, Hindi and English. Tries each saved
     * Gemini key, so one key at quota does not silence read-aloud. Returns false when no key works.
     */
    private suspend fun geminiSpeak(context: Context, text: String): Boolean {
        val keys = Vault.keys("gemini")
        if (keys.isEmpty()) return false
        val voice = com.mazharansari.lumi.S.ch("geminiVoice", "Kore").takeIf { it in GeminiLive.VOICES } ?: "Kore"
        val file = File(context.cacheDir, "gemini_tts.wav")
        for (key in keys) {
            if (cancelled) return false
            val ok = withContext(Dispatchers.IO) { geminiSynth(key, text, voice, file) }
            if (ok && !cancelled && play(file)) return true
            if (cancelled) return false
        }
        return false
    }

    private fun geminiSynth(key: String, text: String, voice: String, out: File): Boolean = runCatching {
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=" + key)
            .openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 60000
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text.take(2000))))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode !in 200..299) {
            Log.w(TAG, "Gemini TTS HTTP " + c.responseCode)
            c.disconnect(); return@runCatching false
        }
        val resp = JSONObject(c.inputStream.bufferedReader().readText()); c.disconnect()
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: return@runCatching false
        var pcm: ByteArray? = null
        for (i in 0 until parts.length()) {
            val d = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            if (d.optString("mimeType").startsWith("audio")) { pcm = Base64.decode(d.optString("data"), Base64.DEFAULT); break }
        }
        val data = pcm ?: return@runCatching false
        if (data.size < 200) return@runCatching false
        // Gemini TTS returns raw 24 kHz mono 16-bit PCM; wrap it as WAV for playback + lip-sync.
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(24000).putInt(48000).putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size)
        out.outputStream().use { it.write(h.array()); it.write(data) }
        true
    }.getOrDefault(false)

    /**
     * Minimal Android TextToSpeech, kept ONLY for the Antigravity-account live call route (see class doc):
     * no API key on that route and the 9 call voice chips are phone-TTS presets. Never used for read-aloud.
     */
    private suspend fun phoneCallSpeak(context: Context, text: String): Boolean {
        val engine = engine(context) ?: return false
        val locale = chooseLocale(engine, Higgs.detectLang(text))
        engine.language = locale
        // Named call voice + speed, applied to the real phone TTS voice/pitch/rate.
        val used = com.mazharansari.lumi.CallVoices.apply(engine, locale)
        com.mazharansari.lumi.yachiyo.CallLog.add("call voice: " + used)
        val file = File(context.cacheDir, "yachiyo_tts_s.wav")
        val id = "s" + System.nanoTime()
        val done = CompletableDeferred<Boolean>()
        synchronized(waits) { waits[id] = done }
        val r = engine.synthesizeToFile(text, Bundle(), file, id)
        val ok = r == TextToSpeech.SUCCESS && (withTimeoutOrNull(30_000) { done.await() } ?: false)
        if (cancelled) return false
        return if (ok && play(file)) true else speakDirect(engine, text)
    }

    fun stop() {
        StreamTts.stopAll()
        Audio23.paused = false
        cancelled = true
        runCatching { track?.pause(); track?.flush() }
        runCatching { tts?.stop() }
        synchronized(waits) { waits.values.forEach { it.complete(false) }; waits.clear() }
        _mouth.value = MouthFrame.SILENT
    }

    private suspend fun speakDirect(engine: TextToSpeech, chunk: String): Boolean {
        val id = "d" + System.nanoTime()
        val done = CompletableDeferred<Boolean>()
        synchronized(waits) { waits[id] = done }
        engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, id)
        var t = 0
        while (!done.isCompleted && !cancelled) {
            // A pseudo-vowel mouth: a syllable-rate open/close.
            val lv = (0.45 + 0.4 * kotlin.math.sin(t * 0.9)).toFloat().coerceIn(0f, 1f)
            _mouth.value = MouthFrame(lv, 0.5f, 0.1f, 0.1f, 0.2f, 0.1f)
            t++
            delay(40)
        }
        return done.await() && !cancelled
    }

    private suspend fun play(file: File): Boolean = withContext(Dispatchers.IO) {
        val wav = Wav.read(file) ?: return@withContext false
        val frames = LipSync.track(wav.samples, wav.channels, wav.sampleRate)
        val chMask = if (wav.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(wav.sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(if (Audio23.callMode) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(wav.sampleRate).setChannelMask(chMask).build())
            .setBufferSizeInBytes(maxOf(minBuf * 4, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        try {
            t.play()
            val total = wav.samples.size / wav.channels
            val step = wav.sampleRate / 50 * wav.channels
            var written = 0
            while (written < wav.samples.size && !cancelled) {
                while (Audio23.paused && !cancelled) delay(40)
                val n = minOf(step * 2, wav.samples.size - written)
                t.write(wav.samples, written, n)
                written += n
                val head = t.playbackHeadPosition
                _mouth.value = frames.getOrElse(head * 50 / wav.sampleRate) { MouthFrame.SILENT }
            }
            while (!cancelled && t.playbackHeadPosition < total) {
                _mouth.value = frames.getOrElse(t.playbackHeadPosition * 50 / wav.sampleRate) { MouthFrame.SILENT }
                delay(20)
            }
            !cancelled
        } finally {
            runCatching { t.stop() }
            t.release()
            track = null
            _mouth.value = MouthFrame.SILENT
        }
    }

    /** Splits at sentence ends (Latin, Hindi danda, Urdu full stop) so each piece stays under [max]. */
    fun chunks(text: String, max: Int): List<String> {
        val parts = text.split(Regex("(?<=[.!?\u0964\u0965\u06d4\u061f\n])\\s+")).filter { it.isNotBlank() }
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (p in parts) {
            if (cur.length + p.length + 1 > max && cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
            if (p.length > max) p.chunked(max).forEach { out.add(it) } else { if (cur.isNotEmpty()) cur.append(' '); cur.append(p) }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}

/** A 16-bit PCM WAV file. */
class Wav(val samples: ShortArray, val channels: Int, val sampleRate: Int) {
    companion object {
        fun read(file: File): Wav? = runCatching { parse(file.readBytes()) }.getOrNull()

        fun parse(bytes: ByteArray): Wav? {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
            var pos = 12
            var channels = 1
            var rate = 22050
            var bits = 16
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                var len = b.getInt(pos + 4)
                if (len < 0 || pos + 8 + len > bytes.size) len = bytes.size - pos - 8
                if (id == "fmt ") {
                    channels = b.getShort(pos + 10).toInt()
                    rate = b.getInt(pos + 12)
                    bits = b.getShort(pos + 22).toInt()
                } else if (id == "data") {
                    if (bits != 16) return null
                    val n = len / 2
                    val s = ShortArray(n)
                    b.position(pos + 8)
                    val sb = b.asShortBuffer()
                    sb.get(s, 0, minOf(n, sb.remaining()))
                    return Wav(s, channels.coerceIn(1, 2), rate)
                }
                pos += 8 + len + (len and 1)
            }
            return null
        }
    }
}
