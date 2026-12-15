package com.mazharansari.lumi

import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/** Kairo's own spring tokens (2.8). */
object Motion {
    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 300f)   // land on a value, one small overshoot
    fun <T> soft(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 250f)     // panels, sheets, big moves
    fun <T> fade(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = 400f)    // opacity and small slides
    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 500f)     // icon pop on select
    fun <T> follow(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = 800f)  // held by the finger
    fun <T> lead(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.75f, stiffness = 600f)    // stretchy pill, leading edge
    fun <T> trail(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 200f)    // stretchy pill, trailing edge
}

/** Liquid-glass is real backdrop blur only on API 31+ (RenderEffect via Haze); older phones get a solid translucent surface. */
val glassCapable: Boolean get() = Build.VERSION.SDK_INT >= 31
fun glassOn(): Boolean = true // always on; the toggle was removed (it only flipped, menus never changed)
/** Menu / popup colour: translucent when Liquid glass is on. */
fun glassMenuColor(card: Color): Color = card.copy(alpha = 1f)
fun glassSheetColor(bg: Color): Color = bg.copy(alpha = 1f)

@Composable fun rememberGlass(): HazeState? { val on = glassOn(); return remember(on) { if (on) HazeState() else null } }

fun Modifier.glassSource(state: HazeState?): Modifier = if (state != null) this.hazeSource(state) else this

/** Rim outline cache (plain holder, not snapshot state: it is written during the draw phase). */
private class OutlineCache { var size: Size? = null; var dir: LayoutDirection? = null; var outline: Outline? = null }

/**
 * Glass surface: blurred + saturated backdrop with a translucent tint (the centre stays readable),
 * and a thin specular rim brighter at the top-left edge, drawn in Compose.
 */
@Composable
fun Modifier.glass(state: HazeState?, shape: Shape, tint: Color, rim: Boolean = true): Modifier {
    val p = pal
    // Perf: the style/brush objects are cached instead of being rebuilt on every recompose of the
    // composer / bottom nav. Heat fix: blur radius 12dp (was 16dp, originally 24dp) — the backdrop
    // blur re-runs on every scroll/streaming frame behind the composer and bottom nav, and its GPU
    // cost grows with radius; tint, rim and layout are unchanged, the glass just reads a touch
    // clearer. The rim outline is cached per size instead of being rebuilt on every draw.
    val rimBrush = remember(p.dark) { Brush.linearGradient(listOf(Color.White.copy(alpha = if (p.dark) 0.22f else 0.9f), Color.White.copy(alpha = 0f), Color.White.copy(alpha = if (p.dark) 0.08f else 0.35f))) }
    val style = remember(tint, p.dark, p.bg) { HazeStyle(backgroundColor = p.bg, tints = listOf(HazeTint(tint.copy(alpha = if (p.dark) 0.62f else 0.68f))), blurRadius = 12.dp, noiseFactor = 0f,
        fallbackTint = HazeTint(tint)) }
    val outlineCache = remember(shape) { OutlineCache() }
    val base = this.clip(shape)
    val surf = if (state == null || !glassOn()) base.background(tint)
    else if (!glassCapable) base.background(tint.copy(alpha = 0.78f))
    else base.hazeEffect(state, style)
    return if (!rim) surf else surf.drawWithContent {
        drawContent()
        val o = if (outlineCache.size == size && outlineCache.dir == layoutDirection) outlineCache.outline!!
            else shape.createOutline(size, layoutDirection, this).also { outlineCache.size = size; outlineCache.dir = layoutDirection; outlineCache.outline = it }
        drawOutline(o, rimBrush, style = Stroke(1.dp.toPx()))
    }
}
