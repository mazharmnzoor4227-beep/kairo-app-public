p='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/Pages22.kt'
s=open(p).read()
a='S.choice["keylabel:$id:$tag"] = renameLabel = id to tag; S.save(); tick++'
assert a in s
s=s.replace(a,'renameLabel = "$id:$tag"')
a='fun ProviderKeysSheet(id: String, onDismiss: () -> Unit) {\n'
assert a in s
i=s.index(a)+len(a)
s=s[:i]+'    var renameLabel by remember { mutableStateOf<String?>(null) }\n'+s[i:]
# dialog at end of function: insert before the sheet content? put right after state
s=s.replace('    var renameLabel by remember { mutableStateOf<String?>(null) }\n','    var renameLabel by remember { mutableStateOf<String?>(null) }\n    renameLabel?.let { key -> TextDialog("Key label", S.choice["keylabel:" + key] ?: "", { renameLabel = null }) { S.choice["keylabel:" + key] = it.trim(); S.save(); renameLabel = null; tick++ } }\n',1)
open(p,'w').write(s)
print('ok')
