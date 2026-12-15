package com.mazharansari.lumi

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Theme tokens (Customize). One source of truth: every screen reads these through pal / Coral / Tok, so a change
 * applies live everywhere. Stored in S.choice (state.json) under "c." keys: on-device and restart-safe.
 * Reset clears the "c." keys, which restores the default theme exactly (defaults are constants, never overwritten).
 */
object Tok {
    const val DEF_ACCENT = 0xFF6366F1
    private fun col(k: String, d: Long): Color = S.choice["c." + k]?.toLongOrNull(16)?.let { Color(it or 0xFF000000) } ?: Color(d)
    private fun num(k: String, d: Float): Float = S.choice["c." + k]?.toFloatOrNull() ?: d
    fun set(k: String, v: String) { S.choice["c." + k] = v; S.save() }
    fun setColor(k: String, c: Color) = set(k, Integer.toHexString(c.toArgb()).uppercase())
    fun has(k: String) = S.choice.containsKey("c." + k)
    fun str(k: String, d: String) = S.choice["c." + k] ?: d
    val accent: Color get() = col("accent", DEF_ACCENT)
    fun bg(dark: Boolean, d: Color) = if (has(if (dark) "dbg" else "lbg")) col(if (dark) "dbg" else "lbg", 0) else d
    fun card(dark: Boolean, d: Color) = if (has(if (dark) "dcard" else "lcard")) col(if (dark) "dcard" else "lcard", 0) else d
    fun bubble(d: Color) = if (has("bubble")) col("bubble", 0) else d
    /** Message-box colour override per theme; null = the derived premium surface in Pal.composer. */
    fun composer(dark: Boolean): Color? = if (has(if (dark) "dcomposer" else "lcomposer")) col(if (dark) "dcomposer" else "lcomposer", 0) else null
    val radiusScale: Float get() = when (str("radius", "Soft")) { "Sharp" -> 0.45f; "Medium" -> 0.75f; else -> 1f }
    fun r(d: Dp): Dp = d * radiusScale
    val compact: Boolean get() = str("density", "Comfortable") == "Compact"
    val iconScale: Float get() = num("icon", 1f)
    val msgSp: Float get() = num("msgsize", 16f)
    val bubbleR: Dp get() = num("bubbleR", 18f).dp
    val anim: String get() = str("anim", "Normal")
    val haptics: Boolean get() = str("haptics", "on") == "on"
    val thinkingAvatar: Boolean get() = str("thinkAv", "on") == "on"
    val wallpaper: String get() = str("wall", "Plain")
    val wallDim: Float get() = num("wallDim", 0.5f)
    fun reset() { S.choice.keys.filter { it.startsWith("c.") }.forEach { S.choice.remove(it) }; S.save() }
}

fun contrast(a: Color, b: Color): Float { val l1 = a.luminance(); val l2 = b.luminance(); return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f) }

/** Full colour-theme templates (Mazhar 2026-12-15): every surface is set, so the message box,
 *  cards and bubbles always stand out clearly from the background — never all the same colour. */
data class Preset(val name: String, val accent: Long, val dbg: Long?, val dcard: Long?, val lbg: Long?, val lcard: Long?,
                  val dcomposer: Long? = null, val lcomposer: Long? = null, val bubble: Long? = null, val mode: ThemeMode? = null)
val presets = listOf(
    Preset("Black & White", 0xFFF5F5F7, 0xFF000000, 0xFF1A1A1C, 0xFFF2F2F4, 0xFFFFFFFF, 0xFF26262A, 0xFFFFFFFF, 0xFF2E2E33, ThemeMode.DARK),
    Preset("White & Black", 0xFF111113, 0xFF0A0A0B, 0xFF1C1C1F, 0xFFF2F2F4, 0xFFFFFFFF, 0xFF2B2B30, 0xFFFFFFFF, 0xFF111113, ThemeMode.LIGHT),
    Preset("Midnight", 0xFF5B8CFF, 0xFF0B1020, 0xFF161E33, 0xFFEEF2FA, 0xFFFFFFFF, 0xFF1E2947, 0xFFFFFFFF, 0xFF24335C, ThemeMode.DARK),
    Preset("Ocean", 0xFF0EA5E9, 0xFF08151C, 0xFF12242E, 0xFFEAF4F8, 0xFFFFFFFF, 0xFF1A303D, 0xFFFFFFFF, 0xFF16405A),
    Preset("Emerald", 0xFF22C55E, 0xFF0A1510, 0xFF15241B, 0xFFEDF5EF, 0xFFFFFFFF, 0xFF1E3327, 0xFFFFFFFF, 0xFF1C4630),
    Preset("Grape", 0xFFA78BFA, 0xFF130E1F, 0xFF201833, 0xFFF3EFFA, 0xFFFFFFFF, 0xFF2A2145, 0xFFFFFFFF, 0xFF372A5C),
    Preset("Rose", 0xFFFB7185, 0xFF1A0E12, 0xFF2A171E, 0xFFFBF0F2, 0xFFFFFFFF, 0xFF38202A, 0xFFFFFFFF, 0xFF4A2432),
)
private fun applyPreset(pr: Preset) {
    Tok.reset()
    Tok.setColor("accent", Color(pr.accent))
    pr.dbg?.let { Tok.setColor("dbg", Color(it)) }; pr.dcard?.let { Tok.setColor("dcard", Color(it)) }
    pr.lbg?.let { Tok.setColor("lbg", Color(it)) }; pr.lcard?.let { Tok.setColor("lcard", Color(it)) }
    pr.dcomposer?.let { Tok.setColor("dcomposer", Color(it)) }; pr.lcomposer?.let { Tok.setColor("lcomposer", Color(it)) }
    pr.bubble?.let { Tok.setColor("bubble", Color(it)) }
    Tok.set("preset", pr.name)
    pr.mode?.let { S.theme = it; S.save() }
}

val swatches = listOf(0xFF6366F1, 0xFF4F46E5, 0xFF0EA5E9, 0xFF4F9D69, 0xFF1EA7A0, 0xFF3B82C4, 0xFF5B6CF0, 0xFF8B6CD9, 0xFFD9577A, 0xFFC6463A, 0xFF8A8780)


/** Recently picked colours (max 8), newest first. */
object RecentColors {
    fun list(): List<Color> = S.ch("recentColors", "").split(",").mapNotNull { it.toLongOrNull(16)?.let { v -> Color(v or 0xFF000000) } }
    fun add(c: Color) { val h = Integer.toHexString(c.toArgb()).uppercase(); S.choice["recentColors"] = (listOf(h) + S.ch("recentColors", "").split(",").filter { it.isNotBlank() && it != h }).take(8).joinToString(","); S.save() }
}

/** Colour picker inspired by react-colorful (MIT): saturation/value square, hue strip, hex field, recent colours. */
@Composable
fun ColorPicker(initial: Color, onPick: (Color) -> Unit) {
    val p = pal
    val hsv = remember(initial) { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) } }
    var hh by remember(initial) { mutableFloatStateOf(hsv[0]) }; var ss by remember(initial) { mutableFloatStateOf(hsv[1]) }; var vv by remember(initial) { mutableFloatStateOf(hsv[2]) }
    val c = Color(android.graphics.Color.HSVToColor(floatArrayOf(hh, ss, vv)))
    var hex by remember(initial) { mutableStateOf(Integer.toHexString(initial.toArgb()).uppercase().takeLast(6)) }
    fun syncHex() { hex = Integer.toHexString(Color(android.graphics.Color.HSVToColor(floatArrayOf(hh, ss, vv))).toArgb()).uppercase().takeLast(6) }
    fun fromColor(col: Color) { val a = FloatArray(3); android.graphics.Color.colorToHSV(col.toArgb(), a); hh = a[0]; ss = a[1]; vv = a[2]; syncHex() }
    val hue = Color(android.graphics.Color.HSVToColor(floatArrayOf(hh, 1f, 1f)))
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp))
            .pointerInput(Unit) { detectDragGestures(onDragStart = { o -> ss = (o.x / size.width).coerceIn(0f, 1f); vv = 1f - (o.y / size.height).coerceIn(0f, 1f); syncHex() }) { ch, _ -> ss = (ch.position.x / size.width).coerceIn(0f, 1f); vv = 1f - (ch.position.y / size.height).coerceIn(0f, 1f); syncHex() } }
            .pointerInput(Unit) { detectTapGestures { o -> ss = (o.x / size.width).coerceIn(0f, 1f); vv = 1f - (o.y / size.height).coerceIn(0f, 1f); syncHex() } }) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, hue)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val o = Offset(ss * size.width, (1f - vv) * size.height)
                drawCircle(Color.Black.copy(alpha = 0.25f), 13.dp.toPx(), o); drawCircle(Color.White, 11.dp.toPx(), o); drawCircle(c, 8.dp.toPx(), o)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(50))
            .pointerInput(Unit) { detectDragGestures(onDragStart = { o -> hh = (o.x / size.width).coerceIn(0f, 1f) * 360f; syncHex() }) { ch, _ -> hh = (ch.position.x / size.width).coerceIn(0f, 1f) * 360f; syncHex() } }
            .pointerInput(Unit) { detectTapGestures { o -> hh = (o.x / size.width).coerceIn(0f, 1f) * 360f; syncHex() } }) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
                val x = (hh / 360f * size.width).coerceIn(size.height / 2, size.width - size.height / 2)
                drawCircle(Color.White, size.height / 2 - 1.dp.toPx(), Offset(x, size.height / 2)); drawCircle(hue, size.height / 2 - 4.dp.toPx(), Offset(x, size.height / 2))
            }
        }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val sc by animateFloatAsState(1f, spring(0.5f, 400f), label = "sw")
            Box(Modifier.size(40.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(RoundedCornerShape(12.dp)).background(c).border(1.dp, p.line, RoundedCornerShape(12.dp)))
            OutlinedTextField(hex, { t -> val v = t.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6); hex = v; if (v.length == 6) fromColor(Color(v.toLong(16) or 0xFF000000)) },
                Modifier.padding(horizontal = 12.dp).weight(1f), prefix = { Text("#", color = p.muted) }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = fieldColors())
            PillButton("Apply") { RecentColors.add(c); onPick(c) }
        }
        val rec = RecentColors.list()
        if (rec.isNotEmpty()) {
            Text("Recent", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rec.forEach { rc -> Box(Modifier.size(28.dp).clip(CircleShape).background(rc).border(1.dp, p.line, CircleShape).press { fromColor(rc) }) } }
        }
    }
}

@Composable
private fun Label(t: String, sub: String? = null, value: String? = null) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(t, color = pal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium); sub?.let { Text(it, color = pal.muted, fontSize = 12.sp, lineHeight = 16.sp) } }
        value?.let { Text(it, color = pal.muted, fontSize = 13.sp) }
    }
}

@Composable private fun Seg(opts: List<String>, sel: String, onSel: (String) -> Unit) = Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { Segmented(opts, sel, onSel = onSel) }

@Composable private fun LSlider(v: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) =
    Slider(v, onChange, Modifier.padding(horizontal = 16.dp), valueRange = range, steps = steps, colors = SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral, inactiveTrackColor = pal.card2, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))

@Composable
private fun Tile(sel: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val p = pal; val bw by animateDpAsState(if (sel) 2.dp else 0.6.dp, spring(0.7f, 500f), label = "tb")
    Column(modifier.press { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(16.dp)).border(bw, if (sel) Coral else p.line, RoundedCornerShape(16.dp)), content = content)
        Text(label, color = if (sel) p.text else p.muted, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Tiny chat mock used by theme tiles and the live preview. */
@Composable
private fun MiniChat(pp: Pal, accent: Color) = Column(Modifier.fillMaxSize().background(pp.bg).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Box(Modifier.align(Alignment.End).width(38.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(pp.bubble))
    Column(Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(3.dp, 8.dp, 8.dp, 8.dp)).background(pp.composer).border(0.6.dp, pp.composerLine, RoundedCornerShape(3.dp, 8.dp, 8.dp, 8.dp)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth(0.9f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(pp.muted.copy(alpha = 0.5f)))
        Box(Modifier.fillMaxWidth(0.62f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(pp.muted.copy(alpha = 0.5f)))
    }
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(pp.composer).border(0.6.dp, pp.composerLine, RoundedCornerShape(10.dp)).padding(4.dp), horizontalArrangement = Arrangement.End) { Box(Modifier.size(9.dp).clip(CircleShape).background(pp.text)) }
}

@Composable
fun CustomizePage() {
    val p = pal; var picker by remember { mutableStateOf<String?>(null) }; var warn by remember { mutableStateOf<String?>(null) }
    val serifResp = S.ch("respFont", "Sans") == "Serif"
    Page("Customize", actions = { TextButton({ Tok.reset(); warn = null; picker = null; Toasts.show("Restored the default look") }) { Text("Reset", color = Coral) } }) {
        // Live preview: reflects accent, background, cards, bubble, wallpaper, text size, bubble corners, response font, radius and thinking orb.
        Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(24.dp))).background(p.bg).border(0.6.dp, p.line, RoundedCornerShape(Tok.r(24.dp))).animateContentSize(spring(1f, 400f))) {
            Wallpaper(Tok.wallpaper, Modifier.matchParentSize())
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { if (Tok.thinkingAvatar) ThinkingOrb(24.dp) else LumiMark(20.dp); Text("  Live preview", color = p.muted, fontSize = 12.sp) }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { Text("Make it mine", Modifier.clip(RoundedCornerShape(Tok.bubbleR, Tok.bubbleR, 6.dp, Tok.bubbleR)).background(p.bubble).padding(horizontal = 14.dp, vertical = 9.dp), color = p.text, fontSize = Tok.msgSp.sp) }
                Box(Modifier.padding(top = 12.dp, end = 20.dp).clip(RoundedCornerShape(8.dp, 22.dp, 22.dp, 22.dp)).background(p.composer)
                    .border(0.8.dp, p.composerLine, RoundedCornerShape(8.dp, 22.dp, 22.dp, 22.dp)).padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Text("Every change applies live and is saved on this device.", color = p.text, fontSize = Tok.msgSp.sp, lineHeight = (Tok.msgSp * 1.45f).sp, fontFamily = if (serifResp) SerifF else null)
                }
                Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.composer).border(0.8.dp, p.composerLine, RoundedCornerShape(28.dp)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ask " + Brand.NAME, color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Box(Modifier.size(34.dp).clip(CircleShape).background(p.text), contentAlignment = Alignment.Center) { Icon(Ic.ArrowUpward, null, tint = p.onText, modifier = Modifier.size(18.dp)) }
                }
            }
        }
        SectionLabel("Presets")
        Row(Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            presets.forEach { pr -> val sel = Tok.str("preset", "Black & White") == pr.name
                val pp = (if (p.dark) DarkPal else LightPal).let { b -> b.copy(bg = Color(((if (p.dark) pr.dbg else pr.lbg) ?: b.bg.toArgb().toLong()) or 0xFF000000), card = Color(((if (p.dark) pr.dcard else pr.lcard) ?: b.card.toArgb().toLong()) or 0xFF000000), composerOverride = (if (p.dark) pr.dcomposer else pr.lcomposer)?.let { Color(it or 0xFF000000) }, bubble = pr.bubble?.let { Color(it or 0xFF000000) } ?: b.bubble) }
                Tile(sel, pr.name, Modifier.width(74.dp), { applyPreset(pr) }) { MiniChat(pp, Color(pr.accent)) } }
        }
        SectionLabel("Colours")
        Group {
            Label("Accent colour", "Buttons, selection, toggles, links and send")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                swatches.forEach { s -> val c = Color(s); val sel = c == Coral; val sz by animateDpAsState(if (sel) 34.dp else 30.dp, spring(0.5f, 500f), label = "sz")
                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(sz).clip(CircleShape).background(c).then(if (sel) Modifier.border(2.dp, p.bg, CircleShape) else Modifier).press { Tok.setColor("accent", c); picker = null }, contentAlignment = Alignment.Center) { if (sel) Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) } } }
                Box(Modifier.size(32.dp).clip(CircleShape).background(Brush.sweepGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 0.7f, 0.95f))) })).press { picker = if (picker == "accent") null else "accent" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(p.card), contentAlignment = Alignment.Center) { Icon(Ic.Add, "Custom colour", tint = p.text, modifier = Modifier.size(14.dp)) } }
            }
            AnimatedVisibility(picker == "accent", enter = expandVertically(spring(1f, 400f)) + fadeIn(), exit = shrinkVertically(spring(1f, 400f)) + fadeOut()) { ColorPicker(Coral) { Tok.setColor("accent", it); picker = null } }
            listOf("dbg" to "Dark background", "dcard" to "Dark cards", "dcomposer" to "Dark message box", "lbg" to "Light background", "lcard" to "Light cards", "lcomposer" to "Light message box", "bubble" to "Your message bubble").forEach { (k, n) ->
                HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                val cur = when (k) { "dbg" -> Tok.bg(true, DarkPal.bg); "dcard" -> Tok.card(true, DarkPal.card); "dcomposer" -> Tok.composer(true) ?: DarkPal.composer; "lbg" -> Tok.bg(false, LightPal.bg); "lcard" -> Tok.card(false, LightPal.card); "lcomposer" -> Tok.composer(false) ?: LightPal.composer; else -> p.bubble }
                Row(Modifier.fillMaxWidth().clickable { picker = if (picker == k) null else k }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(n, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (Tok.has(k)) Text("Reset  ", color = p.muted, fontSize = 13.sp, modifier = Modifier.clickable { S.choice.remove("c." + k); S.save() })
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(cur).border(1.dp, p.line, RoundedCornerShape(8.dp)))
                }
                AnimatedVisibility(picker == k, enter = expandVertically(spring(1f, 400f)) + fadeIn(), exit = shrinkVertically(spring(1f, 400f)) + fadeOut()) { ColorPicker(cur) { c ->
                    if (k == "bubble" && contrast(c, p.text) < 3f) warn = "That bubble colour makes text hard to read (contrast " + "%.1f".format(contrast(c, p.text)) + ":1). Pick a lighter or darker one."
                    else if ((k == "dbg" || k == "lbg" || k == "dcomposer" || k == "lcomposer") && contrast(c, if (k.startsWith("d")) DarkPal.text else LightPal.text) < 4.5f) warn = "Text would be unreadable on that colour. Try a " + (if (k.startsWith("d")) "darker" else "lighter") + " one."
                    else { warn = null; Tok.setColor(k, c); picker = null } } }
            }
            warn?.let { Text(it, color = p.danger, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) }
        }
        SectionLabel("Theme")
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("System", "Light", "Dark").forEach { t -> val sel = S.theme.name.equals(t, true)
                Tile(sel, t, Modifier.weight(1f), { S.theme = ThemeMode.valueOf(t.uppercase()); S.save() }) {
                    val lp = LightPal.copy(bg = Tok.bg(false, LightPal.bg), card = Tok.card(false, LightPal.card), composerOverride = Tok.composer(false)); val dp2 = DarkPal.copy(bg = Tok.bg(true, DarkPal.bg), card = Tok.card(true, DarkPal.card), composerOverride = Tok.composer(true))
                    if (t == "System") Row(Modifier.fillMaxSize()) { Box(Modifier.weight(1f).fillMaxHeight()) { MiniChat(lp, Coral) }; Box(Modifier.weight(1f).fillMaxHeight()) { MiniChat(dp2, Coral) } }
                    else MiniChat(if (t == "Light") lp else dp2, Coral) } }
        }
        SectionLabel("Chat background")
        Row(Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Plain", "Dawn", "Dusk", "Paper", "Mist").forEach { w -> Tile(Tok.wallpaper == w, w, Modifier.width(66.dp), { Tok.set("wall", w) }) { Box(Modifier.fillMaxSize().background(p.bg)); Wallpaper(w, Modifier.matchParentSize()) } }
        }
        AnimatedVisibility(Tok.wallpaper != "Plain") { Group(Modifier.padding(top = 10.dp)) { Label("Dim", value = (Tok.wallDim * 100).toInt().toString() + "%"); LSlider(Tok.wallDim, 0f..1f) { Tok.set("wallDim", it.toString()) } } }
        SectionLabel("Chat")
        Group {
            Label("Message text size", value = Tok.msgSp.toInt().toString() + " sp"); LSlider(Tok.msgSp, 13f..21f, 7) { Tok.set("msgsize", Math.round(it).toFloat().toString()) }
            Label("Bubble corners", value = Tok.bubbleR.value.toInt().toString() + " dp"); LSlider(Tok.bubbleR.value, 6f..26f) { Tok.set("bubbleR", it.toString()) }
            Label("Response font"); Seg(listOf("Sans", "Serif"), S.ch("respFont", "Sans")) { S.choice["respFont"] = it; S.save() }
            Label("Thinking orb", "Glowing orb while a reply is written (bots always show their avatar)"); Seg(listOf("On", "Off"), if (Tok.thinkingAvatar) "On" else "Off") { Tok.set("thinkAv", it.lowercase()) }
        }
        SectionLabel("Typography and layout")
        Group {
            Label("App font"); Seg(listOf("Default", "Serif", "System"), S.ch("font", "Default")) { S.choice["font"] = it; S.save() }
            Label("Corner radius"); Seg(listOf("Soft", "Medium", "Sharp"), Tok.str("radius", "Soft")) { Tok.set("radius", it) }
            Label("Density"); Seg(listOf("Comfortable", "Compact"), Tok.str("density", "Comfortable")) { Tok.set("density", it) }
            Label("Icon size"); Seg(listOf("Small", "Regular", "Large"), when { Tok.iconScale < 0.95f -> "Small"; Tok.iconScale > 1.05f -> "Large"; else -> "Regular" }) { Tok.set("icon", when (it) { "Small" -> "0.88"; "Large" -> "1.14"; else -> "1.0" }) }
        }
        HeaderAvatarSettings()
        SectionLabel("Bots")
        Group { SRow("Bot avatars and names", Ic.AutoAwesome, sub = "Each bot's avatar, name and instructions live in Bots") { S.tab = 2; S.home() } }
        SectionLabel("Effects and motion")
        Group {
            Label("Animation speed", "Off is for accessibility; everything still works"); Seg(listOf("Normal", "Reduced", "Off"), Tok.anim) { Tok.set("anim", it) }
            ToggleRow("haptics", "Haptics", "Light taps on presses and sends", Ic.Vibration, true)
            ToggleRow("sound", "Sounds", "Soft ticks on send and a chime when a reply finishes", Ic.VolumeUp, false)
        }
        Spacer(Modifier.height(12.dp))
        PillButton("Reset to default", Modifier.padding(horizontal = 20.dp).fillMaxWidth(), solid = false) { Tok.reset(); warn = null; picker = null }
        Spacer(Modifier.height(28.dp))
    }
}
