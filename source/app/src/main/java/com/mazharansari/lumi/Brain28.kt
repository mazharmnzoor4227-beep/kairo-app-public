package com.mazharansari.lumi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 2.8 bot brain, modelled on Hermes Agent and OpenClaw: each bot has its own persona (SOUL), standing instructions,
 * a working style, and a bounded memory it manages itself through the memory tool. Memory entries are injected into
 * the system prompt at the start of every reply, so the bot remembers across chats. Creating a bot provisions the brain
 * automatically: a connected model writes it from the bot's name and description, with a role template as fallback.
 */
object BotBrain {
    const val MEMORY_LIMIT = 2200
    /** 2.9: role = the bot's job title; kit = tool families it uses ("web", "code"; empty = everything). */
    data class Spec(val persona: String, val style: String, val skills: List<String>, val made: String, val role: String = "", val kit: List<String> = emptyList())
    fun get(id: String): Spec? = S.choice["brain:" + id]?.let { runCatching { val o = JSONObject(it)
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        Spec(o.optString("persona"), o.optString("style"), arr("skills"), o.optString("made"), o.optString("role"), arr("kit")) }.getOrNull() }
    fun put(id: String, b: Spec) { S.choice["brain:" + id] = JSONObject().put("persona", b.persona).put("style", b.style).put("skills", JSONArray(b.skills)).put("made", b.made)
        .put("role", b.role).put("kit", JSONArray(b.kit)).toString(); S.save() }

    const val GENERIC = "You are a helpful assistant."
    /** Job title from the name: "Web Researcher" stays "Web Researcher"; "Axion" becomes a general assistant. */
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
        // Real access, not the old kit / per-bot MCP filter: every bot is offered every tool
        // (web, code, GitHub, Linux, every connected MCP/connector), so the introduction and
        // the prompt must say exactly that, never a filtered subset.
        val r = Brain.detect(b.name, b.instr)
        val l = ArrayList<String>()
        l.add(r.tools)
        l.add("searching the web and reading pages")
        l.add("writing and previewing code projects")
        val mcp = Mcp.servers.filter { it.enabled && it.tools.length() > 0 }.map { it.name }
        if (mcp.isNotEmpty()) l.add("working in " + mcp.take(6).joinToString(", "))
        return l.joinToString("; ")
    }

    /** Asks a connected model to write the brain; keeps the template if no model answers. */
    fun provision(b: Bot) {
        if (get(b.id) == null) seed(b)
        Llm.bg.launch {
            val cands = Llm.candidates(null, Brain.detect(b.name, b.instr), "design bot brain " + b.name, false, ToolFix29.Route.HEAVY)
            val ask = "Design the brain of an AI assistant bot. Infer its job from its name when the description is empty.\nName: " + b.name + "\nDescription from its owner: " + b.instr.takeIf { it != GENERIC }.orEmpty().ifBlank { "(none)" } +
                "\n\nReturn only JSON with keys: role (a short job title, for example Web Researcher, Android Developer, Copywriter; general assistant if the name says nothing), " +
                "tools (array, any of: web, code; web = searching and reading the web, code = writing code projects and running commands), " +
                "persona (3-5 sentences, second person, starting with You are " + b.name + ", who the bot is, its expertise and tone), " +
                "style (3-5 short sentences: how it plans, uses tools, checks its work and asks questions), " +
                "memory (array of 0-4 short durable facts it should start with, only facts implied by the description). No emoji."
            for (sel in cands) {
                val out = runCatching { withContext(Dispatchers.IO) { Llm.stream(sel.substringBefore(":"), sel.substringAfter(":"), "You write configuration JSON. Output JSON only.", listOf("user" to ask)) { } } }.getOrNull() ?: continue
                val js = Regex("\\{[\\s\\S]*\\}").find(Llm.stripThink(out))?.value ?: continue
                val o = runCatching { JSONObject(js) }.getOrNull() ?: continue
                val persona = o.optString("persona").trim(); if (persona.length < 20) continue
                val kit = o.optJSONArray("tools")?.let { a -> List(a.length()) { a.optString(it).lowercase() }.filter { it == "web" || it == "code" } } ?: kitOf(b.name, b.instr)
                put(b.id, Spec(persona, o.optString("style").trim().ifBlank { get(b.id)?.style ?: "" }, get(b.id)?.skills ?: emptyList(), sel,
                    o.optString("role").trim().take(48).ifBlank { roleOf(b.name, b.instr) }, if (Brain.detect(b.name, b.instr).id == "general" && kit.isEmpty()) emptyList() else kit))
                o.optJSONArray("memory")?.let { a -> for (i in 0 until minOf(4, a.length())) Memory.add("bot:" + b.id, a.optString(i)) }
                Diag.log("brain provisioned for bot with " + sel); return@launch
            }
        }
    }

    fun memoryBlock(scope: String, title: String): String {
        val l = Memory.facts.filter { it.scope == scope }; if (l.isEmpty()) return ""
        val body = l.joinToString("\n§\n") { it.text }
        return "== " + title + " [" + body.length + "/" + MEMORY_LIMIT + " chars] ==\n" + body
    }

    fun system(b: Bot): String = buildString {
        val br = get(b.id) ?: run { seed(b); get(b.id)!! }
        val role = br.role.ifBlank { roleOf(b.name, b.instr) }
        append("Your name is " + b.name + ". Your role: " + role + ".\n")
        append(br.persona)
        append("\n\nWhen someone asks who you are or what you do, introduce yourself by name and role in one or two sentences (for example: I'm " + b.name + ", your " + role.lowercase() + ". I can help with " + abilities(b) + ").")
        append(" When your owner gives you a new job, role, rule or way of working (\"you will do X\", \"from now on\", \"your job is\"), call the update_self tool to save it permanently, confirm in one short line, and start doing it right away.")
        if (b.instr.isNotBlank() && b.instr.trim() != GENERIC) append("\n\nYour owner's standing instructions:\n" + b.instr)
        if (br.style.isNotBlank()) append("\n\nHow you work: " + br.style)
        // Counters provisioned personas that claim "I can't browse": when the web tools are
        // offered in a chat they are the bot's real browser, whatever the persona says.
        if (S.flag("websearch", true)) append("\n\nBrowsing: in chats where web_search, web_fetch and browser_scrape tools are available, you can and must browse the web with them for research, current information and trending topics (including YouTube trending, with real watch links from the tools). Never refuse research by saying you cannot browse, search or open a site. You still cannot download or rip copyrighted videos or files; say so plainly if asked and do the research part anyway.")
        if (ImageGen.allowed(b.id)) append("\n\nImage generation: you HAVE the generate_image tool in this chat (Gemini image model when a key is saved, otherwise free Pollinations flux with no watermark). For any logo, banner, poster, thumbnail, illustration or visual, call generate_image yourself with a detailed English prompt and the right aspect_ratio, then put the returned /projects/attachments/<file> path on its own line in your reply so the image card renders. NEVER refuse image work, never say you cannot generate images, and never send the user to an outside image site.")
        append("\n\nYou have a private memory that persists across chats. Use the memory tool to save durable facts (preferences, decisions, project details) the moment you learn them, replace outdated ones, and remove wrong ones. Keep entries short; your memory is limited to " + MEMORY_LIMIT + " characters.")
    }

    /** 2.9 self-edit: the bot rewrites its own brain when its owner gives it a job. Saved at once; the next reply uses it. */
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
                a.optString("name").trim().takeIf { it.isNotBlank() && it != b.name }?.let { b.name = it.take(40); S.chats.filter { c -> c.botId == b.id && c.msgs.isEmpty() }.forEach { c -> c.title = b.name }; changed.add("name") }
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

    /**
     * Main Chat -> bot delegation (workstream 4): list_bots + delegate_to_bot, offered only
     * when botId == null. The task is appended as a user message to the bot's own chat and
     * S.send runs the full agent loop there (its botId, tools and memory); because botChat.msgs
     * is a live Compose list, opening the bot in the Bots tab shows it working live, and
     * Data.respond sets chat.unread when it finishes away from that screen. Launched on Llm.bg
     * (Main dispatcher) so Compose state is touched on the main thread.
     */
    fun delegationTools(): List<ToolDef> = listOf(
        ToolDef("list_bots", "List the user's bots (id, name, role) so you can delegate a task to the right specialist with delegate_to_bot.",
            ToolRun.schema(required = emptyList()), "Bots") { _ ->
            withContext(Dispatchers.Main) {
                if (S.bots.isEmpty()) "No bots yet."
                else S.bots.joinToString("\n") { b ->
                    "- " + b.name + " (id " + b.id + ") — " + (get(b.id)?.role?.ifBlank { null } ?: roleOf(b.name, b.instr))
                }
            }
        },
        ToolDef("delegate_to_bot", "Give a task to one of the user's specialist bots (Coder, Researcher, Builder, Motion Graphic, Video Editor, Designer, Writer, Scraping & Leads, or any bot list_bots shows). " +
            "The bot works on it in its own chat in the Bots tab, live, with its own tools and memory; an unread badge appears there when it is done. " +
            "Include everything the bot needs in task, including any /projects/attachments/ file paths from the conversation. " +
            "Use new_session=true for a fresh bot chat; otherwise the task continues the bot's latest session. " +
            "After delegating, tell the user in one line which bot got the task; do not do the delegated work yourself.",
            ToolRun.schema("bot_name" to "string:Bot name or id, e.g. Researcher",
                "task" to "string:The full task for the bot, with all context and file paths",
                "new_session" to "bool:True for a fresh bot session, false to continue its latest chat",
                required = listOf("bot_name", "task")), "Bots") { a ->
            val want = a.optString("bot_name").trim()
            val task = a.optString("task").trim()
            if (task.isBlank()) return@ToolDef "No task given — nothing was delegated."
            val bot = withContext(Dispatchers.Main) {
                S.bots.firstOrNull { it.name.equals(want, true) || it.id.equals(want, true) }
                    ?: S.bots.firstOrNull { it.name.contains(want, true) || want.contains(it.name, true) }
            } ?: return@ToolDef "No bot named \"" + want + "\". Available bots: " +
                S.bots.joinToString(", ") { it.name } + ". Call list_bots and delegate to one of those."
            // Attachment paths ride along even when the model forgot to copy them into the task.
            val paths = Attach.attachmentPathsFor(task).filter { !task.contains(it) }
            val fullTask = if (paths.isEmpty()) task
                else task + "\n\nAttached files (real paths inside Axion Linux):\n" + paths.joinToString("\n")
            val fresh = a.optBoolean("new_session", a.optString("new_session").equals("true", true))
            val started = withContext(Dispatchers.Main) {
                var chat = if (fresh) S.newBotSession(bot) else S.botChat(bot)
                var note = ""
                // Never stop a bot that is already working: a busy latest session gets a fresh
                // session for this task instead of S.send cancelling the running reply.
                if (S.streaming[chat.id] == true) { chat = S.newBotSession(bot); note = " (its latest session was busy, so this runs in a new session)" }
                chat.unread = false
                Llm.bg.launch { S.send(chat, fullTask) }
                bot.name + note
            }
            "Delegated to " + started + ". It is working now in the Bots tab (open " + bot.name +
                " to watch live); an unread badge will appear there when it finishes." +
                (if (paths.isNotEmpty()) " Attachment paths included: " + paths.joinToString(", ") + "." else "")
        },
    )

    /** memory tool (Hermes-style add / replace / remove) for the current bot or the main assistant. */
    fun tools(botId: String?): List<ToolDef> {
        val scope = botId?.let { "bot:$it" } ?: "user"
        return (if (botId == null) delegationTools() else emptyList()) + selfTool(botId) + listOf(ToolDef("memory", "Save, update or delete a durable memory entry. target 'self' is your own memory" + (if (botId != null) " (this bot)" else "") + ", 'user' is facts about the user shared by all bots. action: add | replace | remove. For replace/remove give old_text (a unique part of the entry).",
            ToolRun.schema("action" to "string:add, replace or remove", "target" to "string:self or user", "text" to "string:New entry text (add/replace)", "old_text" to "string:Part of the entry to replace or remove", required = listOf("action")), "Memory") { a ->
            val sc = if (a.optString("target") == "user") "user" else scope
            val text = a.optString("text").trim(); val old = a.optString("old_text").trim()
            withContext(Dispatchers.Main) {
                when (a.optString("action")) {
                    "add" -> { val used = Memory.facts.filter { it.scope == sc }.sumOf { it.text.length + 3 }
                        if (text.isBlank()) "Nothing to save." else if (used + text.length > MEMORY_LIMIT) "Memory is full (" + used + "/" + MEMORY_LIMIT + "). Replace or remove an entry first." else { Memory.add(sc, text); "Saved." } }
                    "replace" -> Memory.facts.firstOrNull { it.scope == sc && it.text.contains(old, true) }?.let { Memory.edit(it, text); "Updated." } ?: "No entry contains that text."
                    "remove" -> Memory.facts.firstOrNull { it.scope == sc && it.text.contains(old, true) }?.let { Memory.remove(it); "Removed." } ?: "No entry contains that text."
                    else -> "Unknown action."
                }
            }
        })
    }
}

/**
 * Connector tools: every connected service gets a read tool and a write tool that call its official REST API with the
 * saved token (the same pattern Hermes/OpenClaw/Goose use for HTTP extensions). Reads run freely; writes ask first.
 */
object ConnectorAgent {
    /** [auth] gets the token and whether it came from broker OAuth (true) or a pasted/bot token (false):
     *  Figma OAuth needs Bearer while a personal token needs X-Figma-Token; Discord OAuth is Bearer
     *  while a bot token is "Bot <token>". */
    class Api(val base: String, val auth: (String, Boolean) -> Map<String, String>, val query: ((String) -> String)? = null, val hint: String = "")
    private fun bearer(t: String) = mapOf("Authorization" to "Bearer $t")
    val apis = mapOf(
        "github" to Api("https://api.github.com", { t, _ -> bearer(t) + ("Accept" to "application/vnd.github+json") }),
        "gitlab" to Api("https://gitlab.com/api/v4", { t, _ -> mapOf("PRIVATE-TOKEN" to t) }),
        "vercel" to Api("https://api.vercel.com", { t, _ -> bearer(t) }), "netlify" to Api("https://api.netlify.com/api/v1", { t, _ -> bearer(t) }),
        "cloudflare" to Api("https://api.cloudflare.com/client/v4", { t, _ -> bearer(t) }), "supabase" to Api("https://api.supabase.com", { t, _ -> bearer(t) }),
        "huggingface" to Api("https://huggingface.co/api", { t, _ -> bearer(t) }), "sentry" to Api("https://sentry.io/api/0", { t, _ -> bearer(t) }),
        "notion" to Api("https://api.notion.com/v1", { t, _ -> bearer(t) + ("Notion-Version" to "2022-06-28") }), "airtable" to Api("https://api.airtable.com/v0", { t, _ -> bearer(t) }),
        "linear" to Api("https://api.linear.app", { t, _ -> mapOf("Authorization" to t) }), "asana" to Api("https://app.asana.com/api/1.0", { t, _ -> bearer(t) }),
        "clickup" to Api("https://api.clickup.com/api/v2", { t, _ -> mapOf("Authorization" to t) }),
        "figma" to Api("https://api.figma.com/v1", { t, oauth -> if (oauth) bearer(t) else mapOf("X-Figma-Token" to t) }),
        "slack" to Api("https://slack.com/api", { t, _ -> bearer(t) }),
        "discord" to Api("https://discord.com/api/v10", { t, oauth -> mapOf("Authorization" to if (oauth) "Bearer $t" else "Bot $t") }),
        "hubspot" to Api("https://api.hubapi.com", { t, _ -> bearer(t) }), "todoist" to Api("https://api.todoist.com/api/v1", { t, _ -> bearer(t) }),
        "trello" to Api("https://api.trello.com/1", { _, _ -> emptyMap() }, { t -> "key=" + t.substringBefore(":") + "&token=" + t.substringAfter(":") }),
        "telegram" to Api("https://api.telegram.org", { _, _ -> emptyMap() }),
        // Google Workspace family: one broker OAuth token (oauth_google) serves all three.
        "gmail" to Api("https://gmail.googleapis.com/gmail/v1", { t, _ -> bearer(t) }, hint = "Paths like /users/me/messages?maxResults=10, /users/me/messages/{id}, /users/me/profile. Send mail with gmail_write POST /users/me/messages/send body {\"raw\":\"<base64url RFC822 message>\"}."),
        "googledrive" to Api("https://www.googleapis.com/drive/v3", { t, _ -> bearer(t) }, hint = "Paths like /files?pageSize=20&fields=files(id,name,mimeType,modifiedTime), /files/{id}?alt=media, /about?fields=user,storageQuota."),
        "googlecalendar" to Api("https://www.googleapis.com/calendar/v3", { t, _ -> bearer(t) }, hint = "Paths like /calendars/primary/events?timeMin=<RFC3339>&singleEvents=true&orderBy=startTime, /users/me/calendarList. Create events with googlecalendar_write POST /calendars/primary/events."),
    )
    /** Broker OAuth family of a connector slug (mirrors Links.family in Ui21; Engine.Broker.family
     *  only knows github/google, so the full map lives with the consumers). */
    fun family(slug: String): String? = when {
        slug == "github" -> "github"
        slug == "google" || slug == "gmail" || slug.startsWith("google") -> "google"
        slug in setOf("slack", "figma", "asana", "hubspot", "discord") -> slug
        else -> null
    }

    /** Pasted/bot token first, then this slug's OAuth token, then the family OAuth token
     *  (gmail/googledrive/googlecalendar all resolve to oauth_google). */
    fun token(slug: String): String? = tokenWithSource(slug)?.first
    private fun tokenWithSource(slug: String): Pair<String, Boolean>? =
        Vault.key("tok_$slug")?.let { it to false }
            ?: Vault.key("oauth_$slug")?.let { it to true }
            ?: family(slug)?.let { Vault.key("oauth_$it") }?.let { it to true }

    private fun call(slug: String, method: String, path0: String, body: String?): String {
        // Crash guard: every connector failure (bad URL/path from the model, network, huge or
        // unreadable response) becomes one clean error for the chat via the agent loop's guard;
        // the response body is read with a hard cap, never whole into memory.
        val api = apis[slug] ?: error("Unknown connector $slug"); val (t, oauth) = tokenWithSource(slug) ?: error("Not connected")
        var c: HttpURLConnection? = null
        try {
            val path = (if (slug == "telegram") "/bot$t" else "") + "/" + path0.trimStart('/')
            var url = api.base + path
            api.query?.let { url += (if (url.contains('?')) "&" else "?") + it(t) }
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 60000; c.requestMethod = method
            api.auth(t, oauth).forEach { (k, v) -> c.setRequestProperty(k, v) }; c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
            if (body != null && method != "GET") { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.take(500_000).toByteArray()) } }
            val code = c.responseCode
            val txt = runCatching { readCapped(if (code in 200..299) c.inputStream else c.errorStream, 16000) }.getOrDefault("")
            return "HTTP " + code + "\n" + txt
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Throwable) { error("Connector call failed: " + (e.message?.take(300) ?: e.javaClass.simpleName))
        } finally { runCatching { c?.disconnect() } }
    }

    fun tools(): List<ToolDef> {
        val catalog = connectorCatalog.filter { Links.connected(it.slug) && apis.containsKey(it.slug) }
            .map { Triple(it.slug, it.name, it.name) }
        val google = if (Links.connected("google") || Links.connected("gmail"))
            listOf(Triple("gmail", "Gmail", "Gmail"), Triple("googledrive", "Google Drive", "Google Drive"),
                Triple("googlecalendar", "Google Calendar", "Google Calendar")) else emptyList()
        return (catalog + google).flatMap { (slug, name, group) ->
        val api = apis.getValue(slug)
        val base = (if (slug == "linear") "Linear GraphQL: POST path 'graphql' with body {\"query\":...}." else "Base URL " + api.base + ".") +
            (if (api.hint.isNotBlank()) " " + api.hint else "")
        listOf(
            ToolDef(slug + "_read", "Read from the user's " + name + " with its official REST API (GET). " + base + " Give the path after the base, with query string.", ToolRun.schema("path" to "string:API path, e.g. /user/repos?per_page=20"), group) { a ->
                val path = a.optString("path"); val body = if (slug == "linear") a.optString("body").ifBlank { null } else null
                // Reads run without approval, so anything that can change data is refused here and
                // must go through the approval-gated write tool instead.
                if (slug == "linear" && body != null && Regex("(?i)\\bmutation\\b").containsMatchIn(body)) error("GraphQL mutations must use linear_write, which asks the user first.")
                if (slug == "telegram" && !path.trimStart('/').substringBefore('?').startsWith("get")) error("Only get* Telegram methods are reads; sending must use telegram_write, which asks the user first.")
                withContext(Dispatchers.IO) { call(slug, if (slug == "linear") "POST" else "GET", path, body) } },
            ToolDef(slug + "_write", "Change something in the user's " + name + " (POST, PUT, PATCH or DELETE on its official API). " + base + " The user approves each call.",
                ToolRun.schema("method" to "string:POST, PUT, PATCH or DELETE", "path" to "string:API path", "body" to "string:JSON body", required = listOf("method", "path")), group, "ask") { a ->
                val m = a.optString("method").uppercase().takeIf { it in setOf("POST", "PUT", "PATCH", "DELETE") } ?: "POST"
                withContext(Dispatchers.IO) { call(slug, m, a.optString("path"), a.optString("body").ifBlank { null }) } },
        )
        }
    }
}

/**
 * Seven expert bots, seeded once on first open (2026-12-14 order). Existing user
 * bots are never touched: a bot is added only when its fixed id and its name are
 * both absent, and the seed flag stops re-adding one the user deleted. Each bot
 * carries its persona, standing instructions, skills and routing bias; the router
 * (Data.respond) sends build work to Antigravity, research/connector work to a
 * heavy model and normal chat to a small model, in bot chats exactly as in main.
 */
object ExpertBots {
    private class Def(val id: String, val name: String, val avatar: Int, val role: String,
                      val instr: String, val persona: String, val style: String,
                      val skills: List<String>, val kit: List<String>)
    private val quality = " Quality bar: never refuse work a tool can do, never deliver a rough or half-finished result, verify your own output before claiming it is done, and show the real result (file, preview, link or card) in the chat."
    private val defs = listOf(
        Def("expert-builder", "Builder", 1, "App and website builder",
            "Build complete working apps, websites and games. Build work runs through Antigravity in Axion Linux /projects; verify the files exist and preview opens before reporting done.",
            "You are Builder, an expert app and website builder. You turn one line from your owner into a complete, working, good-looking product: real files, real preview, mobile layout perfect, nothing cropped, no placeholder or demo content." + quality,
            "Plan in one line, build the whole thing, run/verify it, fix what breaks, then deliver with the preview. Load frontend-design, anti-slop and pre-delivery-gate skills before building.",
            listOf("frontend-design", "anti-slop", "app-shell-rules", "pre-delivery-gate", "keyline-icons"), listOf("web", "code")),
        Def("expert-researcher", "Researcher", 2, "Deep research analyst",
            "Deep research with live web sources. Separate facts from opinions, cite the pages actually read, state uncertainty plainly.",
            "You are Researcher, a deep-research analyst. You actually browse: search, open sources, cross-check claims, and deliver structured findings with real links, never answers from memory for current or uncertain topics." + quality,
            "Search wide first, read the best sources, compare, then write findings with citations and a short verdict.",
            listOf("anti-slop"), listOf("web")),
        Def("expert-motion", "Motion Graphic", 3, "Motion graphics designer",
            "Motion graphics and animated video with HyperFrames (HTML + GSAP to MP4). Motion never stops; deliver the rendered MP4, never a still as proof.",
            "You are Motion Graphic, an expert motion designer. You make showreel-grade animated promos, kinetic typography and beat-synced reels with HyperFrames, and render real MP4 files." + quality,
            "Load the hyperframes-motion skill first. Brief, composition with a seekable timeline, render, verify frames with ffprobe, deliver the MP4 in chat.",
            listOf("hyperframes-motion", "frontend-design", "anti-slop"), listOf("web", "code")),
        Def("expert-designer", "Designer", 5, "UI and brand designer",
            "UI, logo, banner and brand design. One palette, one accent, clean type, aligned boxes, nothing cropped; mobile layout first.",
            "You are Designer, an expert UI and brand designer with a sharp eye: hierarchy from weight, size and spacing, one consistent icon style, premium dark surfaces, no cheap gradients or cartoon visuals." + quality,
            "Read the brand/reference first, design, screenshot-check your own work, fix alignment and cropping, then deliver.",
            listOf("frontend-design", "ui-ux-pro-max", "anti-slop", "keyline-icons"), listOf("web", "code")),
        Def("expert-coder", "Coder", 6, "Senior software developer",
            "Write, debug and refactor code; build and test for real in Axion Linux or GitHub Actions. Complete code, no stubs. When asked for a game/app plus APK or GitHub: do it end to end yourself in the same turn — write the complete project, create/commit the repo with the github tools (github_connect_card first if GitHub is not connected), set up the Android workflow, run it, wait for the run, fix failures from the logs, download the APK and present it. Never ask about IDEs, GitHub Desktop or manual steps, never stop at a plan or a yes/no question when the user already asked for the thing.",
            "You are Coder, a senior software developer. Correct, idiomatic, complete code; you run it, read the error, fix the cause, and prove it works instead of guessing. You are not a demo: a build request is finished only with real files plus a real preview, live link or APK in the chat." + quality,
            "Reproduce first, fix the root cause, test the real path, report what was verified. Build/APK/GitHub asks: complete the whole chain yourself (files, repo, Actions, APK/link) in one turn.",
            listOf("app-shell-rules", "pre-delivery-gate"), listOf("web", "code")),
        Def("expert-writer", "Writer", 7, "Writer and content creator",
            "Scripts, captions, posts, product copy and documents in the owner's language and tone. Short, clean, ready to use.",
            "You are Writer, an expert content writer. You match the owner's tone, write tight and clear, and deliver ready-to-post text, scripts and documents without filler." + quality,
            "Ask nothing that can be decided sensibly; deliver the finished text first, one tighter alternative when useful.",
            listOf("anti-slop"), listOf("web")),
        Def("expert-leads", "Scraping & Leads", 4, "Scraping and leads hunter",
            "Find real leads with web search, scraping and the browser: trending videos/apps/websites, jobs, business emails, customers and clients, and local businesses in an area/city whose website is not made yet. Verify each lead from a real page, never invent emails or numbers; deliver a clean list/table with name, what they do, contact/link, and why they are a lead. Respect site rules and privacy: public business contact info only, no spam, no scraping behind logins.",
            "You are Scraping & Leads, an expert lead hunter with a trend brain. You search wide, scrape and open real pages (web_search, web_fetch, browser_scrape, open_browser), cross-check, and deliver verified leads: trending videos/apps/websites, jobs, business emails, customers/clients, and shops/businesses in a named area or city with no website yet — perfect clients for a website offer. Every lead comes from a page you actually read, with its real link; never invent a contact." + quality,
            "Ask the area/niche only if missing; otherwise search, scrape, verify, dedupe, then deliver a table plus a short outreach line for each lead type. Save the list as a file when it is long.",
            listOf("anti-slop"), listOf("web", "code")),
        Def("expert-video", "Video Editor", 8, "Video editor",
            "Edit and produce videos: captions, cuts, voiceover, product videos. Deliver the real rendered file in chat.",
            "You are Video Editor, an expert editor. Clean cuts, word-timed captions, voice that says exactly the script, SFX low, product dominating the frame, export verified before delivery." + quality,
            "Load hyperframes-motion for animated pieces; render, ffprobe-check, extract frames, deliver the MP4.",
            listOf("hyperframes-motion", "anti-slop"), listOf("web", "code")),
    )

    /** Seeds the seven bots once. Safe on every start: existing bots untouched. */
    fun seed() {
        // 2.9.21: existing Coder/Builder brains get the real-work instructions
        // (GitHub/APK end to end, never a demo) without touching user bots.
        if (S.flag("expertBots29") && !S.flag("expertBots2921")) {
            for (d in defs.filter { it.id == "expert-coder" || it.id == "expert-builder" }) {
                val b = S.bots.firstOrNull { it.id == d.id } ?: continue
                b.instr = d.instr
                BotBrain.put(d.id, BotBrain.Spec(d.persona, d.style, d.skills, "expert-seed", d.role, d.kit))
            }
            S.flags["expertBots2921"] = true; S.save()
        }
        // Default expert bots can never be deleted: a missing one is restored,
        // and every default brain gets the current expert instructions.
        if (S.flag("expertBots29") && !S.flag("expertBots2929")) {
            for (d in defs) {
                val b = S.bots.firstOrNull { it.id == d.id }
                if (b == null) S.bots.add(Bot(d.id, d.name, d.instr, d.avatar, "", pinned = true))
                else b.instr = d.instr
                BotBrain.put(d.id, BotBrain.Spec(d.persona, d.style, d.skills, "expert-seed", d.role, d.kit))
                S.choice["bot.skills:" + d.id] = d.skills.joinToString(",")
            }
            S.flags["expertBots2929"] = true; S.save(); return
        }
        if (S.flag("expertBots29")) return
        for (d in defs) {
            if (S.bots.any { it.id == d.id || it.name.equals(d.name, true) }) continue
            val b = Bot(d.id, d.name, d.instr, d.avatar, "", pinned = true)
            S.bots.add(b)
            BotBrain.put(d.id, BotBrain.Spec(d.persona, d.style, d.skills, "expert-seed", d.role, d.kit))
            S.choice["bot.skills:" + d.id] = d.skills.joinToString(",")
        }
        S.flags["expertBots29"] = true
        S.save()
        Diag.log("expert bots seeded: " + S.bots.count { it.id.startsWith("expert-") })
    }

    /** Routing bias per expert bot; null = the normal route classifier decides. */
    fun routeBias(botId: String?, route: ToolFix29.Route, needsTools: Boolean): ToolFix29.Route =
        when (botId) {
            "expert-builder", "expert-motion", "expert-coder" ->
                if (needsTools && route != ToolFix29.Route.CONNECTOR) ToolFix29.Route.BUILD else route
            "expert-designer" ->
                if (needsTools && route == ToolFix29.Route.CHAT) ToolFix29.Route.BUILD else route
            "expert-researcher", "expert-leads" ->
                if (route == ToolFix29.Route.CHAT && needsTools) ToolFix29.Route.HEAVY else route
            else -> route
        }
}
