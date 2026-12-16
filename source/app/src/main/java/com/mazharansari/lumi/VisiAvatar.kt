package com.mazharansari.lumi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** visi (MIT, joshkim456/visi) bundled in assets/visi — see assets/visi/LICENSE. */
val VISI_FIGURES = listOf("keeper", "visitor", "sprout", "sentinel", "lantern", "flame", "warden")
val VISI_FEELINGS = listOf("calm", "warm", "curious", "unsure", "delighted", "startled", "angry", "deflated", "docile", "disdainful", "neutral")

fun visiFigureForIndex(i: Int) = VISI_FIGURES[i.mod(VISI_FIGURES.size)]
fun visiFigureForBot(bot: Bot) = S.choice["bot.visiFigure:" + bot.id]?.takeIf { it in VISI_FIGURES } ?: visiFigureForIndex(bot.avatar)
fun visiMoodForBot(bot: Bot) = S.choice["bot.visiMood:" + bot.id]?.takeIf { it in VISI_FEELINGS } ?: "warm"
fun visiFormForBot(bot: Bot) = if (S.choice["bot.visiForm:" + bot.id] == "ball") "ball" else "figure"

private val visiSnapshots = mutableMapOf<String, Bitmap>()
private var visiSnapTurn by mutableIntStateOf(0)
private val visiSnapActive = mutableStateOf<String?>(null)

private fun visiSnapFile(ctx: android.content.Context, key: String): java.io.File {
    val dir = java.io.File(ctx.cacheDir, "visi_snaps").apply { mkdirs() }
    val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
    return java.io.File(dir, "$safe.png")
}

@Composable
fun VisiAvatar(
    figure: String,
    mood: String = "warm",
    form: String = "figure",
    activity: String = "idle",
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    framing: String = "bust",
    voiceLevel: (() -> Float)? = null,
    accent: String? = null,
    accentKey: Int = 0,
    gazeX: Float = 0f,
    gazeY: Float = 0f,
    staggerSeed: Float = 0f,
) {
    val fig = if (figure in VISI_FIGURES) figure else "visitor"
    val feel = if (mood in VISI_FEELINGS) mood else "warm"
    val frm = if (form == "ball") "ball" else "figure"
    val key = "v3|$fig|$feel|$frm|$framing"
    if (!animate) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var bmp by remember(key) {
            mutableStateOf(visiSnapshots[key] ?: runCatching {
                val f = visiSnapFile(ctx, key)
                if (f.exists()) BitmapFactory.decodeFile(f.path)?.also { visiSnapshots[key] = it } else null
            }.getOrNull())
        }
        val activeKey = visiSnapActive.value
        val canRenderNow = bmp == null && (activeKey == null || activeKey == key)
        DisposableEffect(key, bmp) {
            if (bmp == null && visiSnapActive.value == null) visiSnapActive.value = key
            onDispose { if (visiSnapActive.value == key) visiSnapActive.value = null }
        }
        LaunchedEffect(visiSnapTurn, bmp) {
            if (bmp == null && visiSnapActive.value == null) visiSnapActive.value = key
        }
        // Lightweight 60fps idle/working animation on top of the crisp HD snapshot
        var visible by remember { mutableStateOf(true) }
        val resumed = rememberResumed()
        val working = activity == "work" || activity == "think"
        val active = visible && resumed && bmp != null
        if (active) LaunchedEffect(Unit) { AvatarClock.run() }

        Box(
            modifier
                .size(size)
                .trackVisible { if (it != visible) visible = it }
                .graphicsLayer {
                    if (!active) return@graphicsLayer
                    val t = AvatarClock.t + staggerSeed
                    val bob = if (working) -abs(sin(t * 4.2f)) * 5.dp.toPx() else sin(t * 1.8f) * 2.8.dp.toPx()
                    val breath = if (working) 1f + 0.045f * sin(t * 5.2f) else 1f + 0.024f * sin(t * 1.6f)
                    val sway = if (working) sin(t * 5.4f) * 6.5f else sin(t * 1.05f) * 3.2f
                    translationY = bob
                    scaleX = breath
                    scaleY = breath
                    rotationZ = sway
                    transformOrigin = TransformOrigin(0.5f, 0.78f)
                },
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(bmp!!.asImageBitmap(), null, Modifier.size(size), contentScale = ContentScale.Fit)
            } else if (canRenderNow) {
                VisiWebView(fig, feel, frm, "idle", size, Modifier, framing, still = true) { web ->
                    fun attempt(n: Int) {
                        web.postDelayed({
                            web.evaluateJavascript("window.visiSnapshot&&window.visiSnapshot()") { raw ->
                                var done = false
                                runCatching {
                                    val b64 = raw?.trim('"')?.substringAfter("base64,", "") ?: ""
                                    if (b64.length > 1500) {
                                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                                        val shot = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        if (shot != null) {
                                            var visiblePx = 0
                                            val px = IntArray(shot.width * shot.height)
                                            shot.getPixels(px, 0, shot.width, 0, 0, shot.width, shot.height)
                                            for (pxv in px) {
                                                if (android.graphics.Color.alpha(pxv) > 25) visiblePx++
                                            }
                                            if (visiblePx > shot.width * shot.height / 60) {
                                                visiSnapshots[key] = shot
                                                runCatching { visiSnapFile(ctx, key).outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                                                bmp = shot
                                                done = true
                                            }
                                        }
                                    }
                                }
                                if (done) {
                                    if (visiSnapActive.value == key) visiSnapActive.value = null
                                    visiSnapTurn++
                                } else if (n < 6) {
                                    attempt(n + 1)
                                } else {
                                    if (visiSnapActive.value == key) visiSnapActive.value = null
                                    visiSnapTurn++
                                }
                            }
                        }, if (n == 0) 650 else 800)
                    }
                    attempt(0)
                }
            }
        }
        return
    }
    val holder = remember { arrayOfNulls<WebView>(1) }
    DisposableEffect(Unit) { onDispose { holder[0]?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }; holder[0] = null } }
    LaunchedEffect(fig) { holder[0]?.evaluateJavascript("window.visiSetFigure&&window.visiSetFigure('$fig')", null) }
    LaunchedEffect(feel) { holder[0]?.evaluateJavascript("window.visiSetFeeling&&window.visiSetFeeling('$feel')", null) }
    LaunchedEffect(frm) { holder[0]?.evaluateJavascript("window.visiSetForm&&window.visiSetForm('$frm')", null) }
    LaunchedEffect(activity) { holder[0]?.evaluateJavascript("window.visiSetActivity&&window.visiSetActivity('$activity')", null) }
    LaunchedEffect(accentKey) { if (accentKey > 0 && accent != null) holder[0]?.evaluateJavascript("window.visiAccent&&window.visiAccent('$accent')", null) }
    LaunchedEffect(gazeX, gazeY) {
        val gx = gazeX.coerceIn(-1f, 1f)
        val gy = gazeY.coerceIn(-1f, 1f)
        holder[0]?.evaluateJavascript("window.visiGaze&&window.visiGaze($gx,$gy)", null)
    }
    if (voiceLevel != null) LaunchedEffect(Unit) {
        while (true) { holder[0]?.evaluateJavascript("window.visiVoice&&window.visiVoice(" + voiceLevel().coerceIn(0f, 1f) + ")", null); delay(50) }
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        VisiWebView(fig, feel, frm, activity, size, Modifier, framing, still = false) { holder[0] = it }
    }
}

private var visiHtmlTemplate: String? = null

@Composable
private fun VisiWebView(figure: String, mood: String, form: String, activity: String, size: Dp, modifier: Modifier, framing: String, still: Boolean, onReady: (WebView) -> Unit) {
    AndroidView(factory = { c ->
        WebView(c).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            @Suppress("DEPRECATION") settings.allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION") settings.allowUniversalAccessFromFileURLs = true
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) { onReady(v) }
            }
            val template = visiHtmlTemplate ?: run {
                val html = c.assets.open("visi/visi.html").bufferedReader().readText()
                val bundle = c.assets.open("visi/visi.bundle.js").bufferedReader().readText()
                    .replace("Math.min(window.devicePixelRatio||1,2)", "Math.min(window.devicePixelRatio||2,3)")
                html.replace("<script src=\"visi.bundle.js\"></script>", "<script>" + bundle + "</script>")
                    .also { visiHtmlTemplate = it }
            }
            val vp = "window.__VP={figure:'$figure',feeling:'$mood',form:'$form',activity:'$activity',framing:'$framing',still:'" + (if (still) "1" else "0") + "'};"
            loadDataWithBaseURL("https://visi.local/", template.replace("/*__VP__*/", vp), "text/html", "utf-8", null)
        }
    }, modifier = modifier.size(size))
}

/** Live-call visi: voice level + activity sync + lively speaking/listening/thinking movement. */
@Composable
fun VisiCallAvatar(state: CallState, size: Dp, modifier: Modifier = Modifier) {
    val figure = S.choice["call.visiFigure"]?.takeIf { it in VISI_FIGURES } ?: "visitor"
    val mood = S.choice["call.visiMood"]?.takeIf { it in VISI_FEELINGS } ?: "warm"
    val activity = when (state) { CallState.LISTENING -> "listen"; CallState.THINKING -> "think"; CallState.SPEAKING -> "speak" }

    var accent by remember { mutableStateOf<String?>(null) }
    var accentKey by remember { mutableIntStateOf(0) }
    var gazeX by remember { mutableFloatStateOf(0f) }
    var gazeY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) { AvatarClock.run() }
    LaunchedEffect(state) {
        var step = 0
        while (true) {
            when (state) {
                CallState.SPEAKING -> {
                    accent = if (step % 2 == 0) "soft-nod" else "tilt"
                    accentKey++
                    gazeX = sin(step * 1.3f) * 0.45f
                    gazeY = cos(step * 0.9f) * 0.2f
                    delay(1800)
                }
                CallState.THINKING -> {
                    accent = "tilt"
                    accentKey++
                    gazeX = if (step % 2 == 0) -0.55f else 0.55f
                    gazeY = -0.35f
                    delay(2000)
                }
                CallState.LISTENING -> {
                    accent = "soft-nod"
                    accentKey++
                    gazeX = sin(step * 0.8f) * 0.35f
                    gazeY = 0.05f
                    delay(2800)
                }
            }
            step++
        }
    }

    VisiAvatar(
        figure = figure,
        mood = mood,
        form = "figure",
        activity = activity,
        size = size,
        modifier = modifier.graphicsLayer {
            val t = AvatarClock.t
            val lvl = CallLevels.level().coerceIn(0f, 1f)
            when (state) {
                CallState.SPEAKING -> {
                    val pulse = 1f + 0.025f * sin(t * 4f) + lvl * 0.075f
                    scaleX = pulse
                    scaleY = pulse
                    translationY = sin(t * 3.2f) * 6.dp.toPx() - lvl * 10.dp.toPx()
                    rotationZ = sin(t * 2.4f) * (2.5f + lvl * 3.5f)
                }
                CallState.THINKING -> {
                    scaleX = 1f + 0.02f * sin(t * 2.2f)
                    scaleY = 1f + 0.02f * sin(t * 2.2f)
                    translationY = sin(t * 2.0f) * 5.dp.toPx()
                    rotationZ = sin(t * 1.4f) * 4.5f
                }
                CallState.LISTENING -> {
                    scaleX = 1f + 0.02f * sin(t * 1.8f)
                    scaleY = 1f + 0.02f * sin(t * 1.8f)
                    translationY = sin(t * 1.6f) * 5.dp.toPx()
                    rotationZ = sin(t * 0.9f) * 2.2f
                }
            }
        },
        animate = true,
        voiceLevel = { CallLevels.level() },
        accent = accent,
        accentKey = accentKey,
        gazeX = gazeX,
        gazeY = gazeY
    )
}

@Composable
fun VisiChoiceChips(label: String, options: List<String>, selected: String, onPick: (String) -> Unit) {
    val p = pal
    Text(label, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) p.text else p.card)
                .border(0.8.dp, p.line, RoundedCornerShape(50))
                .clickable { onPick(o) }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(o.replaceFirstChar { it.uppercase() }, color = if (on) p.onText else p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * Floating visi companion inside a bot chat:
 * - Hidden automatically during a Live Call (VoiceUi.call) so only 1 bot appears
 * - 1-finger drag anywhere on screen, 2-finger pinch to resize (72-180dp, saved)
 * - Lively idle floating, working/thinking motion, and voice/listen eye-tracking
 */
@Composable
fun VisiBotCompanion(bot: Bot, chat: Chat, modifier: Modifier = Modifier) {
    if (VoiceUi.call) return
    val density = LocalDensity.current
    var offX by remember(bot.id) { mutableFloatStateOf(0f) }
    var offY by remember(bot.id) { mutableFloatStateOf(0f) }
    var compSize by remember {
        mutableFloatStateOf((S.choice["bot.companionSize"]?.toFloatOrNull() ?: 132f).coerceIn(72f, 180f))
    }
    var mood by remember(bot.id) { mutableStateOf(visiMoodForBot(bot)) }
    var accent by remember(bot.id) { mutableStateOf<String?>(null) }
    var accentKey by remember(bot.id) { mutableIntStateOf(0) }
    var gazeX by remember(bot.id) { mutableFloatStateOf(0f) }
    var gazeY by remember(bot.id) { mutableFloatStateOf(0f) }
    var taps by remember(bot.id) { mutableIntStateOf(0) }
    var lastTap by remember(bot.id) { mutableLongStateOf(0L) }

    val working = S.streaming[chat.id] == true
    val toolBusy = ToolRun.steps.values.any { l -> l.any { it.status == "running" } }
    val speaking = Speaker.playing != null
    val activity = when {
        speaking -> "speak"
        toolBusy -> "work"
        working -> "think"
        else -> "idle"
    }
    var wasBusy by remember(bot.id) { mutableStateOf(false) }

    LaunchedEffect(Unit) { AvatarClock.run() }

    // Live movement, voice eye-tracking & expressive reactions
    LaunchedEffect(working, toolBusy, speaking) {
        if (speaking) {
            mood = "delighted"
            var tick = 0
            while (true) {
                // Look toward the spoken message area (left/down) and sweep naturally while speaking
                gazeX = -0.55f + sin(tick * 1.1f) * 0.25f
                gazeY = 0.15f + cos(tick * 0.9f) * 0.2f
                accent = if (tick % 2 == 0) "soft-nod" else "tilt"
                accentKey++
                tick++
                delay(1400)
            }
        } else if (toolBusy || working) {
            wasBusy = true
            mood = "curious"
            var tick = 0
            while (true) {
                accent = if (toolBusy) "tilt" else "soft-nod"
                accentKey++
                gazeX = sin(tick * 1.4f) * 0.55f
                gazeY = -0.2f + cos(tick * 1.1f) * 0.2f
                tick++
                delay(2200)
            }
        } else {
            if (wasBusy) {
                wasBusy = false
                mood = "delighted"
                accent = "soft-nod"
                accentKey++
            }
            var tick = 0
            while (true) {
                delay(4200)
                accent = if (tick % 2 == 0) "soft-nod" else "tilt"
                accentKey++
                gazeX = sin(tick * 0.9f) * 0.35f
                gazeY = cos(tick * 0.7f) * 0.15f
                tick++
            }
        }
    }
    LaunchedEffect(mood, working, toolBusy, speaking) {
        if (!working && !toolBusy && !speaking && mood != visiMoodForBot(bot)) {
            delay(3500)
            mood = visiMoodForBot(bot)
        }
    }

    Box(
        modifier
            .offset { IntOffset(offX.roundToInt(), offY.roundToInt()) }
            .size(compSize.dp)
            .graphicsLayer {
                val t = AvatarClock.t
                val amp = if (working || toolBusy || speaking) 5.5.dp.toPx() else 3.5.dp.toPx()
                val speed = if (working || toolBusy || speaking) 3.2f else 1.5f
                translationY = sin(t * speed) * amp
                rotationZ = sin(t * (speed * 0.55f)) * (if (working || toolBusy || speaking) 4.2f else 2.0f)
            }
            .pointerInput(bot.id) {
                val tapSlop = with(density) { 10.dp.toPx() }
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = 0f
                    var pinched = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val pressedCount = e.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            val z = e.calculateZoom()
                            if (z != 1f) {
                                pinched = true
                                compSize = (compSize * z).coerceIn(72f, 180f)
                                e.changes.forEach { it.consume() }
                            }
                        } else if (pressedCount == 1) {
                            val pan = e.calculatePan()
                            if (pan.x != 0f || pan.y != 0f) {
                                moved += abs(pan.x) + abs(pan.y)
                                offX += pan.x
                                offY += pan.y
                                gazeX = (pan.x / 18f).coerceIn(-0.9f, 0.9f)
                                gazeY = (pan.y / 18f).coerceIn(-0.9f, 0.9f)
                                e.changes.forEach { it.consume() }
                            }
                        }
                        if (pressedCount == 0) break
                    }
                    if (pinched) {
                        S.choice["bot.companionSize"] = compSize.roundToInt().toString()
                        S.save()
                    } else if (moved < tapSlop) {
                        val now = System.currentTimeMillis()
                        taps = if (now - lastTap > 3000) 1 else taps + 1
                        lastTap = now
                        when {
                            taps >= 5 -> { mood = "angry"; accent = "shake"; accentKey++; taps = 0 }
                            taps >= 3 -> { mood = "startled"; accent = "tilt"; accentKey++ }
                            else -> { mood = "delighted"; accent = "soft-nod"; accentKey++ }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        VisiAvatar(
            figure = visiFigureForBot(bot),
            mood = mood,
            form = visiFormForBot(bot),
            activity = activity,
            size = compSize.dp,
            animate = true,
            framing = "bust",
            voiceLevel = if (speaking) { { 0.45f + 0.4f * abs(sin(AvatarClock.t * 6.5f)) } } else null,
            accent = accent,
            accentKey = accentKey,
            gazeX = gazeX,
            gazeY = gazeY
        )
    }
}

/** Shared 30fps clock for animated surfaces. */
object AvatarClock {
    var t by mutableFloatStateOf(0f)
    private var running = false
    suspend fun run() {
        if (running) return; running = true
        try { var last = System.currentTimeMillis(); while (true) { delay(33); val now = System.currentTimeMillis(); t += (now - last) / 1000f; last = now } }
        finally { running = false }
    }
}

@Composable
fun rememberResumed(): Boolean {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            resumed = e == androidx.lifecycle.Lifecycle.Event.ON_RESUME || owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return resumed
}

fun Modifier.trackVisible(onChange: (Boolean) -> Unit): Modifier =
    this.onGloballyPositioned { c ->
        val b = c.boundsInRoot()
        onChange(c.isAttached && c.size.width > 0 && c.size.height > 0 && b.bottom > 0f && b.right > 0f)
    }
