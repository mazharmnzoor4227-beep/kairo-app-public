import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
def ed(f, pairs):
    s=open(f).read()
    for a,b in pairs:
        if a not in s: raise SystemExit('MISSING in %s: %s'%(f,a[:90]))
        s=s.replace(a,b,1)
    open(f,'w').write(s)
# Chat.kt
ed('Chat.kt',[
 ("    Column(modifier.padding(horizontal = 12.dp).fillMaxWidth()\n        .graphicsLayer { shadowElevation = elev;",
  "    Box(modifier) {\n    GlowUnder(sp.active, { sp.level }, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).fillMaxWidth().height(70.dp).offset(y = 34.dp))\n    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth()\n        .graphicsLayer { shadowElevation = elev;"),
 ("    }\n}\n\n/**\n * Send button ported", "    }\n    BeamOver(focused && !sp.active, radius, Modifier.matchParentSize().padding(horizontal = 12.dp))\n    }\n}\n\n/**\n * Send button ported"),
 ("onSend(text.trim() + att); text = \"\";", "SoundFx27.play(\"send\"); onSend(text.trim() + att); text = \"\";"),
 ("    Box(Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape).background(bg).press(onClick = onClick), contentAlignment = Alignment.Center) {\n        Icon(Ic.GraphicEq",
  "    Box(Modifier.padding(start = 4.dp).size(44.dp)) { MetalRing27(ready && !busy, Modifier.matchParentSize())\n    Box(Modifier.matchParentSize().padding(3.dp).clip(CircleShape).background(bg).press(onClick = onClick), contentAlignment = Alignment.Center) {\n        Icon(Ic.GraphicEq"),
 ("    }\n}\n\n@Composable fun StopButton", "    } }\n}\n\n@Composable fun StopButton"),
 ("        if (m.text.isNotEmpty() || av) Box(Modifier.fillMaxWidth()) {", "        if (m.streaming && m.text.isEmpty()) ThinkingOrb()\n        if (m.text.isNotEmpty() || av) Box(Modifier.fillMaxWidth()) {"),
 ("        if (m.art.isNotEmpty()) S.artifact(m.art)?.let { ArtifactCard(it, m.streaming) }",
  "        if (m.art.isNotEmpty()) S.artifact(m.art)?.let { a -> Box { ArtifactCard(a, m.streaming); BeamOver(m.streaming, 18.dp, Modifier.matchParentSize()) } }\n        if (!m.streaming && GenImg27.isImagePrompt(prompt)) RealImageCard(prompt, m.id.toString())\n        if (isLast && !m.streaming && m.text.isNotEmpty()) LikeBurst27(m.id.toString())"),
 ("            Wallpaper()\n", "            Wallpaper()\n            BgSlot(\"chat\", dim = 0.55f, blur = 12.dp)\n"),
])
# Main.kt: mono filter, liquid tabs, onboarding gate, sounds init
s=open('Main.kt').read()
a="Box(Modifier.offset(x = left).width((right - left).coerceAtLeast(item * 0.5f)).height(44.dp).clip(RoundedCornerShape(50)).background(Coral.copy(alpha = 0.12f)))"
assert a in s; s=s.replace(a,"LiquidPill27(tabs.size, S.tab, item, gap) { "+a+" }",1)
a="        Box(Modifier.fillMaxSize().background(pal.bg)) {\n            val top = S.stack.lastOrNull()"
assert a in s; s=s.replace(a,"        val ctx27 = androidx.compose.ui.platform.LocalContext.current\n        LaunchedEffect(Unit) { SoundFx27.init(ctx27) }\n        Box(Modifier.fillMaxSize().background(pal.bg).then(MonoFilter)) {\n            if (!S.flag(\"onboarded27\")) Onboarding27 { S.flags[\"onboarded27\"] = true; S.save() }\n            val top = S.stack.lastOrNull()",1)
open('Main.kt','w').write(s)
# Voice.kt
ed('Voice.kt',[("    Box(Modifier.fillMaxSize().background(ink)) {\n", "    Box(Modifier.fillMaxSize().background(ink)) {\n        CallFx27 { YachiyoVoice.mouth.value.level }\n")])
s=open('Voice.kt').read()
a="DisposableEffect(Unit) { VoiceUi.call = true; Audio23.beginCall(ctx, speaker); onDispose { VoiceUi.call = false; Audio23.endCall(ctx) } }"
assert a in s; s=s.replace(a,"DisposableEffect(Unit) { VoiceUi.call = true; SoundFx27.play(\"call_start\"); Audio23.beginCall(ctx, speaker); onDispose { VoiceUi.call = false; SoundFx27.play(\"call_end\"); Audio23.endCall(ctx) } }",1)
open('Voice.kt','w').write(s)
# GeminiLive mic level
ed('yachiyo/GeminiLive.kt',[("val n = rec.read(buf, 0, buf.size); if (n <= 0) continue",
 "val n = rec.read(buf, 0, buf.size); if (n <= 0) continue\n                    run { var sq = 0.0; var i = 0; while (i + 1 < n) { val v = ((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort() / 32768.0; sq += v * v; i += 2 }; com.mazharansari.lumi.LiveLevels.mic = if (muted) 0f else kotlin.math.sqrt(sq / (n / 2).coerceAtLeast(1)).toFloat() }")])
# BotAvatar
ed('BotAvatar.kt',[("    if (true) { FluffyAvatar(i, size, state == BotState.WORKING, modifier); return }",
 "    if (i >= 1000) { AnimatedBot27(i - 1000, size, state == BotState.WORKING, modifier); return }\n    if (true) { FluffyAvatar(i, size, state == BotState.WORKING, modifier); return }")])
s=open('Tabs.kt').read()
i=s.index('itemsIndexed(FLUFFY24) { i, _ ->'); j=s.index('            Spacer(12.dp)', i)
s=s[:j]+"            AnimatedBotPicker(av) { h(Fx.H.SELECT); av = it }\n"+s[j:]
open('Tabs.kt','w').write(s)
# Settings: version, toggles, licences
s=open('Settings.kt').read()
s=s.replace('value = "2.6"','value = "2.7"').replace('Version 2.6 ·','Version 2.7 ·')
a='                ToggleRow("haptics",'
assert a in s
s=s.replace(a,'                ToggleRow("uiSounds", "UI sounds", "Subtle sounds on send, taps and call start/end", Ic.Vibration, true)\n                ToggleRow("fx27", "Motion effects", "libraries.dev and DesignBookmark effects (turn off to save battery)", Ic.Vibration, true)\n                SRow("Replay welcome", Ic.Info) { S.flags["onboarded27"] = false; S.save() }\n'+a,1)
a='"AndroidX / Jetpack Compose" to "Licensed under the Apache License, Version 2.0.")'
assert a in s
s=s.replace(a,'"AndroidX / Jetpack Compose" to "Licensed under the Apache License, Version 2.0.",\n                    "libraries.dev effects 2.7 (MIT; React, three.js MIT; Paper Shaders Apache-2.0 NOTICE)" to fx27,\n                    "DesignBookmark Motion (free components)" to "Onboarding and chat controls use the free DesignBookmark Motion components (designbookmark.com/motion): step-progress, word-roll, magnetic-button, springy-input, toggle-switch, loading-success, like-burst. The kit is licensed for personal use; this app is the owner\'s personal app. Copyright DesignBookmark.",\n                    "MetalForge (welcome background)" to "Welcome effect: Made with MetalForge — https://metalforge.xyz (free download; credit required by its free terms).")',1)
a='val lucide = remember {'
s=s.replace(a,'val fx27 = remember { runCatching { ctx.assets.open("licenses/fx27.txt").bufferedReader().readText() }.getOrDefault("") }\n            '+a,1)
open('Settings.kt','w').write(s)
print('edits ok')
