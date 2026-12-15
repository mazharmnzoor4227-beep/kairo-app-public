d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
sub('Web24.kt','''    suspend fun context(prompt: String): String = withContext(Dispatchers.IO) {
        if (!wants(prompt)) return@withContext ""
        runCatching {
            val q = prompt.removePrefix("web ").take(300)''','''    suspend fun context(prompt: String, onStart: (suspend (String) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        if (!wants(prompt)) return@withContext ""
        runCatching {
            val q = prompt.removePrefix("web ").take(300)
            onStart?.invoke(q)''')
sub('Data.kt','''                val web = WebSearch.context(prompt)''','''                var wstep: ToolStep? = null
                val web = WebSearch.context(prompt) { q -> wstep = withContext(Dispatchers.Main) { Think29.step(id, "web_search", org.json.JSONObject().put("query", q)) } }
                wstep?.let { st -> st.result = web.ifBlank { "No results" }; st.status = if (web.isBlank()) "error" else "done"; st.end = System.nanoTime() }''')
s=open(d+'Data.kt').read()
old='Llm.stream(prov, mid, sys3, hist) { s -> setText(Llm.stripThink(s)) }'
assert s.count(old)==2
s=s.replace(old,'Llm.stream(prov, mid, sys3, hist, { r -> Think29.update(id, 0, r) }) { s -> setText(Llm.stripThink(s)); Think29.fromContent(id, 0, s) }')
s=s.replace('''                    if (Llm.stripThink(out).isBlank() && ci < cands.lastIndex)''','''                    Think29.done(id)
                    if (Llm.stripThink(out).isBlank() && ci < cands.lastIndex)''',1)
open(d+'Data.kt','w').write(s)
# recs + finish
sub('Agent26.kt','''            "web_search" -> listOf(StepRec("search", "Searched the web", a.optString("query"), st.result, s, ms))
            "web_fetch" -> listOf(StepRec("read", "Read " +''','''            "__think" -> listOf(StepRec("think", if (s == "running") "Thinking" else "Thought for " + dur26(ms), "", st.result, s, ms))
            "web_search" -> listOf(StepRec("search", if (s == "running") "Searching the web" else "Searched the web", a.optString("query"), st.result, s, ms))
            "web_fetch" -> listOf(StepRec("read", (if (s == "running") "Reading " else "Read ") +''')
sub('Agent26.kt','''        Regex("(?s)<think>(.*?)</think>").find(raw)''','''        if (ToolRun.steps[id]?.any { it.name == "__think" } != true) Regex("(?s)<think>(.*?)</think>").find(raw)''')
sub('Agent26.kt','''    var open by remember { mutableStateOf(r.kind == "cmd" && r.status == "running") }''','''    var open by remember { mutableStateOf((r.kind == "cmd" || r.kind == "think") && r.status == "running") }
    LaunchedEffect(r.status) { if (r.kind == "think" && r.status != "running") open = false }''')
sub('Agent26.kt','''                "think" -> if (open) Text(r.out, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))''','''                "think" -> if (open) Text(if (r.status == "running") r.out.takeLast(1400) else r.out, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, modifier = Modifier.padding(top = 2.dp))''')
print('ok')
