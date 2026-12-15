f='app/src/main/java/com/mazharansari/lumi/Onboarding28.kt'
s=open(f).read()
a=s.index('                        1 -> {\n                            Title("Connect a model")')
b=s.index('                        2 -> {\n                            Title("Permissions")')
new='''                        1 -> {
                            Title("Connect a model")
                            Body("Connect a free model to start. You can add other providers and keys any time in Settings, Providers.")
                            Spacer(Modifier.height(18.dp))
                            var gemWait by remember { mutableStateOf(false) }
                            var gemMsg by remember { mutableStateOf("") }
                            Button({ OpenRouterAuth.start(ctx) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = pal.text, contentColor = pal.bg)) {
                                Text(if (OpenRouterAuth.busy) "Waiting for OpenRouter" else "Continue with OpenRouter", fontWeight = FontWeight.SemiBold) }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton({ gemWait = true; gemMsg = "Copy your key in Google AI Studio, then return to Kairo."
                                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                                Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Get free Gemini key", color = pal.text, fontWeight = FontWeight.SemiBold) }
                            val lc = androidx.lifecycle.compose.LocalLifecycleOwner.current
                            DisposableEffect(gemWait) {
                                val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                                    if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && gemWait) {
                                        val clip = runCatching { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim() }.getOrNull() ?: ""
                                        if (clip.startsWith("AIza") && clip.length in 30..60 && !clip.contains(' ')) {
                                            gemWait = false; gemMsg = "Checking Gemini key"
                                            scope.launch {
                                                val ok = Vault.put("gemini", clip)
                                                val r = Llm.freeModels("gemini")
                                                if (!ok) gemMsg = "Could not save the key on this device"
                                                else r.onSuccess { l -> Llm.put("gemini", l); gemMsg = "Gemini connected: " + l.size + " models" }
                                                    .onFailure { er -> gemMsg = "Saved, but Gemini said: " + (er.message ?: "error").take(80) }
                                            }
                                        } else gemMsg = "No Gemini key found on the clipboard. Copy the key that starts with AIza, then return."
                                    } }
                                lc.lifecycle.addObserver(obs); onDispose { lc.lifecycle.removeObserver(obs) }
                            }
                            val info = when { gemMsg.isNotBlank() -> gemMsg; connected.isNotEmpty() -> "Already connected: " + connected.joinToString { id -> S.providers.firstOrNull { it.id == id }?.name ?: id }; else -> "" }
                            Text(info, color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                            Spacer(Modifier.weight(1f))
                            Text("Maybe later", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { step = 2 }.padding(vertical = 8.dp, horizontal = 6.dp))
                        }
'''
s=s[:a]+new+s[b:]
a2='                            PermRow("Notifications", "Tell you when long tasks finish", notifOk) { askNotif() }\n'
assert a2 in s
s=s.replace(a2, a2+'''                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("Set up Linux", color = pal.text, fontSize = 16.sp)
                                    Text(when { Linux.installed -> "Installed and ready"; Linux.busy -> Linux.step.ifBlank { "Setting up..." } + " " + (Linux.progress * 100).toInt() + "%"; else -> "Optional developer environment for building apps" }, color = pal.muted, fontSize = 13.sp) }
                                if (Linux.installed) Text("Done", color = pal.muted, fontSize = 14.sp)
                                else if (Linux.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = pal.text)
                                else Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Maybe later", color = pal.muted, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { }.padding(6.dp))
                                    Text("Install", color = pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Llm.bg.launch { Linux.setup() } }.padding(6.dp))
                                }
                            }
                            if (Linux.busy) LinearProgressIndicator(progress = { Linux.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = pal.text)
''',1)
open(f,'w').write(s); print('ok')
