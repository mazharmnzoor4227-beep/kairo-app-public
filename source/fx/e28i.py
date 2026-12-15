import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Mcp22.kt').read()
a='r.optJSONObject("serverInfo")?.optString("name")?.trim()?.takeIf'
assert a in s
s=s.replace(a,'r.optJSONObject("serverInfo")?.let { si -> si.optString("title").ifBlank { si.optString("name") } }?.trim()?.takeIf')
open('Mcp22.kt','w').write(s)
p=open('Pages22.kt').read()
a='''            Text(if (more) "Hide auth" else "Auth: bearer token or headers"'''
p=p.replace(a,'''            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Public servers:", color = p.muted, fontSize = 12.sp)
                listOf("DeepWiki" to "https://mcp.deepwiki.com/mcp", "Context7" to "https://mcp.context7.com/mcp", "Hugging Face" to "https://huggingface.co/mcp").forEach { (n, u) ->
                    Text(n, color = p.text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.card2).clickable { input = u }.padding(horizontal = 10.dp, vertical = 5.dp)) }
            }
'''+a,1)
for imp in ['import androidx.compose.foundation.horizontalScroll','import androidx.compose.foundation.rememberScrollState']:
    if imp not in p: p=p.replace('package com.mazharansari.lumi\n','package com.mazharansari.lumi\n\n'+imp+'\n',1)
open('Pages22.kt','w').write(p)
print('ok')
