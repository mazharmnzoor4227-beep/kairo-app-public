package com.mazharansari.lumi

import org.json.JSONArray
import org.json.JSONObject

/** A tool the model can call. approval: "never" | "ask" (unless auto-approved) | "always" (destructive).
 *  [keyBack] maps a strict-provider-safe argument key back to the connector's original key
 *  (only set on the last-resort ladder variant that renames unusual property names). */
class ToolDef(val name: String, val desc: String, val schema: JSONObject, val group: String,
              val approval: String = "never", val keyBack: Map<String, String> = emptyMap(),
              val run: suspend (JSONObject) -> String)

/**
 * Connector tool-reject fix (2026-12-14, Notion screenshot: first model rejected the tool
 * list, OpenRouter free answered 502, work stopped after 26.5 s).
 *
 * Root causes found in the old code:
 *  1. EVERY tool was sent on every request (~54 with Notion connected: 38 built-in +
 *     Notion MCP + skills + connector read/write), with 900-char descriptions and
 *     depth-6 schemas. Strict / free models cap tool count and request size, and the
 *     rejection ladder's smallest variant (core + connectors) was still ~40 tools, so
 *     all three variants could be rejected the same way.
 *  2. cleanSchema left provider-hostile shapes behind: a non-object root, integer /
 *     object enums, unresolved $ref/$defs, allOf unions, boolean property schemas,
 *     free-form maps (additionalProperties) silently becoming empty objects, and tool
 *     names were never checked against the ^[A-Za-z0-9_-]{1,64}$ rule outside MCP.
 *  3. The candidate list could be just two models, so one tool-list rejection plus one
 *     OpenRouter 502 ended the reply, and the error told the user to switch model.
 *
 * This file is deliberately pure (org.json only) so the fixture harness in
 * source/tests/toolfix can run the real sanitizer/ladder code on the JVM.
 */
object ToolFix29 {
    /** The tools that must always work, even if a provider chokes on the full list. */
    val CORE_TOOLS = setOf("list_bots", "delegate_to_bot", "web_search", "web_fetch", "browser_scrape", "open_browser", "linux_shell",
        "sculta_render", "present_3d", "project_write_files", "project_preview", "preview_artifact",
        "live_link", "present_file", "present_pdf", "present_video", "generate_image", "github_connect_card",
        "github_list_repos", "github_commit_files", "github_create_repo", "github_setup_android_build",
        "github_run_workflow", "github_list_runs", "github_wait_run", "github_run_logs",
        "github_download_apk", "github_check_access", "memory", "load_skill")

    /** Last-resort companions for connector tools: enough to search, read and deliver. */
    val ESSENTIAL_TOOLS = CORE_TOOLS

    fun isConnectorTool(t: ToolDef) = t.name.startsWith("mcp_") || t.name.startsWith("github_") ||
        t.group.startsWith("mcp:") || t.name.endsWith("_read") || t.name.endsWith("_write")

    /** Provider-safe tool name: ^[A-Za-z0-9_-]{1,64}$ (OpenAI/Gemini/Groq all enforce this). */
    fun safeName(name: String): String {
        val s = name.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_', '-').take(64).trim('_', '-')
        return s.ifBlank { "tool" }
    }

    private fun safeProp(name: String): String {
        var s = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        if (s.isEmpty() || s[0].isDigit()) s = "_" + s
        return s
    }

    private fun cleanText(s: String, cap: Int): String =
        s.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(cap)

    /**
     * Provider-safe JSON schema. Only type/description/enum/properties/required/items
     * survive, EVERY node carries a concrete type, the root is always an object, enums
     * are string-only and capped, $ref/$defs and allOf are resolved/merged, anyOf/oneOf
     * resolve to their first concrete branch (or a const-enum), type arrays resolve to
     * their first non-null type, boolean property schemas become plain strings, and a
     * free-form map (additionalProperties) is described in words instead of silently
     * becoming an empty object the model cannot fill. With [strictNames], unusual
     * property names are renamed to [A-Za-z0-9_-] and the returned map translates the
     * model's argument keys back to the connector's originals before execution.
     */
    fun cleanSchema(s: JSONObject, maxDepth: Int = 6, descCap: Int = 300,
                    strictNames: Boolean = false): Pair<JSONObject, Map<String, String>> {
        val types = listOf("object", "string", "integer", "number", "boolean", "array")
        val defs = HashMap<String, JSONObject>()
        for (k in listOf("\$defs", "definitions")) s.optJSONObject(k)?.let { d ->
            d.keys().forEach { name -> d.optJSONObject(name)?.let { defs[name] = it } }
        }
        val keyBack = LinkedHashMap<String, String>()

        fun resolve(o: JSONObject, seen: Set<String>): JSONObject {
            val ref = o.optString("\$ref")
            if (ref.isBlank()) return o
            val name = ref.substringAfterLast('/')
            val target = defs[name] ?: return o
            if (name in seen) return JSONObject().put("type", "object")
                .put("description", "Nested object (JSON).")
            // Sibling keywords (description etc.) win over the referenced schema.
            val merged = JSONObject(target.toString())
            o.keys().forEach { k -> if (k != "\$ref") merged.put(k, o.opt(k)) }
            return resolve(merged, seen + name)
        }

        fun mergeAllOf(o0: JSONObject, seen: Set<String>): JSONObject {
            val all = o0.optJSONArray("allOf") ?: return o0
            val merged = JSONObject()
            fun absorb(src: JSONObject) {
                src.keys().forEach { k ->
                    when (k) {
                        "allOf" -> Unit
                        "properties" -> {
                            val p = merged.optJSONObject("properties") ?: JSONObject().also { merged.put("properties", it) }
                            src.optJSONObject(k)?.keys()?.forEach { pk -> p.put(pk, src.optJSONObject(k)!!.opt(pk)) }
                        }
                        "required" -> {
                            val r = merged.optJSONArray("required") ?: JSONArray().also { merged.put("required", it) }
                            val have = (0 until r.length()).map { r.optString(it) }.toHashSet()
                            src.optJSONArray(k)?.let { a -> for (i in 0 until a.length())
                                a.optString(i).takeIf { it.isNotBlank() && have.add(it) }?.let { r.put(it) } }
                        }
                        else -> if (!merged.has(k)) merged.put(k, src.opt(k))
                    }
                }
            }
            for (i in 0 until all.length()) all.optJSONObject(i)?.let { absorb(mergeAllOf(resolve(it, seen), seen)) }
            absorb(o0)
            return merged
        }

        fun constEnum(o: JSONObject): List<String>? {
            for (k in listOf("anyOf", "oneOf")) {
                val a = o.optJSONArray(k) ?: continue
                val vals = ArrayList<String>()
                for (i in 0 until a.length()) {
                    val b = a.optJSONObject(i) ?: return null
                    val c = b.opt("const") ?: b.optJSONArray("enum")?.takeIf { it.length() == 1 }?.opt(0)
                    if (c !is String) return null
                    vals.add(c)
                }
                if (vals.isNotEmpty()) return vals
            }
            return null
        }

        fun branch(o: JSONObject, seen: Set<String>): JSONObject {
            for (k in listOf("anyOf", "oneOf")) {
                val a = o.optJSONArray(k) ?: continue
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { b0 ->
                    val b = mergeAllOf(resolve(b0, seen), seen)
                    val bt = b.optString("type")
                    if (bt in types || b.has("properties") || b.has("items")) {
                        // Keep the outer description when the chosen branch has none.
                        if (!b.has("description") && o.has("description")) b.put("description", o.opt("description"))
                        return b
                    }
                }
            }
            return o
        }

        fun clean(o0: JSONObject, depth: Int, seen: Set<String>): JSONObject {
            var o = mergeAllOf(resolve(o0, seen), seen)
            val consts = constEnum(o)
            if (consts == null) o = branch(o, seen)
            val out = JSONObject()
            var type = o.optString("type").takeIf { it in types }
            if (type == null) o.optJSONArray("type")?.let { a ->
                for (i in 0 until a.length()) { val cand = a.optString(i); if (cand in types) { type = cand; break } }
            }
            if (type == null) type = when {
                consts != null -> "string"
                o.has("properties") || o.has("additionalProperties") || depth == 0 -> "object"
                o.has("items") || o.has("prefixItems") -> "array"
                o.optJSONArray("enum") != null || o.has("const") -> "string"
                else -> "string"
            }
            if (depth == 0 && type != "object") {
                // Providers require parameters/input_schema to be an object schema.
                val inner = clean(o, depth + 1, seen)
                return JSONObject().put("type", "object")
                    .put("properties", JSONObject().put("value", inner))
                    .put("required", JSONArray().put("value"))
            }
            out.put("type", type)
            var desc = cleanText(o.optString("description"), descCap)
            // Enum: string-only, capped. Non-string allowed values move into the
            // description (Gemini rejects enum on integer/object nodes outright).
            val enumVals = ArrayList<String>()
            consts?.let { enumVals.addAll(it) }
            o.optJSONArray("enum")?.let { e ->
                for (i in 0 until e.length()) e.opt(i)?.takeIf { it is String || it is Number || it is Boolean }
                    ?.let { enumVals.add(it.toString()) }
            }
            o.opt("const")?.takeIf { it is String || it is Number || it is Boolean }
                ?.let { if (enumVals.isEmpty()) enumVals.add(it.toString()) }
            val capped = enumVals.distinct().take(50).map { it.take(100) }
            if (capped.isNotEmpty()) {
                if (type == "string") out.put("enum", JSONArray(capped))
                else if (desc.length < descCap) desc = (desc + " Allowed values: " +
                    capped.joinToString(", ")).trim().take(descCap + 120)
            }
            if (type == "object" && o.has("additionalProperties")) {
                val note = "Free-form object: pass any keys the service expects as JSON."
                if (!desc.contains("Free-form")) desc = (desc + " " + note).trim().take(descCap + 120)
            }
            if (desc.isNotBlank()) out.put("description", desc)
            if (depth < maxDepth) {
                if (type == "object") {
                    val props = o.optJSONObject("properties")
                    val reqNames = ArrayList<String>()
                    o.optJSONArray("required")?.let { r ->
                        for (i in 0 until r.length()) r.optString(i).takeIf { it.isNotBlank() && it !in reqNames }
                            ?.let { reqNames.add(it) }
                    }
                    val p = JSONObject()
                    val kept = HashSet<String>()
                    if (props != null) {
                        // Required properties first, then alphabetical: deterministic and
                        // the cap can never drop a required field.
                        val keys = props.keys().asSequence().toList()
                            .sortedWith(compareBy({ if (it in reqNames) 0 else 1 }, { it.lowercase() }))
                        for (k in keys.take(64)) {
                            val v = props.opt(k)
                            val cleaned = when (v) {
                                is JSONObject -> clean(v, depth + 1, seen)
                                true -> JSONObject().put("type", "string")
                                else -> null // false / malformed property schema: drop it
                            } ?: continue
                            val name = if (strictNames) safeProp(k) else k
                            if (p.has(name)) continue
                            if (name != k && name !in keyBack) keyBack[name] = k
                            p.put(name, cleaned); kept.add(k)
                        }
                    }
                    out.put("properties", p)
                    val r = JSONArray()
                    reqNames.filter { it in kept }.forEach { r.put(if (strictNames) safeProp(it) else it) }
                    if (r.length() > 0) out.put("required", r)
                }
                if (type == "array") {
                    val items = o.optJSONObject("items")
                        ?: o.optJSONArray("items")?.optJSONObject(0)
                        ?: o.optJSONArray("prefixItems")?.optJSONObject(0)
                    out.put("items", items?.let { clean(it, depth + 1, seen) }
                        ?: JSONObject().put("type", "string"))
                }
            } else {
                if (type == "object") out.put("properties", JSONObject())
                if (type == "array") out.put("items", JSONObject().put("type", "object")
                    .put("properties", JSONObject()))
            }
            return out
        }
        val cleaned = runCatching { clean(s, 0, emptySet()) }.getOrDefault(
            JSONObject().put("type", "object").put("properties", JSONObject()))
        return cleaned to keyBack
    }

    /** Renames model argument keys back to the connector's originals (strict variant). */
    fun translateArgs(args: JSONObject, keyBack: Map<String, String>): JSONObject {
        if (keyBack.isEmpty()) return args
        fun walk(v: Any?): Any? = when (v) {
            is JSONObject -> JSONObject().also { out ->
                v.keys().forEach { k -> out.put(keyBack[k] ?: k, walk(v.opt(k))) }
            }
            is JSONArray -> JSONArray().also { out ->
                for (i in 0 until v.length()) out.put(walk(v.opt(i)))
            }
            else -> v
        }
        return walk(args) as JSONObject
    }

    /** How many tools one request may carry for this provider/model before strict and
     *  free models start rejecting the list (count and total size both bite). */
    fun toolBudget(provider: String, model: String): Int = when (provider) {
        "anthropic", "openai", "gemini" -> 96
        "groq", "mistral", "cerebras", "together", "xai", "deepseek" -> 64
        "openrouter" -> if (model == "openrouter/free" || model.endsWith(":free")) 40 else 64
        "ollama", "custom" -> 32
        else -> 64
    }

    /** Caps [tools] to [limit], keeping connector tools first, then core tools; the
     *  surviving tools keep their original order for the system-prompt catalog. */
    fun prioritize(tools: List<ToolDef>, limit: Int): List<ToolDef> {
        if (tools.size <= limit) return tools
        val ranked = tools.withIndex().sortedWith(compareBy(
            { if (it.value.name in CORE_TOOLS) 0 else if (isConnectorTool(it.value)) 1 else 2 },
            { it.index }))
        val keep = ranked.take(limit).map { it.index }.toHashSet()
        return tools.filterIndexed { i, _ -> i in keep }
    }

    private fun slim(list: List<ToolDef>, descCap: Int, depth: Int, strict: Boolean) = list.map { t ->
        val (schema, back) = cleanSchema(t.schema, depth, minOf(descCap, 160), strict)
        ToolDef(t.name, cleanText(t.desc, descCap), schema, t.group, t.approval,
            if (strict) back else t.keyBack, t.run)
    }

    private fun chars(list: List<ToolDef>) = list.sumOf { it.desc.length + it.schema.toString().length }

    /**
     * Rejection ladder, largest first. Connector tools are present in EVERY variant —
     * dropping them is what made the agent claim a connected Notion was unavailable —
     * while everything else shrinks away: full -> slim schemas -> core+connectors ->
     * connectors+essential -> connectors+web_search (strict property names). A huge
     * full list starts slim instead of wasting a round-trip on a certain rejection.
     */
    fun variants(tools: List<ToolDef>): List<List<ToolDef>> {
        val conn = tools.filter { isConnectorTool(it) }
        val out = ArrayList<List<ToolDef>>()
        if (chars(tools) <= 70_000) out.add(tools)
        out.add(slim(tools, 220, 3, false))
        out.add(slim(tools.filter { it.name in CORE_TOOLS || isConnectorTool(it) }, 180, 3, false))
        out.add(slim(tools.filter { it.name in ESSENTIAL_TOOLS || isConnectorTool(it) }, 140, 2, true))
        if (conn.isNotEmpty())
            out.add(slim(tools.filter { it.name in CORE_TOOLS || isConnectorTool(it) }, 100, 2, true))
        return out.distinctBy { it.size.toString() + "#" + chars(it) }
            .filterIndexed { i, v -> i == 0 || v.isNotEmpty() }
    }

    /** True when the provider refused the request shape (tool list / schema / count),
     *  as opposed to auth, quota or a server-side failure. */
    fun looksLikeToolRejection(message: String?): Boolean {
        val m = (message ?: "").lowercase()
        if (m.contains("http 401") || m.contains("http 403") || m.contains("http 429") ||
            Regex("http 5\\d\\d").containsMatchIn(m)) return false
        return m.contains("http 400") || m.contains("http 422") || m.contains("tool") ||
            m.contains("function") || m.contains("schema") || m.contains("invalid_argument") ||
            m.contains("too many") || m.contains("maximum") && m.contains("tools")
    }

    /** PDF workstream 1: this failure must move to the NEXT tool-capable model
     *  in the ladder (Groq -> Gemini -> xAI -> OpenRouter), never degrade to a
     *  plain tool-less reply on the same model while candidates remain. */
    fun isToolRetryable(message: String?): Boolean {
        val m = (message ?: "").lowercase()
        return m.contains("tool_use_failed") || m.contains("http 400") ||
            m.contains("http 429") || m.contains("rate limit") ||
            m.contains("resource_exhausted") || looksLikeToolRejection(message)
    }

    /** Server-side hiccup worth one immediate retry on the same model (OpenRouter 502). */
    fun isTransient(message: String?): Boolean {
        val m = (message ?: "").lowercase()
        return Regex("http (502|503|504)").containsMatchIn(m) || m.contains("overloaded") ||
            m.contains("temporarily unavailable") || m.contains("bad gateway")
    }

    /** Models that cannot run function tools; never put them in a tool-work ladder. */
    fun noToolModel(provider: String, model: String): Boolean {
        if (provider == "perplexity" || provider == "cohere" || provider == "antigravity") return true
        val m = model.lowercase()
        return m.contains("reasoner") || m.contains("gemma") || m.contains("deepseek-r1") ||
            m.endsWith("/r1") || m.contains("-r1:") || m.contains("whisper") || m.contains("embed")
    }

    /** Known-good extra models per provider, so the ladder never ends after two tries
     *  even when the live model list could not be fetched. Free models only, except
     *  where the provider itself is the user's manual (paid) pick. */
    val FALLBACKS = mapOf(
        "openrouter" to listOf("meta-llama/llama-3.3-70b-instruct:free",
            "qwen/qwen3-coder:free", "deepseek/deepseek-chat-v3:free"),
        "groq" to listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b"),
        "gemini" to listOf("gemini-2.5-flash", "gemini-2.5-flash-lite"),
        "cerebras" to listOf("llama-3.3-70b", "qwen-3-32b"),
        "mistral" to listOf("mistral-small-latest"),
    )

    private val TOOL_WORDS = listOf(
        "notion", "github", "gitlab", "vercel", "netlify", "cloudflare", "supabase",
        "database", "data source", "page banao", "page bana", "create a page", "create page",
        "workflow", "deploy", "repo", "repository", "apk", "build", "website", "web site",
        "app banao", "app bana", "search karo", "web search", "dhundo", "dhoondo", "research", "download", "trending", "trend", "latest", "news", "youtube", "viral", "aaj kal", "abhi kya", "current",
        "file banao", "pdf", "sheet", "calendar", "email", "issue", "pull request",
        "connect kar", "connector",
        // Workstream 7: an image ask must reach generate_image, never plain chat.
        "image banao", "image bana", "tasveer banao", "tasveer bana", "photo banao", "logo banao",
        "banner banao", "poster banao", "thumbnail banao", "wallpaper banao", "generate image",
        "image generate", "draw karo", "picture banao", "generate_image")

    /** Does this message (plus recent context) ask for real tool/connector work?
     *  Used to route Antigravity chats to a tool-capable model automatically. */
    fun needsToolWork(text: String, connectorNames: List<String>): Boolean {
        val t = text.lowercase()
        if (connectorNames.any { it.isNotBlank() && t.contains(it.lowercase()) }) return true
        return TOOL_WORDS.any { t.contains(it) }
    }

    // ---------- model routing: task size decides model size ----------
    enum class TaskSize { SMALL, NORMAL, HEAVY }

    private val HEAVY_WORDS = listOf("code", "coding", "debug", "refactor", "app banao", "app bana",
        "website", "web site", "build", "deploy", "database", "workflow", "research", "report",
        "analysis", "analyse", "analyze", "plan banao", "poora", "complete", "full project",
        "script", "program", "android", "kotlin", "python", "javascript", "api", "backend",
        "frontend", "design", "logo", "video banao", "pdf banao", "sheet banao", "automation", "trending", "latest", "news", "youtube", "viral",
        "notion", "github", "repo", "apk", "connector", "step by step", "detail mein", "tafseel")
    private val SMALL_WORDS = listOf("hi", "hello", "salam", "assalam", "thanks", "shukriya",
        "ok", "theek hai", "acha", "kya haal", "kaise ho", "translate", "tarjuma", "meaning",
        "matlab", "spelling", "time kya", "date kya")

    /** Heavy work (build/code/research/connector/long ask) vs a small quick ask. */
    fun classifyTask(text: String, needsTools: Boolean = false): TaskSize {
        val t = text.lowercase().trim()
        if (needsTools || t.length > 600 || HEAVY_WORDS.any { t.contains(it) }) return TaskSize.HEAVY
        if (t.length <= 140 && (SMALL_WORDS.any { t == it || t.startsWith(it + " ") || t.startsWith(it + ",") } ||
                t.split(Regex("\\s+")).size <= 8)) return TaskSize.SMALL
        return TaskSize.NORMAL
    }

    /** 3 = big/strong, 2 = medium, 1 = small/fast. Name-based, provider-agnostic. */
    fun modelTier(model: String): Int {
        val m = model.lowercase()
        // Token-boundary checks: "gemini" contains "mini" and must not read as small.
        val small = listOf("flash-lite", "-8b", "-20b", "-mini", "-small", "haiku",
            "instant", "-lite", "-nano", "tiny", "-1b", "-3b", "-7b", "-9b", "-12b", "-14b", "-17b")
        if (small.any { m.contains(it) }) return 1
        val big = listOf("opus", "sonnet", "gpt-5", "gpt-4.1", "-o3", "-o4", "grok-4", "grok-3",
            "120b", "70b", "72b", "235b", "405b", "-large", "-pro", "coder", "deepseek-chat",
            "qwen3", "llama-3.3", "command-a", "sonar-pro")
        if (big.any { m.contains(it) }) return 3
        return 2
    }

    /**
     * Orders a candidate pool ("provider:model") for the task: heavy work starts on a
     * big model, a small ask on a small/fast one, normal work in the middle. Within one
     * tier, providers round-robin so a provider-wide failure (OpenRouter 502) falls to a
     * different provider next, not the same one again. [first] (the user's manual pick)
     * always stays first; the rest is the automatic fallback ladder.
     */
    fun orderPool(pool: List<String>, size: TaskSize, first: String? = null): List<String> {
        val rest = pool.distinct().filter { it != first }
        fun rank(sel: String): Int {
            val tier = modelTier(sel.substringAfter(":"))
            return when (size) {
                TaskSize.HEAVY -> 3 - tier
                TaskSize.SMALL -> tier - 1
                TaskSize.NORMAL -> when (tier) { 2 -> 0; 3 -> 1; else -> 2 }
            }
        }
        val ordered = ArrayList<String>()
        for (r in 0..2) {
            val group = rest.filter { rank(it) == r }
            val byProvider = group.groupBy { it.substringBefore(":") }.values.map { ArrayDeque(it) }
            var added = true
            while (added) { added = false
                for (q in byProvider) if (q.isNotEmpty()) { ordered.add(q.removeFirst()); added = true } }
        }
        return listOfNotNull(first) + ordered
    }

    /** Key rotation order: start after the last key that worked, wrap around, so
     *  several keys of one provider share the load and a limited key is skipped. */
    fun keyOrder(count: Int, start: Int): List<Int> =
        if (count <= 0) emptyList() else (0 until count).map { (start + it).mod(count) }

    /** Mazhar's routing spec (2026-12-14), main chat and every bot alike:
     *  app/website/build work -> Antigravity; normal chatting -> cheap small model;
     *  Notion/n8n workflow and other connector work -> heavy model (OpenRouter/Gemini
     *  big) or Antigravity; other heavy work -> big model. Failures fall to the next
     *  route automatically; the user is never told to switch model. */
    enum class Route { BUILD, CONNECTOR, HEAVY, CHAT }

    private val BUILD_WORDS = listOf("app banao", "app bana", "website banao", "website bana",
        "web site", "website", "build karo", "build kar", "build the", "build a", "build my",
        "apk banao", "apk bana", "game banao", "game bana", "project banao", "landing page",
        "dashboard banao", "tool banao", "software", "android app", "mobile app", "web app",
        "site banao", "site bana", "clone banao", "clone bana", "ui banao", "screen banao",
        "feature add", "bug fix", "fix karo code", "code likho", "coding karo")
    private val CONNECTOR_WORDS = listOf("notion", "n8n", "workflow", "automation banao",
        "database banao", "database bana", "page banao notion", "deploy karo", "deploy kar",
        "github par", "repo banao", "repo bana", "pull request", "issue banao",
        "vercel", "netlify", "cloudflare", "supabase", "airtable", "linear", "trello",
        "clickup", "todoist", "monday", "sentry", "gitlab", "connector")

    fun classifyRoute(text: String, connectorNames: List<String>): Route {
        val t = text.lowercase()
        // A pure question ABOUT a thing ("Notion kya hai?", "APK ka matlab?")
        // is chat, not connector/build work (audit: mention != work).
        val questionOnly = (t.trimEnd().endsWith("?") ||
            Regex("(?i)\\b(kya hai|kya hota|matlab|meaning|what is|what does|kaise kaam|explain)\\b").containsMatchIn(t)) &&
            !Regex("(?i)\\b(banao|bana do|karo|kar do|create|deploy|push|workflow|page banao|add karo|update karo)\\b").containsMatchIn(t)
        if (questionOnly) return Route.CHAT
        // Connector work first when a connected service is named with a workflow-ish
        // ask, so "Notion workflow banao" never lands on the build route.
        val named = connectorNames.any { it.isNotBlank() && t.contains(it.lowercase()) }
        if (t.contains("notion") || t.contains("n8n") ||
            (named && needsToolWork(t, connectorNames))) return Route.CONNECTOR
        // GitHub/APK/deploy work must run on the tool model (github_* tools +
        // connect card), never the plain agy build route, which cannot push,
        // run Actions or return an APK — that felt like a demo Coder.
        if (listOf("github", "apk", "actions build", "deploy", "repo par", "repo pe")
                .any { t.contains(it) }) return Route.CONNECTOR
        if (BUILD_WORDS.any { t.contains(it) }) return Route.BUILD
        if (CONNECTOR_WORDS.any { t.contains(it) }) return Route.CONNECTOR
        if (classifyTask(text, needsToolWork(text, connectorNames)) == TaskSize.HEAVY) return Route.HEAVY
        return Route.CHAT
    }

    /** The one short line the user sees when every model failed. Details go to Diag. */
    fun finalErrorLine(reasons: List<String>, connectorWork: Boolean): String {
        val all = reasons.joinToString(" ").lowercase()
        return when {
            all.contains("key rejected") || all.contains("refused this key") ->
                "Couldn't get a reply — the saved key was rejected. Check it in Settings, Providers."
            all.contains("rate limited") ->
                "Couldn't get a reply — the free models are rate limited right now. Send it again in a bit."
            all.contains("no internet") ->
                "Couldn't get a reply — no internet connection right now."
            all.contains("can't see images") || all.contains("cannot see images") ->
                "Couldn't read that image — none of the connected models can see images right now."
            connectorWork -> {
                // Actual underlying error/status, not the old misleading
                // "could run the connector tools" line (PDF workstream 1).
                val codes = Regex("\\b(400|401|402|403|404|429|5\\d\\d)\\b")
                    .findAll(all).map { it.groupValues[1] }.distinct().take(3).toList()
                val detail = when {
                    codes.isNotEmpty() -> "HTTP " + codes.joinToString("/")
                    all.contains("tool_use_failed") -> "tool_use_failed"
                    all.contains("rejected") -> "tool list rejected"
                    all.contains("timed out") || all.contains("timeout") -> "timed out"
                    else -> reasons.lastOrNull()?.take(28) ?: ""
                }
                "Couldn't finish that — tool-capable models failed or hit rate limits" +
                    (if (detail.isBlank()) "" else " (" + detail + ")") +
                    ". Check your Gemini/Groq/xAI keys or retry."
            }
            else ->
                "Couldn't get a reply — the models I tried are unavailable right now. Send it again."
        }
    }
}
