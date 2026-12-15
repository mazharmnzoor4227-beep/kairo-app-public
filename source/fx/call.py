import re
B='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def rep(p, old, new, cnt=1):
    s=open(B+p).read()
    assert s.count(old)>=1, (p, old[:80])
    s=s.replace(old,new) if cnt==0 else s.replace(old,new,cnt)
    open(B+p,'w').write(s)

# Vault: list every stored entry name (no values) so the call and diagnostics can see keys saved under any id.
rep('Data.kt', '    fun remove(id: String) { putRaw("key_$id"', '''    /** Names of all stored entries (ids only, never values). */
    fun ids(): Set<String> { val out = HashSet<String>(); runCatching { KeyMirror.all().keys.forEach { out.add(it) } }; runCatching { sp?.all?.keys?.forEach { out.add(it) } }; return out }
    fun remove(id: String) { putRaw("key_$id"''')

# connected(): same store as chat, but also extra-account keys (key_<id>__2..) and custom endpoints with a saved base URL.
rep('Engine.kt', '    fun connected() = S.providerKeys.keys.filter { base(it) != null && Vault.key(it) != null }',
'''    /** Providers that can answer: a known base URL (or a saved custom base URL) and at least one saved key, main or extra account. */
    fun connected(): List<String> {
        val ids = LinkedHashSet<String>(S.providerKeys.keys)
        Vault.ids().forEach { k -> if (k.startsWith("key_")) ids.add(k.removePrefix("key_").substringBefore("__")) }
        if (Vault.base("custom")?.isNotBlank() == true) ids.add("custom")
        return ids.filter { p -> (base(p) != null || (p == "custom" && Vault.base("custom")?.isNotBlank() == true)) && Vault.keys(p).isNotEmpty() }
    }
    fun customBase() = Vault.base("custom")?.isNotBlank() == true''')
rep('Engine.kt', '"custom" -> Vault.base("custom")?.trim()?.trimEnd(\'/\')', '"custom" -> Vault.base("custom")?.trim()?.trimEnd(\'/\')?.ifBlank { null }')

# CallRoute
rep('Call28.kt', '''    fun pick(): String = when {
        Vault.key("gemini") != null && S.ch("callRoute", "Auto") != "Voice" -> "gemini"
        Llm.connected().isNotEmpty() -> "classic"
        else -> "none"
    }
    fun canFallback() = Llm.connected().isNotEmpty()''',
'''    /** Every provider id that has a saved key, with masked keys, for Diagnostics and the call log. */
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
    fun canFallback() = Llm.connected().isNotEmpty()''')

# ClassicCall: never say "add a key" when a chat provider is connected; fall back to a default model name.
rep('Call28.kt', '''            val cands = Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.general)
            if (cands.isEmpty()) { onEvent("error", "nokey"); return }''',
'''            val cands = Llm.candidates(S.model.takeIf { it.contains(":") }, Brain.general).ifEmpty {
                Llm.connected().map { p -> p + ":" + (Llm.DEFAULTS[p] ?: if (p == "custom") "custom-model" else "") }.filterNot { it.endsWith(":") } }
            if (cands.isEmpty()) { CallLog.add("voice route: no chat provider; keys seen: " + CallRoute.seen()); onEvent("error", "nokey"); return }''')
print('done')
