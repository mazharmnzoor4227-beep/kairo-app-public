package com.mazharansari.lumi

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * SmoothUI "AI Orb Face" — faithful Compose port of the ORIGINAL component
 * (Mazhar order 2026-12-15: real code uthao, yahi code se lagao).
 * Source: https://smoothui.dev/r/ai-orb-face.json (registry files data.ts,
 * face-styles.ts, face.tsx), also listed at
 * https://craftwork.design/components/smooth-ui/ai-orb-face
 * Licence: MIT (SmoothUI, Eduardo Calvo) — free, commercial use allowed.
 *
 * Original values kept: EYES geometry per pose in the 100x100 viewBox
 * [leftHeight, rightHeight, x, y, spacing], pink oklch hue-350 palette
 * (converted to sRGB below), layer spin 16s idle / 2.8s thinking halo,
 * blink 6.8s (scaleY 0.12 at 45%), thinking breathe 1.4s scale 1.035,
 * eye capsules width 10 rx 5, happy arcs for done.
 */
enum class OrbPose { IDLE, LISTENING, THINKING, SPEAKING, DONE, BLOCKED }

private fun eyeShape(pose: OrbPose): FloatArray = when (pose) {
    // data.ts EYES, verbatim
    OrbPose.BLOCKED -> floatArrayOf(17f, 17f, -1f, 5f, 11.5f)
    OrbPose.DONE -> floatArrayOf(29f, 29f, 0f, -4f, 12.5f)
    OrbPose.IDLE -> floatArrayOf(30f, 30f, -1.5f, -3f, 11.5f)
    OrbPose.LISTENING -> floatArrayOf(36f, 36f, 0f, -10f, 14f)
    OrbPose.SPEAKING -> floatArrayOf(30f, 30f, 0f, -3f, 11.5f)
    OrbPose.THINKING -> floatArrayOf(21f, 26f, 4f, -8f, 11.5f)
}

// Mazhar order 2026-12-15: orb colour follows theme only — white orb in dark
// mode, black orb in light theme. Original geometry/animation unchanged.
private data class OrbPalette(val body: Color, val deep: Color, val mid: Color, val soft: Color, val light: Color, val eye: Color)
private val OrbDarkTheme = OrbPalette(Color(0xFFF4F4F5), Color(0xFFD4D4D8), Color(0xFFFFFFFF), Color(0xFFE4E4E7), Color(0xFFFFFFFF), Color(0xFF09090B))
private val OrbLightTheme = OrbPalette(Color(0xFF18181B), Color(0xFF09090B), Color(0xFF27272A), Color(0xFF3F3F46), Color(0xFF52525B), Color(0xFFFFFFFF))

@Composable
fun AiOrbFace(pose: OrbPose = OrbPose.IDLE, size: Dp = 120.dp, modifier: Modifier = Modifier) {
    val orb = if (pal.dark) OrbDarkTheme else OrbLightTheme
    val inf = rememberInfiniteTransition(label = "orb")
    val spinMs = when (pose) { OrbPose.THINKING -> 2800; OrbPose.SPEAKING -> 7000; else -> 16000 }
    val spin by inf.animateFloat(0f, 360f,
        infiniteRepeatable(tween(spinMs, easing = LinearEasing)), label = "spin")
    val blink by inf.animateFloat(0f, 1f,
        infiniteRepeatable(tween(6800, easing = LinearEasing)), label = "blink")
    val breathe by inf.animateFloat(1f, 1.035f,
        infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "breathe")
    // blink keyframes: scaleY 1 until 43%, 0.12 at 45%, back to 1 at 47%
    val blinkScale = when {
        pose != OrbPose.IDLE -> 1f
        blink in 0.43f..0.45f -> 1f - (blink - 0.43f) / 0.02f * 0.88f
        blink in 0.45f..0.47f -> 0.12f + (blink - 0.45f) / 0.02f * 0.88f
        else -> 1f
    }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = s / 2
        val scaleF = if (pose == OrbPose.THINKING) breathe else 1f
        scale(scaleF, scaleF, c) {
            // halo: box-shadow 0 0 size*0.22 oklch(72% 0.2 350 / 0.28)
            drawCircle(Brush.radialGradient(
                listOf(orb.mid.copy(alpha = 0.28f), Color.Transparent), c, r * 1.45f), r * 1.45f, c)
            // body
            drawCircle(orb.body, r, c)
            // layer 1: conic from 20deg, blurred, spinning
            rotate(spin, c) {
                for (k in 0 until 24) {
                    val a = k * 15f
                    val t = ((a + 20f) % 360f) / 360f
                    val alpha = when {
                        t < 0.28f -> 1f - t / 0.28f
                        t < 0.48f -> (t - 0.28f) / 0.20f
                        t < 0.72f -> 1f - (t - 0.48f) / 0.24f
                        else -> (t - 0.72f) / 0.28f
                    } * 0.75f
                    val rad = a * PI.toFloat() / 180f
                    drawCircle(orb.deep.copy(alpha = alpha), r * 0.62f,
                        Offset(c.x + cos(rad) * r * 0.45f, c.y + sin(rad) * r * 0.45f))
                }
            }
            // layer 2: conic from 200deg, reverse spin at 1.4x duration, soft-light feel
            rotate(-spin / 1.4f + 200f, c) {
                for (k in 0 until 16) {
                    val a = k * 22.5f
                    val rad = a * PI.toFloat() / 180f
                    drawCircle(orb.soft.copy(alpha = 0.35f), r * 0.55f,
                        Offset(c.x + cos(rad) * r * 0.4f, c.y + sin(rad) * r * 0.4f))
                }
            }
            // layer 3: radial light at 45% 60%
            drawCircle(Brush.radialGradient(
                listOf(orb.light.copy(alpha = 0.9f), Color.Transparent),
                Offset(c.x - r * 0.1f, c.y + r * 0.2f), r * 0.9f), r * 0.9f,
                Offset(c.x - r * 0.1f, c.y + r * 0.2f))
            // sheen: radial at 32% 24%, white 45% -> transparent 42%
            drawCircle(Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.45f), Color.Transparent),
                Offset(c.x - r * 0.36f, c.y - r * 0.52f), r * 0.85f), r * 0.85f,
                Offset(c.x - r * 0.36f, c.y - r * 0.52f))
            // rim: inset 0 0 0 1px white 16%
            drawCircle(Color.White.copy(alpha = 0.16f), r - 0.5f, c, style = Stroke(1f))
            // eyes (100x100 viewBox -> canvas)
            val u = s / 100f
            val (lh, rh, ex, ey, spacing) = eyeShape(pose).let {
                listOf(it[0], it[1], it[2], it[3], it[4]) }
            for ((index, h) in listOf(lh, rh).withIndex()) {
                val center = 50f + (if (index == 0) -spacing else spacing) + ex
                if (pose == OrbPose.DONE) {
                    // happy arcs: M center-5 50 Q center 36 center+5 50, stroke 7
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo((center - 5) * u, (50 + ey) * u)
                        quadraticBezierTo(center * u, (36 + ey) * u, (center + 5) * u, (50 + ey) * u)
                    }
                    drawPath(path, orb.eye, style = Stroke(7 * u, cap = StrokeCap.Round))
                } else {
                    val hh = h * blinkScale
                    drawRoundRect(orb.eye,
                        topLeft = Offset((center - 5) * u, (48 + ey - hh / 2) * u),
                        size = Size(10 * u, hh * u),
                        cornerRadius = CornerRadius(5 * u, 5 * u))
                }
            }
        }
    }
}
