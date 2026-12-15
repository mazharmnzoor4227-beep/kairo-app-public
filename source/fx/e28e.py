import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Engine.kt').read()
i=s.index('    fun system(b: Bot): String {'); j=s.index('    fun pickModel(',i)
s=s[:i]+'    fun system(b: Bot): String = BotBrain.system(b)\n'+s[j:]
open('Engine.kt','w').write(s)
s=open('Agent22.kt').read()
s=s.replace('+ Skills.tools(botId) + Mcp.tools(botId)','+ Skills.tools(botId) + Mcp.tools(botId) + BotBrain.tools(botId) + ConnectorAgent.tools()',1)
open('Agent22.kt','w').write(s)
s=open('Brain28.kt').read()
s=s.replace('''        memoryBlock("bot:" + b.id, "YOUR MEMORY").takeIf { it.isNotBlank() }?.let { append("\\n\\n" + it) }\n''','')
open('Brain28.kt','w').write(s)
s=open('Tabs.kt').read()
s=s.replace('S.bots.add(0, nb); saveBotTools(nb.id, toolSel) }','S.bots.add(0, nb); saveBotTools(nb.id, toolSel); BotBrain.provision(nb) }',1)
s=s.replace('''b.avatar = av; if (model.contains(":")) b.model = model; saveBotTools(b.id, toolSel);''','''b.avatar = av; if (model.contains(":")) b.model = model; saveBotTools(b.id, toolSel)
                BotBrain.get(b.id)?.let { br -> if (persona.isNotBlank()) BotBrain.put(b.id, br.copy(persona = persona.trim(), style = style.trim())) };''',1)
s=s.replace('''    val toolSel = remember { loadBotTools(id) }
    Column(Modifier.fillMaxSize().imePadding()) {''','''    val toolSel = remember { loadBotTools(id) }
    val brain = id?.let { BotBrain.get(it) ?: b?.let { bb -> BotBrain.seed(bb); BotBrain.get(it) } }
    var persona by remember { mutableStateOf(brain?.persona ?: "") }; var style by remember { mutableStateOf(brain?.style ?: "") }
    Column(Modifier.fillMaxSize().imePadding()) {''',1)
s=s.replace('''            BotToolsPicker(id ?: "new", toolSel)
            Spacer(24.dp)''','''            BotToolsPicker(id ?: "new", toolSel)
            if (b != null) {
                SectionLabel("Brain", Modifier.offset(x = (-20).dp))
                Text("Who the bot is and how it works. Written automatically when the bot was created; edit freely.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                OutlinedTextField(persona, { persona = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Persona") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                Spacer(12.dp)
                OutlinedTextField(style, { style = it }, Modifier.fillMaxWidth().heightIn(min = 90.dp), label = { Text("Working style") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                Text("Rewrite with AI", color = p.text, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).clickable {
                    S.choice.remove("brain:" + b.id); BotBrain.provision(b); Toasts.show("Rewriting the brain in the background"); S.pop() }.padding(vertical = 6.dp))
                val mem = Memory.facts.filter { it.scope == "bot:" + b.id }
                SectionLabel("Memory (" + mem.sumOf { it.text.length } + "/" + BotBrain.MEMORY_LIMIT + ")", Modifier.offset(x = (-20).dp))
                if (mem.isEmpty()) Text("Nothing remembered yet. The bot saves durable facts here as you chat.", color = p.muted, fontSize = 13.sp)
                mem.forEach { f -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.text, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("Remove", color = p.muted, fontSize = 13.sp, modifier = Modifier.clickable { Memory.remove(f) }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp))
                } }
            }
            Spacer(24.dp)''',1)
open('Tabs.kt','w').write(s)
print(s.count('BotBrain'))
