B='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
p=B+'Voice.kt'; s=open(p).read()
old_start=s.index('        if (!staticOnly) androidx.compose.ui.viewinterop.AndroidView(factory = { c -> AvatarView(c, "call", outfit)')
old_end=s.index('\n', old_start)
new='''        // 2.8.1: one AvatarView per call, remembered, so recomposition never recreates or destroys the Live2D model.
        val actx = LocalContext.current
        val holder = remember { arrayOfNulls<AvatarView>(1) }
        DisposableEffect(Unit) { onDispose { holder[0]?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v); v.destroy() }; holder[0] = null } }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner, avatar) {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> avatar?.let { it.onResume(); it.resumeTimers(); it.paused(false); it.relayout() }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> avatar?.paused(true)
                else -> {} } }
            owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
        }
        if (!staticOnly) androidx.compose.ui.viewinterop.AndroidView(factory = { c -> holder[0] ?: AvatarView(c, "call", outfit) { t, _ -> if (t == "ready") readyTick++ }.also { v -> holder[0] = v; v.onProblem = { e -> avatarErr = e }; avatarErr = v.problem; avatar = v } },
            modifier = Modifier.fillMaxSize(), update = { it.relayout() })'''
s=s[:old_start]+new+s[old_end:]
s=s.replace('if (staticOnly) { avatar = null; avatarErr = null }','if (staticOnly) { avatarErr = null } else { avatar = holder[0] }',1)
open(p,'w').write(s)

p=B+'yachiyo/AvatarView.kt'; s=open(p).read()
old='''    fun paused(p: Boolean) = js("Yachiyo.paused(" + p + ")")'''
new='''    fun paused(p: Boolean) = js("Yachiyo.paused(" + p + ")")
    /** 2.8.1: ask the page to lay the model out again (after resize, resume or re-attach). */
    fun relayout() { evaluateJavascript("window.Yachiyo&&Yachiyo.relayout&&Yachiyo.relayout()", null) }
    private var reloads = 0
    /** 2.8.1: the Live2D renderer stopped or lost its WebGL context: show the static Yachiyo meanwhile and reload the model (up to 3 times). */
    private fun recover(why: String) {
        CallLog.add("avatar recover: " + why)
        main.post {
            drawn = false
            if (reloads < 3) { reloads++; ready = false; problem = null
                main.postDelayed({ runCatching { reload() } }, 400L * reloads) }
            else if (problem == null) { problem = why; onProblem?.invoke(why) }
        }
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); if (w > 1 && h > 1) main.postDelayed({ relayout() }, 60) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); onResume(); resumeTimers(); main.postDelayed({ relayout(); paused(false) }, 80) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == View.VISIBLE) { onResume(); resumeTimers(); paused(false); main.postDelayed({ relayout() }, 80) } }'''
assert old in s; s=s.replace(old,new,1)
s=s.replace('''fail("The avatar renderer stopped (low memory?)"); return true''','''recover("The avatar renderer stopped (low memory?)"); return true''',1)
old='''if (type == "error") fail("Avatar error: " + (data ?: "unknown"))'''
new='''if (type == "error" && (data ?: "").contains("context lost")) recover("WebGL context lost")
                else if (type == "error") fail("Avatar error: " + (data ?: "unknown"))'''
assert old in s; s=s.replace(old,new,1)
open(p,'w').write(s)

p='/workspace/lumi/app/src/main/assets/yachiyo/avatar.js'; s=open(p).read()
old='''  function layout() {
    if (!model) return
    var w = app.renderer.screen.width, h = app.renderer.screen.height'''
new='''  function layout() {
    if (!model) return
    var w = app.renderer.screen.width, h = app.renderer.screen.height
    // 2.8.1: a zero-size layout (view detached, resizing, paused) would scale the model to nothing; keep the last good layout.
    if (!(w > 1 && h > 1)) return
    if (window.innerWidth > 1 && window.innerHeight > 1 && (Math.abs(w - window.innerWidth) > 2 || Math.abs(h - window.innerHeight) > 2)) {
      try { app.renderer.resize(window.innerWidth, window.innerHeight) } catch (e) {}
      w = app.renderer.screen.width; h = app.renderer.screen.height; if (!(w > 1 && h > 1)) return
    }'''
assert old in s; s=s.replace(old,new,1)
old='''    paused: function (p) { if (p) app.ticker.stop(); else app.ticker.start() },'''
new='''    paused: function (p) { if (p) app.ticker.stop(); else { app.ticker.start(); layout() } },
    relayout: function () { try { if (window.innerWidth > 1 && window.innerHeight > 1) app.renderer.resize(window.innerWidth, window.innerHeight) } catch (e) {}; layout(); if (!app.ticker.started) app.ticker.start() },'''
assert old in s; s=s.replace(old,new,1)
old='''canvas.addEventListener('webglcontextlost', function () { emit('error', 'WebGL context lost') })'''
new='''canvas.addEventListener('webglcontextlost', function (e) { try { e.preventDefault() } catch (x) {}; emit('error', 'WebGL context lost') })
  document.addEventListener('visibilitychange', function () { if (!document.hidden && window.Yachiyo) Yachiyo.relayout() })'''
assert old in s; s=s.replace(old,new,1)
open(p,'w').write(s)
print('ok')
