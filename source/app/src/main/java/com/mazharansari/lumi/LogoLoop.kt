package com.mazharansari.lumi

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Decorative logo marquee under the Connectors intro: native Compose port of the React Bits
 * "Logo Loop" animation (reactbits.dev/animations/logo-loop). No WebView, no image assets:
 * every mark is the app's own bundled real brand logo ([LogoTile] over Logos/BrandMarks), and
 * the strip only shows services that really connect on this page (GitHub + the OneClick
 * authorize list), so the decoration never promises a connector that is not there.
 *
 * Source of truth: the ORIGINAL component code from the React Bits shadcn registry
 * (https://reactbits.dev/r/LogoLoop-TS-TW.json, LogoLoop.tsx), read 2026-12-14. Licence:
 * React Bits is MIT + Commons Clause (free to use in this app, not to resell the component
 * itself). Default props used here, exactly as the original: speed=120 (px/s, direction
 * 'left'), logoHeight=28, gap=32, pauseOnHover (hover speed 0), fadeOut=true with
 * fadeOutWidth=0.12, scaleOnHover=false, layout='line', bend=0.5/focus=0/magnify=0/tilt=0
 * (no-ops in line layout), step=false, muted=0, labels='none', draggable=true,
 * scrollBoost=0, intro=true.
 *
 * Engine behaviour ported from the original: velocity eases toward the target speed with
 * tau=SMOOTH_TAU=0.25s (so hover/press pause and resume glide instead of snapping), offset
 * wraps on one sequence period, drag past a 6px threshold scrubs the loop and releasing
 * flings it (velocity from the last 100ms of samples, clamped to MAX_FLING=4000, glide
 * tau=GLIDE_TAU=0.8s back to cruise speed), intro fades/rises each item in with
 * easeOut over INTRO_TIME=0.7s staggered by INTRO_STAGGER=0.45s across the width and a
 * 14px rise, and the edge fade is the original's smootherstep mask (13 stops over
 * fadeOutWidth=12% of the width on each side), drawn here as page-colour gradient overlays.
 * prefers-reduced-motion in the original means target speed 0 and no intro — mapped to the
 * app's Customize animation setting (Reduced/Off = still strip).
 *
 * App adaptations (only these): web px read as dp; logoHeight=28 is the mark height, so the
 * tile is 42dp (LogoTile draws the mark at ~0.66x tile = ~28dp); pauseOnHover becomes
 * press-and-hold on touch (drag still scrubs, vertical page scroll still wins); the clock
 * pauses off-screen / while the app is not resumed; hidden from accessibility so a screen
 * reader is not read the same fourteen logos twice. Phase is read only inside graphicsLayer
 * blocks, so a frame moves GPU layers and recomposes nothing.
 */
private val loopLogos = listOf(
    "github" to "GitHub", "notion" to "Notion", "gitlab" to "GitLab", "vercel" to "Vercel",
    "supabase" to "Supabase", "cloudflare" to "Cloudflare", "netlify" to "Netlify",
    "linear" to "Linear", "trello" to "Trello", "airtable" to "Airtable", "canva" to "Canva",
    "monday" to "monday.com", "zapier" to "Zapier", "huggingface" to "Hugging Face",
)

private const val TILE_DP = 42f   // mark inside is ~0.66x = ~28dp = original logoHeight
private const val GAP_DP = 32f    // original gap
private const val SEQ_DP = (TILE_DP + GAP_DP) * 14f // one full set; the loop wraps on exactly this
private const val SPEED_DP = 120f // original speed, px/s read as dp/s

private class LogoLoopState {
    var offset = 0f        // dp travelled, wrapped to [0, SEQ_DP)
    var velocity = 0f      // dp/s, eased toward target (SMOOTH_TAU / GLIDE_TAU)
    var glide = false      // after a fling, ease back with GLIDE_TAU
    var held = false       // press-and-hold pause (pauseOnHover on touch)
    var dragging = false
    var introElapsed = -1f // seconds since intro start; -1 = not started, >=1.15 = done
    val samples = ArrayDeque<Pair<Long, Float>>() // (ms, cumulative drag dp) for fling velocity
}

@Composable
fun ConnectorLogoLoop(modifier: Modifier = Modifier) {
    val p = pal
    val density = LocalDensity.current.density
    val st = remember { LogoLoopState() }
    var phase by remember { mutableFloatStateOf(0f) } // mirror of st.offset for graphicsLayer
    var intro by remember { mutableFloatStateOf(-1f) }
    var visible by remember { mutableStateOf(true) }
    val resumed = rememberResumed()
    val anim = Tok.anim
    LaunchedEffect(visible, resumed, anim) {
        if (!visible || !resumed) return@LaunchedEffect
        if (anim != "Normal") { st.introElapsed = 99f; intro = 99f } // reduced: no intro
        var last = withFrameNanos { it }
        while (true) withFrameNanos { ns ->
            val dt = ((ns - last) / 1e9f).coerceIn(0f, 0.1f); last = ns
            if (st.introElapsed < 0f) st.introElapsed = 0f
            if (st.introElapsed < 1.15f) { // INTRO_TIME 0.7 + INTRO_STAGGER 0.45
                st.introElapsed += dt; intro = st.introElapsed
            }
            if (!st.dragging) {
                // target: cruise speed, 0 while held (pauseOnHover) or reduced-motion.
                val target = if (anim != "Normal" || st.held) 0f else SPEED_DP
                val tau = if (st.glide) 0.8f else 0.25f // GLIDE_TAU / SMOOTH_TAU
                st.velocity += (target - st.velocity) *
                    (1f - kotlin.math.exp(-dt / tau))
                if (st.glide && kotlin.math.abs(st.velocity - target) < 2f) st.glide = false
                if (kotlin.math.abs(st.velocity - target) < 0.01f) st.velocity = target
                st.offset = ((st.offset + st.velocity * dt) % SEQ_DP + SEQ_DP) % SEQ_DP
                phase = st.offset
            }
        }
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(TILE_DP.dp).clip(RectangleShape)
            .clearAndSetSemantics { }
            .trackVisible { if (it != visible) visible = it }
            .pointerInput(Unit) {
                // pauseOnHover on touch: holding the strip eases it to a stop.
                detectTapGestures(onPress = {
                    st.held = true
                    tryAwaitRelease()
                    st.held = false
                })
            }
            .pointerInput(Unit) {
                // draggable=true: horizontal scrub + fling (6px threshold is the gesture
                // detector's touch slop, close to the original DRAG_THRESHOLD=6).
                var dragTotal = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        st.dragging = true; st.glide = false; st.velocity = 0f
                        dragTotal = 0f; st.samples.clear()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val dpAmount = dragAmount / density
                        dragTotal += dpAmount
                        st.offset = ((st.offset - dpAmount) % SEQ_DP + SEQ_DP) % SEQ_DP
                        phase = st.offset
                        val now = System.currentTimeMillis()
                        st.samples.addLast(now to dragTotal)
                        while (st.samples.size > 2 && now - st.samples.first().first > 100)
                            st.samples.removeFirst()
                    },
                    onDragEnd = {
                        st.dragging = false
                        var v = 0f
                        val s = st.samples
                        if (s.size > 1) {
                            val (t0, a0) = s.first(); val (t1, a1) = s.last()
                            val now = System.currentTimeMillis()
                            if (t1 > t0 && now - t1 < 80)
                                v = (-(a1 - a0) / (t1 - t0) * 1000f).coerceIn(-4000f, 4000f)
                        }
                        st.velocity = v
                        st.glide = kotlin.math.abs(v) > 30f
                    },
                    onDragCancel = { st.dragging = false },
                )
            }
    ) {
        val widthDp = maxWidth.value
        // Enough copies of the set to cover the width plus one full wrap, on any screen size.
        val copies = (widthDp / SEQ_DP).toInt() + 2
        Row(
            Modifier.align(Alignment.CenterStart).requiredWidth((SEQ_DP * copies).dp)
                .graphicsLayer { translationX = -phase * density },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(copies) { copy ->
                loopLogos.forEachIndexed { index, (slug, name) ->
                    Box(Modifier.graphicsLayer {
                        // Intro: easeOut fade + 14px rise, staggered by x position.
                        if (intro in 0f..1.15f) {
                            val centreDp = copy * SEQ_DP + index * (TILE_DP + GAP_DP) +
                                TILE_DP / 2f - phase
                            val pos = (centreDp / widthDp).coerceIn(0f, 1f)
                            val e = 1f - (1f - ((intro - pos * 0.45f) / 0.7f)
                                .coerceIn(0f, 1f)).let { it * it * it }
                            alpha = e
                            translationY = (1f - e) * 14f * density
                        }
                    }) { LogoTile(slug, name, TILE_DP.dp) }
                    Spacer(Modifier.width(GAP_DP.dp))
                }
            }
        }
        // fadeOut: smootherstep mask over fadeOutWidth=0.12 of the width on each side,
        // drawn as page-colour overlays with the original's 13-stop curve.
        val fadeWidth = (widthDp * 0.12f).dp
        val stops = Array(13) { i ->
            val t = i / 12f
            val s = t * t * t * (t * (t * 6f - 15f) + 10f) // smootherstep
            t to p.bg.copy(alpha = 1f - s)
        }
        Box(
            Modifier.align(Alignment.CenterStart).width(fadeWidth).fillMaxHeight()
                .background(Brush.horizontalGradient(colorStops = stops))
        )
        Box(
            Modifier.align(Alignment.CenterEnd).width(fadeWidth).fillMaxHeight()
                .background(Brush.horizontalGradient(
                    colorStops = stops.map { (1f - it.first) to it.second }
                        .reversed().toTypedArray()))
        )
    }
}
