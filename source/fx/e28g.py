import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
keep={'github','gitlab','vercel','netlify','cloudflare','supabase','huggingface','sentry','notion','airtable','linear','trello','asana','clickup','figma','slack','discord','telegram','hubspot','todoist'}
s=open('Extras.kt').read()
i=s.index('val connectorCatalog = listOf(\n'); j=s.index('\n)\n',i)
lines=s[i:j].split('\n')
out=[lines[0]]
for l in lines[1:]:
    m=re.search(r'Conn2\("([a-z0-9]+)"',l)
    if m and m.group(1) in keep: out.append(l)
out.append('    Conn2("todoist", "Todoist", "Tasks and projects", "https://app.todoist.com/app/settings/integrations/developer", "Productivity"),')
s=s[:i]+'\n'.join(out)+s[j:]
s=s.replace('        Group { ToggleRow("discovery", "Connector discovery", "Suggest connectors when they could help in a chat", Ic.TravelExplore, true) }\n','        Text("Connected services become tools the assistant and your bots can use: reads run on their own, changes ask you first. Tokens are verified with the service and stored encrypted on this phone.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))\n')
s=s.replace('        val list = connectorCatalog + S.flags.keys.filter { it.startsWith("custom:") }.map { Conn2(it, it.removePrefix("custom:"), "Custom connector", "", "Custom") }','        val list = connectorCatalog')
s=s.replace('    if (custom) TextDialog("Custom connector name", "", { custom = false }) { S.flags["custom:" + it] = true; S.flags["conn:custom:" + it] = true; S.save() }\n','')
print(len(out)-1)
open('Extras.kt','w').write(s)
u=open('Ui21.kt').read()
u=u.replace('            if (slug == "github") { GitHubDeviceCard(); HorizontalDivider(Modifier.padding(vertical = 14.dp), 0.6.dp, p.line) }\n','')
u=u.replace('val spec = Links.specs[slug]; val fam = Broker.family(slug)','val spec = Links.specs[slug]; val fam: String? = null')
open('Ui21.kt','w').write(u)
