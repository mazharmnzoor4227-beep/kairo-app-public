import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
def edit(p, pairs):
    s=open(p).read()
    for a,b in pairs:
        assert a in s, p+' :: '+a[:90]
        s=s.replace(a,b,1)
    open(p,'w').write(s)

# ---- Skills: YAML frontmatter with multiline descriptions
edit('Mcp22.kt', [(
'''    fun front(md: String): Pair<Map<String, String>, String> {
        val m = Regex("(?s)^\\\\s*---\\\\s*\\\\n(.*?)\\\\n---\\\\s*\\\\n?(.*)$").find(md) ?: return emptyMap<String, String>() to md
        val map = m.groupValues[1].lines().mapNotNull { l -> val i = l.indexOf(':'); if (i <= 0 || l.startsWith(" ")) null else l.substring(0, i).trim() to l.substring(i + 1).trim().trim('"', '\\'') }.toMap()
        return map to m.groupValues[2]
    }''',
'''    /** YAML frontmatter: plain, quoted, and multi-line values (folded ">" or literal "|", or indented continuation lines). */
    fun front(md0: String): Pair<Map<String, String>, String> {
        val md = md0.replace("\\r\\n", "\\n").removePrefix("\\uFEFF")
        val m = Regex("(?s)^\\\\s*---\\\\s*\\\\n(.*?)\\\\n---\\\\s*\\\\n?(.*)$").find(md) ?: return emptyMap<String, String>() to md
        val map = LinkedHashMap<String, String>(); val lines = m.groupValues[1].lines(); var i = 0
        while (i < lines.size) {
            val l = lines[i]; val c = l.indexOf(':')
            if (c <= 0 || l.startsWith(" ") || l.startsWith("\\t")) { i++; continue }
            val key = l.substring(0, c).trim(); var v = l.substring(c + 1).trim(); val cont = ArrayList<String>(); i++
            while (i < lines.size && (lines[i].startsWith(" ") || lines[i].startsWith("\\t") || (lines[i].isBlank() && i + 1 < lines.size && lines[i + 1].startsWith(" ")))) { cont.add(lines[i].trim()); i++ }
            if (v.startsWith(">") || v.startsWith("|")) {
                val literal = v.startsWith("|")
                v = if (literal) cont.joinToString("\\n") else cont.joinToString(" ").replace(Regex("\\\\s+"), " ")
            } else if (cont.isNotEmpty()) v = (v + " " + cont.joinToString(" ")).trim()
            if (v.length >= 2 && ((v.startsWith("\\"") && v.endsWith("\\"")) || (v.startsWith("'") && v.endsWith("'")))) v = v.substring(1, v.length - 1)
            map[key] = v.trim()
        }
        return map to m.groupValues[2]
    }

    /** Self-test of one installed skill: parsing, description, instructions and helper files. */
    fun test(s: Skill): String = runCatching {
        val md = File(s.dir, "SKILL.md"); if (!md.isFile) return "Fail: SKILL.md is missing"
        val (f, body) = front(md.readText())
        val files = s.dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".vela") }.toList()
        val unreadable = files.count { !it.canRead() }
        val problems = ArrayList<String>()
        if (f["name"].isNullOrBlank()) problems.add("no name in frontmatter")
        if (f["description"].isNullOrBlank()) problems.add("no description (the agent uses it to pick the skill)")
        if (body.isBlank()) problems.add("instructions are empty")
        if (unreadable > 0) problems.add(unreadable.toString() + " file(s) unreadable")
        val words = (f["description"] ?: "").lowercase().split(Regex("[^a-z0-9.]+")).filter { it.length > 3 }.distinct().size
        if (problems.isEmpty()) "Pass: name " + f["name"] + ", description " + (f["description"] ?: "").length + " chars (" + words + " keywords), instructions " + body.length + " chars, " + (files.size - 1).coerceAtLeast(0) + " helper file(s): " + files.filter { it.name != "SKILL.md" }.take(8).joinToString(", ") { it.relativeTo(s.dir).path }.ifBlank { "none" } + (if (s.enabled) "" else ". Skill is switched off")
        else "Fail: " + problems.joinToString("; ")
    }.getOrElse { "Fail: " + (it.message ?: "could not read the skill") }''')])

# prompt: stronger trigger guidance
s=open('Mcp22.kt').read()
a='''return "Available skills (call load_skill with the name to read its full instructions before using one; read helper files with read_skill_file):\\n"'''
assert a in s
s=s.replace(a,'''return "Available skills. Before answering, check whether the request matches a skill's description (including when the user attaches or mentions a file type such as PDF, DOCX, XLSX or PPTX). If it matches, call load_skill with that name first and follow its instructions; read its helper files with read_skill_file. Do not claim to have used a skill without loading it.\\n"''')
open('Mcp22.kt','w').write(s)

# GitHub install: binary-safe via repo zip when the whole repo or a folder is requested; keep per-file for single SKILL.md
print('ok')
