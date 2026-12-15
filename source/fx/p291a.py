d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
# 1. card below the header
s=open(d+'Chat.kt').read()
a='        ActivityTimeline(m)\n        // 2.5: the bot avatar'
assert a in s
s=s.replace(a,'        // 2.5: the bot avatar')
b='''            Text(bot?.name ?: Brand.NAME, color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
        }
'''
assert s.count(b)==1
s=s.replace(b,b+'        // 2.9.1: the activity card lives inside the assistant message, under the avatar and name, above the reply text.\n        ActivityTimeline(m)\n')
open(d+'Chat.kt','w').write(s)
# 2. remove automatic pre-search
sub('Data.kt','''                var wstep: ToolStep? = null
                val web = WebSearch.context(prompt) { q -> wstep = withContext(Dispatchers.Main) { Think29.step(id, "web_search", org.json.JSONObject().put("query", q)) } }
                wstep?.let { st -> st.result = web.ifBlank { "No results" }; st.status = if (web.isBlank()) "error" else "done"; st.end = System.nanoTime() }
''','''                // 2.9.1: no automatic search on the raw message. The model searches through the web_search tool with its own query.
                val web = ""
''')
# stale steps on candidate switch / fallback check
sub('Data.kt','''                            if (ToolRun.steps[id]?.isNotEmpty() == true) throw e''','''                            if (ToolRun.steps[id]?.any { it.name != "__think" } == true) throw e''')
sub('Data.kt','''                    val blank = (c.msgs.firstOrNull { it.id == id }?.text ?: "").let { it.isEmpty() || it.startsWith("Switching") }''','''                    Think29.done(id)
                    val blank = (c.msgs.firstOrNull { it.id == id }?.text ?: "").let { it.isEmpty() || it.startsWith("Switching") }''')
sub('Data.kt','''                        val nx = label(cands[ci + 1]); tried.add(''','''                        ToolRun.steps.remove(id)   // steps of the failed attempt are not shown for the next model
                        val nx = label(cands[ci + 1]); tried.add(''')
sub('Data.kt','''tried.add(ChatErr.name(prov) + " (" + mid + ") returned an empty reply, switching to " + label(cands[ci + 1])); continue }''','''tried.add(ChatErr.name(prov) + " (" + mid + ") returned an empty reply, switching to " + label(cands[ci + 1])); ToolRun.steps.remove(id); continue }''')
# 3. prompts
sub('Agent26.kt','''    fun prompt(tools: Boolean) = "Style: write like a professional engineer. Never use emoji, emoticons, keycap numbers or decorative symbols. Never use horizontal-rule separators (---). Use plain markdown: short paragraphs, headings only when useful, numbered lists written as 1. 2. 3." +
        (if (tools) "\\n\\nAgent mode:''','''    fun prompt(tools: Boolean) = "Style: write like a professional engineer. Never use emoji, emoticons, keycap numbers or decorative symbols. Never use horizontal-rule separators (---). Use plain markdown: short paragraphs, headings only when useful, numbered lists written as 1. 2. 3." +
        (if (tools) "\\n\\nSearching: you have a web_search tool. Nothing has been searched for you yet. When the user wants information you do not reliably know, anything current, or asks you to search or research, call web_search yourself with a short, focused query that YOU write (keywords, usually in English, never the user's whole message), then call web_fetch on the one to three most relevant result URLs and answer from what you actually read. If the first results are poor, search again with a better query. Never claim to have searched, and never describe results, unless a tool returned them in this conversation. Cite the sites you used by name." +
            "\\n\\nSelf-setup: if the user tells you who you are or what you will do (for example \\"you are a researcher\\", \\"from now on you do X\\", \\"set yourself up\\"), call update_self FIRST with the matching fields, then carry out the request in the same turn (searching if they asked for it), or ask exactly one focused question if the task is unclear. Do not say you updated yourself unless update_self returned success." +
            "\\n\\nAgent mode:''')
# update_self step label
sub('Agent26.kt','''            "web_search" -> listOf(StepRec("search",''','''            "update_self" -> listOf(StepRec("tool", if (s == "running") "Updating my setup" else "Updated my setup", listOf("role", "name", "tools", "add_instruction", "persona", "style", "replace_instructions").filter { a.optString(it).isNotBlank() }.joinToString(", ").replace("add_instruction", "instruction").replace("replace_instructions", "instructions"), st.result, s, ms))
            "web_search" -> listOf(StepRec("search",''')
print('ok')
