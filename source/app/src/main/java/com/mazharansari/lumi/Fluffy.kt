package com.mazharansari.lumi

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

/** 2.4: one fluffy, furry version of each ORIGINAL bot avatar (same shape, colour and eyes), in BotShapes order. */
val FLUFFY24 = listOf(
    R.drawable.fz_00, R.drawable.fz_01, R.drawable.fz_02, R.drawable.fz_03, R.drawable.fz_04, R.drawable.fz_05,
    R.drawable.fz_06, R.drawable.fz_07, R.drawable.fz_08, R.drawable.fz_09, R.drawable.fz_10, R.drawable.fz_11,
    R.drawable.fz_12, R.drawable.fz_13, R.drawable.fz_14, R.drawable.fz_15, R.drawable.fz_16, R.drawable.fz_17,
)

/**
 * Heat fix: ONE shared animation clock for every avatar on screen, ticking at 30 fps, instead of
 * each avatar running its own withFrameMillis loop at full refresh rate forever (a bot list or
 * picker grid meant dozens of frame callbacks + layer redraws per vsync, even off-screen).
 * The first active avatar to compose owns the loop; when it leaves, another takes over within
 * 200 ms. Time is absolute (frame clock), so handovers and pauses never jump the pose.
 * Breathing/sway/hop are slow motions: 30 fps looks the same and halves the GPU redraw work
 * (more on 90/120 Hz phones).
 */
internal object AvatarClock {
    var t by mutableFloatStateOf(0f)
        private set
    private var running = false

    suspend fun run() {
        while (true) {
            if (!running) {
                running = true
                try {
                    var last = 0L
                    while (true) withFrameMillis { ms ->
                        if (ms - last >= 33L) { last = ms; t = (ms % 3_600_000L) / 1000f }
                    }
                } finally { running = false }
            }
            delay(200)   // another avatar owns the clock; just wait to take over if it leaves
        }
    }
}

/** True while the activity is resumed; infinite animations pause with the app instead of running behind it. */
@Composable
internal fun rememberResumed(): Boolean {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    }
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> resumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return resumed
}

/** Reports whether any part of this layout is inside the window (scroll rows/grids keep off-screen items composed). */
internal fun Modifier.trackVisible(set: (Boolean) -> Unit): Modifier = onGloballyPositioned { c ->
    val p = c.positionInWindow(); val root = c.findRootCoordinates().size
    set(p.x < root.width && p.y < root.height && p.x + c.size.width > 0f && p.y + c.size.height > 0f)
}

/**
 * Code-driven motion on the still image.
 * Idle: slow breathing scale, gentle sway, and a blink on the main bot (a quick vertical squint).
 * Working (thinking, streaming, running tools): a hopping bounce with squash on landing, a head tilt and a wiggle.
 *
 * Heat fix: motion runs only while the avatar is on screen, the app is resumed, and either it is
 * working or big enough to be a hero avatar (> 36 dp). Small idle avatars in chat/list rows stay
 * still, and [animate] = false forces a static row (picker/settings lists). A frozen avatar holds
 * its last pose; it never reads the clock, so it costs no redraws.
 */
@Composable
fun FluffyAvatar(i: Int, size: Dp, working: Boolean = false, modifier: Modifier = Modifier, animate: Boolean = true) {
    val idx = i.mod(FLUFFY24.size)
    var visible by remember { mutableStateOf(true) }
    val resumed = rememberResumed()
    val active = animate && visible && resumed && (working || size > 36.dp)
    if (active) LaunchedEffect(Unit) { AvatarClock.run() }
    val w by animateFloatAsState(if (working) 1f else 0f, tween(350), label = "w")
    var blink by remember { mutableFloatStateOf(0f) }
    if (idx == MAIN_BOT && active) LaunchedEffect(Unit) { blink = 0f; while (true) { delay((2600..5200).random().toLong())
        animate(0f, 1f, animationSpec = tween(80)) { v, _ -> blink = v }; delay(60); animate(1f, 0f, animationSpec = tween(120)) { v, _ -> blink = v } } }
    val phase = idx * 0.37f   // avatars sharing one clock still breathe out of sync with each other
    val held = remember { floatArrayOf(0f) }
    Box(modifier.size(size).trackVisible { if (it != visible) visible = it }.graphicsLayer {
        val t = if (active) (AvatarClock.t + phase).also { held[0] = it } else held[0]
        // idle
        val breath = 1f + 0.025f * sin(t * 1.6f)
        val sway = 2.2f * sin(t * 0.9f)
        // working: hop every ~0.7 s, tilt, wiggle
        val ph = (t / 0.7f) % 1f
        val hop = abs(sin(ph * Math.PI.toFloat()))
        val land = 1f - hop
        val hopY = -hop * size.toPx() * 0.16f
        val sq = 1f - 0.08f * land * land
        val tilt = 9f * sin(t * 4.2f)
        val wig = 5f * sin(t * 11f)
        scaleX = breath * (1f - w) + (1f + (1f - sq) * 0.8f) * w
        scaleY = breath * (1f - w) + sq * w
        scaleY *= 1f - 0.10f * (if (active) blink else 0f) * (1f - w)
        translationY = hopY * w
        rotationZ = sway * (1f - w) + (tilt + wig) * w
        transformOrigin = TransformOrigin(0.5f, if (w > 0.5f) 0.9f else 0.85f)
    }) {
        Image(painterResource(FLUFFY24[idx]), null, Modifier.size(size), contentScale = ContentScale.Fit)
    }
}
