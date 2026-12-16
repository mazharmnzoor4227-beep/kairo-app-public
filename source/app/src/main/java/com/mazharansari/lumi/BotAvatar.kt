package com.mazharansari.lumi

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

enum class BotState { DEFAULT, WORKING, SLEEPING }

/** Default avatar used for the main assistant (hexagon, coral). */
const val LUMI_AVATAR = 4

/** Blink / gaze-dart scheduler translated from the bot-avatars dist (blink 0.17 s, 22% double blink, next in 2.2-4.8 s; darts ±4/±2 every 1.2-3.8 s). */
private class EyeBrain(seed: Int) {
    private val rnd = java.util.Random(seed.toLong())
    private var last = -1f; private var blinkAt = 0f; private var blinkP = -1f; private var again = false
    private var dartAt = 0f; private var tx = 0f; private var ty = 0f
    var gx = 0f; var gy = 0f; var blink = 0f
    fun update(t: Float) {
        if (last < 0f || t < last) { last = t; blinkAt = t + 1f + rnd.nextFloat() * 3f; dartAt = t + 1f + rnd.nextFloat() * 2f; return }
        val dt = (t - last).coerceAtMost(0.1f); if (dt <= 0f) return; last = t
        if (t >= blinkAt && blinkP < 0f) { blinkP = 0f; again = !again && rnd.nextFloat() < 0.22f; blinkAt = t + if (again) 0.28f else 2.2f + rnd.nextFloat() * 2.6f }
        if (blinkP >= 0f) { blinkP += dt / 0.17f; if (blinkP >= 1f) blinkP = -1f }
        blink = if (blinkP >= 0f) sin(PI.toFloat() * blinkP) else 0f
        if (t >= dartAt) { tx = (rnd.nextFloat() * 2f - 1f) * 4f; ty = (rnd.nextFloat() * 2f - 1f) * 2f; dartAt = t + 1.2f + rnd.nextFloat() * 2.6f }
        val k = (dt / 0.06f).coerceAtMost(1f); gx += (tx - gx) * k; gy += (ty - gy) * k
    }
}

private class Pose(val hop: Float, val turnY: Float, val tilt: Float, val sx: Float, val sy: Float, val look: Float, val idle: Float)

private fun pose(s: Float, work: Float, sleep: Float): Pose {
    val idle = (1f - work) * (1f - sleep)
    val look = sin(s * 0.9f) * 0.6f + sin(s * 0.37f) * 0.4f
    val ic = s % 9f
    val idleHop = if (ic > 8.2f) sin(((ic - 8.2f) / 0.8f) * PI.toFloat()) else 0f
    val idleTurn = if (ic > 8.2f) (ic - 8.2f) / 0.8f * 360f else 0f
    val hopT = s / 0.5f; val hopN = floor(hopT); val hp = hopT - hopN
    val hop = sin(hp * PI.toFloat())
    val spin = if (hopN.toInt() % 3 == 2) hp * 360f else 0f
    val land = (1f - (abs(hp - 0.5f) * 2f)).coerceIn(0f, 1f)
    val squash = if (hp < 0.12f || hp > 0.88f) 0.9f else 1f + 0.04f * land
    val breath = sin(s * 2f * PI.toFloat() / 3.2f)
    val h = hop * 12f * work + idleHop * 8f * idle
    val sy = (1f + (squash - 1f) * work) * (1f + breath * 0.03f * sleep)
    val sx = (1f + (1f - squash) * 0.8f * work) * (1f + breath * 0.025f * sleep)
    return Pose(h, spin * work + idleTurn * idle, look * 4f * idle - sleep * 6f, sx, sy, look, idle)
}

private fun Color.shade(k: Float) = if (k >= 0f) lerp(this, Color.White, k) else lerp(this, Color(0xFF0E0E14), -k)

/**
 * Animated bot avatar, rendered with depth: gradient body, ambient occlusion, soft key light + specular,
 * rim light, bounce light, glossy eyes with inner shadow and catch-lights, a contact shadow that shrinks on hops,
 * and true perspective turns (graphicsLayer rotationY + cameraDistance). Shapes/colours/faces from the MIT
 * bot-avatars package (see BotShapes). All motion is read in the draw/layer phase only (no recomposition per frame).
 */
@Composable
fun BotAvatar(i: Int, size: Dp = 48.dp, state: BotState = BotState.DEFAULT, mouth: Boolean = false, modifier: Modifier = Modifier, animate: Boolean = true, bot: Bot? = null) {
    // visi avatars everywhere (PDF workstream 9); the old vector code below is unreachable.
    if (true) { VisiAvatar(bot?.let { visiFigureForBot(it) } ?: visiFigureForIndex(i), bot?.let { visiMoodForBot(it) } ?: "warm", bot?.let { visiFormForBot(it) } ?: "figure", if (state == BotState.WORKING) "work" else "idle", size, modifier, animate, framing = if (size <= 36.dp) "face" else "bust", staggerSeed = i * 0.75f); return }
    val t = BotShapes.all[i.mod(BotShapes.all.size)]
    val body = remember(t.id) { PathParser().parsePathString(t.body).toPath() }
    val extra = remember(t.id) { if (t.extra.isEmpty()) null else PathParser().parsePathString(t.extra).toPath() }
    val base = Color(t.color)
    val light = base.shade(0.38f); val mid = base; val dark = base.shade(-0.42f)
    val inf = rememberInfiniteTransition(label = "bot")
    val clock = inf.animateFloat(0f, 600f, infiniteRepeatable(tween(600_000, easing = LinearEasing)), label = "clk")
    val work by animateFloatAsState(if (state == BotState.WORKING) 1f else 0f, tween(450), label = "w")
    val sleep by animateFloatAsState(if (state == BotState.SLEEPING) 1f else 0f, tween(450), label = "s")
    val seed = (t.id.hashCode() and 0xff) / 255f * 7f
    val brain = remember(t.id) { EyeBrain(t.id.hashCode() * 31 + i) }
    Box(modifier.size(size)) {
        // contact shadow (ambient occlusion on the floor), stays flat while the body turns
        Canvas(Modifier.matchParentSize()) {
            val p = pose(clock.value + seed, work, sleep); val u = this.size.minDimension / 100f
            val k = 1f - (p.hop / 14f).coerceIn(0f, 0.6f)
            val w = 58f * u * k; val h = 9f * u * k
            drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.32f * k), Color.Transparent), Offset(50f * u, 95f * u), w / 2f), Offset(50f * u - w / 2f, 95f * u - h / 2f), Size(w, h))
        }
        Canvas(Modifier.matchParentSize().graphicsLayer {
            val p = pose(clock.value + seed, work, sleep)
            rotationY = p.turnY; cameraDistance = 6f * density
        }) {
            val p = pose(clock.value + seed, work, sleep)
            val u = this.size.minDimension / 100f
            val front = cos(p.turnY * PI.toFloat() / 180f)
            withTransform({
                translate(0f, -p.hop * u + sleep * 6f * u)
                rotate(p.tilt, Offset(50f * u, 60f * u))
                scale(p.sx, p.sy, Offset(50f * u, 92f * u))
                scale(u, u, Offset.Zero)
            }) {
                extra?.let { drawPath(it, Brush.linearGradient(listOf(mid.shade(0.1f), dark), Offset(40f, 0f), Offset(60f, 40f))) }
                // body: vertical-diagonal gradient = form shading
                drawPath(body, Brush.linearGradient(listOf(light, mid, dark), Offset(28f, 8f), Offset(72f, 100f)))
                clipPath(body) {
                    // ambient occlusion toward the silhouette
                    drawCircle(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.34f), center = Offset(46f, 44f), radius = 60f), 90f, Offset(50f, 50f))
                    // bounce light from the floor
                    drawCircle(Brush.radialGradient(listOf(light.copy(alpha = 0.35f), Color.Transparent), Offset(54f, 104f), 34f), 40f, Offset(54f, 104f))
                    // broad key light
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.5f), Color.Transparent), Offset(36f, 28f), 32f), 40f, Offset(36f, 28f))
                    // rim light along the lower right edge (stroke clipped to the inside)
                    drawPath(body, Brush.linearGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.White.copy(alpha = 0.55f), start = Offset(20f, 20f), end = Offset(85f, 95f)), style = Stroke(7f))
                    // soft specular hotspot
                    drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0f)), Offset(33f, 22f), 9f), Offset(24f, 16f), Size(18f, 12f))
                }
                if (front > 0.05f) {
                    val fa = ((front - 0.05f) / 0.35f).coerceIn(0f, 1f)
                    val fs = t.faceScale
                    brain.update(clock.value)
                    val fx = t.faceX + p.look * 5f * p.idle + brain.gx * (1f - sleep); val fy = t.faceY + brain.gy * (1f - sleep)
                    val eyeDx = 11f * fs; val ew = 7.4f * fs; val eh = 10.8f * fs
                    val blink = brain.blink
                    val open = (1f - blink) * (1f - sleep)
                    for (dx in listOf(-eyeDx, eyeDx)) {
                        val cx = fx + dx
                        // inner shadow socket
                        drawOval(dark.copy(alpha = 0.45f * fa), Offset(cx - ew * 0.68f, fy - eh * 0.58f), Size(ew * 1.36f, eh * 1.2f))
                        if (open > 0.08f) {
                            val h = eh * open * (1f + 0.15f * work)
                            drawOval(Brush.radialGradient(listOf(Color(0xFF3A3A46), Color(0xFF07070B)), Offset(cx - ew * 0.15f, fy - h * 0.2f), ew), Offset(cx - ew / 2f, fy - h / 2f), Size(ew, h), alpha = fa)
                            drawCircle(Color.White.copy(alpha = 0.95f * open * fa), 1.7f * fs, Offset(cx + ew * 0.16f, fy - h * 0.24f))
                            drawCircle(Color.White.copy(alpha = 0.55f * open * fa), 0.8f * fs, Offset(cx - ew * 0.18f, fy + h * 0.2f))
                        }
                        if (sleep > 0.05f) drawArc(Color(0xFF15151A).copy(alpha = sleep * fa), 20f, 140f, false, Offset(cx - ew * 0.75f, fy - eh * 0.3f), Size(ew * 1.5f, eh * 0.55f), style = Stroke(1.8f * fs, cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}
