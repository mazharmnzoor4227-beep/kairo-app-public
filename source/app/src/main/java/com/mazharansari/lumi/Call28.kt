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
class ClassicCall(private val ctx: Context, private val persona: String, private val onEvent: (String, String) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val hist = ArrayList<Pair<String, Any>>()
    @Volatile var muted = false
    private var speech: Speech? = null
    private var barge: BargeIn? = null

    fun start() { scope.launch { runCatching { loop() }.onFailure { if (it !is CancellationException) { CallLog.add("voice route stopped: " + it.message); onEvent("error", it.message ?: "Voice stopped") } } } }
    fun stop() { scope.cancel(); runCatching { speech?.cancel() }; barge?.stop(); StreamTts.stopAll() }

    // 2.9: speech input chain. The phone recognizer first, then the on-device recognizer, then cloud speech
    // (Groq Whisper, OpenAI, Mistral, Gemini) with our own recorder. Hard recognizer errors switch automatically.
    private var mode = ""
    private var hard = 0
    private fun pickMode(): String = when {
        S.ch("callStt", "Auto") == "Cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
        CallStt.systemOk(ctx) -> "system"
        CallStt.onDeviceOk(ctx) -> "ondevice"
        CallStt.cloud().isNotEmpty() -> "cloud"
        else -> "none"
    }
    private fun next(from: String): String = when {
        from == "system" && CallStt.onDeviceOk(ctx) -> "ondevice"
        from != "cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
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
            val cands = Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.general, "voice chat", false, ToolFix29.Route.CHAT).ifEmpty {
                Llm.connected().map { p -> p + ":" + (Llm.DEFAULTS[p] ?: if (p == "custom") "custom-model" else "") }.filterNot { it.endsWith(":") } }
            if (cands.isEmpty()) { CallLog.add("voice route: no chat provider; keys seen: " + CallRoute.seen()); onEvent("error", "nokey"); return }
            val ch = Channel<String>(Channel.UNLIMITED)
            val speak = scope.launch { StreamTts.speak(ctx, ch) }
            val b = BargeIn { StreamTts.stopAll() }; barge = b
            var reply = ""; var sent = 0; var spokeStarted = false
            for (sel in cands) {
                try {
                    reply = Llm.stream(sel.substringBefore(":"), sel.substringAfter(":"), system(), hist.takeLast(16)) { full ->
                        val clean = callText(full)
                        if (clean.length > sent) { ch.trySend(clean.substring(sent)); sent = clean.length; onEvent("reply", clean)
                            if (!spokeStarted) { spokeStarted = true; onEvent("speaking", ""); b.start() } }
                    }
                    CallLog.add("voice route reply via " + sel); break
                } catch (e: CancellationException) { throw e } catch (e: Exception) { CallLog.add("voice route " + sel + " failed: " + e.message); if (sent > 0) break }
            }
            ch.close(); speak.join(); b.stop(); barge = null
            val said = callText(reply)
            if (said.isNotBlank()) hist.add("assistant" to said) else onEvent("reply", "Sorry, no model answered. Check your keys in Settings.")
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
            Vault.keys("gemini").isNotEmpty() && S.ch("callRoute", "Auto") != "Voice" -> "gemini"
            Llm.connected().isNotEmpty() -> "classic"
            else -> "none"
        }
        val line = "call keys seen: " + seen() + "; connected for chat: " + Llm.connected().joinToString().ifBlank { "none" } + "; route: " + r
        Diag.log(line); CallLog.add(line)
        return r
    }
    fun canFallback() = Llm.connected().isNotEmpty()
    fun voiceName(): String = when { com.mazharansari.lumi.yachiyo.Higgs.usable() -> "Boson AI voice"; com.mazharansari.lumi.yachiyo.Eleven.usable() -> "ElevenLabs voice"; else -> "Phone voice" }
}
