import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Agent22.kt').read()
a='''        val auto = t.approval == "ask" && S.flag("auto:" + t.group)'''
assert a in s
s=s.replace(a,'''        val auto = t.approval == "ask" && Approvals.allowed(t)''')
a='''        if (v == 2 && t.approval == "ask") { S.flags["auto:" + t.group] = true; S.save() }'''
assert a in s
s=s.replace(a,'''        if (v == 2 && t.approval == "ask") Approvals.allow(t)''')
s+='''
/** 2.8.1 "Always allow": remembered per tool and per tool group (connector, MCP server, Linux...), saved immediately. */
object Approvals {
    private fun keys(t: ToolDef) = listOf("allow:tool:" + t.name, "allow:group:" + t.group, "auto:" + t.group)
    fun allowed(t: ToolDef) = keys(t).any { S.flag(it) }
    fun allow(t: ToolDef) { S.flags["allow:tool:" + t.name] = true; S.flags["allow:group:" + t.group] = true; S.save(); Diag.log("always allow: " + t.name + " (" + t.group + ")") }
    fun entries(): List<String> = S.flags.filter { (k, v) -> v && (k.startsWith("allow:") || k.startsWith("auto:")) }.keys.sorted()
    fun revoke(k: String) {
        S.flags.remove(k)
        // Revoking a group also revokes the per-tool entries of that group, and revoking a tool clears its group's blanket allow.
        if (k.startsWith("allow:group:") || k.startsWith("auto:")) { val g = k.substringAfter("allow:group:").substringAfter("auto:"); S.flags.remove("allow:group:" + g); S.flags.remove("auto:" + g) }
        S.save()
    }
    fun revokeAll() { entries().forEach { S.flags.remove(it) }; S.save() }
    fun label(k: String) = when { k.startsWith("allow:tool:") -> k.removePrefix("allow:tool:"); k.startsWith("allow:group:") -> k.removePrefix("allow:group:") + " (whole group)"; else -> k.removePrefix("auto:") + " (whole group)" }
}
'''
open('Agent22.kt','w').write(s)

# settings page
s=open('Core28.kt').read()
s+='''
@Composable
fun ApprovalsPage() {
    val p = pal
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { Approvals.entries() }
    Page("Always allowed tools") {
        Text("Tools you chose Always for run without asking. Revoke one to be asked again next time.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        if (list.isEmpty()) Text("Nothing is always allowed.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
        else Group {
            list.forEachIndexed { i, k ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Approvals.label(k), color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("Revoke", color = p.danger, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Approvals.revoke(k); tick++ }.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
        if (list.isNotEmpty()) Text("Revoke all", color = p.danger, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp).clickable { Approvals.revokeAll(); tick++ })
    }
}
'''
open('Core28.kt','w').write(s)
s=open('Settings.kt').read()
a='''        "diagnostics" -> DiagnosticsPage()'''
assert a in s
s=s.replace(a,a+'''
        "approvals" -> ApprovalsPage()''')
a='''Group { SRow("Tool access", Ic.Build, value = S.ch("tools", "Auto")) { pick("Tool access", "tools", listOf("Auto", "Always ask", "Off")) } }'''
assert a in s
s=s.replace(a,'''Group { SRow("Tool access", Ic.Build, value = S.ch("tools", "Auto")) { pick("Tool access", "tools", listOf("Auto", "Always ask", "Off")) }
                SRow("Always allowed tools", Ic.Check, sub = "View or revoke tools you chose Always for", value = Approvals.entries().size.takeIf { it > 0 }?.toString()) { S.push(Screen.Page("approvals")) } }''')
open('Settings.kt','w').write(s)
print('ok')
