d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
f='Brain28.kt'
sub(f,'''    data class Spec(val persona: String, val style: String, val skills: List<String>, val made: String)
    fun get(id: String): Spec? = S.choice["brain:" + id]?.let { runCatching { val o = JSONObject(it)
        Spec(o.optString("persona"), o.optString("style"), o.optJSONArray("skills")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(), o.optString("made")) }.getOrNull() }
    fun put(id: String, b: Spec) { S.choice["brain:" + id] = JSONObject().put("persona", b.persona).put("style", b.style).put("skills", JSONArray(b.skills)).put("made", b.made).toString(); S.save() }

    /** Offline brain from the role template. */
    fun seed(b: Bot) {
        val r = Brain.detect(b.name, b.instr)
        put(b.id, Spec("You are " + b.name + ", a dedicated " + r.label.lowercase() + " assistant. " + r.prompt,
            "Work step by step: restate the goal in one line, make a short plan, use tools when they help, check results, then answer. Ask one clear question when something essential is missing.",
            emptyList(), "template"))
    }''','''    /** 2.9: role = the bot's job title; kit = tool families it uses ("web", "code"; empty = everything). */
    data class Spec(val persona: String, val style: String, val skills: List<String>, val made: String, val role: String = "", val kit: List<String> = emptyList())
    fun get(id: String): Spec? = S.choice["brain:" + id]?.let { runCatching { val o = JSONObject(it)
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        Spec(o.optString("persona"), o.optString("style"), arr("skills"), o.optString("made"), o.optString("role"), arr("kit")) }.getOrNull() }
    fun put(id: String, b: Spec) { S.choice["brain:" + id] = JSONObject().put("persona", b.persona).put("style", b.style).put("skills", JSONArray(b.skills)).put("made", b.made)
        .put("role", b.role).put("kit", JSONArray(b.kit)).toString(); S.save() }

    const val GENERIC = "You are a helpful assistant."
    /** Job title from the name: "Web Researcher" stays "Web Researcher"; "Kairo" becomes a general assistant. */
    fun roleOf(name: String, desc: String): String {
        val r = Brain.detect(name, desc)
        if (r.id == "general") return "general assistant"
        val n = name.trim()
        return if (r.keys.any { (" " + n.lowercase() + " ").contains(it) } && n.length <= 40) n else r.label + " assistant"
    }
    fun kitOf(name: String, desc: String): List<String> = when (Brain.detect(name, desc).id) {
        "coding" -> listOf("web", "code"); "general" -> emptyList(); else -> listOf("web")
    }

    /** Offline brain from the role template. */
    fun seed(b: Bot) {
        val r = Brain.detect(b.name, b.instr); val role = roleOf(b.name, b.instr)
        put(b.id, Spec("You are " + b.name + ", " + (if (r.id == "general") "a capable general assistant. " else "a dedicated " + role.lowercase().removeSuffix(" assistant") + " assistant. ") + r.prompt,
            "Work step by step: restate the goal in one line, make a short plan, use tools when they help, check results, then answer. Ask one clear question when something essential is missing.",
            emptyList(), "template", role, kitOf(b.name, b.instr)))
    }

    /** What the bot can do, for its self-introduction. */
    fun abilities(b: Bot): String {
        val r = Brain.detect(b.name, b.instr); val kit = get(b.id)?.kit ?: emptyList()
        val l = ArrayList<String>()
        l.add(r.tools)
        if (kit.isEmpty() || "web" in kit) l.add("searching the web and reading pages")
        if (kit.isEmpty() || "code" in kit) l.add("writing and previewing code projects")
        val mcp = S.choice["bot.mcp:" + b.id]?.split(",")?.mapNotNull { id -> Mcp.servers.firstOrNull { it.id == id && it.enabled && it.tools.length() > 0 }?.name } ?: Mcp.servers.filter { it.enabled && it.tools.length() > 0 }.map { it.name }
        if (mcp.isNotEmpty()) l.add("working in " + mcp.take(6).joinToString(", "))
        return l.joinToString("; ")
    }
    fun inKit(t: ToolDef, kit: List<String>): Boolean {
        if (kit.isEmpty()) return true
        val code = t.name.startsWith("github_") || t.name.startsWith("linux_") || t.name.startsWith("npm_") || t.name.startsWith("project_") || t.name == "live_link" || t.name == "preview_artifact"
        return !code || "code" in kit
    }''')
sub(f,'''            val ask = "Design the brain of an AI assistant bot.\\nName: " + b.name + "\\nDescription from its owner: " + b.instr.ifBlank { "(none)" } +
                "\\n\\nReturn only JSON with keys: persona (3-5 sentences, second person, who the bot is, its expertise and tone), " +''','''            val ask = "Design the brain of an AI assistant bot. Infer its job from its name when the description is empty.\\nName: " + b.name + "\\nDescription from its owner: " + b.instr.takeIf { it != GENERIC }.orEmpty().ifBlank { "(none)" } +
                "\\n\\nReturn only JSON with keys: role (a short job title, for example Web Researcher, Android Developer, Copywriter; general assistant if the name says nothing), " +
                "tools (array, any of: web, code; web = searching and reading the web, code = writing code projects and running commands), " +
                "persona (3-5 sentences, second person, starting with You are " + b.name + ", who the bot is, its expertise and tone), " +''')
sub(f,'''                put(b.id, Spec(persona, o.optString("style").trim().ifBlank { get(b.id)?.style ?: "" }, get(b.id)?.skills ?: emptyList(), sel))''','''                val kit = o.optJSONArray("tools")?.let { a -> List(a.length()) { a.optString(it).lowercase() }.filter { it == "web" || it == "code" } } ?: kitOf(b.name, b.instr)
                put(b.id, Spec(persona, o.optString("style").trim().ifBlank { get(b.id)?.style ?: "" }, get(b.id)?.skills ?: emptyList(), sel,
                    o.optString("role").trim().take(48).ifBlank { roleOf(b.name, b.instr) }, if (Brain.detect(b.name, b.instr).id == "general" && kit.isEmpty()) emptyList() else kit))''')
sub(f,'''        val br = get(b.id) ?: run { seed(b); get(b.id)!! }
        append(br.persona)
        if (b.instr.isNotBlank()) append("\\n\\nYour owner's standing instructions:\\n" + b.instr)''','''        val br = get(b.id) ?: run { seed(b); get(b.id)!! }
        val role = br.role.ifBlank { roleOf(b.name, b.instr) }
        append("Your name is " + b.name + ". Your role: " + role + ".\\n")
        append(br.persona)
        append("\\n\\nWhen someone asks who you are or what you do, introduce yourself by name and role in one or two sentences (for example: I'm " + b.name + ", your " + role.lowercase() + ". I can help with " + abilities(b) + ").")
        append(" When your owner gives you a new job, role, rule or way of working (\\"you will do X\\", \\"from now on\\", \\"your job is\\"), call the update_self tool to save it permanently, confirm in one short line, and start doing it right away.")
        if (b.instr.isNotBlank() && b.instr.trim() != GENERIC) append("\\n\\nYour owner's standing instructions:\\n" + b.instr)''')
# update_self tool
sub(f,'''        val scope = botId?.let { "bot:$it" } ?: "user"
        return listOf(ToolDef("memory",''','''        val scope = botId?.let { "bot:$it" } ?: "user"
        return selfTool(botId) + listOf(ToolDef("memory",''')
sub(f,'''    /** memory tool (Hermes-style add / replace / remove) for the current bot or the main assistant. */''','''    /** 2.9 self-edit: the bot rewrites its own brain when its owner gives it a job. Saved at once; the next reply uses it. */
    fun selfTool(botId: String?): List<ToolDef> {
        val bot = S.bot(botId) ?: return emptyList()
        return listOf(ToolDef("update_self", "Update your own configuration when your owner gives you a new job, role, rule or way of working. Saved permanently and used from the next message. " +
            "Give only the fields that change: role (short job title), persona (who you are, 2-5 sentences, second person), add_instruction (one standing rule to add), replace_instructions (all instructions, replacing the old ones), " +
            "style (how you work), tools (web, code or all), name (only if the owner renames you).",
            ToolRun.schema("role" to "string:New job title", "persona" to "string:New persona", "add_instruction" to "string:A standing instruction to add", "replace_instructions" to "string:Full new instructions",
                "style" to "string:How you work", "tools" to "string:web, code or all", "name" to "string:New name", required = emptyList()), "Self") { a ->
            withContext(Dispatchers.Main) {
                val b = S.bot(bot.id) ?: return@withContext "This bot no longer exists."
                val cur = get(b.id) ?: run { seed(b); get(b.id)!! }
                val changed = ArrayList<String>()
                a.optString("name").trim().takeIf { it.isNotBlank() && it != b.name }?.let { b.name = it.take(40); S.chats.filter { c -> c.botId == b.id }.forEach { c -> c.title = b.name }; changed.add("name") }
                a.optString("replace_instructions").trim().takeIf { it.isNotBlank() }?.let { b.instr = it.take(4000); changed.add("instructions") }
                a.optString("add_instruction").trim().takeIf { it.isNotBlank() }?.let { add -> b.instr = (if (b.instr.trim() == GENERIC) "" else b.instr.trim() + "\n") + "- " + add.take(600); changed.add("instructions") }
                val kit = when (a.optString("tools").trim().lowercase()) { "" -> cur.kit; "all" -> emptyList(); else -> a.optString("tools").lowercase().split(',', ' ').map { it.trim() }.filter { it == "web" || it == "code" } }
                if (kit != cur.kit) changed.add("tools")
                val nb = cur.copy(role = a.optString("role").trim().take(48).ifBlank { cur.role }, persona = a.optString("persona").trim().ifBlank { cur.persona },
                    style = a.optString("style").trim().ifBlank { cur.style }, kit = kit, made = "self")
                if (nb.role != cur.role) changed.add("role"); if (nb.persona != cur.persona) changed.add("persona"); if (nb.style != cur.style) changed.add("style")
                put(b.id, nb); S.save()
                if (changed.isEmpty()) "Nothing changed." else "Saved " + changed.distinct().joinToString(", ") + ". You are now " + b.name + ", " + nb.role + "."
            }
        })
    }

    /** memory tool (Hermes-style add / replace / remove) for the current bot or the main assistant. */''')
# role keywords
sub('Engine.kt','''        BotRole("research", "Research", listOf("research", "study", "analys", "analyst", "science", "paper", "facts", "investigat", "report"),''','''        BotRole("research", "Research", listOf("research", "study", "analys", "analyst", "science", "paper", "facts", "investigat", "report", "web ", "search", "news", "browse", "scout", "finder", "fact-check", "fact check"),''')
# kit filter in toolsFor
sub('Agent22.kt','''    fun toolsFor(botId: String?): List<ToolDef> = AgentTools26.tools() + AgentTools25.tools() + GitAgent.tools() + Projects.tools() + LinuxAgent.tools() + Skills.tools(botId) + Mcp.tools(botId) + BotBrain.tools(botId) + ConnectorAgent.tools()''','''    fun toolsFor(botId: String?): List<ToolDef> {
        val all = AgentTools26.tools() + AgentTools25.tools() + GitAgent.tools() + Projects.tools() + LinuxAgent.tools() + Skills.tools(botId) + Mcp.tools(botId) + BotBrain.tools(botId) + ConnectorAgent.tools()
        val kit = botId?.let { BotBrain.get(it)?.kit } ?: return all
        return all.filter { BotBrain.inKit(it, kit) }
    }''')
print('ok')
