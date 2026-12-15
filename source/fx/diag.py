B='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
p=B+'Core28.kt'; s=open(p).read()
old='''        append("Voice keys: "'''
new='''        append(runCatching { "Call keys seen: " + CallRoute.seen() + "; call route: " + CallRoute.pick() }.getOrDefault("Call keys: ?") + "\\n")
        append("Selected chat model: " + S.model.ifBlank { "Auto" } + "\\n")
        append("Voice keys: "'''
assert old in s; s=s.replace(old,new,1); open(p,'w').write(s); print('ok')
