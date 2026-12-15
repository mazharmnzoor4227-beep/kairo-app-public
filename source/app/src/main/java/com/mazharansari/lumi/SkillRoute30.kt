package com.mazharansari.lumi

/**
 * Workstream 8 (2026-12-15): smart skills auto-routing.
 * When a skill is imported or created (file/zip/JSON import, GitHub install,
 * written by hand, or kept from a document), its name + description are
 * keyword-matched (case-insensitive, whole words/phrases) against the expert
 * bots. Matched bots get the skill appended to S.choice["bot.skills:<id>"]
 * with no duplicates; unmatched bots do not, so the skill only loads where
 * it belongs. Enabled skills already reach the bot system prompt through
 * Skills.prompt(botId) in Data.respond, and the assignment can be changed
 * any time with the chips in Skills UI / BotEdit (Pages22).
 */
object SkillRoute {
    /** botId -> keywords matched against "name description" (hyphens = spaces). */
    val RULES: List<Pair<String, List<String>>> = listOf(
        "expert-coder" to listOf("code", "coding", "debug", "debugging", "kotlin", "java", "react",
            "html", "css", "javascript", "typescript", "python", "android", "git", "github", "api",
            "refactor", "programming", "developer", "software", "frontend", "backend", "database",
            "sql", "bug", "compile", "sdk"),
        "expert-builder" to listOf("build", "builder", "app", "website", "web app", "landing page",
            "frontend", "ui", "deploy", "shopify", "wordpress", "ecommerce", "store", "game"),
        "expert-designer" to listOf("design", "designer", "ui", "ux", "logo", "banner", "brand",
            "branding", "figma", "color", "colour", "icon", "icons", "typography", "layout",
            "poster", "thumbnail", "illustration", "visual", "image", "photo"),
        "expert-motion" to listOf("motion", "animation", "animated", "gsap", "hyperframes",
            "remotion", "kinetic", "transition", "reel", "lottie", "after effects"),
        "expert-video" to listOf("video", "ffmpeg", "edit", "editing", "captions", "subtitle",
            "subtitles", "voiceover", "reel", "youtube", "shorts", "clip", "render", "thumbnail"),
        "expert-writer" to listOf("writing", "writer", "copy", "copywriting", "script", "caption",
            "post", "blog", "email", "content", "seo", "marketing", "social media", "article",
            "story", "poetry", "resume"),
        "expert-researcher" to listOf("research", "analysis", "analyse", "analyze", "market",
            "data", "report", "trends", "trend", "search", "investigate", "scrape", "scraping",
            "leads", "competitor"),
        "expert-leads" to listOf("leads", "lead generation", "scraping", "scrape", "outreach",
            "sales", "clients", "customers", "prospecting", "cold email", "business email"),
    )

    private fun norm(s: String) = " " + s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "

    /** Expert bot ids whose keywords match this skill's name + description. */
    fun matchedBots(name: String, desc: String): List<String> {
        val hay = norm(name + " " + desc)
        return RULES.filter { (_, words) -> words.any { hay.contains(" " + it + " ") } }
            .map { it.first }
    }

    /** Bots this skill is currently assigned to (choice contains the skill name). */
    fun assignedBots(skillName: String): List<Bot> = S.bots.filter { b ->
        S.choice["bot.skills:" + b.id]?.split(",")?.contains(skillName) == true
    }

    /** Toggle one bot assignment from the Skills UI chips. */
    fun setAssigned(botId: String, skillName: String, on: Boolean) {
        val cur = S.choice["bot.skills:" + botId]?.split(",")?.filter { it.isNotBlank() }
            ?: Skills.list.filter { it.enabled }.map { it.name }
        val next = if (on) (cur + skillName).distinct() else cur - skillName
        S.choice["bot.skills:" + botId] = next.joinToString(",")
        S.save()
    }

    /**
     * Route a just-imported/created skill. Call BEFORE Skills.load() refreshes
     * the list when possible: bots without a saved choice yet (which means
     * "all enabled skills") are initialised from the pre-import enabled list,
     * so an unmatched bot keeps exactly what it had and a matched bot gains
     * only this skill — never a surprise reset of its other skills.
     * Returns the matched bot names (for logs).
     */
    fun route(name: String, desc: String): List<String> {
        if (name.isBlank() || S.bots.isEmpty()) return emptyList()
        val matched = matchedBots(name, desc).toSet()
        val preEnabled = Skills.list.filter { it.enabled && it.name != name }.map { it.name }
        for (b in S.bots) {
            val key = "bot.skills:" + b.id
            val cur = S.choice[key]?.split(",")?.filter { it.isNotBlank() }
            when {
                cur == null -> S.choice[key] =
                    (preEnabled + if (b.id in matched) listOf(name) else emptyList())
                        .distinct().joinToString(",")
                b.id in matched && name !in cur ->
                    S.choice[key] = (cur + name).distinct().joinToString(",")
            }
        }
        S.save()
        val names = S.bots.filter { it.id in matched }.map { it.name }
        Diag.log("skill route: " + name + " -> " + names.ifEmpty { listOf("no bot matched") }.joinToString(", "))
        return names
    }
}
