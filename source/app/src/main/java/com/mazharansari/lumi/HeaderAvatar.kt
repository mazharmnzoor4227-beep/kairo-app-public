package com.mazharansari.lumi

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 2.8.1: the home-screen header avatar. Choice: "shape:N" (animated bot set), "bot:<id>" (one of your bots), "image" (gallery photo, cropped round). */
object HeaderAv {
    const val MIN = 32f; const val MAX = 96f; const val DEF = 48f
    var choice by mutableStateOf("shape:" + MAIN_BOT)
    var size by mutableFloatStateOf(DEF)
    var imgVer by mutableIntStateOf(0)
    var resizing by mutableStateOf(false)
    private val prefs get() = S.app.getSharedPreferences("kairo_header", Context.MODE_PRIVATE)
    fun load() { runCatching { prefs.getString("choice", null)?.let { choice = it }; size = prefs.getFloat("size", DEF).coerceIn(MIN, MAX) } }
    fun pick(c: String) { choice = c; runCatching { prefs.edit().putString("choice", c).apply() }; S.choice["headerAv"] = c; S.save() }
    fun resize(v: Float) { size = v.coerceIn(MIN, MAX); runCatching { prefs.edit().putFloat("size", size).apply() } }
    fun file(ctx: Context) = java.io.File(ctx.filesDir, "header_avatar.png")
    // Perf: the decoded bitmap is cached process-wide (keyed by imgVer) instead of being re-decoded
    // from disk on the main thread every time the header re-enters composition.
    @Volatile private var cachedBmp: Bitmap? = null
    @Volatile private var cachedVer: Int = -1
    fun cachedImage(): Bitmap? = if (cachedVer == imgVer) cachedBmp else null
    /** Last decoded bitmap even if stale, so a photo change never flashes the fallback avatar. */
    fun lastImage(): Bitmap? = cachedBmp
    fun image(ctx: Context): Bitmap? {
        cachedImage()?.let { return it }
        val f = file(ctx)
        val bmp = if (f.exists()) runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull() else null
        cachedBmp = bmp; cachedVer = imgVer
        return bmp
    }
    /** Decode, centre-crop to a square and save 512px; shown clipped to a circle. */
    fun saveImage(ctx: Context, uri: Uri): Boolean = runCatching {
        val src: Bitmap = if (Build.VERSION.SDK_INT >= 28)
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                val m = max(info.size.width, info.size.height); if (m > 1600) d.setTargetSampleSize(max(1, m / 1024)) }
        else ctx.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) }!!
        val s = min(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
        val out = Bitmap.createScaledBitmap(sq, 512, 512, true)
        file(ctx).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        imgVer++; pick("image"); true
    }.getOrDefault(false)
    /** Bot index for the current choice, or null when the custom image is shown. */
    fun botIndex(): Int? {
        val c = choice
        return when {
            c == "image" -> null
            c.startsWith("bot:") -> S.bots.firstOrNull { it.id == c.removePrefix("bot:") }?.avatar ?: MAIN_BOT
            c.startsWith("shape:") -> c.removePrefix("shape:").toIntOrNull() ?: MAIN_BOT
            else -> MAIN_BOT
        }
    }
}

/** Round custom image with the same idle breathing / sway and working hop as the animated bots. */
@Composable
fun CustomHeaderImage(size: Dp, working: Boolean) {
    val ctx = LocalContext.current
    // Perf: decode off the main thread on first use; after that the cached bitmap is instant.
    val bmpState = produceState<Bitmap?>(HeaderAv.cachedImage() ?: HeaderAv.lastImage(), HeaderAv.imgVer) {
        if (HeaderAv.cachedImage() == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HeaderAv.image(ctx) }
    }
    val bmp = bmpState.value
    if (bmp == null) { FluffyAvatar(MAIN_BOT, size, working); return }
    val img = remember(bmp) { bmp.asImageBitmap() }
    // Heat fix: shared 30 fps AvatarClock (was its own full-refresh frame loop), paused off-screen /
    // when the app is not resumed; small idle header sizes stay still like list rows.
    var visible by remember { mutableStateOf(true) }
    val resumed = rememberResumed()
    val active = visible && resumed && (working || size > 36.dp)
    if (active) LaunchedEffect(Unit) { AvatarClock.run() }
    val held = remember { floatArrayOf(0f) }
    val w by animateFloatAsState(if (working) 1f else 0f, tween(350), label = "cw")
    Image(img, null, Modifier.size(size).trackVisible { if (it != visible) visible = it }.graphicsLayer {
        val t = if (active) AvatarClock.t.also { held[0] = it } else held[0]
        val breath = 1f + 0.025f * sin(t * 1.6f)
        val sway = 2.2f * sin(t * 0.9f)
        val ph = (t / 0.7f) % 1f
        val hop = abs(sin(ph * Math.PI.toFloat()))
        val sq = 1f - 0.08f * (1f - hop) * (1f - hop)
        scaleX = breath * (1f - w) + (1f + (1f - sq) * 0.8f) * w
        scaleY = breath * (1f - w) + sq * w
        translationY = -hop * size.toPx() * 0.16f * w
        rotationZ = sway * (1f - w) + (9f * sin(t * 4.2f) + 5f * sin(t * 11f)) * w
        transformOrigin = TransformOrigin(0.5f, 0.85f)
    }.clip(CircleShape), contentScale = ContentScale.Crop)
}

/** Draws the chosen header avatar at the chosen size (or [previewSize]) with idle/working animation. */
@Composable
fun HeaderAvatarView(working: Boolean, previewSize: Dp? = null) {
    val sz = previewSize ?: HeaderAv.size.dp
    val idx = HeaderAv.botIndex()
    if (idx == null) CustomHeaderImage(sz, working) else BotAvatar(idx, sz, if (working) BotState.WORKING else BotState.DEFAULT, mouth = true)
}

/** Header avatar with long-press then pinch to resize (32-96dp), persisted. */
@Composable
fun HeaderAvatarInteractive() {
    // Perf: derivedStateOf so step/streaming map churn only recomposes the header when busy actually flips.
    val busy by remember { derivedStateOf { S.streaming.values.any { it } || ToolRun.steps.values.any { l -> l.any { it.status == "running" || it.status == "approve" } } } }
    val haptic = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.size(66.dp)
        .pointerInput(Unit) {
            detectTapGestures(onLongPress = { HeaderAv.resizing = true; haptic.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) },
                onTap = { if (HeaderAv.resizing) { HeaderAv.resizing = false; S.save() } })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                while (true) {
                    val e = awaitPointerEvent()
                    if (HeaderAv.resizing && e.changes.count { it.pressed } >= 2) {
                        val z = e.calculateZoom()
                        if (z != 1f) HeaderAv.resize(HeaderAv.size * z)
                        e.changes.forEach { it.consume() }
                    }
                    if (e.changes.none { it.pressed }) break
                }
            }
        }, contentAlignment = Alignment.Center) {
        // Mazhar 2026-12-15: home header shows the AI Orb (thinking pose while
        // working), not a bot avatar. Avatars belong to the Bots section only.
        AiOrbFace(if (busy) OrbPose.THINKING else OrbPose.IDLE, 56.dp)
        if (HeaderAv.resizing) Box(Modifier.matchParentSize().border(1.5.dp, Coral, CircleShape))
        if (HeaderAv.resizing) Text(HeaderAv.size.roundToInt().toString() + " dp", color = Color.White, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.BottomCenter).offset(y = 14.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** Settings > Appearance: live preview, size slider, and the avatar picker. */
@Composable
fun HeaderAvatarSettings() {
    val p = pal; val ctx = LocalContext.current
    var previewWorking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pickImg = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u ->
        // Perf: decode/crop/PNG-compress off the main thread (was a visible freeze on big photos).
        if (u != null) scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HeaderAv.saveImage(ctx, u) }
            if (ok) Toasts.show("Header avatar updated") else Toasts.show("Could not read that image")
        } }
    SectionLabel("Header avatar")
    Group {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(108.dp), contentAlignment = Alignment.Center) { HeaderAvatarView(previewWorking) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(if (previewWorking) "Show idle" else "Show working", solid = false) { previewWorking = !previewWorking }
            }
            Text("Live preview. Long-press the avatar on the home screen, then pinch to resize.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp))
        }
        Label2("Size", HeaderAv.size.roundToInt().toString() + " dp")
        Slider(HeaderAv.size, { HeaderAv.resize(it) }, Modifier.padding(horizontal = 16.dp), valueRange = HeaderAv.MIN..HeaderAv.MAX,
            onValueChangeFinished = { S.save() },
            colors = SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral, inactiveTrackColor = p.card2))
    }
    Spacer(Modifier.height(12.dp))
    Text("Animated bots", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
    Row(Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BotShapes.all.forEachIndexed { i, b ->
            val sel = HeaderAv.choice == "shape:" + i
            Column(Modifier.width(68.dp).clip(RoundedCornerShape(16.dp)).background(p.card).border(if (sel) 2.dp else 0.6.dp, if (sel) Coral else p.line, RoundedCornerShape(16.dp))
                .clickable { HeaderAv.pick("shape:" + i) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BotAvatar(i, 44.dp, animate = false)   // heat fix: picker rows are static; only the preview above animates
                Text(b.label, color = p.text, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
    if (S.bots.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Text("Your bots", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        Row(Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            S.bots.forEach { b ->
                val sel = HeaderAv.choice == "bot:" + b.id
                Column(Modifier.width(68.dp).clip(RoundedCornerShape(16.dp)).background(p.card).border(if (sel) 2.dp else 0.6.dp, if (sel) Coral else p.line, RoundedCornerShape(16.dp))
                    .clickable { HeaderAv.pick("bot:" + b.id) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BotAvatar(b.avatar, 44.dp, animate = false)   // heat fix: picker rows are static
                    Text(b.name, color = p.text, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(if (HeaderAv.choice == "image") "Change photo" else "Photo from gallery", icon = Ic.Image, solid = HeaderAv.choice == "image") {
            pickImg.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (HeaderAv.choice != "shape:" + MAIN_BOT || HeaderAv.size != HeaderAv.DEF) PillButton("Reset", solid = false) {
            HeaderAv.pick("shape:" + MAIN_BOT); HeaderAv.resize(HeaderAv.DEF); S.save() }
    }
}

@Composable
private fun Label2(t: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, color = pal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(v, color = pal.muted, fontSize = 13.sp)
    }
}
