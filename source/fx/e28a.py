import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
def ed(f, pairs, must=True):
    s=open(f).read()
    for a,b in pairs:
        if a not in s:
            if must: raise SystemExit('MISSING in %s: %s'%(f,a[:100]))
            else: print('skip',f,a[:50]); continue
        s=s.replace(a,b,1)
    open(f,'w').write(s)
ed('Theme.kt',[('const val USER = "Mazhar"','const val USER = ""'),('const val EMAIL = "mazhar@example.com"','const val EMAIL = ""')])
ed('Data.kt',[('var fullName by mutableStateOf("Mazhar Ansari")','var fullName by mutableStateOf("")'),
 ('append("\\n\\nThe user\'s name is " + nickname + ". Today is "','append((if (nickname.isNotBlank()) "\\n\\nThe user\'s name is " + nickname + "." else "") + " Today is "'),
 ('        Provider("antigravity", "Antigravity", true, "https://antigravity.google/", listOf("gemini-3-pro", "gemini-3-flash"), "Ag"),\n',''),
])
ed('Engine.kt',[('c.setRequestProperty("HTTP-Referer", "https://github.com/mazharmnzoor4227-beep"); ','')])
for f,a,b in [('Engine.kt','"Hi " + S.nickname + ", this is how I sound."','(if (S.nickname.isBlank()) "Hi, this is how I sound." else "Hi " + S.nickname + ", this is how I sound.")'),
              ('Ui21.kt','"Hi " + S.nickname + ", this is how I sound in " + Brand.NAME + "."','(if (S.nickname.isBlank()) "Hi" else "Hi " + S.nickname) + ", this is how I sound in " + Brand.NAME + "."'),
              ('Settings.kt','Text(S.fullName, color = p.text, fontSize = 17.sp','Text(S.fullName.ifBlank { "Your profile" }, color = p.text, fontSize = 17.sp'),
              ('Settings.kt','Text(S.fullName, color = p.text, fontSize = 22.sp','Text(S.fullName.ifBlank { "Your profile" }, color = p.text, fontSize = 22.sp'),
              ('Settings.kt','"Shown in greetings as " + S.nickname','(if (S.nickname.isBlank()) "Add a name to be greeted by it" else "Shown in greetings as " + S.nickname)')]:
    ed(f,[(a,b)],must=False)
s=open('Mock.kt').read(); s=s.replace('"Hi DOLLAR{S.nickname}! What','(if (S.nickname.isBlank()) "Hi" else "Hi " + S.nickname) + "! What'.replace('DOLLAR','$'),1) if False else s
s=s.replace('"Hi '+'$'+'{S.nickname}! What', '(if (S.nickname.isBlank()) "Hi" else "Hi " + S.nickname) + "! What',1); open('Mock.kt','w').write(s)
ed('Extras.kt',[('"antigravity" to "google", ',''),('Tool("antigravity", "google", "Antigravity CLI", "1.0", "40 MB"), ','')],must=False)
print('ok')
