import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
m=open('Main.kt').read()
m=m.replace('// stretchy tab pill (motion kit tab-pill idea): the edge facing the move leads, the other trails','// stretchy tab pill: the edge facing the move leads, the other trails')
open('Main.kt','w').write(m)
c=open('Chat.kt').read()
def rep(a,b):
    global c
    assert a in c, a[:50]
    c=c.replace(a,b)
rep(''' * Send button ported from the motion kit's Prompt Box: one morph value M (spring 520/30) turns the arrow into a stop''',''' * Send button: one morph value M (Kairo spring) turns the arrow into a stop''')
rep('spring(0.658f, 520f), label = "m")','spring(0.7f, 500f), label = "m")')
rep('''/** Streaming reply (idea from the motion kit's Streaming Reply): each new word fades/sharpens in over ~260 ms. */
/** Word reveal ported from the motion kit's Streaming Reply: every word runs its own spring (stiffness 340, damping 26,
 *  i.e. zeta 0.705) driving opacity''','''/** Streaming reply: each new word fades and sharpens in. Every word runs its own critically-near spring (omega 17, zeta 0.75)
 *  driving opacity''')
rep('val w = 18.439f; val z = 0.705f; val wd = w * 0.7092f','val w = 17f; val z = 0.75f; val wd = w * 0.6614f')
open('Chat.kt','w').write(c)
for f in ['Polish.kt','Cards.kt']:
    s=open(f).read()
    s=s.replace('(the pack lists the package but ships no source)','').replace('GitHub-dark palette from the pack','GitHub-dark palette')
    open(f,'w').write(s)
print('ok')
