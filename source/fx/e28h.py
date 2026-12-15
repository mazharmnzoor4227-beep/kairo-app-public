import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Mcp22.kt').read()
s=s.replace('.put("clientInfo", JSONObject().put("name", Brand.NAME).put("version", "2.2"))','.put("clientInfo", JSONObject().put("name", Brand.NAME).put("version", "2.8"))')
a='''            log?.add("ok", "Initialized: " + r.optJSONObject("serverInfo")?.optString("name", "server")'''
s=s.replace(a,'''            r.optJSONObject("serverInfo")?.optString("name")?.trim()?.takeIf { it.isNotBlank() && it.length <= 40 }?.let { nm -> if (s.name.contains('.') || s.name == "server" || s.name.equals(Mcp.hostName(s.url), true)) android.os.Handler(android.os.Looper.getMainLooper()).post { s.name = nm; Mcp.save() } }
'''+a,1)
s=s.replace('''            val nm = (s.name.lowercase().replace(Regex("[^a-z0-9]"), "") .take(16) + "__" + t.getString("name")).replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)''','''            val nm = ("mcp_" + s.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20) + "_" + t.getString("name")).replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)''')
s=s.replace('''                val r = session(s).rpc("tools/call", JSONObject().put("name", t.getString("name")).put("arguments", a))''','''                val call = JSONObject().put("name", t.getString("name")).put("arguments", a)
                // Sessions expire on the server (HTTP 404 per the MCP spec): start a fresh session and retry once.
                val r = runCatching { session(s).rpc("tools/call", call) }.getOrElse { e -> if (e is McpAuthNeeded) throw e; drop(s.id); session(s).rpc("tools/call", call) }''')
s=s.replace('''listOf(McpServer(nid(), URL(t).host.substringBefore(".mcp").substringBefore(".com").ifBlank { "server" }, t,''','''listOf(McpServer(nid(), hostName(t), t,''')
s=s.replace('''    fun drop(id: String) { sessions.remove(id) }''','''    fun drop(id: String) { sessions.remove(id) }
    /** Friendly name from a URL until the server reports its own: mcp.deepwiki.com -> Deepwiki, api.githubcopilot.com/mcp -> Githubcopilot. */
    fun hostName(url: String): String = runCatching { URL(url).host.split('.').dropLast(1).filter { it !in setOf("mcp", "www", "api", "server", "app") }.lastOrNull()?.replaceFirstChar { it.uppercase() } }.getOrNull() ?: "Server"''',1)
open('Mcp22.kt','w').write(s)
print(s.count('hostName'), s.count('mcp_'))
