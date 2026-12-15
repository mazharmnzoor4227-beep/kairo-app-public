import kotlinx.coroutines.*
import org.json.*
import java.net.*

object Vault { fun keys(p: String) = listOf("test-key") }
object Llm {
    val keyIdx = HashMap<String, Int>()
    fun conn(url: String, key: String, p: String, post: String?, accept: String = "text/event-stream"): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 120000
        if (p != "ollama" && key.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $key")
        if (accept == "text/event-stream") { c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("Cache-Control", "no-cache") }
        if (post != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", accept); c.outputStream.use { it.write(post.toByteArray()) } }
        return c
    }
    fun errText(c: HttpURLConnection) = "HTTP " + c.responseCode
}

fun main() = runBlocking {
    val t0 = System.currentTimeMillis(); fun at() = "%5d ms".format(System.currentTimeMillis() - t0)
    val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", "sys"))
        .put(JSONObject().put("role", "user").put("content", "Tum researcher Ho Apna Sara Kuch Kar Lo to mujhe search karo"))
    val tj = JSONArray().put(JSONObject().put("type", "function").put("function", JSONObject().put("name", "web_search")))
    val url = "http://127.0.0.1:8798/v1/chat/completions"
    var final = ""
    for (round in 0 until 4) {
        val body = JSONObject().put("model", "m").put("messages", msgs).put("tools", tj)
        println(at() + "  round " + round + " request: " + msgs.length() + " messages")
        val turn = Sse.turn("groq", url, JSONObject(body.toString()), { s -> println(at() + "  text update len=" + s.length) }, { r -> println(at() + "  reasoning update: " + r.takeLast(30).replace("\n", " ")) })
        println(at() + "  round " + round + " done: text='" + turn.text + "' reasoning=" + turn.reasoning.length + " chars, calls=" + turn.calls.map { it.second + " " + it.third })
        // same message construction as ToolRun.run (OpenAI-compatible branch)
        val text = turn.text
        val am = JSONObject().put("role", "assistant").put("content", if (text.isEmpty()) JSONObject.NULL else text)
        if (turn.calls.isNotEmpty()) am.put("tool_calls", JSONArray().also { a -> turn.calls.forEach { (id, n, ar) -> a.put(JSONObject().put("id", id).put("type", "function").put("function", JSONObject().put("name", n).put("arguments", ar))) } })
        msgs.put(am)
        if (turn.calls.isEmpty()) { final = text; break }
        for ((id, name, args) in turn.calls) {
            val q = JSONObject(args).getString("query")
            println(at() + "  TOOL " + name + " query='" + q + "'")
            val out = "1. Roman Urdu research tips - https://example.org/research\n   snippet one\n2. How to search the web - https://example.com/search-guide\n   snippet two"
            val chips = Regex("(?m)^\\d+\\. (.*) - (https?://\\S+)$").findAll(out).map { it.groupValues[2] }.toList()
            println(at() + "  timeline chips parsed: " + chips)
            msgs.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out))
        }
    }
    println(at() + "  FINAL: " + final)
}
