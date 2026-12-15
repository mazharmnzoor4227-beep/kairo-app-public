package com.mazharansari.lumi

import android.content.Context
import com.mazharansari.lumi.yachiyo.BargeIn
import com.mazharansari.lumi.yachiyo.CallLog
import com.mazharansari.lumi.yachiyo.StreamTts
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/**
 * 2.8 voice route used when Gemini Live is not available: on-device speech recognition, any connected chat model
 * (streamed), and streaming speech (Boson AI Higgs live, then ElevenLabs, then the on-device voices). The speaker can
 * interrupt (barge-in). Events: listening, you, thinking, reply, speaking, error.
 */
/**
 * The nine named call voices (same names as Antigravity CLI /voice). On Axion's account route these are
 * REAL phone-TTS presets, not labels: each picks a different installed TTS voice where the phone has
 * several for the language, and always applies its own pitch + rate, so every name sounds different.
 */
object CallVoices {
    data class Preset(val name: String, val pitch: Float, val rate: Float, val slot: Int)
    val all = listOf(
        Preset("Fola", 1.15f, 1.00f, 0), Preset("Gero", 0.80f, 0.95f, 1), Preset("Lora", 1.30f, 1.02f, 2),
        Preset("Arlo", 0.90f, 1.05f, 3), Preset("Tari", 1.05f, 0.92f, 4), Preset("Cleo", 1.45f, 1.08f, 5),
        Preset("Finn", 0.70f, 1.10f, 6), Preset("Neno", 1.00f, 1.15f, 7), Preset("Olin", 0.85f, 0.88f, 8))
    fun current(): Preset = all.firstOrNull { it.name == S.ch("callVoice", "Fola") } ?: all[0]
    fun speed(): Float = (S.ch("callSpeed", "1").toFloatOrNull() ?: 1f).coerceIn(0.75f, 2f)
    /** Applies the selected voice + speed to the phone TTS engine for [locale]. Returns what was used. */
    fun apply(engine: android.speech.tts.TextToSpeech, locale: java.util.Locale): String {
        val p = current()
        val voices = runCatching { engine.voices?.toList() }.getOrNull().orEmpty()
        val sameLang = voices.filter { it.locale?.language == locale.language }.sortedBy { it.name }
        val pool = sameLang.ifEmpty { voices.sortedBy { it.name } }
        val picked = if (pool.isEmpty()) null else pool[p.slot % pool.size]
        if (picked != null) runCatching { engine.voice = picked }
        runCatching { engine.setPitch(p.pitch) }
        runCatching { engine.setSpeechRate((speed() * p.rate).coerceIn(0.5f, 2.5f)) }
        return p.name + " (phone voice" + (picked?.let { " " + it.name } ?: "") + ", pitch " + p.pitch + ", speed " + speed() + "x)"
    }
}

class ClassicCall(private val ctx: Context, private val persona: String, private val forceAntigravity: Boolean = false, private val onEvent: (String, String) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val hist = ArrayList<Pair<String, Any>>()
    @Volatile var muted = false
    private var speech: Speech? = null
    private var barge: BargeIn? = null

    fun start() { StreamTts.forcePhone = true; scope.launch { runCatching { loop() }.onFailure { if (it !is CancellationException) { CallLog.add("voice route stopped: " + it.message); onEvent("error", it.message ?: "Voice stopped") } } } }
    fun stop() { scope.cancel(); runCatching { speech?.cancel() }; barge?.stop(); StreamTts.stopAll(); StreamTts.forcePhone = false }

    // 2.9: speech input chain. The phone recognizer first, then the on-device recognizer, then cloud speech
    // (Groq Whisper, OpenAI, Mistral, Gemini) with our own recorder. Hard recognizer errors switch automatically.
    private var mode = ""
    private var hard = 0
    private fun pickMode(): String = when {
        forceAntigravity && CallStt.systemOk(ctx) -> "system"
        forceAntigravity && CallStt.onDeviceOk(ctx) -> "ondevice"
        forceAntigravity -> "none"
        S.ch("callStt", "Auto") == "Cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
        CallStt.systemOk(ctx) -> "system"
        CallStt.onDeviceOk(ctx) -> "ondevice"
        CallStt.cloud().isNotEmpty() -> "cloud"
        else -> "none"
    }
    private fun next(from: String): String = when {
        from == "system" && CallStt.onDeviceOk(ctx) -> "ondevice"
        !forceAntigravity && from != "cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
        else -> "none"
    }
    private fun label(m: String) = when (m) { "system" -> "Phone speech"; "ondevice" -> "On-device speech"; "cloud" -> "Cloud speech (" + (CallStt.cloud().firstOrNull() ?: "") + ")"; else -> "No speech input" }

    private suspend fun listenOnce(): String? {
        if (mode.isEmpty()) { mode = pickMode(); CallLog.add("speech input: " + mode); onEvent("stt", label(mode)) }
        val job = currentCoroutineContext()[Job]
        return when (mode) {
            "none" -> null
            "cloud" -> {
                val pcm = try { withContext(Dispatchers.IO) { CallStt.record(15000) { job?.isActive == true && !muted } } }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { onEvent("status", "Microphone problem: " + (e.message ?: "")); delay(1500); null } ?: return null
                onEvent("thinking", "")
                try { withContext(Dispatchers.IO) { CallStt.transcribe(CallStt.wav(pcm)).first } }
                catch (e: CancellationException) { throw e } catch (e: Exception) { onEvent("status", "Cloud speech failed: " + (e.message ?: "").take(90)); delay(1200); null }
            }
            else -> try {
                val t = withTimeoutOrNull(30000) { CallStt.system(ctx, mode == "ondevice") }; hard = 0; onEvent("status", ""); t
            } catch (e: CallStt.SttError) {
                hard++; CallLog.add("recognizer error " + e.code + " (" + CallStt.errName(e.code) + ") in " + mode)
                if (e.code in setOf(3, 9, 12, 13, 14) || hard >= 2) {
                    val n = next(mode); mode = n; hard = 0; onEvent("stt", label(n))
                    onEvent("status", "Phone speech failed (" + CallStt.errName(e.code) + ")" + if (n == "none") "" else ". Switched to " + label(n).lowercase())
                } else delay(400)
                null
            }
        }
    }

    private fun system(): String = (persona.ifBlank { "You are " + Brand.NAME + ", a warm, helpful voice assistant." }) +
        "\n\nThis is a live voice call. Answer in one to three short, natural spoken sentences in the language the user speaks. No Markdown, lists, emoji or code." +
        (if (S.nickname.isNotBlank()) " The user's name is " + S.nickname + "." else "")

    private suspend fun loop() {
        var misses = 0
        while (currentCoroutineContext().isActive) {
            if (muted) { delay(300); continue }
            onEvent("listening", "")
            val heard = listenOnce()?.trim()
            if (mode == "none") { CallLog.add("voice route: no speech input available"); onEvent("error", "nostt"); return }
            if (heard.isNullOrBlank()) { misses++; delay(if (misses > 5) 700L else 150L); continue }
            misses = 0
            onEvent("you", heard); hist.add("user" to heard)
            onEvent("thinking", "")
            if (forceAntigravity) onEvent("status", "Antigravity is thinking\u2026")
            // Account route: ONLY agy (Google sign-in, no API key) may answer. Never fall through to a key.
            val cands = if (forceAntigravity) listOf(Llm.AGY_SEL) else
                Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.general, "voice chat", false, ToolFix29.Route.CHAT).ifEmpty {
                    Llm.connected().map { p -> p + ":" + (Llm.DEFAULTS[p] ?: if (p == "custom") "custom-model" else "") }.filterNot { it.endsWith(":") } }
            if (cands.isEmpty()) { CallLog.add("voice route: no chat provider; keys seen: " + CallRoute.seen()); onEvent("error", "nokey"); return }
            val ch = Channel<String>(Channel.UNLIMITED)
            val speak = scope.launch { StreamTts.speak(ctx, ch) }
            val b = BargeIn { StreamTts.stopAll() }; barge = b
            var reply = ""; var sent = 0; var spokeStarted = false; var lastErr = ""
            for (sel in cands) {
                try {
                    reply = Llm.stream(sel.substringBefore(":"), sel.substringAfter(":"), system(), hist.takeLast(16)) { full ->
                        val clean = callText(full)
                        if (clean.length > sent) { ch.trySend(clean.substring(sent)); sent = clean.length; onEvent("reply", clean)
                            if (!spokeStarted) { spokeStarted = true; onEvent("speaking", ""); b.start() } }
                    }
                    CallLog.add("voice route reply via " + sel); break
                } catch (e: CancellationException) { throw e } catch (e: Exception) { lastErr = e.message ?: ""; CallLog.add("voice route " + sel + " failed: " + e.message); if (sent > 0) break }
            }
            ch.close(); speak.join(); b.stop(); barge = null
            val said = callText(reply)
            if (said.isNotBlank()) { hist.add("assistant" to said); onEvent("status", "") }
            else if (forceAntigravity && Antigravity.signedIn == false) { CallLog.add("antigravity call: signed out"); onEvent("error", "agylogin"); return }
            else if (forceAntigravity) { onEvent("reply", "Antigravity did not answer that one. Please say it again."); onEvent("status", lastErr.take(90)) }
            else onEvent("reply", "Sorry, no model answered. Check your keys in Settings.")
        }
    }
}

/** Which route a call uses. */
object CallRoute {
    /** Every provider id that has a saved key, with masked keys, for Diagnostics and the call log. */
    fun seen(): String {
        val ids = LinkedHashSet<String>(S.providerKeys.keys)
        Vault.ids().forEach { k -> if (k.startsWith("key_")) ids.add(k.removePrefix("key_").substringBefore("__")) }
        return ids.sorted().joinToString(", ") { id -> id + "=" + (Vault.keys(id).joinToString("/") { Vault.mask(it) }.ifBlank { "none" }) + (if (id in Llm.connected()) " (chat)" else "") }.ifBlank { "none" }
    }
    fun pick(): String {
        val r = when {
            // Gemini key present: the old Gemini Live route stays first, exactly as before.
            Vault.keys("gemini").isNotEmpty() && S.ch("callRoute", "Auto") != "Voice" -> "gemini"
            // Antigravity account signed in: account-only call, no API key anywhere in the chain.
            Antigravity.signedIn == true -> "antigravity"
            Llm.connected().isNotEmpty() -> "classic"
            else -> "none"
        }
        val line = "call keys seen: " + seen() + "; connected for chat: " + Llm.connected().joinToString().ifBlank { "none" } + "; route: " + r
        Diag.log(line); CallLog.add(line)
        return r
    }
    fun canFallback() = Antigravity.signedIn == true || Llm.connected().isNotEmpty()
    fun fallback(): String = when {
        Antigravity.signedIn == true -> "antigravity"
        Llm.connected().isNotEmpty() -> "classic"
        else -> "none"
    }
    fun voiceName(): String = when { com.mazharansari.lumi.yachiyo.Higgs.usable() -> "Boson AI voice"; com.mazharansari.lumi.yachiyo.Eleven.usable() -> "ElevenLabs voice"; else -> "Phone voice" }
}
