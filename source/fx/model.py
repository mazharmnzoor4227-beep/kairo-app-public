B='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
p=B+'Data.kt'; s=open(p).read()
old='    var model by mutableStateOf("lumi-55")'
new='''    /** 2.8.1: the selected chat model is also mirrored to a plain preferences file the moment it changes, so it survives a kill before the debounced save. */
    private var modelState by mutableStateOf("lumi-55")
    var model: String
        get() = modelState
        set(v) { modelState = v; if (::app.isInitialized) runCatching { app.getSharedPreferences("kairo_model", Context.MODE_PRIVATE).edit().putString("model", v).apply() } }'''
assert old in s; s=s.replace(old,new,1)
old2='''            theme = ThemeMode.valueOf(o.optString("theme", "SYSTEM")); model = o.optString("model", model)'''
new2='''            theme = ThemeMode.valueOf(o.optString("theme", "SYSTEM")); model = o.optString("model", model)
            runCatching { app.getSharedPreferences("kairo_model", Context.MODE_PRIVATE).getString("model", null) }?.getOrNull()?.let { m -> if (m.contains(":")) model = m }'''
assert old2 in s; s=s.replace(old2,new2,1)
old3='''        if (choice["v20"] == null) {'''
new3='''        // 2.8.1: a selected model is kept across updates. Only when its provider truly has no saved key any more, fall back to Auto.
        if (model.contains(":") && Vault.ids().none { it.startsWith("key_") }) { /* vault unreadable or empty: keep the choice */ }
        else if (model.contains(":") && Llm.connected().isNotEmpty() && model.substringBefore(":") !in Llm.connected() && model.substringBefore(":") != "antigravity") {
            Diag.log("selected model " + model + " belongs to a provider without a key; using Auto"); model = ""
        }
        if (choice["v20"] == null) {'''
assert old3 in s; s=s.replace(old3,new3,1)
open(p,'w').write(s)
p=B+'Main.kt'; s=open(p).read()
old='override fun onStop() { super.onStop(); S.save() }'
assert old in s
s=s.replace(old,'override fun onStop() { super.onStop(); S.save(); S.saveNow() }')
open(p,'w').write(s)
p=B+'Data.kt'; s=open(p).read()
old='''    private fun msgJ(m: Msg)'''
new='''    /** Writes the state synchronously (used when the app goes to the background, so nothing is lost if the process is killed). */
    fun saveNow() { runCatching { val o = toJson()
        val okDb = runCatching { if (!Store.migrated()) check(Store.migrate(o, runCatching { File(app.filesDir, "memory.json").readText() }.getOrNull())) else Store.saveState(o) }.isSuccess
        if (!okDb) { val tmp = File(app.filesDir, "state.tmp"); tmp.writeText(o.toString()); tmp.renameTo(file) } } }
    private fun msgJ(m: Msg)'''
assert old in s; s=s.replace(old,new,1); open(p,'w').write(s)
print('ok')
