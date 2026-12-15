import re
d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:60])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
sub('McpOAuth23.kt','Toasts.show(o.name + ": " + (log.lines.lastOrNull()?.second ?: "sign-in failed"))','android.os.Handler(android.os.Looper.getMainLooper()).post { Toasts.show(o.name + ": " + (log.lines.lastOrNull()?.second ?: "sign-in failed")) }')
sub('Mcp22.kt','suspend fun session(s: McpServer, log: LiveLog? = null): Session = sessions[s.id] ?: Session(s, headers(s))','suspend fun session(s: McpServer, log: LiveLog? = null): Session = sessions[s.id] ?: Session(s, headers(s).let { h -> if (McpOAuth.signedIn(s.id)) { withContext(Dispatchers.IO) { McpOAuth.fresh(s.id) }; headers(s) } else h })')
# github device flow inside connect sheet
sub('Ui21.kt','''            if (spec != null) {
                Text("Connect with token"''','''            if (slug == "github") { GitHubDeviceCard(); Spacer(Modifier.height(6.dp)) }
            if (spec != null) {
                Text(if (slug == "github") "Or use a token instead" else "Connect with token"''')
# one-click section
sub('Extras.kt','''        val list = connectorCatalog
        val shown''','''        val oc = OneClick.list.filter { q.isBlank() || it.name.contains(q, true) || it.desc.contains(q, true) }
        if (oc.isNotEmpty()) {
            SectionLabel("One-click sign in")
            Text("Tap Connect, approve access on the service's own page, and you are back here connected. No keys to copy.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            Group {
                oc.forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                    val srv = OneClick.server(c); val on = srv != null && McpOAuth.signedIn(srv.id) && srv.tools.length() > 0
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LogoTile(c.slug, c.name, 42.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(c.name, color = p.text, fontSize = 16.sp)
                            Text(when { on -> "Connected, " + srv!!.tools.length() + " tools"; srv != null && srv.status.isNotBlank() -> srv.status; else -> c.desc }, color = if (on) p.green else p.muted, fontSize = 13.sp, maxLines = 1)
                        }
                        Text(if (on) "Disconnect" else "Connect", color = if (on) p.muted else p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(50)) else Modifier.background(p.text)).press {
                                if (on) OneClick.disconnect(c) else OneClick.connect(c)
                            }.padding(horizontal = 14.dp, vertical = 7.dp))
                    }
                }
            }
            SectionLabel("Connect with a token")
        }
        val list = connectorCatalog
        val shown''')
print('ok')
