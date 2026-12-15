package com.mazharansari.lumi

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 2.4: turns provider / network errors into plain words for the chat. */
object ChatErr {
    fun name(p: String) = if (p == Llm.AGY) "Antigravity" else S.providers.firstOrNull { it.id == p }?.name ?: p

    private fun code(m: String): Int? = Regex("HTTP (\\d{3})").find(m)?.groupValues?.get(1)?.toIntOrNull()

    /** Short reason, e.g. "key rejected (401)". */
    fun reason(p: String, e: Throwable): String {
        val m = (e.message ?: e.javaClass.simpleName)
        val l = m.lowercase(); val c = code(m); val n = name(p)
        // Antigravity errors are already written in plain words by Antigravity.chat (sign-in,
        // eligibility, quota, timeout); show them as they are instead of remapping to key/HTTP words.
        if (p == Llm.AGY) return m.take(400)
        return when {
            l.contains("connector-tools-rejected") -> "this model rejected the connector tools"
            e is UnknownHostException || l.contains("unable to resolve host") -> "no internet connection"
            e is SocketTimeoutException || l.contains("timed out") || l.contains("timeout") -> "$n took too long to answer"
            e is IllegalStateException && l.contains("already connected") -> "internal request error"
            l.contains("no key for") -> "no key saved for $n"
            l.contains("can't see images") -> m
            c == 401 || l.contains("invalid api key") || l.contains("incorrect api key") || l.contains("api key not valid") || l.contains("invalid_api_key") || l.contains("authentication") -> "$n key rejected (401)"
            c == 403 -> "$n refused this key (403)"
            c == 402 || l.contains("insufficient") || l.contains("credit") || l.contains("billing") -> "$n needs credit or payment (402)"
            c == 429 || l.contains("rate limit") || l.contains("quota") || l.contains("resource_exhausted") -> "$n rate limited" + (if (c == 429) " (429)" else "")
            c == 404 || l.contains("model_not_found") || l.contains("does not exist") || l.contains("decommissioned") || l.contains("model not found") -> "model not found"
            l.contains("context") && (l.contains("length") || l.contains("too large") || l.contains("exceed")) || c == 413 -> "the conversation is too long for this model"
            l.contains("tool") && (l.contains("not support") || l.contains("unsupported")) -> "this model does not support tools"
            c != null && c >= 500 -> "$n is having problems on its side ($c)"
            c == 400 -> "$n could not accept this request (400)" + detail(m)
            else -> m.take(160)
        }
    }

    private fun detail(m: String): String { val d = m.substringAfter(": ", "").trim(); return if (d.isEmpty()) "" else ": " + d.take(120) }

    /** One line describing a failed attempt and what happens next. */
    fun step(p: String, model: String, e: Throwable, next: String?): String {
        val r = reason(p, e)
        val what = if (r == "model not found") "Model " + model + " not found on " + name(p) else r
        return what + (if (next != null) ", switching to " + next else "")
    }
}
