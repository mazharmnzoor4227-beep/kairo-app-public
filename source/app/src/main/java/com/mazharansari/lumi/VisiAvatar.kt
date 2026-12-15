package com.mazharansari.lumi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    val discBg = pal.card
    val key = "v2|$fig|$feel|$frm|$framing|" + discBg.value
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
        val outerMod = if (bmp == null && canRenderNow) modifier.size(size) else modifier.size(size).clip(CircleShape).background(discBg).border(0.8.dp, pal.line, CircleShape)
        Box(outerMod, contentAlignment = Alignment.Center) {
            if (bmp != null) {
                Image(bmp!!.asImageBitmap(), null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
            } else if (canRenderNow) {
                // Capture 1 WebGL snapshot at a time so Android GPU never drops WebGL contexts.
                VisiWebView(fig, feel, frm, "idle", size, Modifier, framing, still = true) { web ->
                    fun attempt(n: Int) {
                        web.postDelayed({
                            web.evaluateJavascript("window.visiSnapshot&&window.visiSnapshot()") { raw ->
                                var done = false
                                runCatching {
                                    val b64 = raw?.trim('"')?.substringAfter("base64,", "") ?: ""
                                    if (b64.length > 2000) {
                                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                                        val shot = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        if (shot != null) {
                                            val bg = discBg
                                            var visible = 0
                                            val px = IntArray(shot.width * shot.height)
                                            shot.getPixels(px, 0, shot.width, 0, 0, shot.width, shot.height)
                                            for (pxv in px) {
                                                val dr = kotlin.math.abs(android.graphics.Color.red(pxv) / 255f - bg.red)
                                                val dg = kotlin.math.abs(android.graphics.Color.green(pxv) / 255f - bg.green)
                                                val db = kotlin.math.abs(android.graphics.Color.blue(pxv) / 255f - bg.blue)
                                                if (dr + dg + db > 0.25f) visible++
                                            }
                                            if (visible > shot.width * shot.height / 50) {
                                                visiSnapshots[key] = shot
                                                runCatching { visiSnapFile(ctx, key).outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 95, it) } }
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
                Box(Modifier.matchParentSize().border(0.8.dp, pal.line, CircleShape))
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
    // Native oval clip lives on the WebView (ViewOutlineProvider) — Compose .clip(CircleShape)
    // on a hardware-accelerated WebGL WebView renders blank on many Mali/Adreno GPUs.
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        VisiWebView(fig, feel, frm, activity, size, Modifier, framing, still = false) { holder[0] = it }
        Box(Modifier.matchParentSize().border(0.8.dp, pal.line, CircleShape))
    }
}

private var visiHtmlTemplate: String? = null

@Composable
private fun VisiWebView(figure: String, mood: String, form: String, activity: String, size: Dp, modifier: Modifier, framing: String, still: Boolean, onReady: (WebView) -> Unit) {
    val bg = pal.card
    val bgHex = "%02x%02x%02x".format((bg.red * 255).toInt(), (bg.green * 255).toInt(), (bg.blue * 255).toInt())
    val bgArgb = android.graphics.Color.rgb((bg.red * 255).toInt(), (bg.green * 255).toInt(), (bg.blue * 255).toInt())
    AndroidView(factory = { c ->
        WebView(c).apply {
            // Opaque disc background: transparent WebGL composites invisible
            // on this phone's GPU, so the canvas is opaque (see visi.html).
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(bgArgb)
            // Keep default LAYER_TYPE_NONE so Chromium WebView composites WebGL directly
            // onto the hardware-accelerated window surface without a blank offscreen FBO.
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) }
            }
            clipToOutline = true
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            webChromeClient = android.webkit.WebChromeClient()
            @Suppress("DEPRECATION") settings.allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION") settings.allowUniversalAccessFromFileURLs = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) { onReady(v) }
            }
            // Bundle inlined into the page: a file:// subresource script is
            // blocked by Android WebView file-access rules, which left every
            // avatar blank. Inline = no fetch, always loads.
            val template = visiHtmlTemplate ?: run {
                val html = c.assets.open("visi/visi.html").bufferedReader().readText()
                val bundle = c.assets.open("visi/visi.bundle.js").bufferedReader().readText()
                html.replace("<script src=\"visi.bundle.js\"></script>", "<script>" + bundle + "</script>")
                    .also { visiHtmlTemplate = it }
            }
            val vp = "window.__VP={figure:'$figure',feeling:'$mood',form:'$form',activity:'$activity',framing:'$framing',still:'" + (if (still) "1" else "0") + "',bg:'$bgHex'};"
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

/** Draggable visi companion floating over a bot chat. Tap it repeatedly and it gets annoyed. */
@Composable
fun VisiBotCompanion(bot: Bot, chat: Chat, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var hidden by remember(bot.id) { mutableStateOf(false) }
    var offX by remember(bot.id) { mutableFloatStateOf(0f) }
    var offY by remember(bot.id) { mutableFloatStateOf(0f) }
    var mood by remember(bot.id) { mutableStateOf(visiMoodForBot(bot)) }
    var accent by remember(bot.id) { mutableStateOf<String?>(null) }
    var accentKey by remember(bot.id) { mutableIntStateOf(0) }
    var taps by remember(bot.id) { mutableIntStateOf(0) }
    var lastTap by remember(bot.id) { mutableLongStateOf(0L) }
    val working = S.streaming[chat.id] == true
    val toolBusy = ToolRun.steps.values.any { l -> l.any { it.status == "running" } }
    val activity = when { toolBusy -> "work"; working -> "think"; else -> "idle" }
    LaunchedEffect(mood) { if (mood != visiMoodForBot(bot)) { delay(3500); mood = visiMoodForBot(bot) } }
    if (hidden) {
        Box(modifier.offset { IntOffset(offX.roundToInt(), offY.roundToInt()) }
            .clip(RoundedCornerShape(50)).background(pal.card).border(0.8.dp, pal.line, RoundedCornerShape(50))
            .clickable { hidden = false }.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Text(bot.name, color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    Box(modifier.offset { IntOffset(offX.roundToInt(), offY.roundToInt()) }) {
        Box(Modifier.size(104.dp).pointerInput(bot.id) {
            var moved = 0f
            detectDragGestures(
                onDragStart = { moved = 0f; mood = "curious"; accent = "tilt"; accentKey++ },
                onDragEnd = {
                    if (moved < with(density) { 10.dp.toPx() }) {
                        val now = System.currentTimeMillis()
                        taps = if (now - lastTap > 3000) 1 else taps + 1; lastTap = now
                        when {
                            taps >= 5 -> { mood = "angry"; accent = "shake"; accentKey++; taps = 0 }
                            taps >= 3 -> { mood = "startled"; accent = "tilt"; accentKey++ }
                            else -> { mood = "curious"; accent = "soft-nod"; accentKey++ }
                        }
                    }
                },
            ) { change, drag ->
                change.consume(); moved += kotlin.math.abs(drag.x) + kotlin.math.abs(drag.y)
                offX += drag.x; offY += drag.y
            }
        }, contentAlignment = Alignment.Center) {
            VisiAvatar(visiFigureForBot(bot), mood, visiFormForBot(bot), activity, 104.dp, animate = true, accent = accent, accentKey = accentKey)
        }
        Box(Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(pal.card)
            .border(0.8.dp, pal.line, CircleShape).clickable { hidden = true }, contentAlignment = Alignment.Center) {
            Text("×", color = pal.muted, fontSize = 14.sp)
        }
    }
}

/** Shared 30fps clock for animated surfaces (was in the removed Fluffy.kt). */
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
