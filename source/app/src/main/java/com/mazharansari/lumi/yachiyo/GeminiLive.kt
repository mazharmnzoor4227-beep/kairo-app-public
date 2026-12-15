package com.mazharansari.lumi.yachiyo

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import com.mazharansari.lumi.AgentTools26
import com.mazharansari.lumi.Llm
import com.mazharansari.lumi.S
import com.mazharansari.lumi.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The live call. It runs ONLY on the Gemini Live API (native audio in, native audio out) over one WebSocket with the user's Gemini key:
 * mic PCM 16 kHz mono goes up continuously (echo-cancelled voice-communication source), 24 kHz PCM comes back and plays at once.
 * Gemini's own voice activity detection does turn-taking; serverContent.interrupted flushes playback. There is no speech-to-text,
 * no chat model and no text-to-speech engine in the call.
 */
class GeminiLive(private val persona: String, private val voice: String, private val onEvent: (type: String, text: String) -> Unit) {
    enum class Kind { AUTH, QUOTA, MODEL, OTHER }

    companion object {
        /** Live models from ai.google.dev/gemini-api/docs/live-guide (newest first). Models the key lists as bidiGenerateContent-capable are tried in this order. */
        val DOC_MODELS = listOf("gemini-2.5-flash-native-audio-preview-12-2025", "gemini-2.5-flash-preview-native-audio-dialog", "gemini-2.0-flash-live-001")
        const val WS_URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
        const val MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key="
        val VOICES = listOf("Kore", "Puck", "Charon", "Aoede", "Zephyr", "Fenrir", "Leda", "Orus")
        val http: OkHttpClient by lazy { OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build() }
        fun available() = Vault.key("gemini") != null

        /** The setup message (BidiGenerateContentSetup): model, AUDIO responses, a prebuilt voice, the persona, and input/output transcription. */
        fun setupJson(model: String, persona: String, voice: String, tools: Boolean = true): JSONObject {
            val setup = JSONObject()
            .put("model", "models/" + model)
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                (if (persona.isBlank()) "You are Axion, a calm, warm voice assistant." else persona.take(6000)) +
                "\n\nYou are on a live voice call. Speak naturally in one to three short sentences unless asked for more. Reply in the language the user speaks. No lists, markdown or emoji." +
                (if (tools) " You can search the web live (googleSearch) for current information, fetch a specific page with web_fetch, and hand a bigger job to one of the user's bots with delegate_to_bot. Use them when asked; after delegating, tell the user briefly which bot is on it." else "")))))
            .put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject())
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            if (tools) setup.put("tools", JSONArray()
                .put(JSONObject().put("googleSearch", JSONObject()))
                .put(JSONObject().put("functionDeclarations", JSONArray()
                    .put(JSONObject().put("name", "web_fetch")
                        .put("description", "Fetch a web page and return its readable text. Use when the user gives a URL or asks you to read a specific page.")
                        .put("parameters", JSONObject().put("type", "OBJECT")
                            .put("properties", JSONObject().put("url", JSONObject().put("type", "STRING").put("description", "Full https URL to fetch")))
                            .put("required", JSONArray().put("url"))))
                    .put(JSONObject().put("name", "delegate_to_bot")
                        .put("description", "Hand a task to one of the user's bots (for example the Researcher, Coder or Builder bot). The bot works on it in the Bots tab while the call continues.")
                        .put("parameters", JSONObject().put("type", "OBJECT")
                            .put("properties", JSONObject()
                                .put("bot_name", JSONObject().put("type", "STRING").put("description", "Name of the bot, e.g. Researcher"))
                                .put("task", JSONObject().put("type", "STRING").put("description", "The full task for the bot")))
                            .put("required", JSONArray().put("bot_name").put("task")))))))
            return JSONObject().put("setup", setup)
        }

        fun audioChunk(buf: ByteArray, n: Int) = JSONObject().put("realtimeInput", JSONObject().put("audio",
            JSONObject().put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)).put("mimeType", "audio/pcm;rate=16000")))

        fun classify(code: Int?, msg: String): Kind {
            val l = msg.lowercase()
            return when {
                code == 429 || l.contains("quota") || l.contains("exhausted") || l.contains("rate limit") || l.contains("429") -> Kind.QUOTA
                code == 401 || code == 403 || l.contains("api key") || l.contains("api_key") || l.contains("permission") || l.contains("unauthenticated") || l.contains("credential") || l.contains("rejected your key") -> Kind.AUTH
                code == 404 || l.contains("not found") || l.contains("not supported") || l.contains("is not available") || l.contains("invalid model") || l.contains("unknown model") -> Kind.MODEL
                code == 400 && !l.contains("key") -> Kind.MODEL
                else -> Kind.OTHER
            }
        }
    }

    @Volatile private var ws: WebSocket? = null
    @Volatile private var running = false
    @Volatile var muted = false
        set(v) { field = v; if (v) runCatching { ws?.send(JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString()) } }
    @Volatile var model = ""
        private set
    private var player: PcmPlayer? = null
    private var mic: Thread? = null
    private var playThread: Thread? = null
    private val out = LinkedBlockingQueue<ByteArray>()
    private var models: List<String> = emptyList()
    private var keys: List<String> = emptyList()
    private var mi = 0
    private var ki = 0
    private var ready = false
    @Volatile private var toolsEnabled = true
    private var lastFail = ""
    @Volatile private var gen = 0

    fun start() {
        running = true
        keys = Vault.keys("gemini")
        if (keys.isEmpty()) { onEvent("error", "Add a Gemini key in Providers (Settings, Providers) to use calls."); return }
        Thread {
            models = resolveModels(keys.first())
            onEvent("log", "models to try: " + models.joinToString())
            connect()
        }.apply { isDaemon = true; start() }
    }

    /** Manual pick first, then the docs' live models the key can use, then any other model of the key whose name has "live" or "native-audio". */
    private fun resolveModels(key: String): List<String> {
        val manual = S.ch("geminiLiveModel", "").trim().removePrefix("models/")
        val fromKey = runCatching {
            val c = http.newCall(Request.Builder().url(MODELS_URL + key).build()).execute()
            c.use { r ->
                if (!r.isSuccessful) return@use emptyList<String>()
                val arr = JSONObject(r.body?.string() ?: "{}").optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).map { arr.getJSONObject(it) }.filter { o ->
                    val n = o.optString("name").lowercase(); val m = o.optJSONArray("supportedGenerationMethods")?.toString()?.lowercase() ?: ""
                    (n.contains("live") || n.contains("native-audio")) && m.contains("bidigeneratecontent")
                }.map { it.optString("name").removePrefix("models/") }
            }
        }.getOrDefault(emptyList())
        val ordered = LinkedHashSet<String>()
        if (manual.isNotBlank()) ordered.add(manual)
        DOC_MODELS.filter { fromKey.isEmpty() || it in fromKey }.forEach { ordered.add(it) }
        fromKey.filter { !it.contains("translate") && !it.contains("transcribe") }.forEach { ordered.add(it) }
        if (ordered.isEmpty()) ordered.addAll(DOC_MODELS)
        return ordered.toList()
    }

    private fun connect() {
        if (!running) return
        val mdl = models.getOrNull(mi) ?: return onEvent("error", "No Gemini Live model worked for this key (tried " + models.joinToString() + "). " + lastFail)
        val key = keys.getOrNull(ki) ?: return onEvent("error", "Gemini rejected the key. " + lastFail)
        model = mdl; ready = false
        onEvent("status", "Connecting to " + mdl + "…")
        val req = Request.Builder().url(WS_URL + key).build()
        val myGen = ++gen
        Thread { Thread.sleep(12000); if (running && !ready && gen == myGen) { val old = ws; gen++; fail(400, "setup timed out for model " + mdl); runCatching { old?.cancel() } } }.apply { isDaemon = true; start() }
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { onEvent("log", "socket open, sending setup for " + mdl); webSocket.send(setupJson(mdl, persona, voice, toolsEnabled).toString()) }
            override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); if (gen != myGen) return; fail(code, reason.ifBlank { "closed with code $code" }) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != myGen) return
                val body = runCatching { response?.body?.string() }.getOrNull().orEmpty()
                val msg = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty().ifBlank { body.take(200) }.ifBlank { t.message ?: "network error" }
                fail(response?.code, msg)
            }
        })
    }

    @Synchronized private fun fail(code: Int?, msg: String) {
        if (!running) return
        onEvent("log", "failure code=" + code + " msg=" + msg.take(300))
        lastFail = msg.take(200)
        if (ready) { running = false; onEvent("error", "The call dropped: " + friendly(Kind.OTHER, msg)); return }
        // A model that rejects the tools block must not kill the call: retry the same model once without tools.
        val lm = msg.lowercase()
        if (toolsEnabled && (lm.contains("tool") || lm.contains("googlesearch") || lm.contains("function"))) {
            toolsEnabled = false; onEvent("log", "setup rejected tools, retrying without tools: " + msg.take(160)); connect(); return
        }
        when (classify(code, msg)) {
            Kind.MODEL -> { mi++; ki = 0; connect() }
            Kind.AUTH, Kind.QUOTA -> {
                val kind = classify(code, msg)
                if (ki + 1 < keys.size) { ki++; connect() }
                else { running = false; onEvent("error", friendly(kind, msg)) }
            }
            Kind.OTHER -> { running = false; onEvent("error", friendly(Kind.OTHER, msg)) }
        }
    }

    private fun friendly(k: Kind, msg: String) = when (k) {
        Kind.AUTH -> "Gemini rejected your key (" + msg.take(80) + "). Check the Gemini key in Providers."
        Kind.QUOTA -> "Gemini quota or rate limit reached (429). Wait a bit, or add another Gemini key in Providers."
        Kind.MODEL -> "The Gemini Live model is not available for this key (" + model + ")."
        Kind.OTHER -> "Gemini Live error: " + msg.take(160)
    }

    private fun handle(text: String) {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return
        o.optJSONObject("error")?.let { fail(it.optInt("code").takeIf { c -> c > 0 }, it.optString("message", "error")); return }
        if (o.has("setupComplete")) { ready = true; onEvent("ready", model); startPlayback(); startMic(); return }
        o.optJSONObject("toolCall")?.let { tc -> runToolCalls(tc); return }
        if (o.has("toolCallCancellation")) { onEvent("log", "tool call cancelled by server"); return }
        val sc = o.optJSONObject("serverContent") ?: return
        if (sc.optBoolean("interrupted")) { out.clear(); player?.flush(); YachiyoVoice.publishMouth(MouthFrame.SILENT); onEvent("interrupted", "") }
        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { onEvent("you", it) }
        sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { onEvent("reply", it) }
        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) for (i in 0 until parts.length()) {
            val d = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            if (!d.optString("mimeType").startsWith("audio")) continue
            onEvent("speaking", "")
            out.put(Base64.decode(d.optString("data"), Base64.DEFAULT))
        }
        if (sc.optBoolean("turnComplete")) onEvent("turn", "")
    }

    /** Live tools: run each functionCall off the socket thread and answer with toolResponse on the same socket. */
    private fun runToolCalls(tc: JSONObject) {
        val calls = tc.optJSONArray("functionCalls") ?: return
        Llm.bg.launch {
            val responses = JSONArray()
            for (i in 0 until calls.length()) {
                val c = calls.optJSONObject(i) ?: continue
                val id = c.optString("id"); val name = c.optString("name"); val args = c.optJSONObject("args") ?: JSONObject()
                onEvent("tool", when (name) { "web_fetch" -> "Reading that page…"; "delegate_to_bot" -> "Asking the " + args.optString("bot_name", "bot") + " bot…"; else -> "Working on it…" })
                val result = runCatching { runTool(name, args) }.getOrElse { "Tool " + name + " failed: " + (it.message ?: it.javaClass.simpleName) }
                onEvent("log", "tool " + name + " -> " + result.take(160))
                responses.put(JSONObject().put("id", id).put("name", name)
                    .put("response", JSONObject().put("result", result.take(9000))))
            }
            if (responses.length() > 0 && running)
                runCatching { ws?.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", responses)).toString()) }
        }
    }

    private suspend fun runTool(name: String, args: JSONObject): String = when (name) {
        "web_fetch" -> {
            val url = args.optString("url").trim()
            if (url.isBlank()) "No URL was given to fetch."
            else withContext(Dispatchers.IO) { AgentTools26.fetch(url) }
        }
        "delegate_to_bot" -> delegateToBot(args.optString("bot_name"), args.optString("task"))
        else -> "Unknown tool: " + name
    }

    /**
     * Real delegation through the existing bot APIs: the task lands in that bot's chat via S.send, so it runs
     * with the bot's own model/tools and streams live in the Bots tab. No fake success: an unknown bot or an
     * empty task returns a clear message the voice model can relay. (Main Chat's own delegate_to_bot tool is
     * Workstream 4 in Brain28; this is the live-call hook into the same bot chats.)
     */
    private fun delegateToBot(botName: String, task: String): String {
        val t = task.trim()
        if (t.isBlank()) return "No task was given, so nothing was delegated."
        val q = botName.trim().lowercase()
        val bot = S.bots.firstOrNull { it.id.lowercase() == q || it.name.lowercase() == q }
            ?: S.bots.firstOrNull { q.isNotBlank() && (it.name.lowercase().contains(q) || q.contains(it.name.lowercase())) }
            ?: return "There is no bot called \"" + botName + "\". Available bots: " +
                S.bots.joinToString(", ") { it.name }.ifBlank { "none yet" } + ". Nothing was delegated."
        // A bot already working keeps its session; the new task starts a fresh one instead of stopping it.
        val busy = S.streaming[S.botChat(bot).id] == true
        val chat = if (busy) S.newBotSession(bot) else S.botChat(bot)
        S.send(chat, t)
        chat.unread = true
        return "Task sent to the " + bot.name + " bot; it is working on it now in the Bots tab. Tell the user briefly."
    }

    /** Playback runs on its own thread so an "interrupted" message is never stuck behind queued audio. PcmPlayer drives Yachiyo's mouth from the output amplitude. */
    private fun startPlayback() {
        if (playThread != null) return
        playThread = Thread {
            while (running) {
                val b = out.poll(150, TimeUnit.MILLISECONDS)
                if (b == null) { if (player != null && out.isEmpty()) YachiyoVoice.publishMouth(MouthFrame.SILENT); continue }
                val p = player ?: PcmPlayer(24000).also { player = it }
                p.write(b)
            }
        }.apply { isDaemon = true; start() }
    }

    @SuppressLint("MissingPermission")
    private fun startMic() {
        if (mic != null) return
        mic = Thread {
            val rate = 16000
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400)) }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { onEvent("error", "The microphone is unavailable. Allow microphone access for Axion."); rec?.release(); return@Thread }
            val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
            val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
            onEvent("log", "mic started, echo canceler=" + (aec != null) + ", noise suppressor=" + (ns != null))
            try {
                rec.startRecording()
                val buf = ByteArray(1280)   // 40 ms
                while (running) {
                    val n = rec.read(buf, 0, buf.size); if (n <= 0) continue
                    com.mazharansari.lumi.CallLevels.mic = if (muted) 0f else com.mazharansari.lumi.CallLevels.ofBytes(buf, n)
                    if (muted) continue
                    ws?.send(audioChunk(buf, n).toString())
                }
            } finally { runCatching { rec.stop() }; rec.release(); aec?.release(); ns?.release() }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        runCatching { ws?.close(1000, null) }; ws = null
        out.clear()
        runCatching { mic?.join(300) }; mic = null
        runCatching { playThread?.join(300) }; playThread = null
        player?.stop(); player = null
        YachiyoVoice.publishMouth(MouthFrame.SILENT)
    }
}
