d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
s=open(d+'Brain28.kt').read()
bad='b.instr.trim() + "\n") + "- "'
assert bad in s
s=s.replace(bad,'b.instr.trim() + "\\n") + "- "')
open(d+'Brain28.kt','w').write(s); print('ok')
