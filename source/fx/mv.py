p='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/Pages22.kt'
L=open(p).read().split('\n')
d=[l for l in L if l.startswith('    renameLabel?.let { key -> TextDialog')][0]
L.remove(d)
i=[k for k,l in enumerate(L) if l.startswith('    var tick by remember { mutableStateOf(0) }; var add')][0]
L.insert(i+1,d)
open(p,'w').write('\n'.join(L))
print('moved')
