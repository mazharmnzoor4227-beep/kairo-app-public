package com.mazharansari.lumi

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val pal: Pal @Composable get() = LocalPal.current

fun <T> sp3(): androidx.compose.animation.core.FiniteAnimationSpec<T> = Motion.soft()

@Composable fun haptic(): (Fx.H) -> Unit { val v = LocalView.current; return { Fx.hap(v, it) } }

/**
 * Popup background blur (Mazhar, 2026-12-14): popup khule to peeche ki screen blur ho jaye taake
 * popup saaf alag dikhe, background ke saath ghul na jaye. Do helper hain, popup ki qisam par:
 *
 * 1. [PopupBlurBehind] — Dialog / AlertDialog / ModalBottomSheet / Sheet ke CONTENT ke andar
 *    pehli line mein lagao. System ka window blur-behind (API 31+) hai: asal background
 *    (bottom nav समेत) GPU se blur hota hai, sirf jab tak popup khula hai; band hote hi purani
 *    window halat wapas. API < 31 par, ya jahan OEM ne cross-window blur band rakha ho, ye
 *    chup-chaap no-op hai aur purana scrim waisa hi kaam karta rehta hai.
 * 2. [popupBlurBackground] — DropdownMenu / Popup / in-window overlay ke liye, jahan popup apni
 *    alag window mein hota hai aur window-blur peeche wali screen tak nahi pohanchta. Ye
 *    background content ke Modifier par lagta hai, active = popup khula hai. Radius naram se
 *    animate hota hai aur band hote hi blur layer khatam — khula na ho to koi cost/heat nahi.
 */
@Composable
fun PopupBlurBehind(radius: Dp = 26.dp) {
    if (Build.VERSION.SDK_INT < 31) return
    val view = LocalView.current
    val px = with(LocalDensity.current) { radius.roundToPx() }
    val scope = rememberCoroutineScope()
    DisposableEffect(view, px) {
        var v: android.view.View? = view
        var window: android.view.Window? = null
        while (v != null) { if (v is DialogWindowProvider) { window = v.window; break }; v = v.parent as? android.view.View }
        val w = window ?: return@DisposableEffect onDispose { }
        val prevRadius = w.attributes.blurBehindRadius
        val hadFlag = w.attributes.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND != 0
        runCatching { w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
        // Radius sheet/dialog ke saath naram se badhe, achanak jhatke se na aaye.
        val anim = Animatable(0f)
        val job = scope.launch {
            anim.animateTo(1f, tween(240)) {
                runCatching { w.attributes = w.attributes.apply { blurBehindRadius = (px * value).toInt() } }
            }
        }
        onDispose {
            job.cancel()
            runCatching {
                w.attributes = w.attributes.apply { blurBehindRadius = prevRadius }
                if (!hadFlag) w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
        }
    }
}

/** Background content par lagao jab us ke upar koi DropdownMenu/Popup/overlay khula ho. Dekho [PopupBlurBehind]. */
@Composable
fun Modifier.popupBlurBackground(active: Boolean, radius: Dp = 18.dp): Modifier {
    val r by animateFloatAsState(if (active) radius.value else 0f, tween(if (active) 220 else 180), label = "popupBlur")
    if (r < 0.05f || Build.VERSION.SDK_INT < 31) return this
    // Halka sa scale taake blur ke kinare par transparent fringe screen ke edge par na dikhe.
    val s = 1f + 0.02f * (r / radius.value)
    return this.graphicsLayer { scaleX = s; scaleY = s }.blur(r.dp)
}

/** Vela mark: an eclipse crescent with a small light point in its shadow (same geometry as the launcher icon).
 *  spin = the mark turns slowly; pulse = the light point breathes. */
@Composable
fun LumiMark(size: Dp, modifier: Modifier = Modifier, spin: Boolean = false, pulse: Boolean = false, color: Color = Coral, periodMs: Int = 20000) {
    // Brand mark (Kairo logo PNGs per density). spin = slow turn, pulse = gentle breathe; colour is part of the artwork.
    // Perf: a still mark runs no infinite transition at all (previously two animations ticked forever
    // behind every static logo, invalidating its layer on every frame).
    if (!spin && !pulse) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.brand_mark), Brand.NAME, modifier.size(size))
        return
    }
    val inf = rememberInfiniteTransition(label = "mark")
    val rotS = inf.animateFloat(0f, 360f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "r")
    val scS = inf.animateFloat(0.92f, 1.06f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.brand_mark), Brand.NAME, modifier.size(size).graphicsLayer {
        rotationZ = if (spin) rotS.value else 0f; val s = if (pulse) scS.value else 1f; scaleX = s; scaleY = s })
}

/** Two-line menu glyph (top line slightly longer), like the reference. */
@Composable fun MenuGlyph(color: Color) = Canvas(Modifier.size(22.dp)) {
    val s = 1.8.dp.toPx()
    drawLine(color, Offset(size.width * 0.14f, size.height * 0.36f), Offset(size.width * 0.86f, size.height * 0.36f), s, StrokeCap.Round)
    drawLine(color, Offset(size.width * 0.14f, size.height * 0.64f), Offset(size.width * 0.64f, size.height * 0.64f), s, StrokeCap.Round)
}

/** Incognito ghost: Keyline "ghost" (navigation/incognito.svg from the app icon pack), stroke only. */
@Composable fun GhostGlyph(color: Color, size: Dp = 22.dp, fill: Float = 0f, hole: Color = Color.Transparent) =
    Icon(Ic.Ghost, null, tint = color, modifier = Modifier.size(size))

/** Clean geometric bot avatars (index 0..7). */
val avatarColors = listOf(Color(0xFF6366F1), Color(0xFF7C8B6F), Color(0xFF8A7CA8), Color(0xFF5E8C8A), Color(0xFFB08D57), Color(0xFF9C6B6B), Color(0xFF6B7F9C), Color(0xFF6E6C66))
/** Press-scale clickable with light haptic + tick. */
@Composable
fun Modifier.press(enabled: Boolean = true, sound: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.95f else 1f, if (pressed) Motion.follow() else Motion.pop(), label = "press")
    val h = haptic()
    return this.graphicsLayer { scaleX = s; scaleY = s }.combinedClickable(src, null, enabled = enabled,
        onLongClick = onLong?.let { { h(Fx.H.MEDIUM); it() } }) { h(Fx.H.LIGHT); if (sound) Fx.tick(); onClick() }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, modifier: Modifier = Modifier, tint: Color = pal.text, bg: Color = Color.Transparent, size: Dp = 44.dp, iconSize: Dp = 22.dp, onClick: () -> Unit) {
    Box(modifier.size(size).clip(CircleShape).background(bg).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(iconSize * Tok.iconScale))
    }
}

/** Standard header for pushed screens: back arrow, title, actions. Sits below the status bar. */
@Composable
fun TopBar(title: String, modifier: Modifier = Modifier, back: Boolean = true, onBack: () -> Unit = { S.pop() }, titleAlpha: Float = 1f, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().background(pal.bg).statusBarsPadding().padding(top = 6.dp, start = 8.dp, end = 8.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) IconBtn(Ic.ArrowBack, "Back", onClick = onBack) else Spacer(Modifier.width(12.dp))
        Text(title, Modifier.weight(1f).padding(start = 6.dp).graphicsLayer { alpha = titleAlpha }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(20.dp))).background(pal.card).padding(vertical = if (Tok.compact) 1.dp else 4.dp), content = content)

/** Rows inside a group are separated by spacing only (as in the reference), not hairlines. */
@Composable fun Hair() = androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 52.dp), 0.5.dp, pal.line)

val LocalChevron = androidx.compose.runtime.staticCompositionLocalOf { true }


@Composable
fun SRow(title: String, icon: ImageVector? = null, sub: String? = null, value: String? = null, danger: Boolean = false, chevron: Boolean = true,
         trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = if (danger) pal.danger else pal.text
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 16.dp, vertical = if (Tok.compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = c, modifier = Modifier.size(21.dp * Tok.iconScale)); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = c, fontSize = 15.sp)
            if (sub != null) Text(sub, color = pal.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
        if (value != null) Text(value, color = pal.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
        if (trailing != null) trailing() else if (chevron && LocalChevron.current && onClick != null) Icon(Ic.KeyboardArrowRight, null, tint = pal.muted, modifier = Modifier.size(18.dp * Tok.iconScale))
    }
}

@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val h = haptic()
    Switch(checked, { h(Fx.H.SELECT); Fx.tick(); onChange(it) }, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Coral, checkedBorderColor = Coral,
        uncheckedThumbColor = pal.muted, uncheckedTrackColor = pal.card2, uncheckedBorderColor = pal.line))
}

@Composable
fun ToggleRow(key: String, title: String, sub: String? = null, icon: ImageVector? = null, def: Boolean = false, badge: String? = null) {
    val v = S.flag(key, def)
    Row(Modifier.fillMaxWidth().clickable { S.flags[key] = !v; S.save() }.padding(horizontal = 16.dp, vertical = if (Tok.compact) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = pal.text, modifier = Modifier.size(21.dp * Tok.iconScale)); Spacer(Modifier.width(18.dp)) }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = pal.text, fontSize = 16.sp)
                if (badge != null) Badge(badge, Modifier.padding(start = 8.dp))
            }
            if (sub != null) Text(sub, color = pal.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Toggle(v) { S.flags[key] = it; S.save() }
    }
}

@Composable fun Badge(t: String, modifier: Modifier = Modifier, color: Color = pal.muted) =
    Text(t, modifier.border(0.8.dp, pal.line, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp), color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)

@Composable fun SectionLabel(t: String, modifier: Modifier = Modifier) =
    Text(t, modifier.padding(start = 24.dp, end = 24.dp, top = if (Tok.compact) 14.dp else 22.dp, bottom = if (Tok.compact) 6.dp else 8.dp), color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, solid: Boolean = true, onClick: () -> Unit) {
    // 2.8.1 single button system: 44dp minimum height, pill radius, 16dp side padding, 14sp medium, one line.
    Row(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) pal.text else Color.Transparent)
        .then(if (solid) Modifier else Modifier.border(1.dp, pal.line, RoundedCornerShape(50)))
        .press(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) { Icon(icon, null, tint = if (solid) pal.onText else pal.text, modifier = Modifier.size(18.dp * Tok.iconScale)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (solid) pal.onText else pal.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Equal-size action tile for action grids: icon above a short label, 72dp tall, 16dp corners. */
@Composable
fun ActionTile(label: String, icon: ImageVector, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Column(modifier.height(if (Tok.compact) 64.dp else 72.dp).clip(RoundedCornerShape(Tok.r(16.dp))).background(if (primary) pal.text else pal.card2)
        .then(if (primary) Modifier else Modifier.border(1.dp, pal.line, RoundedCornerShape(Tok.r(16.dp))))
        .press(onClick = onClick).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = if (primary) pal.onText else pal.text, modifier = Modifier.size(22.dp * Tok.iconScale))
        Spacer(Modifier.height(6.dp))
        Text(label, color = if (primary) pal.onText else pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Tiny staggered fade/slide-in for list items when a screen opens. */
@Composable
fun Modifier.stagger(i: Int): Modifier {
    // Perf: only the first screenful staggers (the screen-open effect). Rows that scroll into view
    // deeper in a list appear instantly instead of each starting a delay + spring while scrolling.
    if (i > 12) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay((i.coerceAtMost(10) * 35).toLong()); a.animateTo(1f, Motion.fade()) }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24f }
}

// Perf: formatters are created once, not once per row per recompose. DateTimeFormatter is thread-safe.
private val agoFmt = java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.ENGLISH)
private val clockFmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
fun ago(t: Long): String {
    val d = (System.currentTimeMillis() - t) / 1000
    return when {
        d < 60 -> "now"; d < 3600 -> "${d / 60}m"; d < 86400 -> "${d / 3600}h"; d < 7 * 86400 -> "${d / 86400}d"
        else -> agoFmt.format(java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()))
    }
}
fun clock(t: Long): String {
    val d = (System.currentTimeMillis() - t) / 1000
    return if (d < 86400) clockFmt.format(java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())) else if (d < 2 * 86400) "Yesterday" else ago(t)
}

@Composable fun Spacer(h: Dp) = androidx.compose.foundation.layout.Spacer(Modifier.height(h))
