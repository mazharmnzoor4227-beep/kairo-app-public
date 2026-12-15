package com.mazharansari.lumi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.*

/**
 * Port of thinking-orbs 0.3.2 (MIT, Copyright (c) 2026 Jakub Antalik), libraries.dev/orbs.
 * Faithful Kotlin translation of the engine's math for the "working" (orbits) and "listening" (wave) states:
 * makeProj, hashD, radiusScale, finalizeFrame (depth sort, rMin, alpha cut), monochrome inkColor, and the
 * 64 / 32 / 20 size presets with their baked speed, count and radius multipliers.
 */
object OrbEngine {
    class Dots(n: Int) { val x = FloatArray(n); val y = FloatArray(n); val z = FloatArray(n); val r = FloatArray(n); val w = FloatArray(n); val a = FloatArray(n); var n = 0
        fun add(px: Double, py: Double, pz: Double, rr: Double, white: Double, alpha: Double) { if (n >= x.size) return; x[n] = px.toFloat(); y[n] = py.toFloat(); z[n] = pz.toFloat(); r[n] = rr.toFloat(); w[n] = white.toFloat(); a[n] = alpha.toFloat(); n++ } }
    fun hashD(a: Double, b: Double): Double { val h = sin(a * 12.9898 + b * 78.233) * 43758.5453; return h - floor(h) }
    private fun radiusScale(size: Double, pow: Double) = (size / 300.0).pow(pow)
    class Proj(yaw: Double, tilt: Double, val cx: Double, val cy: Double, val scale: Double) {
        val st = sin(tilt); val ct = cos(tilt); val sy = sin(yaw); val cyw = cos(yaw)
        var ox = 0.0; var oy = 0.0; var oz = 0.0
        fun p(x: Double, y: Double, z: Double) { val x1 = x * cyw + z * sy; val z1 = -x * sy + z * cyw; val y1 = y * ct - z1 * st; val z2 = y * st + z1 * ct
            ox = cx + x1 * scale; oy = cy - y1 * scale; oz = z2 }
    }
    data class Preset(val mode: String, val speed: Double, val opts: Map<String, Double>)
    private val BASE = mapOf(
        "orbits" to mapOf("orbitN" to 12.0, "ghostN" to 40.0, "ghostR" to 0.9, "ghostA" to 0.5, "particles" to 3.0, "partR" to 1.2, "partRDepth" to 1.6, "rsPow" to 0.6, "rMin" to 0.3),
        "wave" to mapOf("rings" to 15.0, "lonDensity" to 40.0, "rBase" to 0.6, "rDepth" to 1.7, "rsPow" to 0.6, "rMin" to 0.3))
    private val PRESETS = mapOf(
        "orbits" to mapOf(64 to doubleArrayOf(1.885, 1.0, 1.0), 32 to doubleArrayOf(2.9072, 0.4251, 1.6849), 20 to doubleArrayOf(3.9, 0.238, 2.4)),
        "wave" to mapOf(64 to doubleArrayOf(4.388, 0.341, 1.0), 32 to doubleArrayOf(4.1512, 0.169, 1.3232), 20 to doubleArrayOf(3.998, 0.105, 1.6)))
    private val COUNT_PAIRS = listOf("rings" to "lonDensity"); private val COUNT_KEYS = listOf("orbitN", "ghostN"); private val RADIUS_KEYS = listOf("rBase", "rDepth", "ghostR", "partR", "partRDepth")
    private val cache = HashMap<String, Preset>()
    fun resolve(state: String, size: Int): Preset = cache.getOrPut(state + size) {
        val mode = if (state == "listening") "wave" else "orbits"; val pr = PRESETS[mode]!![size]!!
        val o = BASE[mode]!!.toMutableMap()
        if (pr[1] != 1.0) { val rt = sqrt(pr[1]); val done = HashSet<String>()
            for ((a, b) in COUNT_PAIRS) { val va = o[a]; val vb = o[b]; if (va != null && vb != null) { o[a] = max(2.0, (va * rt).roundToInt().toDouble()); o[b] = max(2.0, (vb * rt).roundToInt().toDouble()); done += a; done += b } }
            for (k in COUNT_KEYS) { val v = o[k]; if (v != null && v != 0.0 && k !in done) o[k] = max(1.0, (v * pr[1]).roundToInt().toDouble()) } }
        if (pr[2] != 1.0) for (k in RADIUS_KEYS) o[k]?.let { o[k] = it * pr[2] }
        Preset(mode, pr[0], o)
    }
    fun frameOrbits(size: Double, t: Double, o: Map<String, Double>, out: Dots) {
        out.n = 0; val cx = size / 2; val cy = size / 2; val R = size / 2 * 0.82
        val pt = Proj(t * 0.12, 0.3, cx, cy, 1.0); val rs = radiusScale(size, o["rsPow"] ?: 0.6)
        val orbitN = (o["orbitN"] ?: 12.0).toInt(); val ghostN = (o["ghostN"] ?: 40.0).toInt(); val particles = (o["particles"] ?: 3.0).toInt()
        for (orb in 0 until orbitN) {
            val h1 = hashD(orb.toDouble(), 1.7); val h2 = hashD(orb.toDouble(), 5.2); val h3 = hashD(orb.toDouble(), 8.9)
            val ro = R * (0.45 + 0.52 * h1); val th = h1 * 2 * PI; val phi = acos(2 * h2 - 1)
            val nx = sin(phi) * cos(th); val ny = cos(phi); val nz = sin(phi) * sin(th)
            var ux = -ny; var uy = nx; val uz = 0.0; val ul = max(1e-6, sqrt(ux * ux + uy * uy)); ux /= ul; uy /= ul
            val vx = ny * uz - nz * uy; val vy = nz * ux - nx * uz; val vz = nx * uy - ny * ux
            val speed = (0.25 + 0.55 * h3) * (if (h3 > 0.5) 1 else -1)
            for (k in 0 until ghostN) { val a = k.toDouble() / ghostN * 2 * PI
                pt.p((ux * cos(a) + vx * sin(a)) * ro, (uy * cos(a) + vy * sin(a)) * ro, (uz * cos(a) + vz * sin(a)) * ro)
                val depth = (pt.oz / ro + 1) / 2
                out.add(pt.ox, pt.oy, pt.oz, (o["ghostR"] ?: 0.9) * rs, 0.72, (o["ghostA"] ?: 0.5) * (0.4 + 0.6 * depth)) }
            for (m in 0 until particles) { val a = t * speed + m.toDouble() / particles * 2 * PI + h2 * 6
                pt.p((ux * cos(a) + vx * sin(a)) * ro, (uy * cos(a) + vy * sin(a)) * ro, (uz * cos(a) + vz * sin(a)) * ro)
                val depth = (pt.oz / ro + 1) / 2
                out.add(pt.ox, pt.oy, pt.oz, ((o["partR"] ?: 1.2) + (o["partRDepth"] ?: 1.6) * depth) * rs, 0.3 - 0.22 * depth, 1.0) }
        }
    }
    fun frameWave(size: Double, t: Double, o: Map<String, Double>, out: Dots, level: Double = 0.0) {
        out.n = 0; val cx = size / 2; val cy = size / 2; val R = size / 2 * 0.874
        val pt = Proj(t * 0.18, 0.38, cx, cy, 1.0); val rs = radiusScale(size, o["rsPow"] ?: 0.6)
        val rings = (o["rings"] ?: 15.0).toInt(); val lonDensity = o["lonDensity"] ?: 40.0
        for (ri in 0..rings) { val lat = -PI / 2 + ri.toDouble() / rings * PI; val cosLat = cos(lat); val sinLat = sin(lat)
            val w = (0.62 * sin(t * 2.1 - ri * 0.52) + 0.38 * sin(t * 1.27 + ri * 0.83)) * (1 + 1.4 * level)
            val rr = R * (0.88 + 0.105 * w); val lonCount = max(1, (abs(cosLat) * lonDensity).roundToInt())
            for (lj in 0 until lonCount) { val lon = lj.toDouble() / lonCount * 2 * PI
                pt.p(cosLat * cos(lon) * rr, sinLat * rr, cosLat * sin(lon) * rr)
                val depth = (pt.oz / R + 1) / 2; val crest = max(0.0, w)
                out.add(pt.ox, pt.oy, pt.oz, ((o["rBase"] ?: 0.6) + (o["rDepth"] ?: 1.7) * depth) * (1 + 0.4 * crest) * rs, 0.66 - 0.56 * depth - 0.1 * crest, 1.0) } }
    }
}

/** ThinkingOrb from thinking-orbs: monochrome dots, depth-sorted. state = "working" | "listening". */
@Composable
fun ThinkingOrbs(state: String = "working", size: Dp = 64.dp, modifier: Modifier = Modifier, speed: Float = 1f, level: () -> Float = { 0f }, tint: Color? = null) {
    val dark = pal.dark
    val presetSize = when { size >= 48.dp -> 64; size >= 26.dp -> 32; else -> 20 }
    val pr = remember(state, presetSize) { OrbEngine.resolve(state, presetSize) }
    val dots = remember(pr) { OrbEngine.Dots(if (pr.mode == "wave") 900 else 700) }
    var t by remember { mutableDoubleStateOf(0.0) }
    // Heat fix: this used to redraw ~500 depth-sorted dots on EVERY vsync (60-120 fps) for the whole
    // thinking/streaming turn, allocating a copied+sorted list each frame. Now 30 fps (the orbit/wave
    // motion is slow), paused off-screen or when the app is not resumed, phase kept across pauses,
    // and the depth sort reuses one boxed array + comparator instead of allocating per frame.
    var visible by remember { mutableStateOf(true) }
    val resumed = rememberResumed()
    val acc = remember(pr) { doubleArrayOf(0.0) }
    LaunchedEffect(pr, speed, visible, resumed) {
        if (!visible || !resumed) return@LaunchedEffect
        val base = acc[0]; val t0 = withFrameNanos { it }; var last = 0L
        while (true) withFrameNanos { ns ->
            if (ns - last >= 33_000_000L) { last = ns; t = base + (ns - t0) / 1e9 * pr.speed * speed; acc[0] = t }
        }
    }
    val opts = pr.opts; val rMin = (opts["rMin"] ?: 0.3).toFloat()
    val order = remember(dots) { Array(dots.x.size) { it } }
    val byZ = remember(dots) { Comparator<Int> { a, b -> dots.z[a].compareTo(dots.z[b]) } }
    Canvas(modifier.size(size).trackVisible { if (it != visible) visible = it }) {
        val css = size.value.toDouble(); val k = this.size.width / size.value
        if (pr.mode == "wave") OrbEngine.frameWave(css, t, opts, dots, level().toDouble()) else OrbEngine.frameOrbits(css, t, opts, dots)
        var m = 0; for (i in 0 until dots.n) if (dots.a[i] >= 0.02f) order[m++] = i
        java.util.Arrays.sort(order, 0, m, byZ)
        for (j in 0 until m) { val i = order[j]; val w = dots.w[i].coerceIn(0f, 1f); val g = if (dark) 1f - w else w
            val c = if (tint == null) Color(g, g, g, dots.a[i]) else Color(g * 0.6f + tint.red * 0.4f, g * 0.6f + tint.green * 0.4f, g * 0.6f + tint.blue * 0.4f, dots.a[i])
            drawCircle(c, max(rMin, dots.r[i]) * k, Offset(dots.x[i] * k, dots.y[i] * k)) }
    }
}

/** Main-chat thinking indicator: thinking-orbs "working" state. */
@Composable fun ThinkingOrb(size: Dp = 26.dp, modifier: Modifier = Modifier) = ThinkingOrbs("working", size, modifier)
