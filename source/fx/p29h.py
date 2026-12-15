d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
s=open(d+'Core28.kt').read()
a='''        Text("No keys or message text are included.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))'''
assert a in s
s=s.replace(a, a+'''
        SectionLabel("Live call")
        val cs = rememberCoroutineScope()
        Group { SRow(if (CallTest.running) "Testing the call pipeline..." else "Test call pipeline", Ic.Mic, sub = "Microphone, keys, Gemini Live, speech recognition, chat model, voices and playback") { if (!CallTest.running) cs.launch { CallTest.run(ctx) } } }
        if (CallTest.log.lines.isNotEmpty()) Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card).padding(12.dp)) {
            CallTest.log.lines.forEach { (k, t) -> Text(t, color = when (k) { "ok" -> p.green; "err" -> p.danger; else -> p.muted }, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp)) }
            if (!CallTest.running) Text("Copy results", color = Coral, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp).clickable { copyText(ctx, CallTest.log.lines.joinToString("\\n") { it.second }) })
        }
        SectionLabel("Report")''',1)
open(d+'Core28.kt','w').write(s); print('ok')
