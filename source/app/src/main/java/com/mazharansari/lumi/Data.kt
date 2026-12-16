package com.mazharansari.lumi

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class Role { USER, AI }

/** tool = show "Viewing file" card; art = artifact id shown as card under the reply. */
data class Msg(val id: Long, val role: Role, val text: String, val time: Long, val tool: Boolean = false,
               val art: String = "", val streaming: Boolean = false, val liked: Int = 0, val note: String = "", val steps: String = "")

class Chat(val id: String, title: String, val botId: String? = null, val projectId: String? = null, updated: Long, pinned: Boolean = false) {
    var title by mutableStateOf(title)
    var updated by mutableLongStateOf(updated)
    var pinned by mutableStateOf(pinned)
    var unread by mutableStateOf(false)
    val msgs = mutableStateListOf<Msg>()
}

class Bot(val id: String, name: String, instr: String, avatar: Int, model: String, pinned: Boolean = false) {
    var name by mutableStateOf(name); var instr by mutableStateOf(instr); var avatar by mutableIntStateOf(avatar)
    var model by mutableStateOf(model); var pinned by mutableStateOf(pinned)
}

class Project(val id: String, name: String, desc: String, instr: String, val files: List<String>, updated: Long) {
    var name by mutableStateOf(name); var desc by mutableStateOf(desc); var instr by mutableStateOf(instr)
    var updated by mutableLongStateOf(updated); var pinned by mutableStateOf(false)
}

/**
 * One thing the user had made, auto-saved into the Artifacts tab (bottom-right tab) the moment it
 * exists: a project/preview, a live link, a website/app code artifact, or a real file (PDF, video,
 * image, document, APK...). [kind] is one of project, web, link, code, doc, pdf, video, image, apk,
 * file. [body] holds code/doc text; [project]+[path] point at a real file under the projects folder
 * ([path] alone may be an absolute path, e.g. a downloaded APK); [url] is the live/preview link;
 * [chatId] is the chat it was made in. [created] never changes, [opened] bumps on re-registration.
 */
data class Artifact(val id: String, val title: String, val kind: String, val body: String, val opened: Long,
                    val created: Long = opened, val chatId: String = "", val project: String = "",
                    val path: String = "", val url: String = "", val size: Long = 0L)

data class Provider(val id: String, val name: String, val free: Boolean, val keyUrl: String, val models: List<String>, val mark: String)

sealed interface Screen {
    data object Search : Screen
    data object AllChats : Screen
    data object Settings : Screen
    data class Page(val key: String) : Screen
    data class BotChat(val id: String, val chatId: String = "") : Screen
    data class BotEdit(val id: String?) : Screen
    data class ProjectDetail(val id: String) : Screen
    data class ChatView(val chatId: String) : Screen
    data class ArtifactView(val id: String) : Screen
}

enum class ThemeMode { LIGHT, DARK, SYSTEM }

object S {
    lateinit var app: Context
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val chats = mutableStateListOf<Chat>()
    val bots = mutableStateListOf<Bot>()
    val projects = mutableStateListOf<Project>()
    val artifacts = mutableStateListOf<Artifact>()
    val flags = mutableStateMapOf<String, Boolean>()
    val choice = mutableStateMapOf<String, String>()
    val providerKeys = mutableStateMapOf<String, String>() // id -> masked key
    var theme by mutableStateOf(ThemeMode.SYSTEM)
    /** 2.8.1: the selected chat model is also mirrored to a plain preferences file the moment it changes, so it survives a kill before the debounced save. */
    private var modelState by mutableStateOf("")  // "" = Auto
    var model: String
        get() = modelState
        set(v) { modelState = v; if (::app.isInitialized) runCatching { app.getSharedPreferences("kairo_model", Context.MODE_PRIVATE).edit().putString("model", v).apply() } }
    var fullName by mutableStateOf("")
    var nickname by mutableStateOf(Brand.USER)
    var avatarColor by mutableIntStateOf(0)
    // navigation
    val stack = mutableStateListOf<Screen>()
    var navForward by mutableStateOf(true)
    var tab by mutableIntStateOf(0)
    var currentChat by mutableStateOf<String?>(null)
    var incognito by mutableStateOf(false)
    /** Set while a live voice call waits for a reply: the model is asked for short spoken answers. */
    @Volatile var callMode = false
    /** True while the activity is started (user looking at the app). Drives long-task notifications. */
    @Volatile var foreground = true
    val incognitoChat = Chat("incognito", "Incognito chat", updated = 0)
    private val jobs = HashMap<String, Job>()
    val streaming = mutableStateMapOf<String, Boolean>()
    private var idc = System.currentTimeMillis()
    fun nid() = ++idc

    fun flag(k: String, d: Boolean = false) = flags[k] ?: d
    fun ch(k: String, d: String) = choice[k] ?: d
    fun push(s: Screen) { navForward = true; stack.add(s) }
    fun pop(): Boolean { if (stack.isEmpty()) return false; navForward = false; stack.removeAt(stack.lastIndex); return true }
    fun home() { navForward = false; stack.clear() }
    fun chat(id: String?) = if (id == "incognito") incognitoChat else chats.firstOrNull { it.id == id }
    fun bot(id: String?) = bots.firstOrNull { it.id == id }
    /** Latest session of a bot (created on first open). */
    fun botChat(b: Bot): Chat = chats.filter { it.botId == b.id }.maxByOrNull { it.updated }
        ?: Chat("bot:" + b.id, b.name, botId = b.id, updated = System.currentTimeMillis()).also { chats.add(it) }
    /** New Session (Mazhar 2026-12-15): fresh empty chat for the same bot;
     *  old sessions stay in history. Reuses an already-empty session. */
    fun newBotSession(b: Bot): Chat = chats.firstOrNull { it.botId == b.id && it.msgs.isEmpty() }
        ?.also { it.updated = System.currentTimeMillis(); save() }
        ?: Chat("bot:" + b.id + ":" + System.currentTimeMillis().toString(36), b.name, botId = b.id,
            updated = System.currentTimeMillis()).also { chats.add(it); save() }
    /** Every session that has run: main chats + all bot sessions, newest first. */
    val allHistory get() = chats.filter { it.msgs.isNotEmpty() }.sortedByDescending { it.updated }
    val mainChats get() = chats.filter { it.botId == null && it.projectId == null && it.msgs.isNotEmpty() }.sortedByDescending { it.updated }

    val providers = listOf(
        Provider("groq", "Groq", true, "https://console.groq.com/keys", listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "qwen/qwen3-32b", "openai/gpt-oss-120b"), "G"),
        Provider("gemini", "Gemini", true, "https://aistudio.google.com/app/apikey", listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite"), "Ge"),
        Provider("openrouter", "OpenRouter", true, "https://openrouter.ai/keys", listOf("deepseek/deepseek-chat-v3:free", "meta-llama/llama-3.3-70b:free", "qwen/qwen3-coder:free"), "OR"),
        Provider("openai", "OpenAI", false, "https://platform.openai.com/api-keys", listOf("gpt-5", "gpt-5-mini", "gpt-4.1"), "O"),
        Provider("anthropic", "Anthropic", false, "https://console.anthropic.com/settings/keys", listOf("claude-opus-4-1", "claude-sonnet-4-5", "claude-haiku-4-5"), "A"),
        Provider("xai", "Grok (xAI)", false, "https://console.x.ai/", listOf("grok-4", "grok-4-fast", "grok-3-mini"), "xAI"),
        Provider("deepseek", "DeepSeek", false, "https://platform.deepseek.com/api_keys", listOf("deepseek-chat", "deepseek-reasoner"), "DS"),
        Provider("mistral", "Mistral", true, "https://console.mistral.ai/api-keys", listOf("mistral-large-latest", "mistral-small-latest", "codestral-latest"), "M"),
        Provider("together", "Together AI", false, "https://api.together.ai/settings/api-keys", listOf("meta-llama/Llama-3.3-70B-Instruct-Turbo", "Qwen/Qwen2.5-72B-Instruct-Turbo"), "T"),
        Provider("cerebras", "Cerebras", true, "https://cloud.cerebras.ai/platform", listOf("llama-3.3-70b", "qwen-3-32b"), "Cb"),
        Provider("cohere", "Cohere", true, "https://dashboard.cohere.com/api-keys", listOf("command-a-03-2025", "command-r-plus"), "Co"),
        Provider("perplexity", "Perplexity", false, "https://www.perplexity.ai/settings/api", listOf("sonar-pro", "sonar", "sonar-reasoning"), "P"),
        Provider("ollama", "Ollama (local)", true, "https://ollama.com/download", listOf("llama3.2", "qwen2.5-coder", "gemma3"), "Ol"),
        Provider("custom", "Custom", false, "", listOf("custom-model"), "C"),
    )
    /**
     * Provider identified by the key's own prefix, or null when the key carries no identifying
     * prefix (Mistral, Cohere and Together keys have none, and a plain "sk-" key can be OpenAI or
     * DeepSeek). Null means: ask the user which provider it is - never guess and save it under the
     * wrong provider. The key is still verified with the chosen provider before it is saved.
     */
    fun detectKnown(key: String): String? {
        val k = key.trim()
        return when {
            k.startsWith("xai-") -> "xai"
            k.startsWith("pplx-") -> "perplexity"
            k.startsWith("csk-") -> "cerebras"
            k.startsWith("http://") || k.startsWith("https://") -> if (k.contains("11434")) "ollama" else "custom"
            k.startsWith("gsk_") -> "groq"
            k.startsWith("AIza") || k.startsWith("AQ.") -> "gemini"  // AQ. = new AI Studio auth key (2026)
            k.startsWith("sk-or-") -> "openrouter"
            k.startsWith("sk-ant-") -> "anthropic"
            else -> null
        }
    }
    /** Legacy best guess (onboarding treats "custom" as "unknown, ask"). Prefer detectKnown + asking. */
    fun detect(key: String): String = detectKnown(key) ?: if (key.trim().startsWith("sk-")) "openai" else "custom"
    fun modelLabel(): String {
        if (model.substringBefore(":") == Llm.AGY && model.contains(":")) return "Antigravity"
        if (!model.contains(":")) return if (Llm.connected().isEmpty()) "Choose a model" else "Auto"
        Llm.cache.firstOrNull { it.provider + ":" + it.id == model }?.let { return it.name.substringAfter(": ") }
        return model.substringAfter(":")
    }

    // ---------- chat engine (mock, word-by-word streaming) ----------
    fun send(c: Chat, text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        stop(c)
        val now = System.currentTimeMillis()
        if (c.msgs.isEmpty()) c.title = t.replaceFirstChar { it.uppercase() }.take(42)
        c.msgs.add(Msg(nid(), Role.USER, t, now))
        c.updated = now
        if (c.id != "incognito" && chats.none { it.id == c.id }) chats.add(c)
        respond(c, t)
    }
    fun regenerate(c: Chat) {
        val lastUser = c.msgs.lastOrNull { it.role == Role.USER } ?: return
        stop(c)
        while (c.msgs.isNotEmpty() && c.msgs.last().role == Role.AI) c.msgs.removeAt(c.msgs.lastIndex)
        respond(c, lastUser.text)
    }
    fun stop(c: Chat) {
        jobs.remove(c.id)?.cancel()
        c.msgs.lastOrNull { it.streaming }?.let { Think29.fail(it.id, "denied") }   // no step left spinning
        val i = c.msgs.indexOfLast { it.streaming }
        if (i >= 0) c.msgs[i] = c.msgs[i].copy(streaming = false, text = c.msgs[i].text.ifEmpty { "Stopped." })
        streaming[c.id] = false
    }
    private fun respond(c: Chat, prompt: String) {
        val id = nid()
        c.msgs.add(Msg(id, Role.AI, "", System.currentTimeMillis(), streaming = true))
        streaming[c.id] = true
        Think29.start(id)   // live "Thinking" step from the first moment, before any token
        val b = bot(c.botId)
        // Manual pick FIRST (Mazhar): the model the user chose in the picker
        // runs first, never pushed behind routing or a bot preset. Bot preset
        // only applies on Auto.
        val manual = model.takeIf { it.contains(":") } ?: b?.model?.takeIf { it.contains(":") }
        jobs[c.id] = scope.launch {
            fun setText(t: String, done: Boolean = false) { val i = c.msgs.indexOfFirst { it.id == id }; if (i >= 0) c.msgs[i] = c.msgs[i].copy(text = t, streaming = !done) }
            if (flag("memory", true) && c.id != "incognito") Memory.learn(if (b != null) "bot:" + b.id else "user", prompt)
            // Routing (main chat and every bot): build work -> Antigravity, normal
            // chat -> cheap small model, Notion/n8n/connector work -> heavy model or
            // Antigravity. Recent user messages count, so "ab karo" after connecting
            // Notion still routes as connector work.
            val connectorNames = OneClick.list.filter { OneClick.connected(it) }.map { it.name } +
                (if (GitAgent.token() != null) listOf("GitHub") else emptyList())
            // Build the last user message's attachments ONCE, before routing:
            // the file's own text decides the route too (a master-prompt TXT
            // that says "build a website" must route as build work), and the
            // same built content is reused in the history below.
            val lastUserMsg = c.msgs.lastOrNull { it.role == Role.USER }
            val lastSuffix = lastUserMsg?.let { AttachText.parseSuffix(it.text) }
            val builtLast = if (lastSuffix != null)
                withContext(Dispatchers.IO) { Attach.build(app, lastSuffix.body, lastSuffix.names) } else null
            val builtLastText = when (val bc = builtLast?.content) {
                is String -> bc
                is org.json.JSONArray -> (0 until bc.length()).mapNotNull { i ->
                    bc.optJSONObject(i)?.takeIf { it.optString("type") == "text" }?.optString("text") }.joinToString("\n")
                else -> ""
            }
            // Attachment-as-task (Mazhar 2026-12-15): a master-prompt TXT was
            // sent, but the bot stayed on the old Flappy Bird chat context and
            // rebuilt the game after 2m50s. A substantial attached document IS
            // the task: old conversation/project must not dominate it, unless
            // the user explicitly says continue/update the previous work.
            val continueIntent = Regex("(?i)\\b(continue|update|fix|improve|change|isi ko|is ko|purana|previous|wahi|us ko|game ko)\\b")
                .containsMatchIn(lastSuffix?.body ?: prompt)
            val attachmentTask = builtLastText.trim().length > 200 && !continueIntent
            val routeText = if (attachmentTask) builtLastText.take(6000)
                else ((c.msgs.filter { it.role == Role.USER }.takeLast(3).joinToString("\n") { it.text }) +
                "\n" + builtLastText.take(4000)).ifBlank { prompt }
            // Plain current message wins over old context: one earlier
            // "Notion/build" message must not poison every following chat
            // into the heavy tool route (audit P0).
            val currentText = (prompt + "\n" + builtLastText.take(2000)).trim()
            // A short answer ("yes"/"no"/"haan") to the agent's own question
            // continues THAT task with tools — it is never plain chat. Mazhar
            // tapped yes to "shall I build the APK?" and a tool-less model
            // answered asking about his IDE/GitHub Desktop instead of building.
            val affirm = Regex("(?i)^(yes|no|haan|ha|nahi|ok|okay|proceed|continue|karo|kar do|banao|build it|go ahead)[!. ]*$").matches(prompt.trim())
            val prevTask = c.msgs.filter { it.id != id }.takeLast(4).joinToString("\n") { it.text }
            val continuesTask = affirm && (ToolFix29.needsToolWork(prevTask, connectorNames) ||
                ToolFix29.classifyRoute(prevTask, connectorNames) != ToolFix29.Route.CHAT ||
                Regex("(?i)(shall i|proceed|github|apk|build|repo|deploy|website|game)").containsMatchIn(prevTask))
            val plainCurrent = !continuesTask && lastSuffix == null && !prompt.trim().startsWith("/") && prompt.trim().length <= 600 &&
                !ToolFix29.needsToolWork(currentText, connectorNames) &&
                ToolFix29.classifyRoute(currentText, connectorNames) == ToolFix29.Route.CHAT
            val needsTools0 = if (plainCurrent) false else ToolFix29.needsToolWork(routeText, connectorNames)
            val route = if (plainCurrent) ToolFix29.Route.CHAT else ExpertBots.routeBias(b?.id,
                ToolFix29.classifyRoute(if (continuesTask) prevTask + "\n" + prompt else routeText, connectorNames), needsTools0 || continuesTask)
            val needsTools = route != ToolFix29.Route.CHAT || needsTools0
            // Fast path (big-app routing): a short plain chat ("Hi") goes straight
            // to a small model with no tool list, no catalog/skills prompt, no MCP
            // refresh and no Antigravity probe — streaming starts at once.
            val fastChat = plainCurrent
            // Small talk ("hi", "salam", "thanks"): NO old chat, memory or connector
            // context at all — Mazhar sent just "hi" and got a Notion/Hugging Face
            // tools reply from the old conversation. Direct short answer only.
            val smallTalk = plainCurrent && prompt.trim().length <= 40 &&
                Regex("(?i)^(hi+|hello|hey|salam|assalam.*|aoa|thanks|thank you|shukriya|ok|okay|theek hai|acha|good (morning|evening|night)|kya haal.*|kaise ho.*)[!. ]*$")
                    .matches(prompt.trim())
            // Fresh plain ask ("yaar tum kya kam kar sakte ho"): self-contained,
            // no continuation words -> NO old chat/memory/connector context at
            // all. Old Notion/Hugging Face turns leaked into exactly this.
            val continuation = Regex("(?i)\\b(aur|phir|us|usi|is|isi|ye|yeh|wo|woh|wahi|continue|again|more|bhi|same|previous|purana|upar|neeche)\\b")
                .containsMatchIn(prompt)
            val freshPlain = plainCurrent && !continuation && prompt.trim().length <= 300
            // After a restart agy sign-in state is unknown until probed; probe once when
            // it could be the route (build/connector work, explicit pick, no provider).
            if (!fastChat && (route == ToolFix29.Route.BUILD || needsTools ||
                manual?.substringBefore(":") == Llm.AGY || Llm.connected().isEmpty()))
                withTimeoutOrNull(12000) { Llm.ensureAntigravity() } // probe never blocks the reply
            // Only Antigravity signed in + a tool feature (Researcher, Designer
            // image gen, connectors) + no Gemini/Groq/xAI key: clear message
            // with a Connect Free Key button, never a generic technical error.
            // Build work still goes to Antigravity; live call keeps its account route.
            if (needsTools && route != ToolFix29.Route.BUILD && !callMode && Llm.agySignedIn() &&
                Vault.keys("gemini").isEmpty() && Vault.keys("groq").isEmpty() && Vault.keys("xai").isEmpty()) {
                Think29.done(id); Activity26.finish(c, id, "")
                setText("This feature needs a free Gemini or Groq API key. Tap below to get and connect a free key in 1 minute.\n\n[[CONNECT_FREE_KEY]]", true)
                streaming[c.id] = false; return@launch
            }
            val needsVision = Regex("\\[(.*\\.(jpg|jpeg|png|webp|gif|mp4|mov|pdf)[^\\]]*)\\]", RegexOption.IGNORE_CASE)
                .containsMatchIn(prompt) || prompt.contains("Camera photo")
            if (Llm.cache.isEmpty() && Llm.connected().any { it != Llm.AGY })
                withTimeoutOrNull(9000) { Llm.refreshAll() }
            val cands = Llm.candidates(manual, b?.let { Brain.detect(it.name, it.instr) } ?: Brain.general,
                prompt, needsTools, route, needsVision)
            Diag.log("route " + route + " candidates " + cands.joinToString(","))
            val buildProject = if (route == ToolFix29.Route.BUILD)
                (if (attachmentTask) null else c.projectId) ?:
                (if (attachmentTask) builtLastText else prompt).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                    .split('-').filter { it.length > 2 && it !in setOf("master", "prompt", "professional", "complete", "build", "website", "please") }.take(4).joinToString("-")
                    .ifBlank { "kairo-build" } else null
            if (cands.isEmpty()) { Think29.done(id); Activity26.finish(c, id, ""); setText(when {
                manual?.substringBefore(":") == Llm.AGY -> "Antigravity is selected but agy is not signed in. Open Settings, Developer tools, tap Sign in with Google, then send again."
                Llm.connected().isNotEmpty() -> "Your key is saved, but no model answered just now. Send it again and I'll retry."
                else -> "No model is connected yet. Open Settings, Providers and paste an API key (the provider is detected automatically), or sign in to Antigravity in Settings, Developer tools."
            }, true) }
            else {
                var done = false
                var carryFindings = ""
                val tried = ArrayList<String>()
                val replyStart = System.currentTimeMillis()
                // Global deadline (Hermes/OpenClaw pattern): sequential fallbacks
                // must never add up to minutes of silence. Build work gets longer.
                // Deep research needs real time: Researcher bot / research asks
                // get 10 minutes (Mazhar: deep research stopped at 2m14s on the
                // old 150s HEAVY deadline). Heavy work 5 min, connector 4 min.
                val deepResearch = b?.id == "expert-researcher" ||
                    Regex("(?i)(deep research|research karo|research kar|gehri research|report banao|tahqeeq)").containsMatchIn(prompt)
                val deadlineMs = when {
                    deepResearch -> 600_000L
                    route == ToolFix29.Route.BUILD -> 300_000L
                    route == ToolFix29.Route.HEAVY -> 240_000L
                    route == ToolFix29.Route.CONNECTOR -> 240_000L
                    else -> 120_000L }
                // Heartbeat: elapsed progress every 5s, never silent Thinking.
                val ticker = scope.launch { while (true) { delay(5000)
                    if (streaming[c.id] != true) break
                    Think29.heartbeat(id, "Working… " +
                        ((System.currentTimeMillis() - replyStart) / 1000) + "s") } }
                fun label(sel: String) = ChatErr.name(sel.substringBefore(":")) + " " + sel.substringAfter(":")
                for ((ci, sel) in cands.withIndex()) { if (done) break
                val prov = sel.substringBefore(":"); val mid = sel.substringAfter(":")
                var contHist: List<Pair<String, Any>>? = null
                var contTools: List<ToolDef> = emptyList()
                var contSys = ""
                val system = buildString {
                    append(b?.let { Brain.system(it) } ?: ("You are " + Brand.NAME + ", a helpful assistant. Be accurate and concise. Use Markdown when it helps."))
                    if (!attachmentTask) projects.firstOrNull { it.id == c.projectId }?.instr?.takeIf { it.isNotBlank() }?.let { append("\n\nProject instructions:\n" + it) }
                    // Slash skill pick: "/skill-name prompt" loads that skill's full
                    // instructions and the agent must work by them.
                    Regex("^/([A-Za-z0-9_-]+)").find(prompt.trim())?.groupValues?.get(1)?.let { sn ->
                        Skills.body(sn)?.let { append("\n\nCHOSEN SKILL: The user picked the /" + sn +
                            " skill. Follow these skill instructions for this task:\n" + it) } }
                    // Route.CHAT stays lean (PDF workstream 2): no options-box /
                    // do-the-work boilerplate for a plain conversation turn.
                    if (!freshPlain && route != ToolFix29.Route.CHAT) append("\n\nOPTIONS BOX: Whenever you ask the user to confirm or choose between a few clear options (yes/no, proceed or not, pick one of 2-4 choices), end your reply with exactly one line: [[OPTIONS: Yes|No]] — replace Yes|No with the real short options, separated by |. The app shows them as tappable buttons in a separate box; tapping sends that option as the user's message. Never write '(Yes/no)' in the text instead, and never add the options line when you are not asking a choice question." +
                        "\n\nDO THE WORK YOURSELF: You are a complete agent, not a demo. When the user asks for work (build an app/game/website, make an APK, push to GitHub, deploy, give a web link), DO it end to end yourself with your tools in this same turn: create the project/files, commit to GitHub, set up and run the Actions build, wait for it, download the APK and present it, or deploy and give the real live link. Never ask which IDE/editor the user uses, whether GitHub Desktop/Android Studio is installed, or tell the user to do steps manually — none of that is needed, your tools do it. Never stop at a plan, a description, or 'shall I proceed' when the user already said yes or asked for the thing: a yes means start now and finish. Ask a question only when a real choice only the user can make blocks the work, and then use the OPTIONS BOX line. If a route fails, try another way yourself before reporting, and report only real results with real links.")
                    if (attachmentTask) append("\n\nPRIMARY TASK: The user just attached a document. Its content below is the task to do now. Ignore any earlier, unrelated project or game in this chat; do not continue or rebuild that. Build exactly what the attached document asks for.")
                    if (!smallTalk && !freshPlain && flag("memory", true) && c.id != "incognito") Memory.context(b?.let { "bot:" + it.id }).takeIf { it.isNotBlank() }?.let { append("\n\n" + it) }
                    if (callMode) append("\n\nThis is a live voice call. Answer in one to three short, natural spoken sentences. No Markdown, lists, emoji or code.")
                    if (!freshPlain && route != ToolFix29.Route.CHAT) choice["work"]?.takeIf { it.isNotBlank() && it != "Other" }?.let { append("\n\nThe user's work: " + it + ".") }
                    if (!freshPlain) choice["prefs"]?.takeIf { it.isNotBlank() }?.let { append("\n\nThe user's personal preferences (follow them):\n" + it.take(2000)) }
                    if (freshPlain) append("\n\nAnswer only this message, directly and briefly, in the user's language. Do not mention earlier work, connectors, Notion, Hugging Face, tools or projects unless the user asks about them.")
                    if (route == ToolFix29.Route.CHAT) {
                        // Natural main chat (PDF workstream 2): exact language/
                        // script, never parrot the date/greeting header.
                        append("\n\nReply naturally and conversationally like a helpful peer in the exact language and script the user uses (Roman Urdu, Urdu, Hindi, English). NEVER repeat today's date or greet with 'Hello <name>! Today is...' unless the user asks for the date.")
                        // Subtle trailing metadata only, for when it is asked.
                        append("\n\n(Context only if asked:" +
                            (if (nickname.isNotBlank()) " user's name is " + nickname + ";" else "") +
                            " today is " + java.text.SimpleDateFormat("EEEE d MMMM yyyy", java.util.Locale.US).format(java.util.Date()) + ".)")
                    } else {
                        append((if (nickname.isNotBlank()) "\n\nThe user's name is " + nickname + "." else "") + " Today is " + java.text.SimpleDateFormat("EEEE d MMMM yyyy", java.util.Locale.US).format(java.util.Date()) + ".")
                    }
                }
                try {
                val tool = if (fastChat) "" else Links.toolContext(prompt, prov) // plain chat: no connector/tool context injected
                // 2.9.1: no automatic search on the raw message. The model searches through the web_search tool with its own query.
                val web = ""
                val sys2 = if (tool.isBlank()) system else system + "\n\n" + tool
                val base = if (smallTalk || freshPlain) c.msgs.filter { it.id != id && it.role == Role.USER }.takeLast(1)
                    else if (attachmentTask) c.msgs.filter { it.id != id && it.role == Role.USER }.takeLast(1)
                    else c.msgs.filter { it.id != id && it.text.isNotBlank() }.takeLast(if (fastChat) 4 else 24)
                val lastUser = base.indexOfLast { it.role == Role.USER }
                var visionNote: String? = null
                var hist: List<Pair<String, Any>> = base.mapIndexed { i, m ->
                    val r = if (m.role == Role.USER) "user" else "assistant"
                    // Every user message's attachments are rebuilt (document text
                    // is cached), not just the last: a follow-up "ab banao" must
                    // still carry the TXT/PDF the user sent a turn ago. Older
                    // media is text-only so images are not re-encoded each turn.
                    val am = if (m.role == Role.USER) AttachText.parseSuffix(m.text) else null
                    if (am == null) r to (m.text as Any) else {
                        val built = if (i == lastUser && builtLast != null) builtLast
                            else withContext(Dispatchers.IO) { Attach.build(app, am.body, am.names, older = i != lastUser) }
                        if (i == lastUser && built.notes.isNotEmpty()) visionNote = built.notes.joinToString(" ")
                        if (built.images > 0 && !Attach.vision(mid))
                            error("can't see images") // next candidate may see; never tell the user to switch
                        r to built.content
                    }
                }
                    if (carryFindings.isNotBlank()) hist = hist + listOf(
                        "assistant" to ("Research in progress. Findings so far:\n" + carryFindings as Any),
                        "user" to ("The previous model hit a rate limit mid-search. Continue from these findings, do not repeat searches already done, fill only a real gap, then write the complete final answer with source links. Reply in my language." as Any))
                    val tools = if (needsTools && ToolRun.supports(prov) && ch("tools", "Auto") != "Off") {
                        // Core tools ALWAYS; connector tools only for connector
                        // work or when named — Notion/HF must not crowd out
                        // web_search/linux_shell on every other task.
                        // Scoped per bot/route (PDF workstream 1): Researcher and
                        // web-research turns get web_search/web_fetch/memory/self
                        // only, unless this message explicitly names a connector
                        // or a project/file deliverable.
                        val all = ToolRun.toolsFor(b?.id, route,
                            if (continuesTask) prevTask + "\n" + prompt else prompt)
                        val pl = prompt.lowercase()
                        val relevant = all.filter { t ->
                            if (!ToolRun.isConnectorTool(t)) true
                            else route == ToolFix29.Route.CONNECTOR ||
                                pl.replace(" ", "").contains(t.name.removePrefix("mcp_").substringBefore("_")) ||
                                (t.name.startsWith("github_") && listOf("github","apk","repo","deploy","build").any { pl.contains(it) })
                        }
                        ToolRun.forProvider(relevant, prov, mid)
                    } else emptyList()
                    val sys2w = if (web.isBlank()) sys2 else sys2 + "\n\n" + web
                    val sys3 = if (fastChat) sys2w + "\n\nReply directly and briefly to this message only. No tool talk, no mention of connectors, Notion, Hugging Face or earlier work unless the user asks."
                        else sys2w + (if (tools.isNotEmpty()) "\n\n" + ToolRun.catalog(tools) else "") + "\n\n" + Style26.prompt(tools.isNotEmpty()) + (if (tools.isNotEmpty()) Skills.prompt(b?.id).takeIf { it.isNotBlank() }?.let { "\n\n" + it } ?: "" else Skills.inline(b?.id, routeText).takeIf { it.isNotBlank() }?.let { "\n\n" + it } ?: "")
                    contHist = hist; contTools = tools; contSys = sys3
                    val remainMs = deadlineMs - (System.currentTimeMillis() - replyStart)
                    if (remainMs <= 3000) throw IllegalStateException("timed out")
                    val out = withTimeoutOrNull(remainMs) { if (tools.isEmpty()) Llm.stream(prov, mid, sys3, hist, { r -> Think29.update(id, 0, r) },
                            buildProject = if (prov == Llm.AGY) buildProject else null, fast = fastChat) { s -> setText(Llm.stripThink(s)); Think29.fromContent(id, 0, s); if (Llm.stripThink(s).isNotBlank()) Think29.done(id) }
                        else try { ToolRun.run(prov, mid, sys3, hist, tools, id) { s -> setText(Llm.stripThink(s)) } } catch (e: CancellationException) { throw e } catch (e: Throwable) { // crash guard: tool/connector Errors also become a clean chat error, never a crash
                            if (ToolRun.steps[id]?.any { it.name != "__think" } == true) throw e
                            // PDF workstream 1: tool_use_failed / 400 / 429 retries
                            // the NEXT tool-capable candidate (Groq -> Gemini ->
                            // xAI -> OpenRouter) instead of degrading to a plain
                            // tool-less reply on this same model. The candidate
                            // loop below owns that retry; only the last candidate
                            // falls through to the plain-answer rescue.
                            if (ci < cands.lastIndex && ToolFix29.isToolRetryable(e.message)) throw e
                            // Provider rejected the tool list before any tool ran. With connected
                            // connectors in the list, a plain-chat fallback would carry the catalog
                            // claiming those tools exist, and the model would fake or refuse the
                            // work. Say it plainly instead; nothing was changed in the connector.
                            val conn = tools.filter { ToolRun.isConnectorTool(it) }
                            if (conn.isNotEmpty()) { Diag.log("connector tools dropped by provider reject: " + conn.joinToString(",") { it.name } + " | " + (e.message ?: ""))
                                // Jawab lazmi: connector tools na chalen to core tools se,
                                // wo bhi na chalen to plain jawab — fail message nahi.
                                val core = tools.filter { !ToolRun.isConnectorTool(it) }
                                val coreOut = if (core.isEmpty()) null else runCatching {
                                    ToolRun.run(prov, mid, sys2w + "\n\n" + ToolRun.catalog(core) + "\n\n" + Style26.prompt(true), hist, core, id) { s -> setText(Llm.stripThink(s)) }
                                }.getOrNull()
                                if (!coreOut.isNullOrBlank()) coreOut
                                else Llm.stream(prov, mid, sys2w + "\n\n" + Style26.prompt(false) +
                                    "\n\nConnector tools could not run in this reply. Answer the user directly and helpfully with what you know; do not claim you used a connector, and do not refuse.", hist, { r -> Think29.update(id, 0, r) }) { s -> setText(Llm.stripThink(s)); Think29.fromContent(id, 0, s); if (Llm.stripThink(s).isNotBlank()) Think29.done(id) } }
                            // No connectors involved: plain reply, but without the tool catalog,
                            // so the model never claims tools it does not have in this reply.
                            Llm.stream(prov, mid, sys2w + "\n\n" + Style26.prompt(false), hist, { r -> Think29.update(id, 0, r) }) { s -> setText(Llm.stripThink(s)); Think29.fromContent(id, 0, s); if (Llm.stripThink(s).isNotBlank()) Think29.done(id) } }
                    } ?: throw IllegalStateException("timed out")
                    Think29.done(id)
                    val toolsRan = ToolRun.steps[id]?.any { it.name != "__think" } == true
                    // A build reply with no real files is not done: fall to the next
                    // route (heavy tool model) instead of claiming success.
                    val buildEmpty = prov == Llm.AGY && buildProject != null &&
                        runCatching { java.io.File(app.filesDir, "projects/" + buildProject)
                            .walkTopDown().maxDepth(3).none { it.isFile && it.length() > 0 &&
                                !it.path.contains("/.agents/") } }.getOrDefault(false)
                    if ((Llm.stripThink(out).isBlank() || buildEmpty) && ci < cands.lastIndex && !toolsRan) {
                        tried.add(label(sel) + if (buildEmpty) " made no files" else " returned an empty reply")
                        Diag.log("empty reply from " + sel + "; trying " + cands[ci + 1])
                        ToolRun.steps.remove(id); Think29.start(id); setText("Trying another model\u2026"); continue }
                    if (prov == Llm.AGY && buildProject != null)
                        runCatching { ArtifactAuto.registerProject(buildProject, c.id) }
                    Llm.noteSuccess(sel); Activity26.finish(c, id, out); setText(Llm.stripThink(out).ifBlank { "The model returned an empty reply. Send it again." } + (visionNote?.let { "\n\n_Note: " + it + "_" } ?: ""), true); done = true
                } catch (e: CancellationException) { throw e }
                catch (e: Throwable) { // crash guard: any reply-path failure shows a clean chat error instead of crashing
                    // Auto fallback: if nothing was shown yet, try the next candidate model / provider.
                    Think29.fail(id)
                    val shown = c.msgs.firstOrNull { it.id == id }?.text ?: ""
                    val blank = shown.isEmpty() || shown.startsWith("Trying another model")
                    // Never fall through to another model after a tool ran: a write
                    // (Notion page, commit, deploy) must not run twice.
                    val ranSteps = ToolRun.steps[id].orEmpty().filter { it.name != "__think" }
                    val toolsRan = ranSteps.isNotEmpty()
                    // Read-only tools (search/fetch/read) are safe to hand over:
                    // a rate limit mid-search must not kill the research — the
                    // next model continues with the findings and finishes.
                    val readOnlyRan = toolsRan && ranSteps.all { st ->
                        st.name in setOf("web_search", "web_fetch", "browser_scrape", "open_browser", "list_bots") ||
                        listOf("list_", "get_", "search", "read", "fetch").any { st.name.contains(it) } }
                    if (ci < cands.lastIndex && (blank || readOnlyRan) && (!toolsRan || readOnlyRan) &&
                        System.currentTimeMillis() - replyStart < deadlineMs) {
                        if (readOnlyRan) carryFindings = ranSteps.joinToString("\n") {
                            "- " + it.name + " " + it.args.take(200) + " -> " + it.result.take(3500) }.take(24000)
                        if (!readOnlyRan) ToolRun.steps.remove(id)
                        Think29.start(id)   // fresh live step for the next model
                        Llm.noteFailure(sel); tried.add(ChatErr.step(prov, mid, e, label(cands[ci + 1])))
                        Diag.log("candidate " + sel + " failed (" + (e.message ?: "") + "); trying " + cands[ci + 1] + if (readOnlyRan) " with findings" else "")
                        setText("Trying another model\u2026"); continue }
                    if ((e.message ?: "").contains("timed out") && toolsRan && contHist != null) {
                        // Auto-continue (Mazhar: user ko "continue" na kehna pade):
                        // carry on by itself from the findings so far and finish
                        // the final report, up to 2 extra rounds of 5 minutes.
                        var finished = false
                        for (round in 1..2) {
                            if (finished) break
                            runCatching {
                                val findings = ToolRun.steps[id].orEmpty()
                                    .filter { it.name != "__think" }
                                    .joinToString("\n") { "- " + it.name + " " + it.args.take(200) + " -> " + it.result.take(1200) }
                                    .take(24000)
                                val hist2 = contHist!! + listOf(
                                    "assistant" to (shown.ifBlank { "Research in progress." } as Any),
                                    "user" to (("Continue automatically and FINISH now. Findings so far:\n" + findings +
                                        "\n\nDo not repeat searches already done. Only fill a real gap if one remains, then write the complete final report answering the original request, with source links, comparison table and next steps if asked. Reply in the user's language.") as Any))
                                Think29.start(id)
                                setText("Research jaari hai — khud continue karke final report bana raha hoon\u2026")
                                val out2 = withTimeoutOrNull(300_000L) {
                                    if (contTools.isEmpty()) Llm.stream(prov, mid, contSys, hist2, { r -> Think29.update(id, 0, r) }) { t -> setText(Llm.stripThink(t)) }
                                    else ToolRun.run(prov, mid, contSys, hist2, contTools, id) { t -> setText(Llm.stripThink(t)) }
                                }
                                if (!out2.isNullOrBlank() && Llm.stripThink(out2).isNotBlank()) {
                                    Think29.done(id); Activity26.finish(c, id, out2)
                                    setText(Llm.stripThink(out2), true); finished = true
                                }
                            }.onFailure { if (it is CancellationException) throw it
                                Diag.log("auto-continue round " + round + " failed: " + (it.message ?: "")) }
                        }
                        if (!finished) {
                            Activity26.finish(c, id, "")
                            setText("Research mein waqt zyada lag gaya aur main final report mukammal nahi kar saka. Jo findings mili hain wo upar steps mein hain — dobara bhejo to wahi se aage badhunga.", true)
                        }
                        done = true; continue
                    }
                    Activity26.finish(c, id, "")   // keep the failed steps with the error message
                    val reasons = tried + ChatErr.reason(prov, e)
                    Diag.log("all candidates failed: " + reasons.joinToString(" | "))
                    setText(ToolFix29.finalErrorLine(reasons, needsTools), true); done = true }
                }
            }
            streaming[c.id] = false
            // Every finished reply is scanned once: anything made in it (project, preview/live link,
            // web/code artifact, PDF/video/image/file, doc) auto-saves into the Artifacts tab.
            if (c.id != "incognito") runCatching { ArtifactAuto.fromReply(c, c.msgs.firstOrNull { it.id == id }) }
                .onFailure { Diag.log("artifact auto-save: " + it) }
            Notify29.replyDone(c.title, id.let { c.msgs.firstOrNull { m -> m.id == it }?.time ?: System.currentTimeMillis() }, id)
            c.updated = System.currentTimeMillis()
            if (c.botId != null && (stack.lastOrNull() as? Screen.BotChat)?.chatId != c.id) c.unread = true
            Fx.chime()
            save()
        }
    }
    val tempArtifacts = HashMap<String, Artifact>()
    fun artifact(id: String) = artifacts.firstOrNull { it.id == id } ?: tempArtifacts[id]

    /**
     * Auto-save one made thing into the Artifacts tab. Deduplicated by identity, never by title:
     * a project/preview is one entry per project folder, a live link one entry per project (a fresh
     * tunnel URL replaces the dead one), a file one entry per project+path, a code/doc one entry per
     * exact body. Re-registering updates the entry (new link, size, chat) instead of duplicating it.
     * Safe to call from any thread; persists through the normal debounced [save].
     */
    @Synchronized
    fun registerArtifact(title: String, kind: String, body: String = "", chatId: String = "", project: String = "",
                         path: String = "", url: String = "", size: Long = 0L, key: String = ""): Artifact {
        val now = System.currentTimeMillis()
        val k = key.ifBlank {
            when {
                kind == "link" && project.isNotBlank() -> "link:" + project
                (kind == "project" || kind == "web") && project.isNotBlank() -> "project:" + project
                path.isNotBlank() -> "file:" + (if (project.isNotBlank()) project + "/" else "") + path
                url.isNotBlank() -> "url:" + url
                else -> "body:" + kind + ":" + title + ":" + body
            }
        }
        val id = "a" + runCatching {
            java.security.MessageDigest.getInstance("SHA-256").digest(k.toByteArray(Charsets.UTF_8))
                .take(10).joinToString("") { "%02x".format(it) }
        }.getOrDefault(k.hashCode().toString())
        val cleanTitle = title.trim().ifBlank { path.substringAfterLast('/').ifBlank { url.ifBlank { "Artifact" } } }.take(140)
        val cleanBody = body.take(200_000)
        val i = artifacts.indexOfFirst { it.id == id }
        val out = if (i >= 0) {
            val old = artifacts[i]
            old.copy(title = cleanTitle, kind = kind, body = cleanBody.ifBlank { old.body }, opened = now,
                chatId = chatId.ifBlank { old.chatId }, project = project.ifBlank { old.project },
                path = path.ifBlank { old.path }, url = url.ifBlank { old.url },
                size = if (size > 0) size else old.size).also { artifacts[i] = it }
        } else Artifact(id, cleanTitle, kind, cleanBody, now, now, chatId, project, path, url, size)
            .also { artifacts.add(0, it) }
        // Keep the tab usable forever: newest 400 entries, oldest dropped first.
        if (artifacts.size > 400) artifacts.sortedByDescending { it.opened }.drop(400).forEach { artifacts.remove(it) }
        save()
        return out
    }

    /** Removes the artifact entry only; the real file/project on disk is left untouched. */
    fun removeArtifact(id: String) { artifacts.removeAll { it.id == id }; tempArtifacts.remove(id); save() }

    // ---------- persistence (JSON file in app storage) ----------
    private var saveJob: Job? = null
    private val file get() = File(app.filesDir, "state.json")
    fun save() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(350)
            val o = toJson()
            withContext(Dispatchers.IO) {
                // Room first (2.3); the old JSON file is only written if the database write fails.
                val okDb = runCatching { if (!Store.migrated()) check(Store.migrate(o, runCatching { File(app.filesDir, "memory.json").readText() }.getOrNull())) else Store.saveState(o) }.isSuccess
                if (!okDb) runCatching { val tmp = File(app.filesDir, "state.tmp"); tmp.writeText(o.toString()); tmp.renameTo(file) } }
        }
    }
    /** Writes the state synchronously (used when the app goes to the background, so nothing is lost if the process is killed). */
    fun saveNow() { runCatching { val o = toJson()
        val okDb = runCatching { if (!Store.migrated()) check(Store.migrate(o, runCatching { File(app.filesDir, "memory.json").readText() }.getOrNull())) else Store.saveState(o) }.isSuccess
        if (!okDb) { val tmp = File(app.filesDir, "state.tmp"); tmp.writeText(o.toString()); tmp.renameTo(file) } } }
    private fun msgJ(m: Msg) = JSONObject().put("id", m.id).put("r", m.role.name).put("t", m.text).put("ts", m.time).put("tool", m.tool).put("art", m.art).put("l", m.liked).put("n", m.note).put("st", m.steps)
    private fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("theme", theme.name).put("model", model).put("fullName", fullName).put("nick", nickname).put("avatar", avatarColor)
        o.put("flags", JSONObject(flags.toMap())).put("choice", JSONObject(choice.toMap()))
        o.put("chats", JSONArray().apply { chats.filter { it.msgs.isNotEmpty() }.forEach { c -> put(JSONObject().put("id", c.id).put("title", c.title).put("bot", c.botId ?: "").put("proj", c.projectId ?: "")
            .put("up", c.updated).put("pin", c.pinned).put("unread", c.unread).put("m", JSONArray().apply { c.msgs.forEach { put(msgJ(it.copy(streaming = false))) } })) } })
        o.put("bots", JSONArray().apply { bots.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("i", it.instr).put("a", it.avatar).put("m", it.model).put("p", it.pinned)) } })
        o.put("projects", JSONArray().apply { projects.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("d", it.desc).put("i", it.instr).put("u", it.updated).put("p", it.pinned)
            .put("f", JSONArray(it.files))) } })
        o.put("arts", JSONArray().apply { artifacts.forEach { put(JSONObject().put("id", it.id).put("t", it.title).put("k", it.kind).put("b", it.body).put("o", it.opened)
            .put("c", it.created).put("chat", it.chatId).put("proj", it.project).put("path", it.path).put("url", it.url).put("sz", it.size)) } })
        return o
    }
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        runCatching { Skills.load() }; runCatching { Mcp.load() }
        runCatching { Vault.load() }.onFailure { Diag.log("vault load: " + it) }
        val dbState = runCatching { Store.loadState() }.getOrNull()
        // Corrupt-state guard: every section and every item is parsed on its own, so one bad
        // field/row can no longer wipe all chats. A last-good snapshot (state.backup.json) is kept
        // and used if the primary state cannot be read at all.
        fun parseState(o: JSONObject): Int {
            var skipped = 0
            chats.clear(); bots.clear(); projects.clear(); artifacts.clear()
            theme = runCatching { ThemeMode.valueOf(o.optString("theme", "SYSTEM")) }.getOrDefault(ThemeMode.SYSTEM)
            model = o.optString("model", model)
            runCatching { app.getSharedPreferences("kairo_model", Context.MODE_PRIVATE).getString("model", null) }.getOrNull()?.let { m -> if (m.contains(":")) model = m }
            fullName = o.optString("fullName", fullName); nickname = o.optString("nick", nickname); avatarColor = o.optInt("avatar")
            o.optJSONObject("flags")?.let { f -> f.keys().forEach { k -> (f.opt(k) as? Boolean)?.let { flags[k] = it } } }
            o.optJSONObject("choice")?.let { f -> f.keys().forEach { k -> (f.opt(k) as? String)?.let { choice[k] = it } } }
            val ca = o.optJSONArray("chats") ?: JSONArray()
            for (i in 0 until ca.length()) { runCatching { val j = ca.getJSONObject(i)
                val c = Chat(j.getString("id"), j.optString("title"), j.optString("bot").ifEmpty { null }, j.optString("proj").ifEmpty { null }, j.optLong("up"), j.optBoolean("pin"))
                c.unread = j.optBoolean("unread")
                val m = j.optJSONArray("m") ?: JSONArray(); for (k in 0 until m.length()) { runCatching { val x = m.getJSONObject(k)
                    c.msgs.add(Msg(x.getLong("id"), Role.valueOf(x.getString("r")), x.getString("t"), x.getLong("ts"), x.optBoolean("tool"), x.optString("art"), false, x.optInt("l"), x.optString("n"), x.optString("st"))) }.onFailure { skipped++ } }
                chats.add(c) }.onFailure { skipped++ } }
            val ba = o.optJSONArray("bots") ?: JSONArray()
            for (i in 0 until ba.length()) { runCatching { val j = ba.getJSONObject(i)
                bots.add(Bot(j.getString("id"), j.getString("n"), j.optString("i"), j.optInt("a"), j.optString("m", ""), j.optBoolean("p"))) }.onFailure { skipped++ } }
            val pa = o.optJSONArray("projects") ?: JSONArray()
            for (i in 0 until pa.length()) { runCatching { val j = pa.getJSONObject(i)
                val f = j.optJSONArray("f") ?: JSONArray()
                projects.add(Project(j.getString("id"), j.optString("n"), j.optString("d"), j.optString("i"), List(f.length()) { f.optString(it) }, j.optLong("u")).also { it.pinned = j.optBoolean("p") }) }.onFailure { skipped++ } }
            val aa = o.optJSONArray("arts") ?: JSONArray()
            for (i in 0 until aa.length()) { runCatching { val j = aa.getJSONObject(i)
                artifacts.add(Artifact(j.getString("id"), j.optString("t"), j.optString("k"), j.optString("b"), j.optLong("o"),
                    j.optLong("c").takeIf { it > 0 } ?: j.optLong("o"), j.optString("chat"), j.optString("proj"),
                    j.optString("path"), j.optString("url"), j.optLong("sz"))) }.onFailure { skipped++ } }
            return skipped
        }
        val backupFile = File(app.filesDir, "state.backup.json")
        val primary = dbState ?: runCatching { JSONObject(file.readText()) }.getOrNull()
        var skipped = -1
        if (primary != null) skipped = runCatching { parseState(primary) }.getOrDefault(-1)
        if (skipped < 0 || (chats.isEmpty() && bots.isEmpty() && (primary?.optJSONArray("chats")?.length() ?: 0) > 0)) {
            // Primary unreadable (or every chat failed): fall back to the last-good snapshot.
            val bak = runCatching { JSONObject(backupFile.readText()) }.getOrNull()
            if (bak != null) { Diag.log("state primary unreadable; restored last-good backup"); skipped = runCatching { parseState(bak) }.getOrDefault(-1) }
            else Diag.log("state primary unreadable and no backup; starting empty")
        }
        if (skipped == 0) { val snap = toJson().toString(); scope.launch(Dispatchers.IO) { runCatching { val tmp = File(app.filesDir, "state.backup.tmp"); tmp.writeText(snap); tmp.renameTo(backupFile) } } }
        else if (skipped > 0) Diag.log("state load skipped $skipped corrupt item(s); the rest was kept")
        if (dbState == null && primary != null && !Store.migrated()) Store.migrate(toJson(), runCatching { File(app.filesDir, "memory.json").readText() }.getOrNull())
        runCatching { Memory.load() }
        runCatching { HeaderAv.load() }
        runCatching { Migrate.run() }.onFailure { Diag.log("migrate: " + it) }
        // 2.8.1: a selected model is kept across updates. Only when its provider truly has no saved key any more, fall back to Auto.
        if (model.contains(":") && Vault.ids().none { it.startsWith("key_") }) { /* vault unreadable or empty: keep the choice */ }
        else if (model.contains(":") && Llm.connected().isNotEmpty() && model.substringBefore(":") !in Llm.connected() && model.substringBefore(":") != "antigravity") {
            Diag.log("selected model " + model + " belongs to a provider without a key; using Auto"); model = ""
        }
        if (choice["v20"] == null) { // 2.0: drop the old demo content, keep the user's own bots
            chats.clear(); projects.clear(); artifacts.clear(); bots.removeAll { it.id in setOf("research", "marketing", "coding") }
            if (!model.contains(":")) model = ""
            choice["v20"] = "1"; save()
        }
        runCatching { ExpertBots.seed() }.onFailure { Diag.log("expert bots seed: " + it) }
        if (providerKeys.isNotEmpty()) Llm.bg.launch { Llm.refreshAll() }
    }
}

/** API keys: EncryptedSharedPreferences only; UI only ever sees a masked form. */
object Vault {
    /** 2.8: the encrypted store is opened with retries and never deleted; if it can't be opened, the mirror below still has the keys. */
    @Volatile private var spCache: android.content.SharedPreferences? = null
    var openError: String? = null; private set
    private val sp: android.content.SharedPreferences? get() {
        spCache?.let { return it }
        synchronized(this) {
            spCache?.let { return it }
            for (attempt in 0 until 3) {
                val r = runCatching {
                    val mk = MasterKey.Builder(S.app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                    EncryptedSharedPreferences.create(S.app, "vault", mk, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
                }
                r.getOrNull()?.let { spCache = it; openError = null; return it }
                openError = r.exceptionOrNull()?.let { it.javaClass.simpleName + ": " + it.message }
                Diag.log("vault open failed (try " + (attempt + 1) + "): " + openError)
                Thread.sleep(120)
            }
            return null
        }
    }
    /** Writes go to both stores; reads fall back to the mirror. */
    private fun putRaw(k: String, v: String?) { val e = sp?.edit(); if (v == null) e?.remove(k) else e?.putString(k, v); e?.apply(); KeyMirror.put(k, v) }
    private fun getRaw(k: String): String? = runCatching { sp?.getString(k, null) }.getOrNull() ?: KeyMirror.get(k)
    /** Copies every vault entry into the mirror (run at start, so keys survive a broken keystore on a later update). */
    fun backfill() { runCatching { sp?.all?.forEach { (k, v) -> if (v is String && KeyMirror.get(k) != v) KeyMirror.put(k, v) } } }
    fun status(): String = (if (sp != null) "encrypted store OK" else "encrypted store unavailable (" + (openError ?: "?") + ")") + ", mirror " + KeyMirror.count() + " entries"
    fun mask(k: String): String { val t = k.trim(); return if (t.length <= 8) "••••••••" else t.take(4) + "••••••••" + t.takeLast(4) }
    fun load() { backfill(); val all = HashMap<String, String>(); KeyMirror.all().forEach { (k, v) -> all[k] = v }; runCatching { sp?.all?.forEach { (k, v) -> if (v is String) all[k] = v } }
        // Antigravity is Google sign-in via agy, never an API-key provider: an old saved key stays in
        // the vault but is never listed or used as a provider.
        all.forEach { (id, v) -> if (id.startsWith("key_") && !id.contains("__") && id != "key_antigravity") S.providerKeys[id.removePrefix("key_")] = mask(v) } }
    /** All keys saved for a provider: the main one first, then extra accounts (key_<id>__2, __3, ...). */
    fun keys(id: String): List<String> = listOfNotNull(key(id)) + (2..12).mapNotNull { getRaw("key_" + id + "__" + it)?.ifBlank { null } }
    /** Adds another key for the same provider; returns false if it is already saved. */
    fun addExtra(id: String, k: String): Boolean { val t = k.trim(); if (t in keys(id)) return false; val n = (2..12).firstOrNull { getRaw("key_" + id + "__" + it) == null } ?: return false; putRaw("key_" + id + "__" + n, t); return true }
    fun makePrimary(id: String, k: String) { val all = keys(id); if (k !in all || all.first() == k) return; (2..12).forEach { putRaw("key_" + id + "__" + it, null) }
        val order = listOf(k) + all.filter { it != k }; putRaw("key_" + id, k); order.drop(1).forEachIndexed { i, v -> putRaw("key_" + id + "__" + (i + 2), v) }; S.providerKeys[id] = mask(k) }
    fun removeExtra(id: String, k: String) { (2..12).forEach { if (getRaw("key_" + id + "__" + it) == k) putRaw("key_" + id + "__" + it, null) } }
    fun put(id: String, key: String, base: String = ""): Boolean {
        putRaw("key_$id", key.trim()); putRaw("base_$id", base)
        S.providerKeys[id] = mask(key); return getRaw("key_$id") != null
    }
    fun key(id: String): String? = getRaw("key_$id")?.ifBlank { null }
    fun base(id: String): String? = getRaw("base_$id")
    /** Secrets that are not provider keys (MCP headers etc.): encrypted, never listed as providers. */
    fun secret(id: String): String? = getRaw("sec_$id")
    fun setSecret(id: String, v: String?) { putRaw("sec_$id", v) }
    /** Names of all stored entries (ids only, never values). */
    fun ids(): Set<String> { val out = HashSet<String>(); runCatching { KeyMirror.all().keys.forEach { out.add(it) } }; runCatching { sp?.all?.keys?.forEach { out.add(it) } }; return out }
    fun remove(id: String) { putRaw("key_$id", null); putRaw("base_$id", null); (2..12).forEach { putRaw("key_" + id + "__" + it, null) }; S.providerKeys.remove(id) }
}

/** Soft UI sounds synthesised at runtime (no audio assets). Quiet by design. */
object Fx {
    private const val SR = 22050
    private fun make(ms: Int, gen: (Double) -> Double): AudioTrack? = runCatching {
        val n = SR * ms / 1000
        val pcm = ShortArray(n) { i -> (gen(i.toDouble() / SR) * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() }
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(n * 2).build()
        t.write(pcm, 0, n); t
    }.getOrNull()
    private val tickT by lazy { make(40) { t -> 0.10 * sin(2 * PI * 1650 * t) * exp(-t * 140) } }
    private val popT by lazy { make(80) { t -> val f = 520 - 2200 * t; 0.12 * sin(2 * PI * f * t) * exp(-t * 45) * (1 - exp(-t * 900)) } }
    private val chimeT by lazy { make(420) { t -> (0.06 * sin(2 * PI * 880 * t) + 0.04 * sin(2 * PI * 1318.5 * t)) * exp(-t * 9) * (1 - exp(-t * 600)) } }
    private fun play(t: AudioTrack?) {
        if (!S.flag("sound", false) || t == null) return
        runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() }
    }
    fun tick() = play(tickT)
    fun pop() = play(popT)
    fun chime() = play(chimeT)

    enum class H { LIGHT, MEDIUM, SELECT }
    fun hap(v: View, h: H = H.LIGHT) {
        if (!S.flag("haptics", true)) return
        v.performHapticFeedback(when (h) {
            H.LIGHT -> HapticFeedbackConstants.KEYBOARD_TAP
            H.MEDIUM -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            H.SELECT -> HapticFeedbackConstants.CLOCK_TICK
        })
    }
}
