import re
d='app/src/main/java/com/mazharansari/lumi/'
def rw(f,fn):
    s=open(d+f).read(); s=fn(s); open(d+f,'w').write(s)
# 1 popups opaque
def g(s):
    s=s.replace('fun glassMenuColor(card: Color): Color = if (glassOn()) card.copy(alpha = if (glassCapable) 0.82f else 0.9f) else card','fun glassMenuColor(card: Color): Color = card.copy(alpha = 1f)')
    s=s.replace('fun glassSheetColor(bg: Color): Color = if (glassOn()) bg.copy(alpha = 0.86f) else bg','fun glassSheetColor(bg: Color): Color = bg.copy(alpha = 1f)')
    return s
rw('Glass.kt',g)
# 5 payment removal
def o(s):
    return '\n'.join(l for l in s.split('\n') if not re.match(r'\s*OneSvc\("(stripe|paypal|square|plaid)"',l))
rw('McpOAuth23.kt',o)
def lg(s):
    return '\n'.join(l for l in s.split('\n') if not l.strip().startswith('"stripe" to L('))
rw('Logos.kt',lg)
def m(s):
    old='    fun load() { runCatching {'
    assert old in s
    new='''    private val removedHosts = listOf("stripe.com", "paypal.com", "squareup.com", "plaid.com")
    /** Drops connectors that were removed from the app (payment/finance) together with their stored credentials. */
    fun purge() { runCatching { val bad = servers.filter { s -> removedHosts.any { s.url.contains(it) } }
        if (bad.isNotEmpty()) { bad.forEach { b -> Vault.putRaw("sec_mcp_" + b.id, null); Vault.putRaw("sec_mcpoauth_" + b.id, null) }; servers.removeAll(bad); save() } } }
    fun load() { loadRaw(); purge() }
    fun loadRaw() { runCatching {'''
    return s.replace(old,new,1)
rw('Mcp22.kt',m)
# version
def b(s): return re.sub(r'versionCode = \d+','versionCode = 23',re.sub(r'versionName = "[^"]+"','versionName = "2.9.2"',s))
open('app/build.gradle.kts','w').write(b(open('app/build.gradle.kts').read()))
rw('Settings.kt',lambda s:s.replace('2.9.1','2.9.2'))
print('ok')
