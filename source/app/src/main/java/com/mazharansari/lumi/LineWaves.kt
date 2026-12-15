package com.mazharansari.lumi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * First-run / setup background: native Compose Canvas port of the React Bits "Line Waves"
 * background (reactbits.dev/backgrounds/line-waves), replacing the old MetalForge frost WebView.
 *
 * Source of truth: the ORIGINAL component code from the React Bits shadcn registry
 * (https://reactbits.dev/r/LineWaves-TS-TW.json, LineWaves.tsx — a WebGL2 fragment shader),
 * read 2026-12-14. Licence: React Bits is MIT + Commons Clause (free to use in this app, not
 * to resell the component itself). Every number below is the original's default prop or a
 * constant lifted from its shader/engine, not an estimate:
 *
 *   color1=color2=color3=#ffffff, colorCycleSpeed=1 (palette is all-white, so cycling is a
 *   no-op), speed=0.3, lineCount=72, lineWidth=1.3, glow=0.6, brightness=1, highlight=1,
 *   highlightWidth=1, warpIntensity=1, warpScale=1, rotation=-33deg, edgeFade=0,
 *   enableMouseInteraction=true, mouseInfluence=2, clickRipple=true, intro=true, opacity=1.
 *
 * Shader maths ported 1:1 (field coords p = rotate((frag-0.5*res)/res.y, rotation), y up):
 *  - bend(p,t): q=p*2/warpScale; w=0.6*sin(q.x*0.55+t*0.4+0.6*sin(q.y*0.9-t*0.28))
 *    +0.21*sin(q.x*1.3-t*0.33+q.y*0.8+1.3)+0.12*sin(q.y*2.3+q.x*0.9-t*0.37+0.4);
 *    bend=w*warp*warpScale*0.46. Lines are contours p.y+bend = k/lineCount, solved here by
 *    fixed-point iteration (the shader evaluates per pixel; Canvas strokes the contour).
 *  - river() highlight band: drift=0.7*(0.18*sin(p.x*1.6-t*0.33+0.7)+0.1*sin(p.x*3.1+t*0.21)),
 *    centre=0.5*(0.2*sin(t*0.17)+0.08*sin(t*0.29+1.3)), width=0.13*highlightWidth, second
 *    fainter band offset +0.3 at 0.7 strength / 0.55 width; lit=max(river, fold*0.9)*shimmer,
 *    fold=smoothstep(1.3,2.2,|grad(p.y+bend)|), shimmer from the shader's value noise,
 *    light=0.07+0.93*lit (highlight=1), boosted toward 1 by mouse lens (x0.9) / ripple (x0.6).
 *  - Per-line thread=0.55+0.45*(0.55+0.45*hash(k,7.3)); core width=1.3*(1+1.5*lit) px dark,
 *    1.3*(1+0.6*lit) light; dark alpha=min(1,(cover+halo)*thread*light) with cover=1 on the
 *    centreline and halo=glow at centre decaying exp(-dist/2.2px) — drawn as a soft wide
 *    under-stroke; light alpha=(1+0.35*glow)*thread*light*0.78, ink=vec3(0.08) grey.
 *  - Mouse lens: p.y -= (p.y-mouse.y)*exp(-|p-mouse|^2/0.2^2)*presence*mouseInfluence*0.16,
 *    follow 1-exp(-dt*10), presence 1-exp(-dt*5). On a phone presence = finger down (the web
 *    original tracks hover); touches are never consumed, sheet/buttons above keep their input.
 *  - Click ripple (max 4, FIFO): ring x=(dist-age*0.6)/0.08, fade=exp(-age*1.3)*
 *    smoothstep(0,0.12,age), p.y -= x*exp(-x^2)*0.07*fade, life 2.6s.
 *  - Intro: reveal 0->1 over 1.8s, eased=1-(1-reveal)^3, sweep across p.x with a 0.6-wide
 *    smoothstep front, warp scaled by 0.25+0.75*eased.
 *  - Clock: time += dt*speed*2.5 (=0.75/s), starting at a random offset in [0,60) like the
 *    original; prefers-reduced-motion runs it at 0.25x with no mouse/ripple and no intro —
 *    mapped to the app's Customize animation setting (Reduced = that, Off = frozen frame).
 *
 * App adaptations (only these): monochrome theme colours (white on near-black / 0.08-grey ink
 * on white, per the shader's own lightMode branch), the page gradient behind the transparent
 * canvas, 30fps cap + pause while not resumed (heat), and segment alpha/width quantised into
 * bucket paths so a frame is ~70 stroke draws instead of thousands of segment draws.
 */
private class LineWavesState {
    var time = Random.nextFloat() * 60f   // shader clock; original starts at Math.random()*60
    var reveal = 0f                       // intro 0..1 (1.8s), eased at draw time
    var w = 1f; var h = 1f                // canvas px, for pointer -> field conversion
    var pressed = false
    var pointerX = 0f; var pointerY = 0f  // finger, field coords (unrotated, y up, /height)
    var lensX = 0f; var lensY = 0f        // smoothed lens centre, field coords
    var lensReady = false
    var presence = 0f                     // 0..1, eases 1-exp(-dt*5)
    // Click ripples (ring buffer, MAX_RIPPLES=4): centre in field coords + age in seconds.
    val rippleX = FloatArray(4)
    val rippleY = FloatArray(4)
    val rippleAge = FloatArray(4) { 99f }
    var rippleNext = 0
    fun ripple(x: Float, y: Float) {
        rippleX[rippleNext] = x; rippleY[rippleNext] = y; rippleAge[rippleNext] = 0f
        rippleNext = (rippleNext + 1) % rippleX.size
    }
}

// GLSL hash/noise/smoothstep, transcribed from the original fragment shader.
private fun lwHash(x: Float, y: Float): Float {
    var px = (x * 123.34f) % 1f; var py = (y * 456.21f) % 1f
    if (px < 0f) px += 1f; if (py < 0f) py += 1f
    val d = px * (px + 45.32f) + py * (py + 45.32f)
    px += d; py += d
    val v = (px * py) % 1f
    return if (v < 0f) v + 1f else v
}

private fun lwNoise(x: Float, y: Float): Float {
    val ix = floor(x); val iy = floor(y)
    val fx = x - ix; val fy = y - iy
    val wx = fx * fx * fx * (fx * (fx * 6f - 15f) + 10f)
    val wy = fy * fy * fy * (fy * (fy * 6f - 15f) + 10f)
    val a = lwHash(ix, iy); val b = lwHash(ix + 1f, iy)
    val c = lwHash(ix, iy + 1f); val d = lwHash(ix + 1f, iy + 1f)
    return (a + (b - a) * wx) + ((c + (d - c) * wx) - (a + (b - a) * wx)) * wy
}

private fun lwSmoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f) // shader's smootherstep
}

/** bend() from the shader plus its gradient (for the fold term), warpScale=1.
 *  Writes [value, d/dx, d/dy] into [out]; value already includes the 0.46 factor. */
private fun lwBend(px: Float, py: Float, t: Float, out: FloatArray) {
    val qx = px * 2f; val qy = py * 2f
    val inner = qy * 0.9f - t * 0.28f
    val a = qx * 0.55f + t * 0.4f + 0.6f * sin(inner)
    val c = qx * 1.3f - t * 0.33f + qy * 0.8f + 1.3f
    val d = qy * 2.3f + qx * 0.9f - t * 0.37f + 0.4f
    out[0] = (0.6f * sin(a) + 0.21f * sin(c) + 0.12f * sin(d)) * 0.46f
    out[1] = (0.6f * cos(a) * 0.55f * 2f + 0.21f * cos(c) * 1.3f * 2f +
        0.12f * cos(d) * 0.9f * 2f) * 0.46f
    out[2] = (0.6f * cos(a) * 0.6f * cos(inner) * 0.9f * 2f + 0.21f * cos(c) * 0.8f * 2f +
        0.12f * cos(d) * 2.3f * 2f) * 0.46f
}

@Composable
fun LineWavesBackground(modifier: Modifier = Modifier) {
    val dark = pal.dark
    val anim = Tok.anim
    val st = remember { LineWavesState() }
    // Segment buckets: core = 16 alpha levels x 4 width levels, glow = 16 alpha levels.
    val corePaths = remember { Array(64) { Path() } }
    val glowPaths = remember { Array(16) { Path() } }
    var tick by remember { mutableFloatStateOf(0f) }
    val resumed = rememberResumed()
    LaunchedEffect(resumed, anim) {
        if (!resumed) return@LaunchedEffect
        if (anim != "Normal") st.reveal = 1f // original: reduced motion skips the intro
        var last = withFrameNanos { it }; var drawn = 0L
        while (true) withFrameNanos { ns ->
            val dt = ((ns - last) / 1e9f).coerceIn(0f, 0.05f); last = ns
            if (ns - drawn >= 33_000_000L) { // 30fps cap, same heat rule as the orbs/avatars
                drawn = ns
                // time += dt*speed*2.5, speed=0.3; reduced motion x0.25, app Off = frozen.
                st.time += dt * 0.75f * when (anim) { "Reduced" -> 0.25f; "Off" -> 0f; else -> 1f }
                if (st.reveal < 1f) st.reveal = min(1f, st.reveal + dt / 1.8f)
                val tracking = st.pressed && anim == "Normal"
                if (tracking) {
                    if (!st.lensReady) { st.lensX = st.pointerX; st.lensY = st.pointerY; st.lensReady = true }
                    val follow = 1f - exp(-dt * 10f)
                    st.lensX += (st.pointerX - st.lensX) * follow
                    st.lensY += (st.pointerY - st.lensY) * follow
                }
                st.presence += ((if (tracking) 1f else 0f) - st.presence) * (1f - exp(-dt * 5f))
                if (st.presence < 0.002f && !tracking) { st.presence = 0f; st.lensReady = false }
                for (r in st.rippleAge.indices) if (st.rippleAge[r] <= 2.6f) st.rippleAge[r] += dt
                tick += dt
            }
        }
    }
    val bgBrush = remember(dark) {
        if (dark) Brush.verticalGradient(listOf(Color(0xFF0B0B0B), Color(0xFF000000)))
        else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF1F1F1)))
    }
    // Dark: tint #ffffff. Light: the shader's lightMode ink, vec3(0.08) for a white tint.
    val lineColor = if (dark) Color.White else Color(0xFF141414)
    Canvas(modifier.fillMaxSize()
        .onSizeChanged { st.w = it.width.toFloat(); st.h = it.height.toFloat() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull() ?: continue
                    // toField(): [(x - w/2)/h, (h/2 - y)/h]
                    val fx = (ch.position.x - st.w / 2f) / st.h
                    val fy = (st.h / 2f - ch.position.y) / st.h
                    when (e.type) {
                        PointerEventType.Press -> {
                            st.pointerX = fx; st.pointerY = fy; st.pressed = true
                            if (Tok.anim == "Normal") st.ripple(fx, fy) // clickRipple=true
                        }
                        PointerEventType.Move -> if (ch.pressed) { st.pointerX = fx; st.pointerY = fy }
                        PointerEventType.Release -> st.pressed = false
                        else -> {}
                    }
                    // Deliberately not consumed: this is only a background.
                }
            }
        }) {
        tick // redraw trigger; all real state lives in st so pauses never jump
        drawRect(bgBrush)
        val w = size.width; val h = size.height; val cx = w / 2f; val cy = h / 2f
        val t = st.time
        val rot = (-33f * PI / 180f).toFloat()          // rotation=-33
        val cosR = cos(rot); val sinR = sin(rot)
        val aspect = w / h
        val span = 0.5f * sqrt(aspect * aspect + 1f)
        val eased = 1f - (1f - st.reveal) * (1f - st.reveal) * (1f - st.reveal)
        val sweep = -span + (2f * span + 0.6f) * eased
        val warpF = 0.25f + 0.75f * eased               // uWarp = warpIntensity * this
        // Mouse lens centre, rotated into field coords; strength presence*influence*0.16.
        val mouseX = cosR * st.lensX - sinR * st.lensY
        val mouseY = sinR * st.lensX + cosR * st.lensY
        val lensStrength = st.presence * 2f * 0.16f
        val bend = FloatArray(3)
        val margin = 10.dp.toPx()
        val step = 28.dp.toPx() / h                     // sample step in field units
        val cols = (2f * span / step).toInt() + 1
        // Lines k/72 whose contour can reach the screen (|bend| <= 0.93*0.46 = 0.43).
        val vHalf = (w * abs(sinR) + h * cosR) / 2f / h
        val kMin = ceil((-vHalf - 0.44f) * 72f).toInt()
        val kMax = floor((vHalf + 0.44f) * 72f).toInt()
        for (p in corePaths) p.reset()
        for (p in glowPaths) p.reset()
        for (k in kMin..kMax) {
            val yBase = k / 72f                          // lineCount=72
            val thread = 0.55f + 0.45f * (0.55f + 0.45f * lwHash(k.toFloat(), 7.3f))
            var prevX = 0f; var prevY = 0f; var prevA = 0f; var prevG = 0f; var prevLit = 0f
            for (j in 0 until cols) {
                val px = -span + j * step
                // Contour solve: py + bend(px,py)*warpF = yBase (fixed point, |dbend/dy|<0.71).
                var py = yBase
                lwBend(px, py, t, bend); py = yBase - bend[0] * warpF
                lwBend(px, py, t, bend); py = yBase - bend[0] * warpF
                lwBend(px, py, t, bend)
                val yBent = py + bend[0] * warpF
                // river() highlight band + fold + shimmer -> lit -> light.
                val drift = 0.7f * (0.18f * sin(px * 1.6f - t * 0.33f + 0.7f) +
                    0.1f * sin(px * 3.1f + t * 0.21f))
                val centre = 0.5f * (0.2f * sin(t * 0.17f) + 0.08f * sin(t * 0.29f + 1.3f))
                val near = (yBent - centre - drift) / 0.13f
                val far = (yBent + 0.22f * sin(t * 0.13f + 2f) - drift * 0.6f + 0.3f) / (0.13f * 0.55f)
                val river = maxOf(exp(-near * near), exp(-far * far) * 0.7f)
                val grad = hypot(bend[1] * warpF, 1f + bend[2] * warpF)
                val fold = lwSmoothstep(1.3f, 2.2f, grad)
                val shimmer = 0.5f + 0.5f * lwSmoothstep(0.15f, 0.85f,
                    lwNoise(yBent * 1.6f + t * 0.07f, px * 0.55f - t * 0.22f))
                val lit = maxOf(river, fold * 0.9f) * shimmer
                var light = 0.07f + 0.93f * lit
                // Mouse lens + click ripples displace py and boost light.
                var dispY = 0f; var ring = 0f
                val toMx = px - mouseX; val toMy = py - mouseY
                val lens = if (lensStrength > 0.0001f)
                    exp(-(toMx * toMx + toMy * toMy) / 0.04f) else 0f // radius uMouse.w=0.2
                if (lens > 0.001f) dispY -= toMy * lens * lensStrength
                for (r in st.rippleAge.indices) {
                    val age = st.rippleAge[r]
                    if (age > 2.6f) continue
                    val rx = cosR * st.rippleX[r] - sinR * st.rippleY[r]
                    val ry = sinR * st.rippleX[r] + cosR * st.rippleY[r]
                    val x = (hypot(px - rx, py - ry) - age * 0.6f) / 0.08f
                    if (abs(x) < 3f) {
                        val fade = exp(-age * 1.3f) * lwSmoothstep(0f, 0.12f, age)
                        val bump = exp(-x * x)
                        dispY -= x * bump * 0.07f * fade
                        ring += bump * fade
                    }
                }
                light += (1f - light) * min(
                    (if (lensStrength > 0.0001f) lens * 0.9f else 0f) + ring * 0.6f, 1f)
                val revealF = 1f - lwSmoothstep(sweep - 0.6f, sweep, px)
                // Centreline alpha: dark min(1,(1+glow)*thread*light), light x0.78 form.
                val alpha = (if (dark) min(1f, 1.6f * thread * light)
                    else min(1f, (1f + 0.35f * 0.6f) * thread * light * 0.78f)) * revealF
                // Halo under-stroke approximating exp(-dist/2.2px)*glow (x0.35 in light mode).
                val glowA = (if (dark) 0.30f else 0.30f * 0.35f * 0.78f) * thread * light * revealF
                // Field -> screen: inverse rotation, y flip.
                val fy = py + dispY
                val sx = cx + (cosR * px + sinR * fy) * h
                val sy = cy - (-sinR * px + cosR * fy) * h
                if (j > 0) {
                    val a = (alpha + prevA) / 2f; val g = (glowA + prevG) / 2f
                    val l = (lit + prevLit) / 2f
                    val onScreen = !(prevX < -margin && sx < -margin || prevX > w + margin && sx > w + margin ||
                        prevY < -margin && sy < -margin || prevY > h + margin && sy > h + margin)
                    if (onScreen && a > 0.004f) {
                        val aBucket = ceil(a * 15f).toInt().coerceIn(1, 15)
                        val wBucket = (l * 3f + 0.5f).toInt().coerceIn(0, 3)
                        val path = corePaths[aBucket * 4 + wBucket]
                        path.moveTo(prevX, prevY); path.lineTo(sx, sy)
                        if (g > 0.004f) {
                            val gBucket = ceil(g * 15f).toInt().coerceIn(1, 15)
                            val gp = glowPaths[gBucket]
                            gp.moveTo(prevX, prevY); gp.lineTo(sx, sy)
                        }
                    }
                }
                prevX = sx; prevY = sy; prevA = alpha; prevG = glowA; prevLit = lit
            }
        }
        // Glow first (soft wide stroke), then cores at lineWidth=1.3 scaled by lit.
        val glowStroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
        for (b in 1..15) drawPath(glowPaths[b],
            lineColor.copy(alpha = b / 15f), style = glowStroke)
        val widthFactor = if (dark) 1.5f else 0.6f
        for (aBucket in 1..15) for (wBucket in 0..3) {
            val widthDp = 1.3f * (1f + widthFactor * (wBucket / 3f))
            drawPath(corePaths[aBucket * 4 + wBucket],
                lineColor.copy(alpha = aBucket / 15f),
                style = Stroke(width = widthDp.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}
