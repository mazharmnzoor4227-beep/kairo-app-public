package com.mazharansari.lumi

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

/** Global voice state so the composer can show border-beam while a call is open. */
object VoiceUi { var call by mutableStateOf(false) }

/** Indigo-family palette used by the beam / glow / ring ports (re-skin of the libraries' "ocean" variant to our accent). */
private fun beamColors(): List<Color> = listOf(Tok.accent, Tok.accent, Tok.accent, Tok.accent)

@Composable
private fun clock(): State<Float> {
    val s = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { val t0 = withFrameNanos { it }; while (true) withFrameNanos { s.floatValue = (it - t0) / 1e9f } }
    return s
}

/**
 * border-beam 1.4.1 (MIT, Jakub Antalik) port, "md" rotate type: a travelling beam around the border built from the
 * library's three layers (hairline, coloured stroke, soft inner bloom), drawn over the content. Re-skinned to the accent.
 */
@Composable
fun Modifier.borderBeam(active: Boolean, radius: Dp, duration: Float = 6f): Modifier {
    val vis by animateFloatAsState(if (active) 1f else 0f, tween(450), label = "beam")
    if (vis <= 0.001f) return this
    val t by clock(); val cols = beamColors()
    return this.drawWithContent {
        drawContent()
        val ang = (t / duration) * 360f
        val cr = CornerRadius(radius.toPx()); val sw = 1.5.dp.toPx()
        val shader = android.graphics.SweepGradient(center.x, center.y, intArrayOf(0, 0, cols[0].toArgb(), cols[1].toArgb(), cols[2].toArgb(), 0, 0), null)
        val m = android.graphics.Matrix(); m.setRotate(ang, center.x, center.y); shader.setLocalMatrix(m)
        val sb = ShaderBrush(shader)
        drawRoundRect(Color.White.copy(alpha = 0.06f * vis), Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), cr, style = Stroke(sw))
        drawRoundRect(sb, Offset(sw * 3, sw * 3), Size(size.width - sw * 6, size.height - sw * 6), cr, alpha = 0.08f * vis, style = Stroke(sw * 6))
        drawRoundRect(sb, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), cr, alpha = vis, style = Stroke(sw))
    }
}

/**
 * voice-glow 0.5.0 (MIT, Jakub Antalik) port: a centred beam along the bottom edge that rises and blooms with the
 * voice level. Same construction as the library (edge stroke, inner light, blurred bloom lobes), accent palette.
 */
@Composable
fun Modifier.voiceGlow(active: Boolean, level: () -> Float): Modifier {
    val vis by animateFloatAsState(if (active) 1f else 0f, tween(380), label = "vg")
    if (vis <= 0.001f) return this
    val t by clock(); val cols = beamColors()
    var lv by remember { mutableFloatStateOf(0f) }
    return this.drawWithContent {
        drawContent()
        lv += (level().coerceIn(0f, 1f) - lv) * 0.18f
        val w = size.width; val h = size.height; val base = h * (0.18f + 0.55f * lv)
        val lobes = 3
        for (i in 0 until lobes) {
            val cx = w * (0.5f + (i - 1) * 0.16f + 0.03f * sin(t * 1.3f + i * 2f))
            val rise = base * (0.75f + 0.25f * sin(t * 2.2f + i * 1.7f))
            val c = cols[i % 3]
            drawOval(Brush.radialGradient(listOf(c.copy(alpha = 0.55f * vis), c.copy(alpha = 0f)), Offset(cx, h), w * 0.32f),
                Offset(cx - w * 0.32f, h - rise), Size(w * 0.64f, rise * 2f))
        }
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, cols[0].copy(alpha = vis), cols[1].copy(alpha = vis), cols[2].copy(alpha = vis), Color.Transparent), w * 0.18f, w * 0.82f),
            Offset(w * 0.18f, h - 1.dp.toPx()), Offset(w * 0.82f, h - 1.dp.toPx()), 1.5.dp.toPx())
    }
}

/**
 * voice-ring 0.2.0 (MIT, Jakub Antalik) port of the default "ring" aura: a few rings lean off the view axis and bundle
 * into a ribbon, a spectrum runs around it, and the voice level bends every ring. Accent spectrum instead of rainbow.
 */
@Composable
fun VoiceRing(size: Dp, level: () -> Float, modifier: Modifier = Modifier, speaking: Boolean = false) {
    val t by clock(); val cols = beamColors(); var lv by remember { mutableFloatStateOf(0f) }
    Canvas(modifier.size(size)) {
        lv += (level().coerceIn(0f, 1f) - lv) * 0.15f
        val c = center; val R = this.size.minDimension * 0.36f; val rings = 5
        val brush = Brush.sweepGradient(cols + cols.first(), c)
        for (k in 0 until rings) {
            val tilt = 0.55f + 0.12f * k + 0.08f * sin(t * 0.6f + k)
            val yaw = t * (0.35f + 0.05f * k) + k * 1.3f
            val path = Path(); val segs = 120
            for (s in 0..segs) {
                val a = s.toFloat() / segs * 2f * PI.toFloat()
                val bend = 1f + (0.05f + 0.22f * lv) * sin(a * 3f + t * (if (speaking) 3.2f else 2.1f) + k * 0.9f) + 0.04f * lv * sin(a * 7f - t * 4f)
                var x = cos(a) * R * bend; var y = sin(a) * R * bend; var z = 0f
                // lean off the view axis: rotate around X by tilt, then around Z by yaw
                val y1 = y * cos(tilt); z = y * sin(tilt); y = y1
                val x2 = x * cos(yaw) - y * sin(yaw); val y2 = x * sin(yaw) + y * cos(yaw)
                if (s == 0) path.moveTo(c.x + x2, c.y + y2) else path.lineTo(c.x + x2, c.y + y2)
            }
            path.close()
            drawPath(path, brush, alpha = 0.12f, style = Stroke(10.dp.toPx() * (1f + lv)))
            drawPath(path, brush, alpha = 0.85f, style = Stroke(1.6.dp.toPx()))
        }
    }
}

/**
 * img-fx 0.5.1 (MIT, Jakub Antalik) port of the "pixels-organic" preset: a living mosaic of cells (value-noise
 * brightness) that reveals the image cell by cell when ready. Canvas instead of WebGL.
 */
@Composable
fun ImgFx(ready: Boolean, modifier: Modifier = Modifier, image: Brush) {
    val t by clock(); val p = pal
    val reveal by animateFloatAsState(if (ready) 1f else 0f, tween(1400, easing = FastOutSlowInEasing), label = "rv")
    Canvas(modifier) {
        if (reveal >= 0.999f) { drawRect(image); return@Canvas }
        val cell = 12.dp.toPx(); val cols = ceil(size.width / cell).toInt(); val rows = ceil(size.height / cell).toInt()
        drawRect(p.card)
        for (yy in 0 until rows) for (xx in 0 until cols) {
            val n = OrbEngine.hashD(xx.toDouble(), yy.toDouble()).toFloat()
            val nv = vnoise(xx * 0.35f + t * 0.6f, yy * 0.35f - t * 0.4f)
            val shown = n < reveal * 1.15f - 0.1f
            val o = Offset(xx * cell, yy * cell); val s = Size(cell - 1.5f, cell - 1.5f)
            if (shown) { clipRect(o.x, o.y, o.x + cell, o.y + cell) { drawRect(image) } }
            else drawRoundRect(lerp(p.card2, if (p.dark) Color(0xFF3A3A44) else Color(0xFFDCDCE6), nv), o, s, CornerRadius(3.dp.toPx()), alpha = 0.55f + 0.45f * nv)
        }
    }
}
private fun vnoise(x: Float, y: Float): Float {
    val xi = floor(x); val yi = floor(y); var fx = x - xi; var fy = y - yi
    fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
    fun hd(a: Float, b: Float) = OrbEngine.hashD(a.toDouble(), b.toDouble()).toFloat()
    val a = hd(xi, yi); val b = hd(xi + 1, yi); val c = hd(xi, yi + 1); val d = hd(xi + 1, yi + 1)
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
}
private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipRect(l: Float, t: Float, r: Float, b: Float, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) =
    drawContext.canvas.let { it.save(); it.clipRect(l, t, r, b); block(); it.restore() }
