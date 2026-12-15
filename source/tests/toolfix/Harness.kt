package com.mazharansari.lumi

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * JVM harness for the connector tool-reject fix. Runs the REAL ToolFix29 code
 * (compiled from the app source) against the Notion MCP fixture and the routing /
 * ladder / key-rotation rules. Run: tests/toolfix/run.sh
 */
var failures = 0
fun check(name: String, ok: Boolean, detail: String = "") {
    println((if (ok) "PASS " else "FAIL ") + name + if (detail.isNotEmpty()) " — $detail" else "")
    if (!ok) failures++
}

val ALLOWED_KEYS = setOf("type", "description", "enum", "properties", "required", "items")
val ALLOWED_TYPES = setOf("object", "string", "integer", "number", "boolean", "array")

fun validateSchema(node: JSONObject, path: String, depth: Int, problems: MutableList<String>) {
    for (k in node.keys()) if (k !in ALLOWED_KEYS) problems.add("$path: key '$k' survived")
    val type = node.optString("type")
    if (type !in ALLOWED_TYPES) problems.add("$path: type '$type'")
    if (depth == 0 && type != "object") problems.add("$path: root is not object")
    if (depth > 7) problems.add("$path: depth $depth")
    node.optJSONArray("enum")?.let { e ->
        if (type != "string") problems.add("$path: enum on $type")
        if (e.length() > 50) problems.add("$path: enum ${e.length()} values")
        for (i in 0 until e.length()) if (e.opt(i) !is String) problems.add("$path: non-string enum")
    }
    if (node.optString("description").length > 460) problems.add("$path: description too long")
    if (type == "object") {
        val props = node.optJSONObject("properties")
        if (props == null) problems.add("$path: object without properties")
        else {
            node.optJSONArray("required")?.let { r ->
                for (i in 0 until r.length()) if (!props.has(r.optString(i)))
                    problems.add("$path: required '${r.optString(i)}' not in properties")
            }
            for (k in props.keys()) validateSchema(props.getJSONObject(k), "$path.$k", depth + 1, problems)
        }
    }
    if (type == "array") {
        val items = node.optJSONObject("items")
        if (items == null) problems.add("$path: array without items")
        else validateSchema(items, "$path[]", depth + 1, problems)
    }
}

fun main(args: Array<String>) {
    val fixture = JSONObject(File(args[0]).readText())
    val toolsJson = fixture.getJSONArray("tools")
    println("== Notion fixture: ${toolsJson.length()} tools ==")
    val notionTools = ArrayList<ToolDef>()
    for (i in 0 until toolsJson.length()) {
        val t = toolsJson.getJSONObject(i)
        val rawName = t.getString("name")
        val name = ToolFix29.safeName("mcp_notion_" + rawName)
        val (clean, _) = ToolFix29.cleanSchema(t.getJSONObject("inputSchema"))
        val problems = ArrayList<String>()
        validateSchema(clean, name, 0, problems)
        check("sanitize $rawName", problems.isEmpty(), problems.joinToString("; "))
        check("name $name", Regex("^[A-Za-z0-9_-]{1,64}$").matches(name))
        notionTools.add(ToolDef(name, t.optString("description").take(900), clean,
            "mcp:Notion", "ask") { "ok" })
    }
    // Specific hazards
    val search = notionTools.first { it.name.endsWith("notion-search") }.schema
    val filters = search.getJSONObject("properties").getJSONObject("filters")
    check("\$ref resolved (dateRange)", filters.getJSONObject("properties")
        .getJSONObject("created_date_range").getJSONObject("properties").has("start_date"))
    check("integer enum moved to description",
        !search.getJSONObject("properties").getJSONObject("page_size").has("enum"))
    check("missing required dropped",
        search.optJSONArray("required")?.let { r -> (0 until r.length()).none { r.optString(it) == "missing_required_prop" } } == true)
    val create = notionTools.first { it.name.endsWith("create-pages") }.schema
    val pageProps = create.getJSONObject("properties").getJSONObject("pages")
        .getJSONObject("items").getJSONObject("properties").getJSONObject("properties")
    check("free-form map described", pageProps.optString("description").contains("Free-form"))
    val move = notionTools.first { it.name.endsWith("move-pages") }.schema
    check("allOf merged", move.getJSONObject("properties").has("page_or_database_ids") &&
        move.getJSONObject("properties").has("new_parent"))
    check("safeName truncates/sanitizes",
        ToolFix29.safeName("mcp_some.server_tool with spaces and a very long name that keeps going on and on")
            .let { it.length <= 64 && Regex("^[A-Za-z0-9_-]+$").matches(it) })

    // Strict-names variant renames weird props and translates args back.
    val updateView = toolsJson.getJSONObject(toolsJson.length() - 1)
    val (strict, keyBack) = ToolFix29.cleanSchema(updateView.getJSONObject("inputSchema"), 2, 160, true)
    val strictProps = strict.getJSONObject("properties")
    check("strict prop names", strictProps.keys().asSequence()
        .all { Regex("^[A-Za-z0-9_-]+$").matches(it) }, strictProps.keys().asSequence().joinToString(","))
    val back = ToolFix29.translateArgs(JSONObject().put("weird_prop_name", "x"), keyBack)
    check("args translated back", back.has("weird prop.name"), back.toString())

    // Full tool list like the phone: 38 built-in + Notion + skills/connectors.
    println("== Ladder / budget ==")
    val builtins = (1..38).map { i ->
        val nm = ToolFix29.CORE_TOOLS.elementAtOrNull(i - 1) ?: "builtin_tool_$i"
        ToolDef(nm, "Built-in tool $nm ".repeat(30),
            JSONObject().put("type", "object").put("properties",
                JSONObject().put("arg", JSONObject().put("type", "string").put("description", "x".repeat(200)))),
            "core") { "ok" }
    }
    val all = builtins + notionTools
    println("full list: ${all.size} tools")
    val variants = ToolFix29.variants(all)
    variants.forEachIndexed { i, v ->
        val conn = v.count { it.name.startsWith("mcp_notion_") }
        println("variant $i: ${v.size} tools, $conn connector, ${v.sumOf { it.desc.length + it.schema.toString().length }} chars")
        check("variant $i keeps all Notion tools", conn == notionTools.size)
        val probs = ArrayList<String>()
        v.forEach { validateSchema(it.schema, it.name, 0, probs) }
        check("variant $i schemas valid", probs.isEmpty(), probs.take(3).joinToString("; "))
    }
    check("ladder shrinks", variants.zipWithNext().all { (a, b) -> b.size <= a.size } &&
        variants.last().size < variants.first().size)
    check("last variant is connectors + web_search only",
        variants.last().all { ToolFix29.isConnectorTool(it) || it.name == "web_search" },
        variants.last().size.toString() + " tools (incl. github_* core)")
    val capped = ToolFix29.prioritize(all, ToolFix29.toolBudget("openrouter", "openrouter/free"))
    check("openrouter/free budget 40", capped.size == 40, capped.size.toString())
    check("budget keeps connectors", capped.count { it.name.startsWith("mcp_notion_") } == notionTools.size)
    check("gemini budget 96", ToolFix29.toolBudget("gemini", "gemini-2.5-flash") == 96)

    println("== Rejection / transient classification ==")
    check("400 schema = tool rejection", ToolFix29.looksLikeToolRejection("HTTP 400: invalid schema for function"))
    check("502 is not tool rejection", !ToolFix29.looksLikeToolRejection("HTTP 502: bad gateway"))
    check("502 transient", ToolFix29.isTransient("HTTP 502: Provider returned error"))
    check("429 not transient-retry", !ToolFix29.isTransient("HTTP 429: rate limit"))

    println("== Routing spec ==")
    val conn = listOf("Notion", "GitHub")
    check("build -> BUILD", ToolFix29.classifyRoute("Ek website banao mere shop ke liye", conn) == ToolFix29.Route.BUILD)
    check("app -> BUILD", ToolFix29.classifyRoute("Android app banao notes ke liye", conn) == ToolFix29.Route.BUILD)
    check("notion -> CONNECTOR", ToolFix29.classifyRoute("Janu ab dekho maine notion connect kar diya hai to ab karo", conn) == ToolFix29.Route.CONNECTOR)
    check("n8n workflow -> CONNECTOR", ToolFix29.classifyRoute("n8n workflow banao jo email bheje", conn) == ToolFix29.Route.CONNECTOR)
    check("chat -> CHAT", ToolFix29.classifyRoute("Assalamualaikum, kya haal hai?", conn) == ToolFix29.Route.CHAT)
    check("research -> HEAVY", ToolFix29.classifyRoute("Research karke report banao market par", conn) == ToolFix29.Route.HEAVY)

    val pool = listOf("openrouter:openrouter/free", "gemini:gemini-2.5-flash-lite",
        "groq:openai/gpt-oss-20b", "gemini:gemini-2.5-flash", "openrouter:meta-llama/llama-3.3-70b-instruct:free",
        "groq:openai/gpt-oss-120b")
    val heavy = ToolFix29.orderPool(pool, ToolFix29.TaskSize.HEAVY)
    println("heavy order: $heavy")
    check("heavy starts big", ToolFix29.modelTier(heavy.first().substringAfter(":")) == 3)
    check("heavy second is another provider", heavy[0].substringBefore(":") != heavy[1].substringBefore(":"))
    val small = ToolFix29.orderPool(pool, ToolFix29.TaskSize.SMALL)
    println("small order: $small")
    check("small starts small", ToolFix29.modelTier(small.first().substringAfter(":")) == 1)
    check("manual stays first", ToolFix29.orderPool(pool, ToolFix29.TaskSize.HEAVY, pool[1]).first() == pool[1])
    check("no-tool models flagged", ToolFix29.noToolModel("deepseek", "deepseek-reasoner") &&
        ToolFix29.noToolModel("perplexity", "sonar-pro") &&
        !ToolFix29.noToolModel("gemini", "gemini-2.5-flash"))

    println("== Key rotation / error line ==")
    check("key order wraps", ToolFix29.keyOrder(3, 1) == listOf(1, 2, 0))
    check("key order single", ToolFix29.keyOrder(1, 5) == listOf(0))
    val line = ToolFix29.finalErrorLine(listOf("this model rejected the connector tools",
        "OpenRouter is having problems on its side (502)"), true)
    println("final line: $line")
    check("one short line", !line.contains("\n") && line.length < 140 && !line.contains("Switch"))
    check("needsToolWork notion", ToolFix29.needsToolWork("notion mein page banao", conn))
    check("needsToolWork plain chat no", !ToolFix29.needsToolWork("kya haal hai", conn))

    println(if (failures == 0) "ALL PASS" else "$failures FAILURES")
    if (failures > 0) kotlin.system.exitProcess(1)
}
