import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Mock.kt').read()
a='return when (h) { in 5..11 -> "Good morning, $n"; in 12..16 -> "Good afternoon, $n"; in 17..21 -> "Good evening, $n"; else -> "Up late, $n?" }'
if a in s: s=s.replace(a,'val tail = if (n.isBlank()) "" else ", " + n\n        return when (h) { in 5..11 -> "Good morning" + tail; in 12..16 -> "Good afternoon" + tail; in 17..21 -> "Good evening" + tail; else -> if (n.isBlank()) "Up late?" else "Up late, " + n + "?" }')
open('Mock.kt','w').write(s)
d=open('Data.kt').read()
a='''    private val sp by lazy {
        runCatching {
            val mk = MasterKey.Builder(S.app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(S.app, "vault", mk, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }.getOrNull()
    }'''
assert a in d
d=d.replace(a,'''    /** 2.8: the encrypted store is opened with retries and never deleted; if it can't be opened, the mirror below still has the keys. */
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
    fun status(): String = (if (sp != null) "encrypted store OK" else "encrypted store unavailable (" + (openError ?: "?") + ")") + ", mirror " + KeyMirror.count() + " entries"''')
d=d.replace('fun load() { sp?.all?.forEach { (id, v) -> if (id.startsWith("key_") && !id.contains("__")) S.providerKeys[id.removePrefix("key_")] = mask(v.toString()) } }',
 'fun load() { backfill(); val all = HashMap<String, String>(); KeyMirror.all().forEach { (k, v) -> all[k] = v }; runCatching { sp?.all?.forEach { (k, v) -> if (v is String) all[k] = v } }\n        all.forEach { (id, v) -> if (id.startsWith("key_") && !id.contains("__")) S.providerKeys[id.removePrefix("key_")] = mask(v) } }')
d=d.replace('fun keys(id: String): List<String> = listOfNotNull(key(id)) + (2..12).mapNotNull { sp?.getString("key_" + id + "__" + it, null)?.ifBlank { null } }',
 'fun keys(id: String): List<String> = listOfNotNull(key(id)) + (2..12).mapNotNull { getRaw("key_" + id + "__" + it)?.ifBlank { null } }')
d=d.replace('fun addExtra(id: String, k: String): Boolean { val t = k.trim(); if (t in keys(id)) return false; val n = (2..12).firstOrNull { sp?.getString("key_" + id + "__" + it, null) == null } ?: return false; sp?.edit()?.putString("key_" + id + "__" + n, t)?.apply(); return true }',
 'fun addExtra(id: String, k: String): Boolean { val t = k.trim(); if (t in keys(id)) return false; val n = (2..12).firstOrNull { getRaw("key_" + id + "__" + it) == null } ?: return false; putRaw("key_" + id + "__" + n, t); return true }')
d=d.replace('fun makePrimary(id: String, k: String) { val all = keys(id); if (k !in all || all.first() == k) return; val e = sp?.edit() ?: return; (2..12).forEach { e.remove("key_" + id + "__" + it) }\n        val order = listOf(k) + all.filter { it != k }; e.putString("key_" + id, k); order.drop(1).forEachIndexed { i, v -> e.putString("key_" + id + "__" + (i + 2), v) }; e.apply(); S.providerKeys[id] = mask(k) }',
 'fun makePrimary(id: String, k: String) { val all = keys(id); if (k !in all || all.first() == k) return; (2..12).forEach { putRaw("key_" + id + "__" + it, null) }\n        val order = listOf(k) + all.filter { it != k }; putRaw("key_" + id, k); order.drop(1).forEachIndexed { i, v -> putRaw("key_" + id + "__" + (i + 2), v) }; S.providerKeys[id] = mask(k) }')
d=d.replace('fun removeExtra(id: String, k: String) { val e = sp ?: return; (2..12).forEach { if (e.getString("key_" + id + "__" + it, null) == k) e.edit().remove("key_" + id + "__" + it).apply() } }',
 'fun removeExtra(id: String, k: String) { (2..12).forEach { if (getRaw("key_" + id + "__" + it) == k) putRaw("key_" + id + "__" + it, null) } }')
d=d.replace('''        val p = sp ?: return false
        p.edit().putString("key_$id", key.trim()).putString("base_$id", base).apply()
        S.providerKeys[id] = mask(key); return true''','''        putRaw("key_$id", key.trim()); putRaw("base_$id", base)
        S.providerKeys[id] = mask(key); return getRaw("key_$id") != null''')
d=d.replace('fun key(id: String): String? = sp?.getString("key_$id", null)?.ifBlank { null }','fun key(id: String): String? = getRaw("key_$id")?.ifBlank { null }')
d=d.replace('fun base(id: String): String? = sp?.getString("base_$id", null)','fun base(id: String): String? = getRaw("base_$id")')
d=d.replace('fun secret(id: String): String? = sp?.getString("sec_$id", null)','fun secret(id: String): String? = getRaw("sec_$id")')
d=d.replace('fun setSecret(id: String, v: String?) { sp?.edit()?.apply { if (v == null) remove("sec_$id") else putString("sec_$id", v) }?.apply() }','fun setSecret(id: String, v: String?) { putRaw("sec_$id", v) }')
d=d.replace('fun remove(id: String) { val e = sp?.edit(); e?.remove("key_$id")?.remove("base_$id"); (2..12).forEach { e?.remove("key_" + id + "__" + it) }; e?.apply(); S.providerKeys.remove(id) }',
 'fun remove(id: String) { putRaw("key_$id", null); putRaw("base_$id", null); (2..12).forEach { putRaw("key_" + id + "__" + it, null) }; S.providerKeys.remove(id) }')
assert d.count('sp?.') <= 4, d.count('sp?.')
# crash-safe init + migrations
a='        runCatching { Skills.load() }; runCatching { Mcp.load() }\n        Vault.load()'
assert a in d
d=d.replace(a,'        runCatching { Skills.load() }; runCatching { Mcp.load() }\n        runCatching { Vault.load() }.onFailure { Diag.log("vault load: " + it) }')
a='        Memory.load()\n'
assert a in d
d=d.replace(a,'        runCatching { Memory.load() }\n        runCatching { Migrate.run() }.onFailure { Diag.log("migrate: " + it) }\n',1)
open('Data.kt','w').write(d)
print('ok', d.count('sp?.'))
