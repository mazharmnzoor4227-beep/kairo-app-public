import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/** One streamed model turn: visible text (may contain <think> blocks), separate reasoning, tool calls, and Anthropic's content blocks for replay. */
class Turn29(val text: String, val reasoning: String, val calls: List<Triple<String, String, String>>, val anthContent: JSONArray?)

/**
 * 2.9 streaming for every provider: OpenAI-compatible SSE (Groq, Gemini, OpenRouter, Mistral, Cerebras, DeepSeek...)
 * with content, reasoning_content / reasoning (gpt-oss, DeepSeek, OpenRouter) and tool_calls deltas accumulated by
 * index; Anthropic SSE with text, thinking and tool_use input_json deltas. UI callbacks are throttled to one per 40 ms
 * and always flushed at the end. No gzip (Accept-Encoding: identity) so bytes arrive as the server sends them.
 */
object Sse {
    const val THROTTLE_MS = 40L

    suspend fun turn(p: String, url: String, body: JSONObject, onText: (String) -> Unit, onReason: ((String) -> Unit)? = null): Turn29 = withContext(Dispatchers.IO) {
        val anth = p == "anthropic"
        body.put("stream", true)
        val keys = Vault.keys(p).ifEmpty { if (p == "ollama") listOf("") else error("No key for this provider. Add it in Settings, Providers.") }
        val start = (Llm.keyIdx[p] ?: 0) % keys.size
        var c: HttpURLConnection? = null; var lastErr = ""
        var n = 0
        while (n < keys.size) {
            val i = (start + n) % keys.size
            val cc = Llm.conn(url, keys[i], if (p == "ollama" && keys[i].startsWith("http")) "ollama" else p, body.toString())
            val code = cc.responseCode
            if (code in 200..299) { Llm.keyIdx[p] = i; c = cc; break }
            lastErr = Llm.errText(cc)
            if (code == 400 && body.has("extra_body")) { body.remove("extra_body"); continue }   // provider did not accept the thoughts flag: retry plain
            val rotate = code == 429 || code == 401 || code == 403 || code == 402 || lastErr.contains("quota", true) || lastErr.contains("rate limit", true)
            if (!rotate || keys.size == 1) error(lastErr)
            Llm.keyIdx[p] = i + 1; n++
        }
        if (c == null) error(lastErr + " (all " + keys.size + " keys for this provider are limited)")
        val text = StringBuilder(); val reason = StringBuilder()
        val calls = sortedMapOf<Int, Array<String>>()          // index -> [id, name, args]
        val blocks = sortedMapOf<Int, JSONObject>(); val partial = HashMap<Int, StringBuilder>()
        var lastEmit = 0L; var dirtyT = false; var dirtyR = false
        suspend fun flush(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < THROTTLE_MS) return
            if (!dirtyT && !dirtyR) return
            lastEmit = now
            val t = if (dirtyT) text.toString().replace("<thought>", "<think>").replace("</thought>", "</think>") else null
            val r = if (dirtyR) reason.toString() else null
            dirtyT = false; dirtyR = false
            withContext(Dispatchers.Default) { t?.let(onText); if (r != null) onReason?.invoke(r) }
        }
        try {
            c.inputStream.bufferedReader().use { rd ->
                while (currentCoroutineContext().isActive) {
                    val line = rd.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val d = line.removePrefix("data:").trim()
                    if (d == "[DONE]") break
                    val o = runCatching { JSONObject(d) }.getOrNull() ?: continue
                    o.optJSONObject("error")?.let { error(it.optString("message", "Provider error")) }
                    if (anth) {
                        val idx = o.optInt("index")
                        when (o.optString("type")) {
                            "content_block_start" -> { val b = o.optJSONObject("content_block") ?: JSONObject(); blocks[idx] = JSONObject(b.toString())
                                if (b.optString("type") == "tool_use") partial[idx] = StringBuilder() }
                            "content_block_delta" -> { val dl = o.optJSONObject("delta") ?: JSONObject(); val b = blocks.getOrPut(idx) { JSONObject().put("type", "text").put("text", "") }
                                when (dl.optString("type")) {
                                    "text_delta" -> { val s = dl.optString("text"); text.append(s); b.put("text", b.optString("text") + s); dirtyT = true }
                                    "thinking_delta" -> { val s = dl.optString("thinking"); reason.append(s); b.put("thinking", b.optString("thinking") + s); dirtyR = true }
                                    "signature_delta" -> b.put("signature", b.optString("signature") + dl.optString("signature"))
                                    "input_json_delta" -> partial.getOrPut(idx) { StringBuilder() }.append(dl.optString("partial_json"))
                                } }
                            "message_stop" -> break
                        }
                    } else {
                        val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        val dl = ch.optJSONObject("delta") ?: ch.optJSONObject("message") ?: continue
                        if (!dl.isNull("content")) dl.optString("content").takeIf { it.isNotEmpty() }?.let { text.append(it); dirtyT = true }
                        for (k in listOf("reasoning_content", "reasoning")) if (dl.has(k) && !dl.isNull(k)) { val v = dl.opt(k); if (v is String && v.isNotEmpty()) { reason.append(v); dirtyR = true } }
                        dl.optJSONArray("tool_calls")?.let { tc -> for (j in 0 until tc.length()) { val t = tc.getJSONObject(j); val ix = if (t.has("index")) t.optInt("index") else j
                            val a = calls.getOrPut(ix) { arrayOf("", "", "") }; val f = t.optJSONObject("function") ?: JSONObject()
                            t.optString("id").takeIf { it.isNotBlank() }?.let { a[0] = it }
                            f.optString("name").takeIf { it.isNotBlank() && !f.isNull("name") }?.let { a[1] = if (a[1].isEmpty() || a[1] == it) it else a[1] }
                            if (f.has("arguments") && !f.isNull("arguments")) a[2] += f.optString("arguments") } }
                    }
                    flush(false)
                }
            }
        } finally { c.disconnect() }
        flush(true)
        if (anth) {
            val content = JSONArray(); val cl = ArrayList<Triple<String, String, String>>()
            blocks.forEach { (ix, b) -> when (b.optString("type")) {
                "tool_use" -> { val args = partial[ix]?.toString()?.ifBlank { "{}" } ?: "{}"; b.put("input", runCatching { JSONObject(args) }.getOrDefault(JSONObject())); content.put(b); cl.add(Triple(b.optString("id"), b.optString("name"), args)) }
                "text" -> if (b.optString("text").isNotEmpty()) content.put(b)
                else -> content.put(b) } }
            Turn29(text.toString(), reason.toString(), cl, content)
        } else Turn29(text.toString().replace("<thought>", "<think>").replace("</thought>", "</think>"), reason.toString(),
            calls.entries.filter { it.value[1].isNotBlank() }.map { (ix, a) -> Triple(a[0].ifBlank { "call_" + ix }, a[1], a[2].ifBlank { "{}" }) }, null)
    }
}

