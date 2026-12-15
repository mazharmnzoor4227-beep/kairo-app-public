import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Glass.kt').read()
i=s.index('/**\n * Motion tokens ported'); j=s.index('/** Liquid-glass is real')
s=s[:i]+'''/** Kairo's own spring tokens (2.8). */
object Motion {
    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 300f)   // land on a value, one small overshoot
    fun <T> soft(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 250f)     // panels, sheets, big moves
    fun <T> fade(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = 400f)    // opacity and small slides
    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 500f)     // icon pop on select
    fun <T> follow(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = 800f)  // held by the finger
    fun <T> lead(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.75f, stiffness = 600f)    // stretchy pill, leading edge
    fun <T> trail(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 200f)    // stretchy pill, trailing edge
}

'''+s[j:]
s=s.replace("like the pack's liquid-glass module (our own Compose port)","drawn in Compose")
open('Glass.kt','w').write(s)
print('ok')
