package com.mazharansari.lumi.yachiyo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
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
 * Yachiyo's voice: the system text-to-speech rendered to a WAV first, so the avatar gets a real vowel lip-sync
 * track ([mouth], 50 fps) while it plays. [stop] cuts it at once (barge-in). Urdu falls back to Hindi, then to the
 * device language, when the engine has no Urdu voice.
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
            for (chunk in chunks(plain, 1500)) {
                if (cancelled || !coroutineContext.isActive) return false
                val eng = com.mazharansari.lumi.S.ch("voiceEngine", "Auto")
                if ((eng == "Auto" || eng == "Higgs") && Higgs.usable()) {
                    val hf = File(context.cacheDir, "higgs_tts.wav")
                    val ok = withContext(Dispatchers.IO) { Higgs.synth(chunk, hf) }
                    if (cancelled) return false
                    if (ok && play(hf)) continue
                }
                if ((eng == "Auto" || eng == "ElevenLabs") && Eleven.usable()) {
                    val ef = File(context.cacheDir, "eleven_tts.wav")
                    val ok = withContext(Dispatchers.IO) { Eleven.synth(chunk, ef) }
                    if (cancelled) return false
                    if (ok && play(ef)) continue
                }
                if ((eng == "Auto" || eng == "Kokoro") && Kokoro.ready(context) && Higgs.detectLang(chunk) == "en") {
                    val p = withContext(Dispatchers.IO) { PcmPlayer(Kokoro.rate(context)) }
                    val ok = try { withContext(Dispatchers.IO) { Kokoro.speak(context, chunk, p) }.also { if (it) p.drain() } } finally { p.stop() }
                    if (cancelled) return false
                    if (ok) continue
                }
                val engine = engine(context) ?: return false
                engine.language = chooseLocale(engine, languageTag ?: Higgs.detectLang(chunk))
                val file = File(context.cacheDir, "yachiyo_tts.wav")
                val id = "y" + System.nanoTime()
                val done = CompletableDeferred<Boolean>()
                synchronized(waits) { waits[id] = done }
                val r = engine.synthesizeToFile(chunk, Bundle(), file, id)
                val synthOk = r == TextToSpeech.SUCCESS && (withTimeoutOrNull(30_000) { done.await() } ?: false)
                if (cancelled) return false
                if (!synthOk || !play(file)) {
                    // Some engines refuse synthesizeToFile: speak directly with a level-only mouth.
                    if (!speakDirect(engine, chunk)) return false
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

    /** Phone voice only (used by the streaming path after the cloud engines and Kokoro were tried). */
    suspend fun speakPhone(context: Context, text: String): Boolean {
        cancelled = false
        val engine = engine(context) ?: return false
        engine.language = chooseLocale(engine, Higgs.detectLang(text))
        if (!Audio23.callMode) engine.setSpeechRate(Audio23.speed.value)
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
