package com.mazharansari.lumi

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Animations ignore the system "animator duration scale" (Developer options / Remove animations) so the UI always moves. */
object FixedMotion : MotionDurationScale { override val scaleFactor: Float get() = when (Tok.anim) { "Off" -> 0f; "Reduced" -> 0.6f; else -> 1f } }

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Width reveal driven by a progress lambda (read in layout/draw only). */
fun Modifier.revealW(f: () -> Float): Modifier = this.layout { m, c ->
    val pl = m.measure(c.copy(minWidth = 0)); val k = f().coerceIn(0f, 1f)
    layout((pl.width * k).roundToInt(), pl.height) { pl.placeWithLayer(0, 0) { alpha = ((k - 0.35f) / 0.65f).coerceIn(0f, 1f); scaleX = 0.7f + 0.3f * k; scaleY = 0.7f + 0.3f * k } }
}

/** Height reveal driven by a progress lambda. */
fun Modifier.revealH(f: () -> Float): Modifier = this.clipToBounds().layout { m, c ->
    val pl = m.measure(c.copy(minHeight = 0)); val k = f().coerceIn(0f, 1f)
    layout(pl.width, (pl.height * k).roundToInt()) { pl.placeWithLayer(0, 0) { alpha = ((k - 0.3f) / 0.7f).coerceIn(0f, 1f); translationY = (1f - k) * -10f } }
}

/** Shared-element style send: the typed text flies from the composer into its bubble. */
object Fly {
    var id by mutableStateOf<Long?>(null)
    var text by mutableStateOf("")
    var from = Rect.Zero
    var composerText = Rect.Zero
    var to by mutableStateOf<Rect?>(null)
    val p = Animatable(0f)
    fun start(msgId: Long?, t: String) { if (msgId == null || composerText.width <= 0f) return; to = null; from = composerText; text = t; id = msgId }
}

@Composable
fun FlyOverlay() {
    val id = Fly.id ?: return
    val pl = pal
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(id) {
        Fly.p.snapTo(0f)
        withTimeoutOrNull(700) { snapshotFlow { Fly.to }.first { it != null } }
        if (Fly.to != null) Fly.p.animateTo(1f, androidx.compose.animation.core.tween(350, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        Fly.id = null; Fly.to = null
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(Modifier
            .layout { m, _ ->
                val t = Fly.p.value; val f = Fly.from; val to = Fly.to ?: f
                val w = lerpF(f.width, to.width, t).roundToInt().coerceAtLeast(1); val h = lerpF(f.height, to.height, t).roundToInt().coerceAtLeast(1)
                val p2 = m.measure(Constraints.fixed(w, h))
                layout(0, 0) { p2.place((lerpF(f.left, to.left, t) - origin.x).roundToInt(), (lerpF(f.top, to.top, t) - origin.y).roundToInt()) }
            }
            
            .drawBehind { val t = Fly.p.value.coerceIn(0f, 1f); drawRoundRect(pl.bubble.copy(alpha = t), cornerRadius = CornerRadius(lerpF(8f, Tok.bubbleR.value, t) * density)) }
        ) {
            Text(Fly.text, Modifier.layout { m, c ->
                val t = Fly.p.value.coerceIn(0f, 1f); val px = (14.dp.toPx() * t).roundToInt(); val py = (9.dp.toPx() * t).roundToInt()
                val p2 = m.measure(Constraints(0, (c.maxWidth - 2 * px).coerceAtLeast(1), 0, Constraints.Infinity))
                layout(c.maxWidth, c.maxHeight) { p2.place(px, py) }
            }, color = pl.text, fontSize = 16.sp, lineHeight = 23.sp)
        }
    }
}

/* ---- Keyboard (IME) sync. The inset is read only inside layout/placement lambdas, so each IME animation frame
 * (WindowInsetsAnimationCompat-driven on API 30+) costs a relayout of the affected node, never a recomposition. ---- */

/** Moves content up by (keyboard height - floor), floor being the bottom space it already has (nav bar). */
fun Modifier.imeLift(ime: androidx.compose.foundation.layout.WindowInsets, floor: androidx.compose.ui.unit.Dp): Modifier = this.layout { m, c ->
    val p = m.measure(c); val d = this
    layout(p.width, p.height) { p.place(0, -(ime.getBottom(d) - floor.roundToPx()).coerceAtLeast(0)) }
}

/** Keeps the node full size but shortens the measured child from the bottom by (keyboard lift + extra()),
 *  so a bottom-anchored list ends exactly at the top of a lifted composer. */
fun Modifier.imeShrink(ime: androidx.compose.foundation.layout.WindowInsets, floor: androidx.compose.ui.unit.Dp, extra: androidx.compose.ui.unit.Density.() -> Int): Modifier = this.layout { m, c ->
    val lift = (ime.getBottom(this) - floor.roundToPx()).coerceAtLeast(0) + extra()
    val h = if (c.hasBoundedHeight) (c.maxHeight - lift).coerceAtLeast(0) else c.maxHeight
    val p = m.measure(c.copy(minHeight = minOf(c.minHeight, h), maxHeight = h))
    layout(p.width, if (c.hasBoundedHeight) c.maxHeight else p.height) { p.place(0, 0) }
}
