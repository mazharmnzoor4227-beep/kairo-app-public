d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
s=open(d+'Agent26.kt').read()
a=s.index('/** One row of the activity timeline'); b=s.index('fun dur26')
s=s[:a]+s[b:]
a=s.index('@Composable\nfun ActivityTimeline(m: Msg)'); b=s.index('/** Compact project card under the reply')
s=s[:a]+s[b:]
old=r'''        return clean(body).replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n").take(9000)'''
assert old in s, 'old'
new=r'''        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { clean(it) }?.replace(Regex("\\s+"), " ")?.take(140).orEmpty()
        return (if (title.isNotBlank()) "Title: " + title + "\n" else "") + clean(body).replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n").take(9000)'''
s=s.replace(old,new)
open(d+'Agent26.kt','w').write(s)
t=open(d+'Agent22.kt').read()
assert 'args.toString().take(4000)' in t
t=t.replace('args.toString().take(4000)','args.toString().take(60000)')
open(d+'Agent22.kt','w').write(t)
print('ok')
