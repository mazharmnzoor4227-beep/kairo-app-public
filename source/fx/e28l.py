p='/workspace/lumi/app/src/main/assets/yachiyo/avatar.js'
s=open(p).read()
def rep(a,b):
    global s
    assert a in s, a[:60]
    s=s.replace(a,b,1)
rep("      im._yp = p\n","""      // 2.8: drag to make her look at your finger; eases back when you let go.
      follow.w += ((follow.on ? 1 : 0) - follow.w) * 0.08
      if (follow.w > 0.001) { addP('ParamAngleX', follow.x * 28 * follow.w); addP('ParamAngleY', -follow.y * 22 * follow.w); addP('ParamAngleZ', -follow.x * 6 * follow.w)
        addP('ParamBodyInput_BodyX', follow.x * 6 * follow.w); addP('ParamBodyInput_BodyZ', follow.x * 3 * follow.w) }
      im._yp = p
""")
rep("      setP('ParamEyeBallX', gaze.x); setP('ParamEyeBallY', gaze.y)","      setP('ParamEyeBallX', gaze.x * (1 - follow.w) + follow.x * follow.w); setP('ParamEyeBallY', gaze.y * (1 - follow.w) - follow.y * follow.w)")
rep("  var pts = {}, pinch0 = 0, zoom0 = 1, downAt = 0, downX = 0, downY = 0","""  var pts = {}, pinch0 = 0, zoom0 = 1, downAt = 0, downX = 0, downY = 0
  function aim(e) { follow.x = clamp((e.clientX - window.innerWidth / 2) / (window.innerWidth / 2), -1, 1); follow.y = clamp((e.clientY - window.innerHeight * 0.32) / (window.innerHeight / 2), -1, 1) }""")
rep("canvas.addEventListener('pointerdown', function (e) { pts[e.pointerId] = e; downAt = performance.now(); downX = e.clientX; downY = e.clientY","canvas.addEventListener('pointerdown', function (e) { pts[e.pointerId] = e; downAt = performance.now(); downX = e.clientX; downY = e.clientY; if (MODE !== 'bust') { aim(e); follow.on = true }")
rep("canvas.addEventListener('pointermove', function (e) { if (!pts[e.pointerId]) return; pts[e.pointerId] = e","canvas.addEventListener('pointermove', function (e) { if (!pts[e.pointerId]) return; pts[e.pointerId] = e; if (Object.keys(pts).length === 1 && MODE !== 'bust') { aim(e); follow.on = true }")
rep("    delete pts[e.pointerId]\n","    delete pts[e.pointerId]\n    if (Object.keys(pts).length === 0) follow.on = false\n")
rep("  function clamp(v, a, b)","  var follow = { on: false, x: 0, y: 0, w: 0 }\n  function clamp(v, a, b)")
open(p,'w').write(s); print('ok')
