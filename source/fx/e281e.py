import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
def edit(p, pairs):
    s=open(p).read()
    for a,b in pairs:
        assert a in s, p+' :: '+a[:90]
        s=s.replace(a,b,1)
    open(p,'w').write(s)

edit('Ui.kt', [(
'''    Row(modifier.clip(RoundedCornerShape(50)).background(if (solid) pal.text else Color.Transparent)
        .then(if (solid) Modifier else Modifier.border(1.dp, pal.line, RoundedCornerShape(50)))
        .press(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = if (solid) pal.onText else pal.text, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (solid) pal.onText else pal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}''',
'''    // 2.8.1 single button system: 44dp minimum height, pill radius, 16dp side padding, 14sp medium, one line.
    Row(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) pal.text else Color.Transparent)
        .then(if (solid) Modifier else Modifier.border(1.dp, pal.line, RoundedCornerShape(50)))
        .press(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) { Icon(icon, null, tint = if (solid) pal.onText else pal.text, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (solid) pal.onText else pal.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Equal-size action tile for action grids: icon above a short label, 72dp tall, 16dp corners. */
@Composable
fun ActionTile(label: String, icon: ImageVector, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Column(modifier.height(72.dp).clip(RoundedCornerShape(16.dp)).background(if (primary) pal.text else pal.card2)
        .then(if (primary) Modifier else Modifier.border(1.dp, pal.line, RoundedCornerShape(16.dp)))
        .press(onClick = onClick).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = if (primary) pal.onText else pal.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = if (primary) pal.onText else pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}''')])

s=open('Pages22.kt').read()
i=s.index('        Text("Skills teach " + Brand.NAME')
j=s.index('        LiveLogView(log)', i)
new='''        Text("Skills teach " + Brand.NAME + " specific tasks. The agent loads a skill when your request matches its description.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).padding(16.dp)) {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), placeholder = { Text("GitHub repo, folder or SKILL.md URL") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(if (log.busy) "Installing" else "Install", Ic.Add, Modifier.weight(1f), primary = true) { if (url.isNotBlank() && !log.busy) { log.lines.clear(); log.busy = true; scope.launch { Skills.install(url, log); log.busy = false; url = "" } } }
                ActionTile("Write", Ic.Edit, Modifier.weight(1f)) { write = true }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Import file", Ic.Description, Modifier.weight(1f)) { if (!log.busy) importPick.launch(arrayOf("*/*")) }
                ActionTile("From document", Ic.Article, Modifier.weight(1f)) { if (!docBusy) docPick.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "text/markdown")) }
            }
            Text("Import file: SKILL.md, .md, .txt, .zip or JSON. From document: your model drafts skills from a PDF, Word or text file.", color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp))
        }
'''
s=s[:i]+new+s[j:]
a='''            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.source.startsWith("http")) PillButton("Update", solid = false)'''
assert a in s
s=s.replace(a,'''            skillTest[s.name]?.let { r -> Text(r, color = if (r.startsWith("Pass")) p.green else p.danger, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 6.dp)) }
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Test") { skillTest[s.name] = Skills.test(s) }
                if (s.source.startsWith("http")) PillButton("Update", solid = false)''',1)
s=s.replace('var write by remember { mutableStateOf(false) }; var view by remember { mutableStateOf<Skill?>(null) }\n    val importPick','var write by remember { mutableStateOf(false) }; var view by remember { mutableStateOf<Skill?>(null) }\n    val skillTest = remember { mutableStateMapOf<String, String>() }\n    val importPick',1)
open('Pages22.kt','w').write(s)
print('ok')
