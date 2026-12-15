import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Voice.kt').read()
a=s[s.index('    LaunchedEffect(permOk, permAsked, attempt, voiceName) {'):s.index('    LaunchedEffect(muted) { gem?.muted = muted }')]
b='''    var route by remember { mutableStateOf(CallRoute.pick()) }
    var classic by remember { mutableStateOf<ClassicCall?>(null) }
    LaunchedEffect(permOk, permAsked, attempt, voiceName, route) {
        if (!permOk) { if (permAsked) err = "Allow the microphone to talk (Android Settings, Apps, " + Brand.NAME + ", Permissions)"; return@LaunchedEffect }
        err = null; cap = ""; capMine = true
        when (route) {
            "none" -> { err = "nokey"; status = ""; return@LaunchedEffect }
            "classic" -> {
                status = ""; liveModel = CallRoute.voiceName()
                CallLog.start("Voice route call, voice=" + liveModel)
                val c = ClassicCall(ctx, persona) { type, text ->
                    when (type) {
                        "listening" -> state = CallState.LISTENING
                        "thinking" -> state = CallState.THINKING
                        "speaking" -> state = CallState.SPEAKING
                        "you" -> { cap = text; capMine = true }
                        "reply" -> { cap = text; capMine = false }
                        "error" -> { if (text == "nokey") { err = "nokey"; route = "none" } else status = "Voice paused, tap retry" }
                    }
                }
                c.muted = muted; classic = c; c.start()
                try { kotlinx.coroutines.awaitCancellation() } finally { c.stop(); classic = null }
            }
            else -> {
                status = "Connecting"
                CallLog.start("Gemini Live call, voice=" + voiceName + ", keys=" + Vault.keys("gemini").size)
                val g = GeminiLive(persona, voiceName) { type, text ->
                    if (type != "you" && type != "reply") CallLog.add("live " + type + " " + text.take(300))
                    when (type) {
                        "status" -> status = text
                        "ready" -> { liveModel = text; status = ""; state = CallState.LISTENING }
                        "you" -> { if (!capMine) { cap = ""; capMine = true }; cap += text; state = CallState.LISTENING }
                        "reply" -> { if (capMine) { cap = ""; capMine = false }; cap += text; state = CallState.SPEAKING }
                        "speaking" -> state = CallState.SPEAKING
                        "turn", "interrupted" -> state = CallState.LISTENING
                        // 2.8: Gemini Live problems switch to the voice route automatically instead of showing an error.
                        "error" -> { CallLog.add("gemini live failed, falling back: " + text); if (CallRoute.canFallback()) { route = "classic"; status = "" } else { status = "Gemini Live is unavailable right now" } }
                    }
                }
                g.muted = muted; gem = g; g.start()
                try { kotlinx.coroutines.awaitCancellation() } finally { g.stop(); gem = null }
            }
        }
    }
'''
s=s.replace(a,b)
s=s.replace('    LaunchedEffect(muted) { gem?.muted = muted }','    LaunchedEffect(muted) { gem?.muted = muted; classic?.muted = muted }')
s=s.replace('LaunchedEffect(err == null) { while (err == null) { delay(1000); secs++ } }','LaunchedEffect(err == null) { while (err == null) { delay(1000); secs++ } }')
a='val label = when { err != null -> "Disconnected"; muted -> "Muted"; status.isNotBlank() -> status; else -> "Gemini Live · " + shown.label }'
assert a in s
s=s.replace(a,'val label = when { err != null -> "Not connected"; muted -> "Muted"; status.isNotBlank() -> status; else -> (if (route == "gemini") "Gemini Live · " else "Voice · ") + shown.label }')
i=s.index('        err?.let { e -> Column(Modifier.align(Alignment.Center)'); j=s.index('        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()',i)
s=s[:i]+'''        // 2.8: no error modal; one quiet line above the controls.
        err?.let { e -> Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp, start = 24.dp, end = 24.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (e == "nokey") "Add any AI key in Settings to talk" else e, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            Text(if (e == "nokey") "  Open" else "  Retry", color = Color.White, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                modifier = Modifier.clickable { if (e == "nokey") { onClose(); S.push(Screen.Page("providers")) } else { route = CallRoute.pick(); attempt++ } })
        } }
'''+s[j:]
open('Voice.kt','w').write(s)
print('ok')
