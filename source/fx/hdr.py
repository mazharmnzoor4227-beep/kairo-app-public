B='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
p=B+'HeaderAvatar.kt'; s=open(p).read()
s=s.replace('Fx.hap(android.view.View(ctx), Fx.H.MEDIUM)','haptic.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)')
s=s.replace('    val ctx = LocalContext.current\n    val density','    val haptic = androidx.compose.ui.platform.LocalView.current\n    val density',1)
open(p,'w').write(s)
p=B+'Main.kt'; s=open(p).read()
old='Box(Modifier.align(Alignment.Center).padding(top = 6.dp)) { MainBotHeader() }'
assert old in s; s=s.replace(old,'Box(Modifier.align(Alignment.Center).padding(top = 6.dp)) { HeaderAvatarInteractive() }')
s=s.replace('.padding(start = 12.dp, end = 12.dp, top = 6.dp).height(60.dp)','.padding(start = 12.dp, end = 12.dp, top = 6.dp).height(maxOf(60f, HeaderAv.size + 12f).dp)',1)
open(p,'w').write(s)
p=B+'Settings.kt'; s=open(p).read()
old='''        "appearance" -> Page("Appearance") {
'''
assert old in s; s=s.replace(old, old+'''            HeaderAvatarSettings()
''',1)
open(p,'w').write(s)
p=B+'Data.kt'; s=open(p).read()
old='        runCatching { Memory.load() }'
assert old in s; s=s.replace(old, old+'\n        runCatching { HeaderAv.load() }',1)
open(p,'w').write(s)
print('ok')
