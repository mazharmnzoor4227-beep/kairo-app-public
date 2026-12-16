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
/** Readable colour ON an accent fill. */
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
    val composer: Color get() = composerOverride ?: if (dark) lerp(card, Color.White, 0.10f) else Color.White
    val composerLine: Color get() = if (dark) lerp(line, Color.White, 0.20f) else lerp(line, text, 0.16f)
    val chip: Color get() = if (dark) card2 else lerp(card2, Color.White, 0.55f)
    val codeWash: Color get() = if (dark) card2 else lerp(card2, Color.White, 0.35f)
}

val DarkPal = Pal(
    dark = true,
    bg = Color(0xFF07070A),
    card = Color(0xFF121218),
    card2 = Color(0xFF1C1C26),
    text = Color(0xFFF5F5FA),
    muted = Color(0xFFA0A0B2),
    line = Color(0xFF282836),
    bubble = Color(0xFF242238),
    onText = Color(0xFF07070A),
    danger = Color(0xFFE5675A),
    green = Color(0xFF63C285)
)

val LightPal = Pal(
    dark = false,
    bg = Color(0xFFF4F3F8),
    card = Color(0xFFFFFFFF),
    card2 = Color(0xFFEAE8F2),
    text = Color(0xFF12121A),
    muted = Color(0xFF646478),
    line = Color(0xFFDAD7E6),
    bubble = Color(0xFFE4E0F5),
    onText = Color.White,
    danger = Color(0xFFC6463A),
    green = Color(0xFF2E8B57)
)

val LocalPal = staticCompositionLocalOf { DarkPal }
val SerifF: FontFamily = FontFamily.Serif
val SansF: FontFamily = FontFamily.SansSerif

@Composable
fun LumiTheme(p0: Pal, content: @Composable () -> Unit) {
    val bg = Tok.bg(p0.dark, p0.bg)
    val card = Tok.card(p0.dark, p0.card)
    val card2 = Tok.card2(p0.dark, p0.card2)
    val bubble = Tok.bubble(p0.bubble)
    val accent = Tok.accent
    val font = S.ch("font", "Default")
    val comp = Tok.composer(p0.dark)
    val (p, scheme, typo) = androidx.compose.runtime.remember(p0, bg, card, card2, bubble, accent, font, comp) {
        val line = if (p0.dark) lerp(card2, Color.White, 0.14f) else p0.line
        val pal = p0.copy(bg = bg, card = card, card2 = card2, line = line, bubble = bubble, accent = accent, composerOverride = comp)
        val sch = if (pal.dark) darkColorScheme(
            primary = accent,
            onPrimary = if (accent.luminance() > 0.5f) Color(0xFF111113) else Color.White,
            background = pal.bg,
            surface = pal.card,
            onSurface = pal.text,
            onBackground = pal.text,
            surfaceVariant = pal.card2,
            onSurfaceVariant = pal.muted,
            outline = pal.line,
            surfaceContainerLow = pal.card,
            surfaceContainer = pal.card,
            surfaceContainerHigh = pal.card2,
            error = pal.danger
        ) else lightColorScheme(
            primary = accent,
            onPrimary = if (accent.luminance() > 0.5f) Color(0xFF111113) else Color.White,
            background = pal.bg,
            surface = pal.card,
            onSurface = pal.text,
            onBackground = pal.text,
            surfaceVariant = pal.card2,
            onSurfaceVariant = pal.muted,
            outline = pal.line,
            surfaceContainerLow = pal.card,
            surfaceContainer = pal.composer,
            surfaceContainerHigh = pal.card2,
            error = pal.danger
        )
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
    val sel = androidx.compose.runtime.remember(accent) {
        TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = 0.28f))
    }
    CompositionLocalProvider(LocalPal provides p, LocalTextSelectionColors provides sel) {
        MaterialTheme(colorScheme = scheme, typography = typo, content = content)
    }
}
