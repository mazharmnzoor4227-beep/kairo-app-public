import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Settings.kt').read()
def rep(a,b):
    global s
    assert a in s, a[:70]
    s=s.replace(a,b)
rep('Text("Version 2.6 · replies','Text("Version 2.8 · replies')
rep('SRow("Version", Ic.Info, value = "2.6", chevron = false);','SRow("Version", Ic.Info, value = "2.8", chevron = false); SRow("Diagnostics", Ic.Info, sub = "Version, keys status, logs; share a report") { S.push(Screen.Page("diagnostics")) }; SRow("Replay welcome", Ic.AutoAwesome) { S.flags["onboarded28"] = false; S.save(); S.stack.clear() };')
rep('                ToggleRow("reflect", "Reflect", "A weekly nudge to look back on what you worked on", Ic.NotificationsNone, false)\n','')
rep('''            Spacer(14.dp)
            Group { SRow("Break reminder after", Ic.Timer, value = S.ch("breakAfter", "45 min")) { pick("Break reminder after", "breakAfter", listOf("45 min", "30 min", "60 min", "90 min")) } }
''','')
s=re.sub(r'\n[^\n]*ToggleRow\("quiet", "Time and focus"[^\n]*','',s)
rep('''            SRow("Language", Ic.Language, value = S.ch("lang", "English (UK)")) { pick("Language", "lang", listOf("English (UK)", "English (US)")) }; Hair()
            SRow("Speed", Ic.Speed, value = S.ch("speed", "Normal")) { pick("Speed", "speed", listOf("Normal", "Slow", "Fast")) }; Hair()
''','')
rep('''            SRow("Composer glow", Ic.AutoAwesome, sub = "Border beam on the message box", value = S.ch("beam", "Off")) { pick("Composer glow", "beam", listOf("Voice only", "Always", "Off")) }; Hair()
''','')
rep('''        "providers" -> ProvidersPage()''','''        "providers" -> ProvidersPage()
        "diagnostics" -> DiagnosticsPage()''')
rep('''                    "Haze by Chris Banes (glass blur)"''','''                    "Welcome effect (MetalForge)" to "Welcome effect: Made with MetalForge, https://metalforge.xyz. The frost-window background on the first-run screens is used under the MetalForge free licence, which requires this credit.",
                    "Haze by Chris Banes (glass blur)"''')
rep('scope.launch { delay(1300)\n','scope.launch {\n')
# OpenRouter one-click under the key box
rep('''    Page("Providers") {''','''    Page("Providers") {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.card).clickable { OpenRouterAuth.start(ctx) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (OpenRouterAuth.busy) "Waiting for OpenRouter" else if (Vault.key("openrouter") != null) "OpenRouter connected" else "Sign in with OpenRouter", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("One tap, no copying keys. Uses OpenRouter's official sign-in; the key it creates is saved on this phone.", color = p.muted, fontSize = 13.sp)
            }
            Icon(Ic.OpenInNew, null, tint = p.muted, modifier = Modifier.size(20.dp))
        }''')
open('Settings.kt','w').write(s)
u=open('Ui21.kt').read()
u=re.sub(r'\n[^\n]*SRow\("Composer glow"[^\n]*','',u)
open('Ui21.kt','w').write(u)
c=open('Chat.kt').read()
c=c.replace('.borderBeam(when (S.ch("beam", "Off")) { "Always" -> true; "Off" -> false; else -> sp.active || VoiceUi.call }, radius)','')
open('Chat.kt','w').write(c)
e=open('Engine.kt').read()
e=e.replace('''        Text("Default emotion", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        Pills(listOf("Auto", "Neutral", "Enthusiasm"), S.ch("higgsEmotion", "Auto")) { S.choice["higgsEmotion"] = it; S.save() }
        Text("Speed", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        Pills(listOf("Slow", "Normal", "Fast"), S.ch("higgsSpeed", "Normal")) { S.choice["higgsSpeed"] = it; S.save() }
''','')
e=e.replace('Engine order: Higgs TTS when a key with credit is saved, otherwise the Android system voice. On-device Kokoro is not in this build.','Voice order for calls and read-aloud: Boson AI Higgs when a key with credit is saved, then ElevenLabs, then the on-device Kokoro voice if downloaded, then the Android system voice.')
open('Engine.kt','w').write(e)
print('ok')
