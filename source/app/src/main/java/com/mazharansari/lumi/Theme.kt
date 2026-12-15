package com.mazharansari.lumi

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Single place to rename the app (also res/values/strings.xml app_name). */
object Brand {
    const val NAME = "Axion"
    const val USER = ""
    const val EMAIL = ""
}

/** The one accent colour; reads the Customize token so it changes live everywhere. */
val Coral: Color get() = Tok.accent
/** Readable colour ON an accent fill (Black & White preset accent is near-white: white text vanished). */
val OnCoral: Color get() = if (Coral.luminance() > 0.5f) Color(0xFF111113) else Color.White

@Immutable
data class Pal(
    val dark: Boolean,
    val bg: Color, val card: Color, val card2: Color,
    val text: Color, val muted: Color, val line: Color, val bubble: Color,
    /** colour drawn on top of a text-coloured fill (active tab pill, send button) */
    val onText: Color,
    val danger: Color, val green: Color,
    val accent: Color = Coral,
    /** Customize override for the message box; null = derived below. */
    val composerOverride: Color? = null,
) {
    /**
     * Message-box surface. It must read as a raised, clean sheet on the chat background in BOTH
     * themes — never a flat grey slab: near-white on light (the old light `card` grey on a white
     * screen was the "ajeeb dabba"), one step lighter than the cards on dark. A light custom card
     * colour keeps only a whisper of its tint; a dark one is lifted toward white instead.
     */
    val composer: Color get() = composerOverride ?: if (dark) lerp(card, Color.White, 0.12f) else Color.White // Mazhar 2026-12-15: message box must stand out clearly from the background
    /** Message-box outline: present in both themes (light used to have none, so the box dissolved). */
    val composerLine: Color get() = if (dark) lerp(line, Color.White, 0.22f) else lerp(line, text, 0.16f)
    /** Small filled controls sitting ON a card/composer (model pill, plus button, table header). */
    val chip: Color get() = if (dark) card2 else lerp(card2, Color.White, 0.55f)
    /** Inline-code / quoted-text wash inside a reply. */
    val codeWash: Color get() = if (dark) card2 else lerp(card2, Color.White, 0.35f)
}

val DarkPal = Pal(true, Color(0xFF0A0A0B), Color(0xFF1C1C1F), Color(0xFF2B2B30), Color(0xFFF5F5F7), Color(0xFFA7A7AE),
    Color(0xFF35353B), Color(0xFF28282D), Color(0xFF0A0A0B), Color(0xFFE5675A), Color(0xFF63C285))
val LightPal = Pal(false, Color(0xFFF2F2F4), Color(0xFFFFFFFF), Color(0xFFE7E7EA), Color(0xFF111113), Color(0xFF65656C),
    Color(0xFFD8D8DE), Color(0xFFE4E4E8), Color.White, Color(0xFFC6463A), Color(0xFF2E8B57))

val LocalPal = staticCompositionLocalOf { DarkPal }
val SerifF: FontFamily = FontFamily.Serif
val SansF: FontFamily = FontFamily.SansSerif

@Composable
fun LumiTheme(p0: Pal, content: @Composable () -> Unit) {
    // Perf: LocalPal is a staticCompositionLocal, so handing it a fresh Pal instance on every recompose
    // invalidates the whole subtree below. Build palette/scheme/typography once per actual token change
    // and reuse the same instances in between (identical colours and type, just no repeated allocation).
    val bg = Tok.bg(p0.dark, p0.bg); val card = Tok.card(p0.dark, p0.card)
    val bubble = Tok.bubble(p0.bubble); val accent = Tok.accent; val font = S.ch("font", "Default")
    val comp = Tok.composer(p0.dark)
    val (p, scheme, typo) = androidx.compose.runtime.remember(p0, bg, card, bubble, accent, font, comp) {
        val pal = p0.copy(bg = bg, card = card, bubble = bubble, accent = accent, composerOverride = comp)
        val sch = if (pal.dark) darkColorScheme(primary = accent, onPrimary = if (accent.luminance() > 0.5f) Color(0xFF111113) else Color.White, background = pal.bg, surface = pal.card,
            onSurface = pal.text, onBackground = pal.text, surfaceVariant = pal.card2, onSurfaceVariant = pal.muted, outline = pal.line,
            surfaceContainerLow = pal.card, surfaceContainer = pal.card, surfaceContainerHigh = pal.card2, error = pal.danger)
        else lightColorScheme(primary = accent, onPrimary = if (accent.luminance() > 0.5f) Color(0xFF111113) else Color.White, background = pal.bg, surface = pal.card,
            onSurface = pal.text, onBackground = pal.text, surfaceVariant = pal.card2, onSurfaceVariant = pal.muted, outline = pal.line,
            surfaceContainerLow = pal.card, surfaceContainer = pal.composer, surfaceContainerHigh = pal.card2, error = pal.danger)
        val base = TextStyle(fontFamily = if (font == "Serif") SerifF else if (font == "System") FontFamily.Default else SansF, color = pal.text)
        val typ = Typography(
            bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
            bodySmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp),
            titleLarge = base.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = base.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium),
            labelLarge = base.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        )
        Triple(pal, sch, typ)
    }
    // Long-press text selection (chat copy) wears the accent in both themes; the copy itself is
    // Android's own selection toolbar, so no app toast ever doubles the system popup.
    val sel = androidx.compose.runtime.remember(accent) { TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = 0.28f)) }
    CompositionLocalProvider(LocalPal provides p, LocalTextSelectionColors provides sel) { MaterialTheme(colorScheme = scheme, typography = typo, content = content) }
}
