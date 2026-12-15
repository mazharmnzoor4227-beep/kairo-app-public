package org.json
class JSONObject() {
    val m = LinkedHashMap<String, Any?>()
    constructor(s: String) : this() { val v = P(s).value(); if (v !is JSONObject) throw JSONException("not object"); m.putAll(v.m) }
    fun put(k: String, v: Any?): JSONObject { m[k] = v; return this }
    fun has(k: String) = m.containsKey(k)
    fun isNull(k: String) = !m.containsKey(k) || m[k] == null || m[k] === NULL
    fun opt(k: String): Any? = m[k]
    fun optString(k: String, d: String = ""): String { val v = m[k]; return if (v == null || v === NULL) d else v.toString() }
    fun getString(k: String): String = m[k]?.takeIf { it !== NULL }?.toString() ?: throw JSONException("no $k")
    fun optInt(k: String, d: Int = 0): Int = (m[k] as? Number)?.toInt() ?: d
    fun optBoolean(k: String) = m[k] as? Boolean ?: false
    fun optJSONArray(k: String) = m[k] as? JSONArray
    fun optJSONObject(k: String) = m[k] as? JSONObject
    fun getJSONObject(k: String) = m[k] as JSONObject
    fun getJSONArray(k: String) = m[k] as JSONArray
    fun remove(k: String) = m.remove(k)
    override fun toString() = "{" + m.entries.joinToString(",") { q(it.key) + ":" + w(it.value) } + "}"
    companion object { val NULL = Any() }
}
class JSONArray() {
    val l = ArrayList<Any?>()
    constructor(s: String) : this() { val v = P(s).value(); l.addAll((v as JSONArray).l) }
    fun put(v: Any?): JSONArray { l.add(v); return this }
    fun length() = l.size
    fun get(i: Int) = l[i]
    fun getJSONObject(i: Int) = l[i] as JSONObject
    fun optJSONObject(i: Int) = l.getOrNull(i) as? JSONObject
    fun optString(i: Int) = l.getOrNull(i)?.toString() ?: ""
    fun getString(i: Int) = l[i].toString()
    override fun toString() = "[" + l.joinToString(",") { w(it) } + "]"
}
class JSONException(m: String) : Exception(m)
fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
fun w(v: Any?): String = when (v) { null -> "null"; JSONObject.NULL -> "null"; is String -> q(v); else -> v.toString() }
class P(val s: String) { var i = 0
    fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    fun value(): Any? { ws(); val c = s[i]
        return when {
            c == '{' -> { i++; val o = JSONObject(); ws(); if (s[i] == '}') { i++; return o }
                while (true) { ws(); val k = str(); ws(); i++; o.m[k] = value(); ws(); if (s[i++] == '}') break }; o }
            c == '[' -> { i++; val a = JSONArray(); ws(); if (s[i] == ']') { i++; return a }
                while (true) { a.l.add(value()); ws(); if (s[i++] == ']') break }; a }
            c == '"' -> str()
            s.startsWith("true", i) -> { i += 4; true }
            s.startsWith("false", i) -> { i += 5; false }
            s.startsWith("null", i) -> { i += 4; JSONObject.NULL }
            else -> { val st = i; while (i < s.length && (s[i].isDigit() || s[i] in "-+.eE")) i++; val t = s.substring(st, i); if (t.contains('.') || t.contains('e')) t.toDouble() else t.toLong().let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } }
        } }
    fun str(): String { i++; val sb = StringBuilder()
        while (s[i] != '"') { if (s[i] == '\\') { i++; when (s[i]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'u' -> { sb.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }; else -> sb.append(s[i]) } } else sb.append(s[i]); i++ }
        i++; return sb.toString() }
}
