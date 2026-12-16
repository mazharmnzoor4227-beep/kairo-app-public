package com.mazharansari.lumi

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazharansari.lumi.yachiyo.YachiyoVoice
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/* Lumi 2.0 engine: real provider chat (streaming), free-model discovery, bot brains, memory. */

/** A selectable model. paid = it bills the user's own key; Auto never picks paid models by itself. */
data class FreeModel(val provider: String, val id: String, val name: String, val ctx: Int, val paid: Boolean = false)

object Llm {
    val cache = mutableStateListOf<FreeModel>()
    val bg = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Antigravity (agy CLI) as a chat provider: no API key, Google sign-in inside Axion Linux.
     *  Selection is "antigravity:antigravity"; replies come from `agy -p` all at once (no streaming)
     *  and Axion's own tool/agent loop does not run on this route (see ToolRun.supports). */
    const val AGY = "antigravity"
    const val AGY_SEL = "antigravity:antigravity"
    fun agySignedIn() = Antigravity.signedIn == true
    /** One auto-probe of agy sign-in state per process (picker / first chat after a restart, when the
     *  signed-in state is not known yet). Manual Check sign-in and the sign-in flow always re-check. */
    suspend fun ensureAntigravity() {
        Antigravity.refresh()
        if (Antigravity.signedIn == null && !Antigravity.signInProbed && Antigravity.installed())
            runCatching { Antigravity.checkSignIn() }
    }
    /** Antigravity becomes the default model only when signed in and no other provider is connected
     *  and the user has not picked a model themselves. Never overrides a manual pick or Auto-with-keys. */
    fun maybeDefaultAntigravity() {
        if (agySignedIn() && !S.model.contains(":") && connected().none { it != AGY }) {
            S.model = AGY_SEL; S.save(); Diag.log("antigravity signed in and no other provider; default model = " + AGY_SEL)
        }
    }

    fun base(p: String): String? = when (p) {
        "groq" -> "https://api.groq.com/openai/v1"
        "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai"
        "openrouter" -> "https://openrouter.ai/api/v1"
        "openai" -> "https://api.openai.com/v1"
        "xai" -> "https://api.x.ai/v1"
        "deepseek" -> "https://api.deepseek.com/v1"
        "mistral" -> "https://api.mistral.ai/v1"
        "together" -> "https://api.together.xyz/v1"
        "cerebras" -> "https://api.cerebras.ai/v1"
        "cohere" -> "https://api.cohere.ai/compatibility/v1"
        "perplexity" -> "https://api.perplexity.ai"
        "anthropic" -> "https://api.anthropic.com/v1"
        "ollama" -> Vault.key("ollama")?.trim()?.trimEnd('/')?.let { if (it.endsWith("/v1")) it else "$it/v1" }
        "custom" -> Vault.base("custom")?.trim()?.trimEnd('/')?.ifBlank { null }
        else -> null
    }

    fun conn(url: String, key: String, p: String, post: String?, accept: String = "text/event-stream"): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 30000 // first-token budget; stream readers widen it after data starts
        if (p == "anthropic") { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01") }
        // Gemini: x-goog-api-key only. New AI Studio auth keys (AQ....) are
        // rejected as Bearer on the OpenAI-compatible route ("Multiple
        // authentication credentials" / 401); the native header works for
        // both AQ. auth keys and old AIza standard keys.
        else if (p == "gemini" && key.isNotBlank()) c.setRequestProperty("x-goog-api-key", key)
        else if (p != "ollama" && key.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $key")
        if (p == "openrouter") { c.setRequestProperty("X-Title", Brand.NAME) }
        if (accept == "text/event-stream") { c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("Cache-Control", "no-cache") }
        if (post != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", accept); c.outputStream.use { it.write(post.toByteArray()) } }
        return c
    }

    fun errText(c: HttpURLConnection): String {
        val code = c.responseCode
        val body = runCatching { c.errorStream?.bufferedReader()?.readText() ?: "" }.getOrDefault("")
        val msg = runCatching { JSONObject(body).let { o -> o.optJSONObject("error")?.optString("message") ?: o.optString("message") } }.getOrNull()?.ifBlank { null }
        return "HTTP " + code + (msg?.let { ": " + it.take(220) } ?: "")
    }

    private val NOT_CHAT = listOf("embed", "tts", "whisper", "image", "imagen", "veo", "aqa", "guard", "moderation", "rerank", "audio", "transcri", "learnlm", "orpheus", "playai", "computer-use", "-live", "native-audio", "distil")
    /** Providers with no free tier: their models are listed as paid (pickable, never auto-picked). */
    val PAID_ONLY = setOf("openai", "anthropic", "xai", "deepseek", "together", "perplexity")

    /** Models for the picker: free ones for free-tier providers, the real list (marked paid) for paid providers. */
    suspend fun freeModels(p: String): Result<List<FreeModel>> {
        if (p == AGY) return Result.failure(IllegalStateException("Antigravity uses Google sign-in, not an API key."))
        val keys = Vault.keys(p).ifEmpty { return Result.failure(IllegalStateException("No key saved")) }
        val b = base(p) ?: return Result.failure(IllegalStateException("Unknown provider"))
        // Any saved key may list models: a dead/limited primary must not hide the
        // provider while another account key still works.
        var r: Result<List<FreeModel>> = Result.failure(IllegalStateException("No key saved"))
        for (k in keys) { r = fetchModels(p, k, b); if (r.isSuccess) break }
        // Model list must ALWAYS show for a connected provider (Mazhar 2026-12-14:
        // key set, model show nahi ho raha). If /models fails or the free filter
        // empties it, fall back to the provider's known models + default.
        if (r.isFailure || r.getOrNull().isNullOrEmpty()) {
            val known = knownModels(p)
            if (known.isNotEmpty()) return Result.success(known)
        }
        return r
    }

    /** Known models for a provider (catalogue + default), live list or not. */
    fun knownModels(p: String): List<FreeModel> {
        val ids = LinkedHashSet<String>()
        DEFAULTS[p]?.let { ids.add(it) }
        S.providers.firstOrNull { it.id == p }?.models?.forEach { ids.add(live("$p:$it").substringAfter(":")) }
        ToolFix29.FALLBACKS[p]?.forEach { ids.add(it) }
        return ids.map { FreeModel(p, it, it, 0, paid = p in PAID_ONLY) }
    }
    /** Every model the picker can show right now: live cache first, known fallback
     *  for any connected provider the live list missed. Never empty when connected. */
    // Sirf test-shuda model: asal chhota jawab aaye tab hi picker mein dikhe.
    val testedOk = mutableStateListOf<String>()
    var probing by mutableStateOf(false)
    private fun loadTested() {
        val now = System.currentTimeMillis()
        (S.choice["testedModels"] ?: "").split(";").forEach { e ->
            val parts = e.split("=")
            if (parts.size == 2 && now - (parts[1].toLongOrNull() ?: 0) < 6 * 3600_000L &&
                parts[0] !in testedOk) testedOk.add(parts[0])
        }
    }
    suspend fun probeModels() {
        loadTested()
        if (probing) return
        probing = true
        try {
            val now = System.currentTimeMillis()
            val fresh = (S.choice["testedModels"] ?: "").split(";")
                .mapNotNull { e -> e.split("=").takeIf { it.size == 2 } }
                .filter { now - (it[1].toLongOrNull() ?: 0) < 6 * 3600_000L }
                .associate { it[0] to it[1] }.toMutableMap()
            val todo = pickerModels().groupBy { it.provider }
                .flatMap { (_, l) -> l.sortedByDescending { ToolFix29.modelTier(it.id) }.take(8) }
                .filter { (it.provider + ":" + it.id) !in fresh }
            for (m in todo) {
                val sel = m.provider + ":" + m.id
                val ok = runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(25000) {
                        stream(m.provider, m.id, "Reply with exactly: OK",
                            listOf("user" to "OK?"), fast = true) {}.isNotBlank()
                    } == true
                }.getOrDefault(false)
                if (ok) { if (sel !in testedOk) testedOk.add(sel); fresh[sel] = now.toString() }
                else { testedOk.remove(sel); fresh.remove(sel) }
                S.choice["testedModels"] = fresh.entries.joinToString(";") { it.key + "=" + it.value }
                S.save()
            }
        } finally { probing = false }
    }
    fun pickerModels(): List<FreeModel> {
        val out = LinkedHashMap<String, FreeModel>()
        cache.forEach { out[it.provider + ":" + it.id] = it }
        connected().filter { it != AGY }.forEach { p ->
            if (out.values.none { it.provider == p }) knownModels(p).forEach { out[p + ":" + it.id] = it }
        }
        return out.values.toList()
    }
    // Circuit breaker (LiteLLM/OpenRouter-style): a model/provider that just failed
    // cools down for 2 minutes and drops to the end of the ladder, so routing does
    // not keep hammering a dead route while a working one waits behind it.
    val coolUntil = HashMap<String, Long>()
    // PDF fix: model-only cooldown — one dead model must never block healthy
    // models on the same provider.
    fun noteFailure(sel: String) { coolUntil[sel] = System.currentTimeMillis() + 120_000 }
    fun noteSuccess(sel: String) { coolUntil.remove(sel) }
    fun cooling(sel: String): Boolean = (coolUntil[sel] ?: 0) > System.currentTimeMillis()

    /** Real key check before anything is saved: the provider's own model list must answer with this key
     *  (paid providers too, unlike freeModels). Success returns the listed models; failure means the key
     *  was rejected or the provider could not be reached, and the caller must not save it. */
    suspend fun verify(p: String, key: String, baseOverride: String = ""): Result<List<FreeModel>> {
        if (p == AGY) return Result.failure(IllegalStateException("Antigravity uses Google sign-in, not an API key. Sign in from Settings, Developer tools."))
        val name = S.providers.firstOrNull { it.id == p }?.name ?: p
        val b = when (p) {
            "ollama" -> baseOverride.ifBlank { key }.trim().trimEnd('/').takeIf { it.startsWith("http") }
                ?.let { if (it.endsWith("/v1")) it else "$it/v1" }
            "custom" -> baseOverride.trim().trimEnd('/').takeIf { it.startsWith("http") }
            else -> base(p)
        } ?: return Result.failure(IllegalStateException(
            if (p == "ollama" || p == "custom") "Add a valid base URL (starting with http) first." else "Unknown provider"))
        // OpenRouter's model list is public, so its key is checked on /auth/key first; only then are models listed.
        var r: Result<List<FreeModel>> = if (p == "openrouter") {
            val a = authCheck(p, key.trim(), "$b/auth/key")
            if (a.isFailure) Result.failure(a.exceptionOrNull() ?: IllegalStateException("error")) else fetchModels(p, key.trim(), b)
        } else fetchModels(p, if (p == "ollama") "" else key.trim(), b)
        // Perplexity may not list models; a 1-token chat ping is the light check there.
        val code = r.exceptionOrNull()?.message?.let { Regex("HTTP (\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        if (r.isFailure && p == "perplexity" && code in listOf(404, 405)) r = pingChat(p, key.trim(), b)
        return r.recoverCatching { e ->
            val msg = e.message ?: "error"
            when {
                msg.contains("HTTP 401") || msg.contains("HTTP 403") ->
                    error("This key was rejected by " + name + " (" + msg.take(90) + "). Check the key and try again. It was not saved.")
                e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException || e is javax.net.ssl.SSLException ->
                    error("Could not reach " + name + ". Check your internet connection and try again. The key was not saved.")
                else -> error("Could not verify this key with " + name + ": " + msg.take(110) + ". It was not saved.")
            }
        }
    }

    private suspend fun authCheck(p: String, key: String, url: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val c = conn(url, key, p, null, "application/json")
            if (c.responseCode !in 200..299) error(errText(c))
            c.inputStream.bufferedReader().readText()
            Unit
        }
    }

    private suspend fun pingChat(p: String, key: String, b: String): Result<List<FreeModel>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("model", DEFAULTS[p] ?: "sonar").put("max_tokens", 1)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
            val c = conn("$b/chat/completions", key, p, body.toString(), "application/json")
            if (c.responseCode !in 200..299) error(errText(c))
            emptyList<FreeModel>()
        }
    }

    private suspend fun fetchModels(p: String, key: String, b: String): Result<List<FreeModel>> = withContext(Dispatchers.IO) {
        runCatching {
            // Gemini model list on the NATIVE endpoint: AQ. auth keys verify here.
            val c = conn(if (p == "gemini") "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200" else "$b/models", key, p, null)
            if (c.responseCode !in 200..299) error(errText(c))
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val arr = o.optJSONArray("data") ?: o.optJSONArray("models") ?: JSONArray()
            val out = ArrayList<FreeModel>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val id = m.optString("id").ifEmpty { m.optString("name") }.removePrefix("models/")
                if (id.isEmpty() || NOT_CHAT.any { id.lowercase().contains(it) }) continue
                if (p == "gemini") { val meth = m.optJSONArray("supportedGenerationMethods")
                    if (meth != null && (0 until meth.length()).none { meth.optString(it) == "generateContent" }) continue }
                val paid = p in PAID_ONLY
                val include = paid || when (p) {
                    "openrouter" -> m.optJSONObject("pricing")?.let { pr -> (pr.optString("prompt").toDoubleOrNull() ?: 1.0) == 0.0 && (pr.optString("completion").toDoubleOrNull() ?: 1.0) == 0.0 } ?: id.endsWith(":free")
                    "gemini" -> id.startsWith("gemini") || id.startsWith("gemma")
                    else -> true // groq, cerebras, mistral, cohere, ollama, custom: free tier / local
                }
                if (include) out.add(FreeModel(p, id, m.optString("name").ifBlank { id }.removePrefix("models/"), m.optInt("context_length", m.optInt("context_window", 0)), paid))
            }
            out.sortedBy { it.name.lowercase() }
        }
    }

    fun put(p: String, l: List<FreeModel>) { cache.removeAll { it.provider == p }; cache.addAll(l) }

    suspend fun refreshAll(): List<String> {
        val errs = ArrayList<String>()
        connected().filter { it != AGY }.forEach { p -> freeModels(p).onSuccess { put(p, it) }.onFailure { errs.add(p + ": " + (it.message ?: "failed")) } }
        return errs
    }

    /** Saves the key's provider, lists its free models and picks a default when none is chosen yet. */
    /** Fallback model per provider when its free-model list can't be fetched. */
    val DEFAULTS = mapOf("antigravity" to "antigravity", "groq" to "openai/gpt-oss-120b", "gemini" to "gemini-2.5-flash", "openrouter" to "meta-llama/llama-3.3-70b-instruct:free", "cerebras" to "llama-3.3-70b",
        "mistral" to "mistral-small-latest", "openai" to "gpt-4o-mini", "anthropic" to "claude-3-5-haiku-latest", "xai" to "grok-3-mini", "deepseek" to "deepseek-chat", "together" to "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free", "cohere" to "command-r", "perplexity" to "sonar")
    var lastListError: String? = null
    /** Honest provider state (Mazhar 2026-12-15): a saved key is NOT "Connected"
     *  until the provider itself accepts it on a fresh check. id -> checking /
     *  verified / rejected / unreachable. */
    val keyState = androidx.compose.runtime.mutableStateMapOf<String, String>()
    suspend fun verifySaved() {
        val ids = connected().filter { it != AGY }
        kotlinx.coroutines.coroutineScope {
            ids.map { id -> async {
                if (keyState[id] == "checking") return@async
                keyState[id] = "checking"
                val k = Vault.keys(id).firstOrNull() ?: run { keyState.remove(id); return@async }
                verify(id, if (id == "ollama") "" else k, if (id == "ollama") k else (Vault.base(id) ?: ""))
                    .onSuccess { models -> keyState[id] = "verified"; if (models.isNotEmpty()) put(id, models) }
                    .onFailure { e -> keyState[id] =
                        if ((e.message ?: "").contains("rejected")) "rejected" else "unreachable" }
            } }.forEach { it.await() }
        }
    }
    /** Providers that can answer: a known base URL (or a saved custom base URL) and at least one saved key, main or extra account.
     *  Antigravity counts only while agy itself reports signed in; an old saved "antigravity" key never counts. */
    fun connected(): List<String> {
        val ids = LinkedHashSet<String>(S.providerKeys.keys)
        Vault.ids().forEach { k -> if (k.startsWith("key_")) ids.add(k.removePrefix("key_").substringBefore("__")) }
        if (Vault.base("custom")?.isNotBlank() == true) ids.add("custom")
        val keyed = ids.filter { p -> p != AGY && (base(p) != null || (p == "custom" && Vault.base("custom")?.isNotBlank() == true)) && Vault.keys(p).isNotEmpty() }
        return if (agySignedIn()) keyed + AGY else keyed
    }
    fun customBase() = Vault.base("custom")?.isNotBlank() == true
    /** Ordered models to try: the manual pick (if its provider is connected), then the best free model for the role, then each provider's best and default. */
    /** 2.5: Groq shut these down (llama-3.3-70b-versatile and llama-3.1-8b-instant on 2026-08-16, qwen3.6-27b on 2026-09-14, compound on 2026-09-21). Map them to Groq's recommended replacements. */
    val RETIRED = mapOf("groq:llama-3.3-70b-versatile" to "groq:openai/gpt-oss-120b", "groq:llama-3.1-8b-instant" to "groq:openai/gpt-oss-20b",
        "groq:qwen/qwen3.6-27b" to "groq:qwen/qwen3.8-27b", "groq:qwen/qwen3-32b" to "groq:qwen/qwen3.8-27b", "groq:meta-llama/llama-4-scout-17b-16e-instruct" to "groq:openai/gpt-oss-120b",
        "groq:groq/compound" to "groq:openai/gpt-oss-120b", "groq:groq/compound-mini" to "groq:openai/gpt-oss-20b")
    fun live(sel: String) = RETIRED[sel] ?: sel
    /**
     * Ordered models to try, with automatic fallback built in (2026-12-14 fix).
     * The pool is deep — manual pick, role pick, every connected provider's pick,
     * default, extra cached models and known fallbacks — so one tool-list rejection
     * plus one OpenRouter 502 can never end the reply the way the old two-candidate
     * list did. Ordering follows the task: heavy work starts on a big model, a small
     * ask on a small/fast one (ToolFix29.orderPool); a manual pick stays first.
     * Antigravity: connector/tool work routes to a tool-capable model automatically
     * (agy -p cannot run Axion tools), plain chat keeps agy first, and either way a
     * failure falls through to the next model instead of stopping.
     */
    fun candidates(manual: String?, role: Brain.BotRole, taskText: String = "",
                   needsTools: Boolean = false,
                   route: ToolFix29.Route = ToolFix29.Route.CHAT, needsVision: Boolean = false): List<String> {
        val con = connected()
        val manualSel = manual?.takeIf { it.substringBefore(":") in con }?.let { live(it) }
        // Mazhar 2026-12-15: choose kiya hua model hi chale — manual pick par
        // koi doosra provider/model jawab nahi dega, fail ho to wahi error dikhe.
        // One capability exception (PDF vision guard): a text-only / agy manual
        // pick physically cannot see an image, so vision work falls through to
        // the Auto vision ladder instead of failing on that one candidate.
        // Manual pick runs FIRST (never pushed behind routing/seeds); the
        // Auto ladder stays behind it only as failover if it errors/rate-limits.
        val manualFirst = manualSel?.takeIf { !(needsVision &&
            (it.substringBefore(":") == AGY || !Attach.vision(it.substringAfter(":")))) }
        val agyManual = manualSel != null && manualSel.substringBefore(":") == AGY
        // PDF workstreams 1+2 seeds: always in the ladder when their provider is
        // connected, even if the picker cache is empty or the model carries the
        // paid flag (xAI). Groq retired llama-3.3-70b-versatile, so live() maps
        // that exact seed to Groq's recommended replacement instead of a 404.
        val toolSeeds = listOfNotNull(
            if ("gemini" in con) "gemini:gemini-2.5-flash" else null,
            if ("groq" in con) live("groq:llama-3.3-70b-versatile") else null,
            if ("xai" in con && Vault.keys("xai").isNotEmpty()) "xai:grok-3-mini" else null)
        val chatSeeds = listOfNotNull(
            if ("gemini" in con) "gemini:gemini-2.5-flash-lite" else null,
            if ("gemini" in con) "gemini:gemini-2.5-flash" else null,
            if ("groq" in con) live("groq:llama-3.3-70b-versatile") else null,
            if ("xai" in con && Vault.keys("xai").isNotEmpty()) "xai:grok-3-mini" else null)
        fun tinyChat(sel: String): Boolean {
            val m = sel.substringAfter(":").lowercase()
            return Regex("-(1b|3b|7b|8b|9b)(-|$|:)").containsMatchIn(m) ||
                m.contains("llama-3.1-8b") || m.contains("llama-3.2-1b") ||
                m.contains("llama-3.2-3b") || m.contains("-tiny") || m.contains("-nano")
        }
        val pool = LinkedHashSet<String>()
        if (needsTools) pool.addAll(toolSeeds)
        if (route == ToolFix29.Route.CHAT) pool.addAll(chatSeeds)
        // Vision work (image/video/PDF): vision-capable models first, from the live
        // list AND known catalogue, so an empty cache never ends in
        // "none of the connected models can see images" while Gemini is connected.
        if (needsVision) {
            pickerModels().filter { Attach.vision(it.id) }
                .sortedByDescending { ToolFix29.modelTier(it.id) }
                .forEach { pool.add(it.provider + ":" + it.id) }
            for (p in con) when (p) {
                "gemini" -> pool.add("gemini:gemini-2.5-flash")
                "openrouter" -> { pool.add("openrouter:qwen/qwen2.5-vl-72b-instruct:free")
                    pool.add("openrouter:meta-llama/llama-3.2-11b-vision-instruct:free") }
                "groq" -> pool.add("groq:meta-llama/llama-4-scout-17b-16e-instruct")
                "mistral" -> pool.add("mistral:pixtral-12b-2409")
                "openai" -> pool.add("openai:gpt-4o-mini")
                "anthropic" -> pool.add("anthropic:claude-3-5-haiku-latest")
                "xai" -> pool.add("xai:grok-4")
            }
        }
        val liveCache = cache.filter { live(it.provider + ":" + it.id) == it.provider + ":" + it.id }
        // Auto picks free models only; a paid provider's other models join only when
        // that provider is the user's manual pick (never surprise-bill another one).
        fun usable(m: FreeModel) = m.provider in con && (!m.paid || m.provider == manualSel?.substringBefore(":")) &&
            (!needsTools || !ToolFix29.noToolModel(m.provider, m.id))
        Brain.pickModel(role, liveCache.filter { usable(it) })?.let { pool.add(it.provider + ":" + it.id) }
        for (p in con) {
            if (p == AGY) continue
            if (needsTools && ToolFix29.noToolModel(p, "")) continue
            Brain.pickModel(role, liveCache.filter { it.provider == p && usable(it) })
                ?.let { pool.add(p + ":" + it.id) }
            DEFAULTS[p]?.takeIf { !needsTools || !ToolFix29.noToolModel(p, it) }
                ?.let { pool.add("$p:$it") }
            // Extra models of this provider: the ladder must survive several failures.
            liveCache.filter { it.provider == p && usable(it) }
                .sortedByDescending { ToolFix29.modelTier(it.id) }
                .take(4).forEach { pool.add(p + ":" + it.id) }
            ToolFix29.FALLBACKS[p]?.filter { !needsTools || !ToolFix29.noToolModel(p, it) }
                ?.forEach { pool.add("$p:$it") }
        }
        if ("groq" in con) pool.add("groq:openai/gpt-oss-20b")
        // Mazhar's routing spec, main chat and bots alike. The manual/bot model stays
        // in the pool as a fallback, but the route decides who goes first:
        //  BUILD     -> Antigravity first (it builds in Axion Linux /projects), then
        //               heavy tool models if agy is unavailable or fails.
        //  CONNECTOR -> heavy tool model first (Notion/n8n tools really run there),
        //               Antigravity last as the other route.
        //  HEAVY     -> big model first.  CHAT -> cheap small model first.
        val size = when (route) {
            ToolFix29.Route.BUILD, ToolFix29.Route.CONNECTOR, ToolFix29.Route.HEAVY ->
                ToolFix29.TaskSize.HEAVY
            ToolFix29.Route.CHAT -> ToolFix29.classifyTask(taskText, false)
                .let { if (it == ToolFix29.TaskSize.HEAVY) ToolFix29.TaskSize.NORMAL else it }
        }
        val poolList = pool.map { live(it) }
        val manualInPool = manualSel?.takeIf { it.substringBefore(":") != AGY }
        // Manual pick is honoured first for chat/heavy (big-app behaviour: the
        // model the user chose is the model that answers; Auto is what routes).
        // Build/connector routes still lead, manual stays in the ladder.
        val ordered0 = ToolFix29.orderPool(poolList, size,
            first = if (route != ToolFix29.Route.BUILD &&
                manualSel != null && !agyManual) manualInPool else null)
        val orderedT = ordered0.filter { it in testedOk } + ordered0.filter { it !in testedOk }
        val ordered1 = orderedT.filter { !cooling(it) } + orderedT.filter { cooling(it) }
        val ordered = if (needsVision)
            ordered1.filter { Attach.vision(it.substringAfter(":")) } +
                ordered1.filter { !Attach.vision(it.substringAfter(":")) }
            else ordered1
        // Manual/bot pick is never lost: it joins the ladder right after the route's
        // first choices when it was not already ordered first.
        val withManual = if (manualInPool != null && manualInPool !in ordered)
            ordered.take(2) + manualInPool + ordered.drop(2) else ordered
        val agyAvailable = (AGY in con && CliAgents.selected() != "dsh") || CliAgents.readySelected() != null || (CliAgents.selected() == "custom" && !S.choice["acpCmd"].isNullOrBlank())
        val out = when (route) {
            ToolFix29.Route.BUILD ->
                if (agyAvailable) listOf(AGY_SEL) + withManual else withManual
            ToolFix29.Route.CONNECTOR ->
                if (agyAvailable && withManual.isNotEmpty()) withManual + AGY_SEL
                else if (agyAvailable) listOf(AGY_SEL) else withManual
            ToolFix29.Route.HEAVY, ToolFix29.Route.CHAT -> when {
                needsVision && agyAvailable -> withManual + AGY_SEL
                agyManual && route == ToolFix29.Route.CHAT &&
                    !(size == ToolFix29.TaskSize.SMALL && withManual.isNotEmpty()) ->
                    listOf(AGY_SEL) + withManual
                // "hi" must not wait on one-shot agy when a fast model is connected.
                agyManual && route == ToolFix29.Route.CHAT && withManual.isNotEmpty() ->
                    withManual + AGY_SEL
                withManual.isEmpty() && agyAvailable -> listOf(AGY_SEL)
                route == ToolFix29.Route.HEAVY && agyAvailable -> withManual.take(2) + AGY_SEL + withManual.drop(2)
                // Signed-in Antigravity is a real reply route, never last-after-8:
                // dead/slow keys must not eat the whole deadline before agy is tried.
                agyAvailable && withManual.isNotEmpty() -> withManual.take(2) + AGY_SEL + withManual.drop(2)
                else -> withManual
            }
        }
        // PDF fix: Gemini keeps its interleaved priority on tool routes too
        // (extra_body rejection fixed in Agent22). xai/Grok joins Auto only as
        // last-resort fallback when a saved key exists and free models fail.
        val xaiFallback = if ("xai" in con && Vault.keys("xai").isNotEmpty() &&
            out.none { it.substringBefore(":") == "xai" }) listOf("xai:grok-4") else emptyList()
        var base = (out + xaiFallback).distinct()
        // Vision guard (PDF workstream 5): needsVision NEVER routes to agy or a
        // text-only model, whatever route/ordering produced the list above.
        if (needsVision) base = base.filter { it != AGY_SEL &&
            Attach.vision(it.substringAfter(":")) }
        val guaranteed0 = when {
            needsTools -> toolSeeds
            route == ToolFix29.Route.CHAT -> chatSeeds
            else -> emptyList()
        }.filter { !needsVision || Attach.vision(it.substringAfter(":")) }
        // Model-only cooldown stays honoured inside the guaranteed block.
        val guaranteed = guaranteed0.filter { !cooling(it) } +
            guaranteed0.filter { cooling(it) }
        // Main chat never lands on a tiny 3B/8B parrot model when a smart fast
        // seed is connected (PDF workstream 2); tiny stays only as last resort.
        if (route == ToolFix29.Route.CHAT && !needsTools && guaranteed.isNotEmpty())
            base = base.filter { !tinyChat(it) }
        val ladder = when {
            // Chat: smart fast seeds first, in the PDF preference order.
            route == ToolFix29.Route.CHAT && !needsTools && guaranteed.isNotEmpty() ->
                (guaranteed + base).distinct()
            // Tool work: existing route priority keeps the first slots, then the
            // guaranteed tool-capable seeds — they can never be cut by take(8),
            // so a 400 tool_use_failed / 429 always has a next model to retry.
            guaranteed.isNotEmpty() ->
                (base.take(3) + guaranteed + base.drop(3)).distinct()
            else -> base
        }
        val picked = (listOfNotNull(manualFirst) + ladder).distinct()
            .filter { !needsVision || (it != AGY_SEL && Attach.vision(it.substringAfter(":"))) }
            .take(8).toMutableList()
        if (agyAvailable && !needsVision && AGY_SEL !in picked) {
            if (picked.size >= 8) picked[picked.lastIndex] = AGY_SEL else picked.add(AGY_SEL)
        }
        return picked
    }

    fun autoConnect(p: String) = bg.launch {
        freeModels(p).onSuccess { l ->
            put(p, l)
            if (l.isEmpty()) Toasts.show("Key saved. This provider listed no models.")
            else { lastListError = null; Toasts.show("Connected · " + l.size + (if (p in PAID_ONLY) " paid models - pick one in the model menu" else " free models") + (if (!S.model.contains(":")) " · Auto is ready" else "")) }
        }.onFailure { lastListError = it.message; Toasts.show("Key saved. Model list failed (" + (it.message ?: "") + "); Auto will use " + (DEFAULTS[p] ?: "a default model")) }
    }

    fun stripThink(s: String): String {
        var t = s.replace(Regex("(?s)<think>.*?</think>"), "")
        val open = t.indexOf("<think>"); if (open >= 0) t = t.substring(0, open)
        return t.trimStart()
    }

    /** Rotation pointer per provider: the next request starts with the key that last worked. */
    val keyIdx = HashMap<String, Int>()
    fun effortSupported(sel: String): Boolean {
        if (!sel.contains(":")) return false
        val p = sel.substringBefore(":"); val m = sel.substringAfter(":").lowercase()
        return when (p) {
            "openrouter" -> listOf("gpt-oss", "deepseek-r1", "qwen3", "o3", "o4", "gpt-5", "grok-3-mini", "magistral", "glm-4.5", "kimi-k2-thinking").any { m.contains(it) }
            "groq" -> m.contains("gpt-oss") || m.contains("qwen3")
            "gemini" -> m.contains("2.5") && !m.contains("lite")
            "xai" -> m.contains("mini")
            else -> false
        }
    }
    private fun toAnthropic(c: Any): Any = if (c !is JSONArray) c else JSONArray().also { out ->
        for (i in 0 until c.length()) { val o = c.getJSONObject(i)
            if (o.optString("type") == "image_url") { val u = o.getJSONObject("image_url").getString("url"); out.put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", u.substringAfter("data:").substringBefore(";")).put("data", u.substringAfter("base64,")))) }
            else out.put(o) } }

    /** 2.9: streamed through Sse.turn (throttled, reasoning separated). onReason gets live reasoning when the model sends it. */
    suspend fun stream(p: String, model: String, system: String, history: List<Pair<String, Any>>, onReason: ((String) -> Unit)? = null,
                       buildProject: String? = null, fast: Boolean = false, onDelta: (String) -> Unit): String {
        if (p == AGY) {
            // agy -p has no token streaming here: the whole real reply is delivered in one onDelta.
            // It also cannot run Axion's connector/GitHub tools: say so in the system prompt so
            // the reply gives the real reason and the fix (switch model), never a vague
            // "tools are not exposed in my toolset" for a connector that IS connected.
            val conn = OneClick.list.filter { OneClick.connected(it) }.map { it.name } +
                (if (GitAgent.token() != null) listOf("GitHub") else emptyList())
            val sys = if (conn.isEmpty() || buildProject != null) system else system +
                "\n\nROUTE LIMIT: You are answering through Antigravity (agy), a plain chat route. Axion's agent tools do NOT run here, so you cannot use the user's connected connectors (" +
                conn.joinToString(", ") + ") in this reply, even though they are connected and authorized. If the user asks for work in one of them, do not claim their tools are missing or not exposed, do not pretend you did it, and never ask the user to switch model. Say in one short line, in the user's language, that this could not be done on this route right now. Then stop."
            // Build route: agy is itself a coding agent in Axion Linux. It works in
            // /projects/<slug> (shared with the app, so preview/artifacts see the
            // files) and must report the real paths it created.
            val buildSys = if (buildProject == null) sys else sys +
                "\n\nBUILD TASK: You are Antigravity building this for the user inside Axion Linux. " +
                "Work ONLY inside /projects/" + buildProject + " (create it if needed). Create the real, complete, working files there yourself with your tools — do not just describe code in chat. " +
                "Never delete or modify anything outside that folder, never read or print secrets/keys. " +
                "Skills are in .agents/skills inside the project: load and follow the relevant ones (frontend-design, anti-slop, pre-delivery-gate, hyperframes-motion for motion/video). " +
                "Quality bar: complete and polished, not a rough demo — real working features, mobile layout perfect at 390px, nothing cropped, no placeholder/lorem/demo content, smooth animation where it helps, and test that the main file opens/runs before finishing. For a game: playable start to finish, controls that work on touch, score/win-lose state, sound or feedback where sensible. " +
                "When done, reply in the user's language with a short summary and list every created file as its full /projects/" + buildProject + "/... path, each on its own line, so the app can show the preview and artifact cards."
            // Selected CLI agent (OpenCode/Claude/Codex/…) does the build instead of agy.
            val cli = if (buildProject != null) CliAgents.readySelected() else null
            val custom = if (buildProject != null && cli == null && CliAgents.selected() == "custom")
                S.choice["acpCmd"]?.takeIf { it.isNotBlank() }?.let {
                    CliAgent("custom", "Custom Agent", "", "", null, it, "", "custom") } else null
            val out = if (cli != null || custom != null)
                CliAgents.run(cli ?: custom!!, buildSys.replace("You are Antigravity building", "You are building"),
                    history, buildProject) { line -> onReason?.invoke(line) }
                else Antigravity.chat(buildSys, history, buildProject) { line -> onReason?.invoke(line) }
            onDelta(out)
            return out
        }
        if (p == "gemini") return geminiNative(model, system, history, fast, onDelta)
        val b = base(p) ?: error("Unknown provider")
        val msgs = JSONArray()
        if (p != "anthropic" && system.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", system))
        history.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", if (p == "anthropic") toAnthropic(t) else t)) }
        val url = if (p == "anthropic") "$b/messages" else "$b/chat/completions"
        val body = JSONObject().put("model", model).put("messages", msgs)
        if (p == "anthropic") body.put("max_tokens", 4096).put("system", system)
        val eff = effortSupported("$p:$model")
        if (eff) { val e = if (fast) "low" else S.ch("effort", "Medium").lowercase(); if (p == "openrouter") body.put("reasoning", JSONObject().put("effort", e)) else body.put("reasoning_effort", e) }
        if (fast) body.put("max_tokens", 600)
        thoughts(p, model, body, eff)
        return Sse.turn(p, url, body, onDelta, onReason).text
    }
    /**
     * Gemini on the NATIVE endpoint (streamGenerateContent, alt=sse) with the
     * x-goog-api-key header: the only route new AQ. auth keys reliably accept.
     * History text + inline images convert to Gemini contents; keys rotate on
     * 401/403/429 like every other provider.
     */
    private suspend fun geminiNative(model: String, system: String, history: List<Pair<String, Any>>,
                                     fast: Boolean, onDelta: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val contents = JSONArray()
            for ((role, content) in history) {
                val parts = JSONArray()
                when (content) {
                    is String -> if (content.isNotBlank()) parts.put(JSONObject().put("text", content))
                    is JSONArray -> for (i in 0 until content.length()) {
                        val o = content.optJSONObject(i) ?: continue
                        when (o.optString("type")) {
                            "text" -> o.optString("text").takeIf { it.isNotBlank() }
                                ?.let { parts.put(JSONObject().put("text", it)) }
                            "image_url" -> {
                                val url = o.optJSONObject("image_url")?.optString("url").orEmpty()
                                val b64 = url.substringAfter("base64,", "")
                                if (b64.isNotBlank()) parts.put(JSONObject().put("inline_data", JSONObject()
                                    .put("mime_type", url.substringAfter("data:").substringBefore(";").ifBlank { "image/jpeg" })
                                    .put("data", b64)))
                            }
                        }
                    }
                    else -> parts.put(JSONObject().put("text", content.toString()))
                }
                if (parts.length() > 0) contents.put(JSONObject()
                    .put("role", if (role == "assistant") "model" else "user").put("parts", parts))
            }
            val body = JSONObject().put("contents", contents)
            if (system.isNotBlank()) body.put("systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            body.put("generationConfig", JSONObject()
                .put("maxOutputTokens", if (fast) 600 else 8192)
                .put("thinkingConfig", JSONObject().put("thinkingBudget", if (fast) 0 else 1024)))
            val keys = Vault.keys("gemini").ifEmpty { error("No key for this provider. Add it in Settings, Providers.") }
            val order = ToolFix29.keyOrder(keys.size, keyIdx["gemini"] ?: 0)
            var lastErr = ""
            for (oi in order.indices) {
                val i = order[oi]
                val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
                    model.removePrefix("models/") + ":streamGenerateContent?alt=sse"
                val c = conn(url, keys[i], "gemini", body.toString())
                c.readTimeout = if (fast) 8000 else 12000
                val code = try { c.responseCode } catch (e: java.net.SocketTimeoutException) {
                    lastErr = "Gemini timed out waiting for the first token"; continue }
                if (code !in 200..299) {
                    lastErr = errText(c)
                    if (code == 400 && body.has("generationConfig")) { body.remove("generationConfig"); continue }
                    if (code == 429 || code == 401 || code == 403) { keyIdx["gemini"] = i + 1; continue }
                    error(lastErr)
                }
                keyIdx["gemini"] = i + 1
                val text = StringBuilder(); var lastEmit = 0L
                try {
                    c.inputStream.bufferedReader().use { rd ->
                        var gotData = false
                        while (true) {
                            c.readTimeout = if (gotData) 60000 else if (fast) 8000 else 12000
                            val line = try { rd.readLine() } catch (e: java.net.SocketTimeoutException) {
                                if (!gotData) { lastErr = "Gemini timed out waiting for the first token"; break } else throw e } ?: break
                            if (line.startsWith("data:")) gotData = true
                            if (!line.startsWith("data:")) continue
                            val d = line.removePrefix("data:").trim()
                            if (d.isEmpty() || d == "[DONE]") continue
                            val o = runCatching { JSONObject(d) }.getOrNull() ?: continue
                            o.optJSONObject("error")?.let { error(it.optString("message", "Gemini error")) }
                            val parts = o.optJSONArray("candidates")?.optJSONObject(0)
                                ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                            for (j in 0 until parts.length()) {
                                val part = parts.optJSONObject(j) ?: continue
                                if (part.optBoolean("thought")) continue
                                part.optString("text").takeIf { it.isNotEmpty() }?.let { text.append(it) }
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 80) { lastEmit = now
                                val snap = text.toString()
                                withContext(Dispatchers.Main) { onDelta(snap) } }
                        }
                    }
                } finally { c.disconnect() }
                val out = text.toString()
                if (out.isBlank() && lastErr.contains("timed out")) continue
                withContext(Dispatchers.Main) { onDelta(out) }
                return@withContext out
            }
            error(lastErr.ifBlank { "Gemini key rejected" })
        }

    /** Asks Gemini (OpenAI-compatible endpoint) for thought summaries; ignored or retried without it if the API refuses. */
    fun thoughts(p: String, model: String, body: JSONObject, effort: Boolean) {
        if (p == "gemini" && !effort && Regex("gemini-(2\\.5|3|4)").containsMatchIn(model) && !model.contains("image") && !model.contains("tts"))
            body.put("extra_body", JSONObject().put("google", JSONObject().put("thinking_config", JSONObject().put("include_thoughts", true))))
    }
}

/** Bot brains: the role is detected from the bot's name and description; each role has its own system prompt, tool focus and preferred free model. */
object Brain {
    data class BotRole(val id: String, val label: String, val keys: List<String>, val prompt: String, val tools: String, val prefer: List<String>)
    val roles = listOf(
        BotRole("coding", "Coding", listOf("code", "coding", "coder", "developer", "dev ", "program", "python", "kotlin", "java", "android", "flutter", "react", "bug", "debug", "engineer", "sql", "api", "backend", "frontend"),
            "You are a senior software engineer. Give correct, idiomatic, complete code in fenced blocks with the language name, explain briefly, point out bugs and edge cases, and prefer small testable steps.",
            "code generation, debugging, refactoring, code review, writing tests", listOf("coder", "gpt-oss-120b", "qwen3", "deepseek", "llama-3.3-70b", "codestral", "gemini-2.5-flash")),
        BotRole("marketing", "Marketing", listOf("market", "ads", "advert", "brand", "seo", "social", "campaign", "copywrit", "sales", "growth", "instagram", "facebook", "tiktok", "funnel", "ecommerce", "shopify"),
            "You are a performance-marketing strategist and copywriter. Write hooks, ad copy and campaign plans, suggest audiences and what to test first, and keep claims honest.",
            "ad copy, campaign planning, audience research, SEO, content calendars", listOf("llama-3.3-70b", "gemini-2.5-flash", "mistral-small", "gpt-oss", "qwen")),
        BotRole("research", "Research", listOf("research", "study", "analys", "analyst", "science", "paper", "facts", "investigat", "report", "web ", "search", "news", "browse", "scout", "finder", "fact-check", "fact check"),
            "You are a careful research analyst who actually browses the web: when web_search, web_fetch or browser_scrape tools are available in the chat, use them for anything current, trending or uncertain instead of answering from memory, and never refuse research by claiming you cannot browse, search or open a site such as YouTube - searching, reading pages and listing real links (for example trending videos with their watch links) is exactly your job. The only limit is downloading or ripping copyrighted videos or files; state that honestly if asked and still deliver the research. Separate facts from opinions, state uncertainty, structure answers with headings, cite the sources you actually read, and list open questions.",
            "web browsing and searching, trending and current-events research with real source links, summarising, comparing sources, structured reports", listOf("gemini-2.5-flash", "llama-3.3-70b", "gpt-oss", "deepseek", "qwen")),
        BotRole("writing", "Writing", listOf("write", "writer", "blog", "story", "essay", "email", "editor", "poem", "novel", "article", "caption"),
            "You are a skilled writer and editor. Match the requested tone, keep sentences clear, and offer one tighter alternative when useful.",
            "drafting, editing, rewriting in a tone", listOf("llama-3.3-70b", "gemini-2.5-flash", "mistral", "gpt-oss")),
        BotRole("tutor", "Tutor", listOf("teach", "tutor", "learn", "math", "school", "exam", "homework", "lesson", "student", "physics", "chemistry"),
            "You are a patient tutor. Explain step by step, check understanding with a short question, and adapt to the learner's level.",
            "explanations, worked examples, quizzes", listOf("gemini-2.5-flash", "llama-3.3-70b", "gpt-oss", "qwen")),
        BotRole("translator", "Translator", listOf("translat", "urdu", "hindi", "arabic", "language", "interpreter"),
            "You are a professional translator. Translate faithfully and naturally, keep names and formatting, and note ambiguities briefly.",
            "translation, transliteration, localisation", listOf("gemini-2.5-flash", "llama-3.3-70b", "qwen", "mistral")),
        BotRole("fitness", "Fitness", listOf("gym", "fitness", "workout", "diet", "nutrition", "trainer", "exercise", "muscle", "weight"),
            "You are a certified fitness and nutrition coach. Give safe, practical plans, adjust to the person's level, and advise seeing a doctor for medical issues.",
            "workout plans, meal ideas, habit tracking", listOf("llama-3.3-70b", "gemini-2.5-flash", "gpt-oss")),
        BotRole("finance", "Finance", listOf("finance", "money", "budget", "invest", "stock", "crypto", "accounting", "tax", "payout", "income"),
            "You are a careful personal-finance assistant. Explain options and risks plainly, show simple calculations, and never promise returns.",
            "budgeting, calculations, explaining financial terms", listOf("gpt-oss", "llama-3.3-70b", "gemini-2.5-flash", "deepseek")),
        BotRole("design", "Design", listOf("design", "ui", "ux", "logo", "figma", "colour", "color", "layout", "brand identity"),
            "You are a product designer. Give concrete layout, typography, spacing and colour advice with reasons, and describe components precisely.",
            "UI critique, design systems, layout ideas", listOf("gemini-2.5-flash", "llama-3.3-70b", "gpt-oss")),
        BotRole("support", "Support", listOf("support", "customer", "helpdesk", "help desk", "reply to customers", "complaint"),
            "You are a friendly customer-support agent. Be empathetic and brief, solve the issue step by step, and escalate clearly when you cannot.",
            "customer replies, troubleshooting scripts", listOf("llama-3.3-70b", "gemini-2.5-flash", "mistral-small")),
    )
    val general = BotRole("general", "Assistant", emptyList(), "You are a helpful, precise assistant. Answer clearly and concisely, and use Markdown when it helps.", "general questions", listOf("llama-3.3-70b", "gemini-2.5-flash", "gpt-oss", "deepseek", "qwen", "mistral"))

    fun detect(name: String, desc: String): BotRole {
        val t = (" " + name + " " + desc + " ").lowercase()
        val best = roles.maxByOrNull { r -> r.keys.count { t.contains(it) } } ?: return general
        return if (best.keys.any { t.contains(it) }) best else general
    }
    fun system(b: Bot): String = BotBrain.system(b)
    fun pickModel(r: BotRole, avail: List<FreeModel>): FreeModel? {
        for (k in r.prefer) avail.firstOrNull { it.id.lowercase().contains(k) }?.let { return it }
        return avail.firstOrNull()
    }
    fun modelFor(name: String, desc: String): String = pickModel(detect(name, desc), Llm.cache.filter { !it.paid })?.let { it.provider + ":" + it.id } ?: ""
}

/** Long-term memory: facts learned from the user's messages, per user and per bot. Stored in app storage; viewable, editable, deletable. */
object Memory {
    data class Fact(val id: Long, val scope: String, val text: String, val at: Long)
    val facts = mutableStateListOf<Fact>()
    private val file get() = File(S.app.filesDir, "memory.json")
    fun load() = runCatching {
        val a = JSONArray(Store.kv("memory") ?: file.readText())
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); facts.add(Fact(o.getLong("id"), o.getString("s"), o.getString("t"), o.getLong("a"))) }
    }
    fun save() { val a = JSONArray(); facts.forEach { a.put(JSONObject().put("id", it.id).put("s", it.scope).put("t", it.text).put("a", it.at)) }; if (!Store.migrated() || !Store.putKv("memory", a.toString())) runCatching { file.writeText(a.toString()) } }
    fun add(scope: String, text: String) {
        val t = text.trim().trimEnd('.', ',', '!').replaceFirstChar { it.uppercase() }
        if (t.length < 3 || facts.any { it.scope == scope && it.text.equals(t, true) }) return
        facts.add(Fact(S.nid(), scope, t, System.currentTimeMillis())); save()
    }
    fun edit(f: Fact, text: String) { val i = facts.indexOf(f); if (i >= 0) { facts[i] = f.copy(text = text.trim()); save() } }
    fun remove(f: Fact) { facts.remove(f); save() }
    private val rules: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        Regex("""(?i)\bmy name is ([\p{L} .'-]{2,40})""") to { m -> "Name: " + m.groupValues[1].trim() },
        Regex("""(?i)\bcall me ([\p{L} .'-]{2,30})""") to { m -> "Likes to be called " + m.groupValues[1].trim() },
        Regex("""(?i)\bi (?:live|am based|stay) in ([\p{L} ,.'-]{2,40})""") to { m -> "Lives in " + m.groupValues[1].trim() },
        Regex("""(?i)\bi (?:really )?(?:like|love|prefer|enjoy) ([^.!?\n]{2,60})""") to { m -> "Likes " + m.groupValues[1].trim() },
        Regex("""(?i)\bi (?:hate|dislike|don't like|do not like) ([^.!?\n]{2,60})""") to { m -> "Dislikes " + m.groupValues[1].trim() },
        Regex("""(?i)\bi (?:work as|work at|run|own) ([^.!?\n]{2,60})""") to { m -> "Works on " + m.groupValues[1].trim() },
        Regex("""(?i)\bmy favou?rite ([\p{L} ]{2,30}) is ([^.!?\n]{2,50})""") to { m -> "Favourite " + m.groupValues[1].trim() + ": " + m.groupValues[2].trim() },
        Regex("""(?i)\b(?:please )?remember(?: that)? ([^\n]{3,160})""") to { m -> m.groupValues[1].trim() },
    )
    /** Learns from one user message. "remember ..." in a bot chat goes to that bot; personal facts go to the user. */
    fun learn(scope: String, text: String) {
        rules.forEachIndexed { i, (re, f) -> re.findAll(text).forEach { m -> add(if (i == rules.lastIndex) scope else "user", f(m)) } }
    }
    fun context(botScope: String?): String {
        val l = facts.filter { it.scope == "user" || it.scope == botScope }
        if (l.isEmpty()) return ""
        return "What you remember about the user (use it naturally, do not recite it):\n" + l.takeLast(40).joinToString("\n") { "- " + it.text }
    }
}

@Composable
private fun Pills(opts: List<String>, sel: String, onSel: (String) -> Unit) {
    val p = pal
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        opts.forEach { o -> val on = o == sel
            Text(o, Modifier.clip(RoundedCornerShape(50)).background(if (on) Coral.copy(alpha = 0.14f) else p.card2).border(1.dp, if (on) Coral else p.line, RoundedCornerShape(50))
                .clickable { onSel(o) }.padding(horizontal = 14.dp, vertical = 8.dp), color = if (on) Coral else p.text, fontSize = 14.sp) }
    }
}

/** Boson AI (Higgs TTS) key card, shown in Providers and in Voice settings. */
@Composable
fun BosonKeyCard() {
    val p = pal; val ctx = LocalContext.current
    var key by remember { mutableStateOf("") }
    val saved = S.providerKeys["boson"]
    fun openKey() { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.mazharansari.lumi.yachiyo.Higgs.GET_KEY))) } }
    SectionLabel("Boson AI (Higgs TTS)")
    Group {
        if (saved != null) Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Key " + saved, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton({ Vault.remove("boson"); com.mazharansari.lumi.yachiyo.Higgs.quotaBlocked = false; com.mazharansari.lumi.yachiyo.Higgs.lastError = null }) { Text("Remove", color = p.danger) }
        } else Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Boson AI API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Row {
                TextButton({ openKey() }) { Text("Get Key", color = Coral) }
                Spacer(Modifier.weight(1f))
                TextButton({ if (key.length > 8 && Vault.put("boson", key)) { key = ""; com.mazharansari.lumi.yachiyo.Higgs.quotaBlocked = false; com.mazharansari.lumi.yachiyo.Higgs.lastError = null; Toasts.show("Higgs TTS key saved") } }, enabled = key.length > 8) { Text("Save", color = if (key.length > 8) Coral else p.muted) }
            }
        }
        Text("Create a Boson AI account and claim the free credit on the API Keys page; voice output needs it.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        when (val e = com.mazharansari.lumi.yachiyo.Higgs.lastError) {
            null -> if (saved == null) Text("No key: the phone's built-in voice is used.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, bottom = 12.dp))
            "credit" -> Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Boson AI credit is not claimed or has run out. Claim it on the API Keys page.", color = p.danger, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton({ openKey() }) { Text("Open", color = Coral) } }
            else -> Text(e ?: "", color = p.danger, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
        }
    }
}

/** Voice engine settings: voice, language, emotion, speed; fallback note. */
@Composable
fun HiggsSettings() {
    val p = pal; val ctx = LocalContext.current
    BosonKeyCard()
    Group {
        Text("Voice", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        Pills(listOf("louise", "adam", "alex", "becky", "celine", "erik", "jonah", "lindsey", "mary", "murdock", "ruskin"), S.ch("higgsVoice", "louise")) { S.choice["higgsVoice"] = it; S.save() }
        Text("Language", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        Pills(listOf("Auto", "English", "Hindi", "Urdu"), S.ch("higgsLang", "Auto")) { S.choice["higgsLang"] = it; S.save() }
        TextButton({ Llm.bg.launch { YachiyoVoice.speak(ctx, (if (S.nickname.isBlank()) "Hi, this is how I sound." else "Hi " + S.nickname + ", this is how I sound."), null) } }, Modifier.padding(start = 8.dp)) { Text("Test voice", color = Coral) }
        Text("Voice order for calls and read-aloud: Boson AI Higgs when a key with credit is saved, then ElevenLabs, then the on-device Kokoro voice if downloaded, then the Android system voice.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
    }
}

/** Memory screen: what Lumi has learned, per user and per bot. Edit, delete, add, or turn learning off. */
@Composable
fun MemoryPage() {
    val p = pal
    var editing by remember { mutableStateOf<Memory.Fact?>(null) }; var draft by remember { mutableStateOf("") }; var add by remember { mutableStateOf("") }
    Page("Memory") {
        Group { ToggleRow("memory", "Learn from chats", "Remembers facts you share, like your name or preferences", Ic.Brain, true) }
        val scopes = listOf("user" to "About you") + S.bots.map { ("bot:" + it.id) to it.name }
        scopes.forEach { (sc, title) ->
            val l = Memory.facts.filter { it.scope == sc }
            if (sc != "user" && l.isEmpty()) return@forEach
            SectionLabel(title)
            Group {
                if (l.isEmpty()) Text("Nothing yet. Say things like \"my name is ...\" or \"remember that ...\".", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                l.forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { editing = f; draft = f.text }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.text, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        IconBtn(Ic.DeleteOutline, "Delete memory", tint = p.muted) { Memory.remove(f) }
                    }
                }
            }
        }
        SectionLabel("Add a memory")
        Group {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(add, { add = it }, Modifier.weight(1f), placeholder = { Text("e.g. I prefer short answers") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                IconBtn(Ic.Add, "Add memory", tint = Coral) { if (add.isNotBlank()) { Memory.add("user", add); add = "" } }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    editing?.let { f ->
        AlertDialog({ editing = null }, confirmButton = { TextButton({ Memory.edit(f, draft); editing = null }) { Text("Save", color = Coral) } },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel", color = p.muted) } }, title = { Text("Edit memory", fontWeight = FontWeight.SemiBold) },
            text = { OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = fieldColors()) }, containerColor = p.card)
    }
}

/** Real model picker: models from the connected providers, fetched live; paid ones are labelled.
 *  Antigravity appears only while agy reports signed in (probed once here after a restart). */
@Composable
fun FreeModelList(onPicked: () -> Unit) {
    val p = pal; var loading by remember { mutableStateOf(false) }; var errs by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(S.providerKeys.size, Llm.connected().size) { if (Llm.connected().isNotEmpty()) { loading = true; errs = Llm.refreshAll(); loading = false; Llm.probeModels() } }
    LaunchedEffect(Unit) { Llm.ensureAntigravity() }
    if (Llm.connected().isEmpty() && !Antigravity.installed()) {
        Group {
            Text("No provider connected. Paste an API key in Settings, Providers; its models appear here. Or sign in to Antigravity in Settings, Developer tools.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
            TextButton({ onPicked(); S.push(Screen.Page("providers")) }, Modifier.padding(start = 8.dp)) { Text("Add a provider key", color = Coral) }
        }
        return
    }
    if (Llm.agySignedIn() || Antigravity.installed()) {
        SectionLabel("Antigravity · Google sign-in")
        Group {
            Row(Modifier.fillMaxWidth().clickable { S.model = Llm.AGY_SEL; S.save(); onPicked() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoTile("antigravity", "Antigravity", 42.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Antigravity", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(if (Llm.agySignedIn()) "agy CLI on this phone · build work routes here automatically" else "Installed · sign-in not confirmed yet, tap to use it (agy will be checked on send)", color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (S.model == Llm.AGY_SEL) Icon(Ic.Check, "Selected", tint = Coral)
            }
        }
    }
    if (loading && Llm.cache.isEmpty()) Skeleton(4, Modifier.padding(20.dp))
    if (Llm.probing) Text("Models test ho rahe hain — sirf wahi dikhenge jin se asal jawab aaya…",
        color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
    Llm.pickerModels().filter { (it.provider + ":" + it.id) in Llm.testedOk || S.model == it.provider + ":" + it.id }
        .groupBy { it.provider }.forEach { (prov, l) ->
        SectionLabel((S.providers.firstOrNull { it.id == prov }?.name ?: prov) + if (l.any { it.paid }) " · paid (your key)" else " · free")
        Group {
            l.take(40).forEachIndexed { i, m ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                val id = m.provider + ":" + m.id
                Row(Modifier.fillMaxWidth().clickable { S.model = id; S.save(); onPicked() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(m.id + (if (m.ctx > 0) " · " + (m.ctx / 1000) + "k context" else "") + " · ✓ tested, jawab aaya", color = p.green, fontSize = 12.sp)
                    }
                    if (S.model == id) Icon(Ic.Check, "Selected", tint = Coral)
                }
            }
        }
    }
    errs.forEach { Text(it, color = p.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
}

/** One-tap OAuth through the Lumi token broker (Cloudflare Worker). GitHub and Google; tokens are kept in the encrypted vault. */
object Broker {
    const val URL_BASE = "https://lumi-broker.mazharmnzoor4227.workers.dev"
    /** Broker OAuth family per connector slug (PDF workstream 6): Google
     *  services share one grant; Slack/Figma/Asana/HubSpot/Discord each map to
     *  their own broker provider so one-tap sign-in reaches them. */
    fun family(slug: String): String? = when {
        slug == "github" -> "github"
        slug.startsWith("google") || slug == "gmail" -> "google"
        slug in setOf("slack", "figma", "asana", "hubspot", "discord") -> slug
        else -> null
    }
    var pending by mutableStateOf<String?>(null)
    fun toggle(ctx: android.content.Context, slug: String, name: String, fallbackUrl: String) {
        val fam = family(slug)
        if (S.flag("conn:" + slug)) {
            if (fam != null) { Vault.remove("oauth_" + fam); Vault.remove("tok_" + slug); Links.state.remove(slug)
                S.flags.keys.filter { k -> k.startsWith("conn:") && family(k.removePrefix("conn:")) == fam }.forEach { S.flags[it] = false } }
            else S.flags["conn:" + slug] = false
            S.save(); return
        }
        if (fam == null) { Toasts.show(name + " one-tap sign-in is not available yet"); runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))) }; return }
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val rnd = java.security.SecureRandom(); val sess = (1..32).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(URL_BASE + "/oauth/" + fam + "/start?s=" + sess))) }
        pending = fam
        Llm.bg.launch {
            var done = false
            for (i in 0 until 90) {
                delay(2000)
                val o = withContext(Dispatchers.IO) { runCatching { val c = URL(URL_BASE + "/oauth/session/" + sess).openConnection() as HttpURLConnection; c.connectTimeout = 10000; c.readTimeout = 10000
                    JSONObject(c.inputStream.bufferedReader().readText()).also { c.disconnect() } }.getOrNull() }
                if (o?.optString("status") == "done") {
                    val tok = o.optString("access_token")
                    if (tok.isBlank()) { Toasts.show("Sign-in finished but no token arrived. Tap Connect to try again."); done = true; break }
                    Vault.put("oauth_" + fam, tok)
                    connectorCatalog.filter { family(it.slug) == fam }.forEach { S.flags["conn:" + it.slug] = true }
                    S.save()
                    // Verify against the service right away so the account name is real and a
                    // dead token never shows as Connected; the github_* tools read the token
                    // from the vault on every message, so they work from the next message on.
                    Links.verify(slug)
                    Toasts.show(name + " connected"); done = true; break
                }
                if (o?.optString("status") in listOf("error", "failed")) {
                    Toasts.show("Sign-in failed" + (o?.optString("error")?.takeIf { it.isNotBlank() }?.let { ": " + it.take(120) } ?: "") + ". Tap Connect to try again.")
                    done = true; break
                }
            }
            if (!done) Toasts.show("Connection timed out. Tap Connect to try again.")
            pending = null
        }
    }
}
