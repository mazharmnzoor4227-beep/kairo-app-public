package com.mazharansari.lumi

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
 * index; Anthropic SSE with text, thinking and tool_use input_json deltas. UI callbacks are throttled to one per 80 ms
 * and always flushed at the end. No gzip (Accept-Encoding: identity) so bytes arrive as the server sends them.
 */
object Sse {
    // Heat fix: 80 ms (was 40 ms). Every flush copies the whole accumulated text and re-renders /
    // re-parses the full streaming message on the main thread, so 25 flushes/s kept CPU+GPU busy
    // for the whole reply. ~12 flushes/s still reads as live typing; first token is immediate
    // (lastEmit starts at 0) and the final flush is always forced.
    const val THROTTLE_MS = 80L

    /** <thought> -> <think> normalisation, skipped entirely when the text has no thought tags. */
    private fun cleanThoughts(s: String): String =
        if (s.contains("thought>")) s.replace("<thought>", "<think>").replace("</thought>", "</think>") else s

    suspend fun turn(p: String, url: String, body: JSONObject, onText: (String) -> Unit, onReason: ((String) -> Unit)? = null,
                     onCall: ((Int, String, String) -> Unit)? = null): Turn29 = withContext(Dispatchers.IO) {
        val anth = p == "anthropic"
        body.put("stream", true)
        val keys = Vault.keys(p).ifEmpty { if (p == "ollama") listOf("") else error("No key for this provider. Add it in Settings, Providers.") }
        var c: HttpURLConnection? = null; var lastErr = ""
        // Several keys share the load (start after the last that worked); a limited or
        // rejected key moves to the next one, and a server hiccup (OpenRouter 502)
        // retries once before the caller falls to the next model.
        val order = ToolFix29.keyOrder(keys.size, Llm.keyIdx[p] ?: 0)
        var oi = 0; var transientRetried = false
        while (oi < order.size) {
            val i = order[oi]
            val cc = Llm.conn(url, keys[i], if (p == "ollama" && keys[i].startsWith("http")) "ollama" else p, body.toString())
            cc.readTimeout = if (body.has("tools")) 12000 else 10000 // PDF fast-fail: chat 10s, tool/heavy 12s first token
            val code = try { cc.responseCode } catch (e: java.net.SocketTimeoutException) {
                error("Provider timed out waiting for the first token") }
            if (code in 200..299) { Llm.keyIdx[p] = i + 1; c = cc; break }
            lastErr = Llm.errText(cc)
            if (code == 400 && body.has("extra_body")) { body.remove("extra_body"); continue }   // provider did not accept the thoughts flag: retry plain
            if (ToolFix29.isTransient(lastErr) && !transientRetried) {
                transientRetried = true; Thread.sleep(1200); continue
            }
            val rotate = code == 429 || code == 401 || code == 403 || code == 402 || lastErr.contains("quota", true) || lastErr.contains("rate limit", true)
            if (!rotate) error(lastErr)
            Llm.keyIdx[p] = i + 1; oi++
        }
        if (c == null) error(lastErr + " (all " + keys.size + " keys for this provider are limited)")
        val text = StringBuilder(); val reason = StringBuilder()
        val calls = sortedMapOf<Int, Array<String>>()          // index -> [id, name, args]
        val blocks = sortedMapOf<Int, JSONObject>(); val partial = HashMap<Int, StringBuilder>()
        var lastEmit = 0L; var dirtyT = false; var dirtyR = false; var dirtyC = false
        suspend fun flush(force: Boolean) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < THROTTLE_MS) return
            if (!dirtyT && !dirtyR && !dirtyC) return
            lastEmit = now
            val t = if (dirtyT) cleanThoughts(text.toString()) else null
            val r = if (dirtyR) reason.toString() else null
            // Live tool calls, in the same order Turn29 will return them, so the chat can show
            // "Notion · Creating page" (real logo) while the arguments are still streaming in,
            // instead of silence until the whole round finishes.
            val cs = if (dirtyC && onCall != null) (if (anth) blocks.entries.filter { it.value.optString("type") == "tool_use" }
                .map { it.value.optString("name") to (partial[it.key]?.toString() ?: "") }
                else calls.entries.map { it.value[1] to it.value[2] }).filter { it.first.isNotBlank() } else emptyList()
            dirtyT = false; dirtyR = false; dirtyC = false
            withContext(Dispatchers.Main) { t?.let(onText); if (r != null) onReason?.invoke(r); cs.forEachIndexed { i, c -> onCall?.invoke(i, c.first, c.second) } }
        }
        try {
            c.inputStream.bufferedReader().use { rd ->
                var gotData = false
                while (currentCoroutineContext().isActive) {
                    c.readTimeout = if (gotData) 60000 else if (body.has("tools")) 12000 else 10000
                    val line = try { rd.readLine() } catch (e: java.net.SocketTimeoutException) {
                        if (!gotData) error("Provider timed out waiting for the first token") else throw e } ?: break
                    if (line.startsWith("data:")) gotData = true
                    if (!line.startsWith("data:")) continue
                    val d = line.removePrefix("data:").trim()
                    if (d == "[DONE]") break
                    val o = runCatching { JSONObject(d) }.getOrNull() ?: continue
                    o.optJSONObject("error")?.let { error(it.optString("message", "Provider error")) }
                    if (anth) {
                        val idx = o.optInt("index")
                        when (o.optString("type")) {
                            "content_block_start" -> { val b = o.optJSONObject("content_block") ?: JSONObject(); blocks[idx] = JSONObject(b.toString())
                                if (b.optString("type") == "tool_use") { partial[idx] = StringBuilder(); dirtyC = true } }
                            "content_block_delta" -> { val dl = o.optJSONObject("delta") ?: JSONObject(); val b = blocks.getOrPut(idx) { JSONObject().put("type", "text").put("text", "") }
                                when (dl.optString("type")) {
                                    "text_delta" -> { val s = dl.optString("text"); text.append(s); b.put("text", b.optString("text") + s); dirtyT = true }
                                    "thinking_delta" -> { val s = dl.optString("thinking"); reason.append(s); b.put("thinking", b.optString("thinking") + s); dirtyR = true }
                                    "signature_delta" -> b.put("signature", b.optString("signature") + dl.optString("signature"))
                                    "input_json_delta" -> { partial.getOrPut(idx) { StringBuilder() }.append(dl.optString("partial_json")); dirtyC = true }
                                } }
                            "message_stop" -> break
                        }
                    } else {
                        val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        val dl = ch.optJSONObject("delta") ?: ch.optJSONObject("message") ?: continue
                        if (!dl.isNull("content")) { val cv = dl.opt("content")
                            val cs = if (cv is JSONArray) (0 until cv.length()).joinToString("") { cv.optJSONObject(it)?.optString("text") ?: "" } else dl.optString("content")
                            cs.takeIf { it.isNotEmpty() }?.let { text.append(it); dirtyT = true } }
                        for (k in listOf("reasoning_content", "reasoning")) if (dl.has(k) && !dl.isNull(k)) { val v = dl.opt(k); if (v is String && v.isNotEmpty()) { reason.append(v); dirtyR = true } }
                        dl.optJSONArray("tool_calls")?.let { tc -> dirtyC = true; for (j in 0 until tc.length()) { val t = tc.getJSONObject(j); val ix = if (t.has("index")) t.optInt("index") else j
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
        } else Turn29(cleanThoughts(text.toString()), reason.toString(),
            calls.entries.filter { it.value[1].isNotBlank() }.map { (ix, a) -> Triple(a[0].ifBlank { "call_" + ix }, a[1], a[2].ifBlank { "{}" }) }, null)
    }
}

/** Live reasoning shown as a "Thinking" step in the message's timeline, one per model round. */
object Think29 {
    private fun list(msgId: Long) = ToolRun.steps.getOrPut(msgId) { androidx.compose.runtime.mutableStateListOf() }
    /** Updates (or creates) the thinking step for this round on the main thread. */
    fun update(msgId: Long, round: Int, text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        val l = list(msgId)
        val st = l.lastOrNull { it.name == "__think" && it.args == round.toString() } ?: ToolStep(System.nanoTime(), "model", "__think", round.toString()).also { l.add(it) }
        st.result = t.takeLast(6000)
    }
    /** Elapsed-time heartbeat while no reasoning/tool step is moving, so the
     *  timeline never sits silent on "Thinking" for minutes. Never overwrites
     *  real reasoning text. */
    fun heartbeat(msgId: Long, text: String) {
        val st = ToolRun.steps[msgId]?.lastOrNull { it.name == "__think" && it.status == "running" } ?: return
        if (st.result.isBlank() || st.result.startsWith("Working")) st.result = text
    }
    fun done(msgId: Long) { ToolRun.steps[msgId]?.filter { it.name == "__think" && it.status == "running" }?.forEach { it.status = "done"; it.end = System.nanoTime() } }
    /** The very first step, created the moment the user sends: the chat is never blank while
     *  the model is being picked / has not streamed a first token or reasoning yet. Round 0,
     *  so real reasoning for the first round lands in this same step. */
    fun start(msgId: Long) {
        val l = list(msgId)
        if (l.none { it.name == "__think" }) l.add(ToolStep(System.nanoTime(), "model", "__think", "0"))
    }
    /** Between tool rounds the model thinks again: a fresh running step, so the timeline
     *  never sits on "Worked for..." while the reply is still being worked on. */
    fun next(msgId: Long, round: Int) {
        val l = list(msgId)
        if (l.none { it.name == "__think" && it.args == round.toString() }) l.add(ToolStep(System.nanoTime(), "model", "__think", round.toString()))
    }
    /** A tool call the model is still writing (name + partial arguments): shown live with its
     *  real logo, then reused as the execution step by Agent22 (same key), never duplicated. */
    fun call(msgId: Long, round: Int, ix: Int, name: String, args: String) {
        if (name.isBlank()) return
        val l = list(msgId); val key = "c" + round + ":" + ix
        val st = l.firstOrNull { it.key == key } ?: ToolStep(System.nanoTime(), "tool", name, "").also { it.key = key; l.add(it) }
        if (st.status == "running") st.args = args.take(60000)
        done(msgId)   // thinking for this round is over once it starts calling tools
    }
    /** Reply failed/stopped: no step may stay spinning. Thinking closes, unfinished work fails. */
    fun fail(msgId: Long, status: String = "error") {
        done(msgId)
        ToolRun.steps[msgId]?.filter { it.name != "__think" && (it.status == "running" || it.status == "approve") }
            ?.forEach { it.status = status; it.end = System.nanoTime(); if (it.result.isBlank()) it.result = if (status == "denied") "Stopped." else "This step did not finish." }
    }
    /** Reasoning written inline as <think>...</think> in the content. */
    fun fromContent(msgId: Long, round: Int, raw: String) {
        val i = raw.indexOf("<think>"); if (i < 0) return
        val j = raw.indexOf("</think>", i)
        update(msgId, round, if (j < 0) raw.substring(i + 7) else raw.substring(i + 7, j))
        if (j >= 0) ToolRun.steps[msgId]?.lastOrNull { it.name == "__think" && it.args == round.toString() }?.let { if (it.status == "running") { it.status = "done"; it.end = System.nanoTime() } }
    }
    /** A visible step for work that happens before the model answers (the automatic web search). */
    fun step(msgId: Long, name: String, args: JSONObject): ToolStep = ToolStep(System.nanoTime(), "web", name, args.toString()).also { list(msgId).add(it) }
}
