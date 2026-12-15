import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Main.kt').read()
s=s.replace('        McpOAuth.handle(intent?.data)\n','        intent?.data.let { if (!OpenRouterAuth.handle(it)) McpOAuth.handle(it) }\n',1)
s=s.replace('super.onNewIntent(intent); McpOAuth.handle(intent.data) }','super.onNewIntent(intent); if (!OpenRouterAuth.handle(intent.data)) McpOAuth.handle(intent.data) }')
a='''        snap?.let { img ->'''
s=s.replace(a,'''        var showIntro by remember { mutableStateOf(!S.flag("onboarded28")) }
        LaunchedEffect(S.flag("onboarded28")) { showIntro = !S.flag("onboarded28") }
        if (showIntro) Box(Modifier.fillMaxSize().zIndex(5f)) { Onboarding28 { showIntro = false } }
'''+a,1)
if 'import androidx.compose.ui.zIndex' not in s: s=s.replace('package com.mazharansari.lumi\n','package com.mazharansari.lumi\n\nimport androidx.compose.ui.zIndex\n',1)
open('Main.kt','w').write(s)
print(s.count('OpenRouterAuth'))
