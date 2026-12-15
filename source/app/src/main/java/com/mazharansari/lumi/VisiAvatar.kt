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
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlin.math.roundToInt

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
        // Pure floating transparent character — no dark circle disc or ring border.
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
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
                                            var visible = 0
                                            val px = IntArray(shot.width * shot.height)
                                            shot.getPixels(px, 0, shot.width, 0, 0, shot.width, shot.height)
                                            for (pxv in px) {
                                                if (android.graphics.Color.alpha(pxv) > 25) visible++
                                            }
                                            if (visible > shot.width * shot.height / 60) {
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
    if (voiceLevel != null) LaunchedEffect(Unit) {
        while (true) { holder[0]?.evaluateJavascript("window.visiVoice&&window.visiVoice(" + voiceLevel().coerceIn(0f, 1f) + ")", null); delay(50) }
    }
    // Pure floating transparent WebGL character — no background circle, no border, no clipping.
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
            // Fully transparent WebView so only the floating visi character is visible.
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
                // Raise WebGL DPR cap from 2 to 3 for crisp HD rendering on high-DPI Android screens.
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

/** Live-call visi: voice level + activity sync, character/mood from call choices. */
@Composable
fun VisiCallAvatar(state: CallState, size: Dp, modifier: Modifier = Modifier) {
    val figure = S.choice["call.visiFigure"]?.takeIf { it in VISI_FIGURES } ?: "visitor"
    val mood = S.choice["call.visiMood"]?.takeIf { it in VISI_FEELINGS } ?: "warm"
    val activity = when (state) { CallState.LISTENING -> "listen"; CallState.THINKING -> "think"; CallState.SPEAKING -> "speak" }
    VisiAvatar(figure, mood, "figure", activity, size, modifier, animate = true,
        voiceLevel = { CallLevels.level() },
        accent = if (state == CallState.LISTENING) "soft-nod" else null,
        accentKey = if (state == CallState.LISTENING) 1 else 0)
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
 * - Pure floating character (no background circle, no close/cut button)
 * - 1-finger drag anywhere on screen, 2-finger pinch to resize (72-180dp, saved)
 * - Tap for playful reactions; reacts live when the bot is thinking, coding, or running tools.
 */
@Composable
fun VisiBotCompanion(bot: Bot, chat: Chat, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var offX by remember(bot.id) { mutableFloatStateOf(0f) }
    var offY by remember(bot.id) { mutableFloatStateOf(0f) }
    var compSize by remember {
        mutableFloatStateOf((S.choice["bot.companionSize"]?.toFloatOrNull() ?: 128f).coerceIn(72f, 180f))
    }
    var mood by remember(bot.id) { mutableStateOf(visiMoodForBot(bot)) }
    var accent by remember(bot.id) { mutableStateOf<String?>(null) }
    var accentKey by remember(bot.id) { mutableIntStateOf(0) }
    var taps by remember(bot.id) { mutableIntStateOf(0) }
    var lastTap by remember(bot.id) { mutableLongStateOf(0L) }
    val working = S.streaming[chat.id] == true
    val toolBusy = ToolRun.steps.values.any { l -> l.any { it.status == "running" } }
    val activity = when { toolBusy -> "work"; working -> "think"; else -> "idle" }
    var wasBusy by remember(bot.id) { mutableStateOf(false) }

    // Live movement & expressive reactions while coding, running tools, or thinking.
    LaunchedEffect(working, toolBusy) {
        if (toolBusy || working) {
            wasBusy = true
            mood = "curious"
            while (true) {
                accent = if (toolBusy) "tilt" else "soft-nod"
                accentKey++
                delay(3200)
            }
        } else if (wasBusy) {
            wasBusy = false
            mood = "delighted"
            accent = "soft-nod"
            accentKey++
        }
    }
    LaunchedEffect(mood, working, toolBusy) {
        if (!working && !toolBusy && mood != visiMoodForBot(bot)) {
            delay(3500)
            mood = visiMoodForBot(bot)
        }
    }

    Box(
        modifier
            .offset { IntOffset(offX.roundToInt(), offY.roundToInt()) }
            .size(compSize.dp)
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
            visiFigureForBot(bot),
            mood,
            visiFormForBot(bot),
            activity,
            compSize.dp,
            animate = true,
            framing = "bust",
            accent = accent,
            accentKey = accentKey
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
