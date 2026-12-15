d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
# conn: no gzip for SSE
sub('Engine.kt','''        if (post != null) { c.requestMethod = "POST"; c.doOutput = true;''','''        if (accept == "text/event-stream") { c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("Cache-Control", "no-cache") }
        if (post != null) { c.requestMethod = "POST"; c.doOutput = true;''')
s=open(d+'Engine.kt').read()
a=s.index('    suspend fun stream(p: String, model: String, system: String, history: List<Pair<String, Any>>, onDelta: (String) -> Unit): String = withContext(Dispatchers.IO) {')
b=s.index('/** Bot brains:')
# find the closing of object Llm right before Brain doc: keep the final "}\n\n"
seg=s[a:b]
end=seg.rstrip().rfind('}')  # closing of object Llm
new='''    /** 2.9: streamed through Sse.turn (throttled, reasoning separated). onReason gets live reasoning when the model sends it. */
    suspend fun stream(p: String, model: String, system: String, history: List<Pair<String, Any>>, onReason: ((String) -> Unit)? = null, onDelta: (String) -> Unit): String {
        val b = base(p) ?: error("Unknown provider")
        val msgs = JSONArray()
        if (p != "anthropic" && system.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", system))
        history.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", if (p == "anthropic") toAnthropic(t) else t)) }
        val url = if (p == "anthropic") "$b/messages" else "$b/chat/completions"
        val body = JSONObject().put("model", model).put("messages", msgs)
        if (p == "anthropic") body.put("max_tokens", 4096).put("system", system)
        val eff = effortSupported("$p:$model")
        if (eff) { val e = S.ch("effort", "Medium").lowercase(); if (p == "openrouter") body.put("reasoning", JSONObject().put("effort", e)) else body.put("reasoning_effort", e) }
        thoughts(p, model, body, eff)
        return Sse.turn(p, url, body, onDelta, onReason).text
    }
    /** Asks Gemini (OpenAI-compatible endpoint) for thought summaries; ignored or retried without it if the API refuses. */
    fun thoughts(p: String, model: String, body: JSONObject, effort: Boolean) {
        if (p == "gemini" && !effort && Regex("gemini-(2\\\\.5|3|4)").containsMatchIn(model) && !model.contains("image") && !model.contains("tts"))
            body.put("extra_body", JSONObject().put("google", JSONObject().put("thinking_config", JSONObject().put("include_thoughts", true))))
    }
'''
s=s[:a]+new+seg[end:]+s[b:]
open(d+'Engine.kt','w').write(s)
# ToolRun.run streaming rounds
f='Agent22.kt'; s=open(d+f).read()
a=s.index('            val body = JSONObject().put("model", model).put("messages", msgs).put("tools", tj)')
b=s.index('            if (text.isNotBlank()) withContext(Dispatchers.Main) { onText(text) }')
new='''            val body = JSONObject().put("model", model).put("messages", msgs).put("tools", tj)
            if (anth) body.put("system", system).put("max_tokens", 4096)
            Llm.thoughts(p, model, body, false)
            val url = if (anth) "$b/messages" else "$b/chat/completions"
            val calls = ArrayList<Triple<String, String, JSONObject>>()
            var streamed = false
            // 2.9: stream every round so text, reasoning and tool calls appear as they are generated.
            val turn = runCatching { Sse.turn(p, url, JSONObject(body.toString()), { s -> streamed = true; onText(s); Think29.fromContent(msgId, round, s) }, { r -> streamed = true; Think29.update(msgId, round, r) }) }
                .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException || streamed) throw e; null }
            withContext(Dispatchers.Main) { Think29.done(msgId) }
            if (turn != null) {
                text = turn.text
                if (anth) msgs.put(JSONObject().put("role", "assistant").put("content", turn.anthContent ?: JSONArray()))
                else {
                    val am = JSONObject().put("role", "assistant").put("content", if (text.isEmpty()) JSONObject.NULL else Llm.stripThink(text))
                    if (turn.calls.isNotEmpty()) am.put("tool_calls", JSONArray().also { a -> turn.calls.forEach { (id, n, ar) -> a.put(JSONObject().put("id", id).put("type", "function").put("function", JSONObject().put("name", n).put("arguments", ar))) } })
                    msgs.put(am)
                }
                turn.calls.forEach { (id, n, ar) -> calls.add(Triple(id, n, runCatching { JSONObject(ar) }.getOrDefault(JSONObject()))) }
            } else {
            // Fallback: the provider refused a streamed tool request; one plain request.
            body.remove("stream")
            val o = post(p, url, body)
            if (anth) {
                val content = o.getJSONArray("content"); msgs.put(JSONObject().put("role", "assistant").put("content", content))
                for (i in 0 until content.length()) { val c = content.getJSONObject(i)
                    if (c.optString("type") == "text") text = c.optString("text")
                    if (c.optString("type") == "tool_use") calls.add(Triple(c.getString("id"), c.getString("name"), c.optJSONObject("input") ?: JSONObject())) }
            } else {
                val m = o.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                text = if (m.isNull("content")) "" else m.optString("content")
                val tc = m.optJSONArray("tool_calls")
                val am = JSONObject().put("role", "assistant").put("content", if (text.isEmpty()) JSONObject.NULL else text)
                if (tc != null && tc.length() > 0) am.put("tool_calls", tc)
                msgs.put(am)
                if (tc != null) for (i in 0 until tc.length()) { val c = tc.getJSONObject(i); val f = c.getJSONObject("function")
                    calls.add(Triple(c.optString("id", "call_" + i), f.getString("name"), runCatching { JSONObject(f.optString("arguments").ifBlank { "{}" }) }.getOrDefault(JSONObject()))) }
            }
            }
'''
s=s[:a]+new+s[b:]
s=s.replace('            if (text.isNotBlank()) withContext(Dispatchers.Main) { onText(text) }','            if (text.isNotBlank() && turn == null) withContext(Dispatchers.Main) { onText(text) }',1)
open(d+f,'w').write(s)
print('ok')
