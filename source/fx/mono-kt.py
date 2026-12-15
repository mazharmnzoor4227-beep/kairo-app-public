import re,glob,os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
n=0
for f in glob.glob('**/*.kt',recursive=True):
    L=open(f).read().split('\n'); ch=False
    for i,l in enumerate(L):
        solid = ('background(Coral)' in l) or ('containerColor = Coral' in l) or ('Coral' in l and 'Color.White' in l)
        if solid:
            for j in range(i, min(i+4, len(L))):
                if 'Color.White' in L[j] and 'Coral.copy' not in L[j]:
                    L[j]=L[j].replace('Color.White','MonoUi.on'); n+=1; ch=True
    if ch: open(f,'w').write('\n'.join(L))
print('white->on',n)
t=open('Theme.kt').read()
t=t.replace('val Coral: Color get() = Tok.accent','val Coral: Color get() = MonoUi.accent')
a=t.index('val DarkPal'); b=t.index('val LocalPal')
t=t[:a]+'''/* 2.7: black and white only. Danger and success are greys, not red and green. */
val DarkPal = Pal(true, Color(0xFF000000), Color(0xFF111111), Color(0xFF1C1C1C), Color(0xFFFFFFFF), Color(0xFF9A9A9A),
    Color(0xFF2A2A2A), Color(0xFF161616), Color(0xFF000000), Color(0xFFD9D9D9), Color(0xFFFFFFFF))
val LightPal = Pal(false, Color(0xFFFFFFFF), Color(0xFFF4F4F4), Color(0xFFE9E9E9), Color(0xFF000000), Color(0xFF666666),
    Color(0xFFE0E0E0), Color(0xFFF0F0F0), Color(0xFFFFFFFF), Color(0xFF2B2B2B), Color(0xFF000000))

'''+t[b:]
t=t.replace('val p = p0.copy(bg = Tok.bg(p0.dark, p0.bg), card = Tok.card(p0.dark, p0.card), bubble = Tok.bubble(p0.bubble), accent = Tok.accent)',
 'MonoUi.dark = p0.dark\n    val p = p0.copy(accent = MonoUi.accent)')
t=t.replace('onPrimary = Color.White','onPrimary = MonoUi.on')
open('Theme.kt','w').write(t)
print(t.count('MonoUi'))
