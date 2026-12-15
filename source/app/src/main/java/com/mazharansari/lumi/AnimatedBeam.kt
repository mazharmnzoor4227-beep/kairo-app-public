package com.mazharansari.lumi

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Home empty-state hero: native Compose port of Magic UI "Animated Beam"
 * (magicui.design/docs/components/animated-beam). No WebView, no image assets: the centre
 * circle holds the app's own main bot ([BotAvatar] [MAIN_BOT], the same mark as the header
 * default) and the eight small circles hold the app's own bundled real brand logos
 * ([LogoTile] over Logos/BrandMarks) — never drawn substitutes. This is the whole empty
 * state (no greeting text, per Mazhar 2026-12-14): ChatPane only composes it while the
 * chat has no messages, so it disappears the moment the first message is sent.
 *
 * Source of truth: the ORIGINAL component code from the Magic UI shadcn registry
 * (https://magicui.design/r/animated-beam.json, registry/magicui/animated-beam.tsx),
 * read 2026-12-14. Licence: Magic UI is MIT (free to use in this app; keep this note).
 * Original default props: curvature=0, reverse=false, duration=5s, delay=0,
 * repeat=Infinity, repeatDelay=0, pathColor="gray", pathWidth=2, pathOpacity=0.2,
 * gradientStartColor="#ffaa40", gradientStopColor="#9c40ff", start/end X/Y offsets=0.
 *
 * Layout (Mazhar 2026-12-14, replaces the demo's side columns): the eight connector
 * logos sit in a full circle around the centre logo, one every 45 degrees starting at
 * the top — Drive, GitHub, Supabase, Notion, WhatsApp, Zapier, Vercel, Cloudflare
 * clockwise; all are services this app really connects to. Duration is 3s instead of
 * the original 5s (Mazhar: a bit faster), still repeating forever with delay/repeatDelay
 * 0. Every other engine value is the original's: pathColor gray, pathWidth 2,
 * pathOpacity 0.2, gradient #ffaa40 -> #9c40ff with stops transparent start, start,
 * stop at 32.5%, transparent stop at 100%, easeOutExpo cubic-bezier(0.16, 1, 0.3, 1).
 *
 * Engine behaviour ported from the original: each beam is a quadratic path from the node
 * centre to the centre node, `M start Q ((startX+endX)/2, startY-curvature) end`, drawn
 * twice with round caps — once in pathColor at pathOpacity, once with a linear gradient
 * whose two endpoints sweep along the beam. In the original the sweep is horizontal
 * (x1 10%->110%, x2 0%->100% of container width, y=0), which cannot travel along the
 * top/bottom spokes of a circle; here the same sweep runs along each spoke instead:
 * the gradient segment keeps its original length (10% of the container), its head
 * travels from the node centre to one segment past the centre node over the duration
 * (so the pulse is fully hidden under the node circles at both ends of the loop and
 * the repeat never snaps), eased the same way. All eight pulses travel INTO the centre.
 * Node centres are computed from the circle geometry instead of
 * getBoundingClientRect/ResizeObserver; the paths rebuild when the container size
 * changes, which is the same result. Curvature is chosen per spoke so the quadratic's
 * control point is the spoke midpoint — straight radial beams.
 *
 * App adaptations (only these): web px read as dp; one shared Canvas + one frame clock
 * for all eight beams (phase is read only in the draw phase, so a frame recomposes
 * nothing), paused off-screen / while the app is not resumed; the Customize animation
 * setting maps to the clock (Reduced = 0.6x speed, the app's FixedMotion scale; Off =
 * still diagram, base paths and logos only, centre bot frozen); hidden from
 * accessibility, it is decoration.
 */
private class BeamSpec(
    val slug: String,
    val name: String,
    val angleDeg: Float, // position on the circle: -90 = top, clockwise
)

// Full circle, one node every 45 degrees from the top, clockwise. Colour order keeps
// the black marks (GitHub/Notion/Vercel), greens (Supabase/WhatsApp) and oranges
// (Zapier/Cloudflare) from sitting next to each other.
private val beamNodes = listOf(
    BeamSpec("googledrive", "Google Drive", -90f),
    BeamSpec("github", "GitHub", -45f),
    BeamSpec("supabase", "Supabase", 0f),
    BeamSpec("notion", "Notion", 45f),
    BeamSpec("whatsapp", "WhatsApp", 90f),
    BeamSpec("zapier", "Zapier", 135f),
    BeamSpec("vercel", "Vercel", 180f),
    BeamSpec("cloudflare", "Cloudflare", -135f),
)

private const val BEAM_DURATION_S = 3f // Mazhar: faster than the original 5s, repeats forever
private const val BEAM_PATH_WIDTH_DP = 2f // original pathWidth
private const val BEAM_PATH_OPACITY = 0.2f // original pathOpacity
private val BeamPathColor = Color.Gray // original pathColor "gray"
private val BeamGradientStart = Color(0xFFFFAA40) // original gradientStartColor
private val BeamGradientStop = Color(0xFF9C40FF) // original gradientStopColor
private val BeamEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f) // original easeOutExpo

private const val NODE_DP = 54f
private const val CENTRE_DP = 80f

@Composable
fun HomeAnimatedBeam(modifier: Modifier = Modifier) {
    val p = pal
    val density = LocalDensity.current.density
    val anim = Tok.anim
    var elapsed by remember { mutableFloatStateOf(0f) } // seconds, read only in Canvas draw
    var visible by remember { mutableStateOf(true) }
    val resumed = rememberResumed()
    LaunchedEffect(visible, resumed, anim) {
        if (!visible || !resumed || anim == "Off") return@LaunchedEffect
        val speed = if (anim == "Reduced") 0.6f else 1f
        var last = withFrameNanos { it }
        while (true) withFrameNanos { ns ->
            val dt = ((ns - last) / 1e9f).coerceIn(0f, 0.1f); last = ns
            elapsed = (elapsed + dt * speed) % BEAM_DURATION_S
        }
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().clearAndSetSemantics { }
            .trackVisible { if (it != visible) visible = it },
        contentAlignment = Alignment.Center,
    ) {
        // Square stage: as large as the empty state allows, capped so it stays a hero
        // in the middle of the screen instead of filling a tablet.
        val dDp = minOf(maxWidth.value, maxHeight.value, 360f)
        // Node centres on the circle, in dp from the stage's top-left. The ring radius
        // leaves the node circles just inside the stage edge.
        val centres = remember(dDp) {
            val c = dDp / 2f
            val r = c - NODE_DP / 2f - 2f
            beamNodes.map { n ->
                val a = n.angleDeg * PI.toFloat() / 180f
                Offset(c + r * cos(a), c + r * sin(a))
            }
        }
        // Beam paths in px, rebuilt only when the stage size (or density) changes:
        // M start Q ((startX+endX)/2, startY-curvature) end, exactly as the original,
        // with curvature=(startY-endY)/2 so the control point is the spoke midpoint.
        val paths = remember(dDp, density, centres) {
            val c = dDp / 2f * density
            centres.map { n ->
                val sx = n.x * density; val sy = n.y * density
                val curvature = (sy - c) / 2f
                Path().apply {
                    moveTo(sx, sy)
                    quadraticTo((sx + c) / 2f, sy - curvature, c, c)
                }
            }
        }
        Box(Modifier.size(dDp.dp)) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = Stroke(BEAM_PATH_WIDTH_DP * density, cap = StrokeCap.Round)
                paths.forEach { path ->
                    drawPath(path, BeamPathColor.copy(alpha = BEAM_PATH_OPACITY), style = stroke)
                }
                if (anim != "Off") {
                    // Original gradient sweep along each spoke (see header note):
                    // segment = 10% of the container, head node -> centre + segment,
                    // easeOutExpo over duration, repeat Infinity, delay/repeatDelay 0.
                    val e = BeamEase.transform((elapsed / BEAM_DURATION_S).coerceIn(0f, 1f))
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    val seg = 0.1f * size.width // original x1-x2 gap: 10% of container
                    centres.forEachIndexed { i, n ->
                        val node = Offset(n.x * density, n.y * density)
                        val spoke = centre - node
                        val len = spoke.getDistance()
                        val dir = spoke / len
                        val head = node + dir * (e * (len + seg))
                        val brush = Brush.linearGradient(
                            colorStops = arrayOf(
                                0f to BeamGradientStart.copy(alpha = 0f),
                                0.001f to BeamGradientStart, // original stop has no offset (= 0)
                                0.325f to BeamGradientStop,
                                1f to BeamGradientStop.copy(alpha = 0f),
                            ),
                            start = head, end = head - dir * seg,
                        )
                        drawPath(paths[i], brush, style = stroke)
                    }
                }
            }
            // Small circles over the beam ends (original demo: white circle, hairline
            // border, soft shadow, logo centred), so the lines hide behind the nodes.
            beamNodes.forEachIndexed { i, n ->
                Box(
                    Modifier.align(Alignment.TopStart)
                        .offset(x = (centres[i].x - NODE_DP / 2f).dp, y = (centres[i].y - NODE_DP / 2f).dp)
                        .size(NODE_DP.dp)
                        .shadow(if (p.dark) 2.dp else 6.dp, CircleShape,
                            ambientColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f),
                            spotColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f))
                        .clip(CircleShape),
                ) { LogoTile(n.slug, n.name, NODE_DP.dp, circle = true) }
            }
            // Centre circle: the app's own logo (main bot), larger than the nodes.
            val centreSurface = if (p.dark) Color(0xFF262624) else Color.White
            Box(
                Modifier.align(Alignment.Center).size(CENTRE_DP.dp)
                    .shadow(if (p.dark) 3.dp else 8.dp, CircleShape,
                        ambientColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f),
                        spotColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f))
                    .clip(CircleShape).background(centreSurface)
                    .border(0.5.dp, p.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) { BotAvatar(MAIN_BOT, 56.dp, mouth = true, animate = anim != "Off") }
        }
    }
}
