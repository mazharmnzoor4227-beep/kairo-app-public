package com.mazharansari.lumi

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.*

// ---------------- profile photo (local only, no account) ----------------
object Profile {
    var ver by mutableIntStateOf(0)
    fun file(ctx: android.content.Context) = File(ctx.filesDir, "profile.jpg")
    /** Decode (EXIF-aware on API 28+), centre-crop to a square, scale to 512px and save as the circular profile photo. */
    fun save(ctx: android.content.Context, uri: Uri): Boolean = runCatching {
        val src: Bitmap = if (Build.VERSION.SDK_INT >= 28)
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                val m = max(info.size.width, info.size.height); if (m > 1600) d.setTargetSampleSize(max(1, m / 1024)) }
        else (ctx.contentResolver.openInputStream(uri) ?: error("Could not open the photo")).use {
            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }) ?: error("Could not read the photo") }
        if (src.width <= 0 || src.height <= 0) error("Could not read the photo")
        val s = min(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
        val out = Bitmap.createScaledBitmap(sq, 512, 512, true)
        file(ctx).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ver++; true
    }.getOrDefault(false)
    fun remove(ctx: android.content.Context) { file(ctx).delete(); ver++ }
}

@Composable
fun Avatar(size: Dp) {
    val ctx = LocalContext.current
    val img = remember(Profile.ver) { val f = Profile.file(ctx); if (f.exists()) runCatching { android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() else null }
    if (img != null) Image(img, "Profile photo", Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    else Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(avatarColors[S.avatarColor.coerceIn(avatarColors.indices)].copy(alpha = 0.95f), avatarColors[S.avatarColor.coerceIn(avatarColors.indices)].copy(alpha = 0.7f)))), contentAlignment = Alignment.Center) {
        Text(S.fullName.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium)
    }
}

// ---------------- thinking orb (main chat) ----------------
/**
 * Small glowing orb: soft accent glow that breathes, a glassy sphere with fluid internal motion (three light
 * masses drifting on slow incommensurate paths), a specular highlight, and a faint dotted halo turning around it.
 * Our own Compose rebuild of the "thinking orb" idea . Draw-phase only.
 */
@Composable
fun ThinkingOrbLegacy(size: Dp = 26.dp, modifier: Modifier = Modifier) {
    val a = Coral; val dark = pal.dark
    val inf = rememberInfiniteTransition(label = "orb")
    val clock = inf.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "t")
    Canvas(modifier.size(size)) {
        val t = clock.value; val c = center; val R = this.size.minDimension * 0.30f
        val breath = 1f + 0.06f * sin(t * 2.4f)
        val r = R * breath
        drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.32f), a.copy(alpha = 0.10f), Color.Transparent), c, r * 1.75f), r * 1.75f, c)
        val sphere = Path().apply { addOval(Rect(c, r)) }
        clipPath(sphere) {
            drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.95f), lerp(a, Color.Black, 0.35f)), c + Offset(-r * 0.2f, -r * 0.25f), r * 1.3f), r, c)
            val masses = listOf(Triple(1.3f, 0.7f, lerp(a, Color.White, 0.55f)), Triple(0.9f, 1.7f, lerp(a, Color(0xFFA5B4FC), 0.6f)), Triple(1.9f, 1.1f, lerp(a, Color(0xFF312E81), 0.35f)))
            masses.forEachIndexed { i, (fx, fy, col) ->
                val p = c + Offset(sin(t * fx + i * 2.1f) * r * 0.55f, cos(t * fy + i * 1.3f) * r * 0.5f)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.85f), col.copy(alpha = 0f)), p, r * 0.9f), r * 0.9f, p, blendMode = BlendMode.Screen)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent), c + Offset(-r * 0.38f, -r * 0.42f), r * 0.42f), r * 0.42f, c + Offset(-r * 0.38f, -r * 0.42f))
        }
        drawCircle(Color.White.copy(alpha = if (dark) 0.18f else 0.35f), r, c, style = Stroke(0.6.dp.toPx()))
        for (k in 0 until 12) { val ang = t * 0.9f + k * (2f * PI.toFloat() / 12f); val rr = r * 1.42f
            val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 3f + k))
            drawCircle(a.copy(alpha = 0.55f * tw), 0.7.dp.toPx(), c + Offset(cos(ang) * rr, sin(ang) * rr)) }
    }
}

// ---------------- bot chats: one live avatar at the start of the latest reply ----------------
object AvHop { var rect: Rect? = null; var id: Long? = null; var chat: String? = null }

/** Avatar slot at the top-left of a bot reply. Only the latest reply shows it; when a newer reply arrives the avatar
 *  travels (spring) from the previous slot to the new one and the old slot collapses. Working while generating, idle after. */
@Composable
fun BotSlot(chatId: String, m: Msg, bot: Bot, live: Boolean) {
    val scope = rememberCoroutineScope()
    val off = remember(m.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var placed by remember(m.id) { mutableStateOf(false) }
    Box {
        if (live) Box(Modifier.size(30.dp).onGloballyPositioned { co ->
            val r = co.boundsInRoot()
            if (!placed) { placed = true
                val prev = AvHop.rect
                if (prev != null && AvHop.chat == chatId && AvHop.id != m.id) scope.launch { off.snapTo(prev.topLeft - r.topLeft); off.animateTo(Offset.Zero, spring(0.86f, 260f)) } }
            if (!off.isRunning) { AvHop.rect = r; AvHop.id = m.id; AvHop.chat = chatId }
        }.graphicsLayer { translationX = off.value.x; translationY = off.value.y }) {
            val toolsBusy = ToolRun.steps[m.id]?.any { it.status == "running" || it.status == "approve" } == true
            BotAvatar(bot.avatar, 34.dp, if (m.streaming || toolsBusy) BotState.WORKING else BotState.DEFAULT, mouth = true, animate = false, bot = bot)
        }
    }
}

// ---------------- home hero: minimal wireframe particle sphere ----------------
private val heroSlugs2 = listOf("github", "notion", "figma", "googledrive", "googlegemini", "vercel", "supabase", "huggingface")

@Composable
fun HeroSphere(modifier: Modifier = Modifier) {
    val p = pal; val accent = Coral
    val painters = heroSlugs2.mapNotNull { Logos[it] }.map { rememberVectorPainter(it.vec) }
    val inf = rememberInfiniteTransition(label = "hs")
    val clock = inf.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "c")
    // fibonacci sphere points, computed once
    val pts = remember { val n = 220; val g = PI.toFloat() * (3f - sqrt(5f)); FloatArray(n * 3).also { a -> for (i in 0 until n) { val y = 1f - 2f * (i + 0.5f) / n; val rr = sqrt(1f - y * y); val th = g * i; a[i * 3] = cos(th) * rr; a[i * 3 + 1] = y; a[i * 3 + 2] = sin(th) * rr } } }
    val tone = p.muted; val logoFilter = ColorFilter.tint(p.muted)
    Box(modifier.size(250.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value; val c = center; val R = size.minDimension * 0.24f
            val rot = t * 0.12f; val tilt = 0.38f; val cr = cos(rot); val sr = sin(rot); val ct = cos(tilt); val st = sin(tilt)
            // soft accent bloom behind the sphere
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent), c, R * 1.6f), R * 1.6f, c)
            // particles with depth fade (far side dimmer and smaller)
            for (i in 0 until pts.size / 3) {
                val x0 = pts[i * 3]; val y0 = pts[i * 3 + 1]; val z0 = pts[i * 3 + 2]
                val x = x0 * cr + z0 * sr; val z1 = -x0 * sr + z0 * cr
                val y = y0 * ct - z1 * st; val z = y0 * st + z1 * ct
                val d = (z + 1f) / 2f
                drawCircle(tone.copy(alpha = 0.10f + 0.55f * d * d), (0.5f + 0.9f * d).dp.toPx(), Offset(c.x + x * R, c.y + y * R))
            }
            // equator + one meridian, hairline
            drawOval(tone.copy(alpha = 0.16f), Offset(c.x - R, c.y - R * st), Size(R * 2f, R * 2f * st), style = Stroke(0.6.dp.toPx()))
            drawCircle(tone.copy(alpha = 0.12f), R, c, style = Stroke(0.6.dp.toPx()))
            // faint orbits and monochrome logos drifting on them, with light pulses toward the centre
            val orbits = floatArrayOf(R * 1.6f, R * 2.05f)
            orbits.forEach { r -> drawOval(tone.copy(alpha = 0.10f), Offset(c.x - r, c.y - r * 0.34f), Size(r * 2f, r * 0.68f), style = Stroke(0.6.dp.toPx())) }
            val n = painters.size
            for (i in 0 until n) {
                val r = orbits[i % 2]; val sp = if (i % 2 == 0) 0.05f else -0.035f
                val ang = t * sp + i * (2f * PI.toFloat() / n)
                val pos = Offset(c.x + cos(ang) * r, c.y + sin(ang) * r * 0.34f); val depth = (sin(ang) + 1f) / 2f
                if (sin(ang) < -0.1f && abs(pos.x - c.x) < R * 0.95f) continue
                val f = ((t * 0.22f + i * 0.31f) % 1f); val e = f * f * (3f - 2f * f)
                val pp = Offset(pos.x + (c.x - pos.x) * e, pos.y + (c.y - pos.y) * e)
                drawLine(Brush.linearGradient(listOf(Color.Transparent, accent.copy(alpha = 0.45f * (1f - f))), pos + (pp - pos) * 0.6f, pp), pos + (pp - pos) * 0.6f, pp, 1.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(accent.copy(alpha = 0.7f * (1f - f)), 1.4.dp.toPx(), pp)
                val sz = (14f + 5f * depth) * density
                translate(pos.x - sz / 2f, pos.y - sz / 2f) { with(painters[i]) { draw(Size(sz, sz), alpha = 0.35f + 0.45f * depth, colorFilter = logoFilter) } }
            }
        }
        LumiMark(30.dp, spin = true)
    }
}
