package com.mazharansari.lumi

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Theme tokens (Customize). One source of truth: every screen reads these through pal / Coral / Tok,
 * so a 1-click theme switch applies live everywhere and persists across restarts.
 */
object Tok {
    const val DEF_ACCENT = 0xFF8B7CFF
    private fun col(k: String, d: Long): Color = S.choice["c." + k]?.toLongOrNull(16)?.let { Color(it or 0xFF000000) } ?: Color(d)
    private fun num(k: String, d: Float): Float = S.choice["c." + k]?.toFloatOrNull() ?: d
    fun set(k: String, v: String) { S.choice["c." + k] = v; S.save() }
    fun setColor(k: String, c: Color) = set(k, Integer.toHexString(c.toArgbCompat()).uppercase())
    private fun Color.toArgbCompat(): Int = android.graphics.Color.argb(
        (alpha * 255f + 0.5f).toInt(),
        (red * 255f + 0.5f).toInt(),
        (green * 255f + 0.5f).toInt(),
        (blue * 255f + 0.5f).toInt()
    )
    fun has(k: String) = S.choice.containsKey("c." + k)
    fun str(k: String, d: String) = S.choice["c." + k] ?: d
    val accent: Color get() = col("accent", DEF_ACCENT)
    fun bg(dark: Boolean, d: Color) = if (has(if (dark) "dbg" else "lbg")) col(if (dark) "dbg" else "lbg", 0) else d
    fun card(dark: Boolean, d: Color) = if (has(if (dark) "dcard" else "lcard")) col(if (dark) "dcard" else "lcard", 0) else d
    fun card2(dark: Boolean, d: Color) = if (has(if (dark) "dcard2" else "lcard2")) col(if (dark) "dcard2" else "lcard2", 0) else d
    fun bubble(d: Color) = if (has("bubble")) col("bubble", 0) else d
    fun composer(dark: Boolean): Color? = if (has(if (dark) "dcomposer" else "lcomposer")) col(if (dark) "dcomposer" else "lcomposer", 0) else null
    val radiusScale: Float get() = 1f
    fun r(d: Dp): Dp = d
    val compact: Boolean get() = false
    val iconScale: Float get() = 1f
    val msgSp: Float get() = 16f
    val bubbleR: Dp get() = 18.dp
    val anim: String get() = "Normal"
    val haptics: Boolean get() = str("haptics", "on") == "on"
    val thinkingAvatar: Boolean get() = true
    val wallpaper: String get() = "Plain"
    val wallDim: Float get() = 0.5f
    fun reset() {
        S.choice.keys.filter { it.startsWith("c.") }.forEach { S.choice.remove(it) }
        applyPreset(presets.first())
    }
}

/** 3 curated, bot-matching full-app themes (1-click switch). */
data class Preset(
    val name: String,
    val subtitle: String,
    val accent: Long,
    val bg: Long,
    val card: Long,
    val card2: Long,
    val composer: Long,
    val bubble: Long,
    val mode: ThemeMode
)

val presets = listOf(
    Preset(
        name = "Obsidian Glow",
        subtitle = "Deep black · Violet aura",
        accent = 0xFF8B7CFF,
        bg = 0xFF07070A,
        card = 0xFF121218,
        card2 = 0xFF1C1C26,
        composer = 0xFF181822,
        bubble = 0xFF242238,
        mode = ThemeMode.DARK
    ),
    Preset(
        name = "Aurora Mist",
        subtitle = "Clean light · Indigo glow",
        accent = 0xFF6355E8,
        bg = 0xFFF4F3F8,
        card = 0xFFFFFFFF,
        card2 = 0xFFEAE8F2,
        composer = 0xFFFFFFFF,
        bubble = 0xFFE4E0F5,
        mode = ThemeMode.LIGHT
    ),
    Preset(
        name = "Nebula Dusk",
        subtitle = "Midnight slate · Coral glow",
        accent = 0xFFFF7A90,
        bg = 0xFF0B0E17,
        card = 0xFF141928,
        card2 = 0xFF1E263B,
        composer = 0xFF192133,
        bubble = 0xFF28223A,
        mode = ThemeMode.DARK
    )
)

fun applyPreset(pr: Preset) {
    S.choice.keys.filter { it.startsWith("c.") }.forEach { S.choice.remove(it) }
    Tok.setColor("accent", Color(pr.accent))
    if (pr.mode == ThemeMode.DARK) {
        Tok.setColor("dbg", Color(pr.bg))
        Tok.setColor("dcard", Color(pr.card))
        Tok.setColor("dcard2", Color(pr.card2))
        Tok.setColor("dcomposer", Color(pr.composer))
    } else {
        Tok.setColor("lbg", Color(pr.bg))
        Tok.setColor("lcard", Color(pr.card))
        Tok.setColor("lcard2", Color(pr.card2))
        Tok.setColor("lcomposer", Color(pr.composer))
    }
    Tok.setColor("bubble", Color(pr.bubble))
    Tok.set("preset", pr.name)
    S.theme = pr.mode
    S.save()
}

@Composable
private fun ThemeCard(pr: Preset, sel: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = pal
    val bw by animateDpAsState(if (sel) 2.dp else 0.8.dp, spring(0.75f, 450f), label = "tb")
    val isDark = pr.mode == ThemeMode.DARK
    val previewPal = (if (isDark) DarkPal else LightPal).copy(
        bg = Color(pr.bg),
        card = Color(pr.card),
        card2 = Color(pr.card2),
        bubble = Color(pr.bubble),
        composerOverride = Color(pr.composer),
        accent = Color(pr.accent)
    )
    Column(modifier.press { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.76f)
                .clip(RoundedCornerShape(18.dp))
                .border(bw, if (sel) Color(pr.accent) else p.line, RoundedCornerShape(18.dp))
        ) {
            MiniChat(previewPal, Color(pr.accent))
            if (sel) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(pr.accent)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Ic.Check, null, tint = if (isDark) Color(0xFF0A0A0D) else Color.White, modifier = Modifier.size(13.dp))
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(pr.name, color = if (sel) p.text else p.muted, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium)
        Text(pr.subtitle, color = p.muted, fontSize = 11.sp)
    }
}

@Composable
private fun MiniChat(pp: Pal, accent: Color) = Column(
    Modifier.fillMaxSize().background(pp.bg).padding(9.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Box(Modifier.width(26.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(pp.muted.copy(alpha = 0.45f)))
    }
    Box(Modifier.align(Alignment.End).width(42.dp).height(11.dp).clip(RoundedCornerShape(6.dp)).background(pp.bubble))
    Column(
        Modifier
            .fillMaxWidth(0.92f)
            .clip(RoundedCornerShape(4.dp, 9.dp, 9.dp, 9.dp))
            .background(pp.card)
            .border(0.6.dp, pp.line, RoundedCornerShape(4.dp, 9.dp, 9.dp, 9.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.fillMaxWidth(0.9f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(pp.muted.copy(alpha = 0.5f)))
        Box(Modifier.fillMaxWidth(0.6f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(pp.muted.copy(alpha = 0.4f)))
    }
    Spacer(Modifier.weight(1f))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(pp.composer)
            .border(0.6.dp, pp.composerLine, RoundedCornerShape(10.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(accent))
    }
}

@Composable
fun CustomizePage() {
    val p = pal
    val activePreset = Tok.str("preset", presets.first().name).let { cur ->
        if (presets.any { it.name == cur }) cur else presets.first().name
    }
    Page("Customize", actions = {
        TextButton({ Tok.reset(); Toasts.show("Restored Obsidian Glow") }) {
            Text("Reset", color = Coral)
        }
    }) {
        // Live preview
        Box(
            Modifier
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(p.bg)
                .border(0.8.dp, p.line, RoundedCornerShape(24.dp))
                .animateContentSize(spring(1f, 400f))
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ThinkingOrb(24.dp)
                    Text("  Live preview", color = p.muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        "Match my bots",
                        Modifier
                            .clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                            .background(p.bubble)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        color = p.text,
                        fontSize = 15.sp
                    )
                }
                Box(
                    Modifier
                        .padding(top = 12.dp, end = 20.dp)
                        .clip(RoundedCornerShape(8.dp, 22.dp, 22.dp, 22.dp))
                        .background(p.composer)
                        .border(0.8.dp, p.composerLine, RoundedCornerShape(8.dp, 22.dp, 22.dp, 22.dp))
                        .padding(horizontal = 16.dp, vertical = 13.dp)
                ) {
                    Text(
                        "One tap switches the entire app theme to match your Visi bots.",
                        color = p.text,
                        fontSize = 15.sp,
                        lineHeight = 22.sp
                    )
                }
                Row(
                    Modifier
                        .padding(top = 14.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(p.composer)
                        .border(0.8.dp, p.composerLine, RoundedCornerShape(28.dp))
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ask " + Brand.NAME, color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Coral), contentAlignment = Alignment.Center) {
                        Icon(Ic.ArrowUpward, null, tint = OnCoral, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        SectionLabel("App Theme (One-Click)")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            presets.forEach { pr ->
                ThemeCard(pr, activePreset == pr.name, Modifier.weight(1f)) {
                    applyPreset(pr)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HeaderAvatarSettings()
        Spacer(Modifier.height(28.dp))
    }
}
