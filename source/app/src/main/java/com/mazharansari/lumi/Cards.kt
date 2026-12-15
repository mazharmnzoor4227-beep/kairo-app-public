@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
package com.mazharansari.lumi

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTransformGestures
import kotlinx.coroutines.delay

/**
 * Copy without a second confirmation. Android 13+ shows its own clipboard popup on every
 * setPrimaryClip and offers NO API to suppress it (Google's guidance is the reverse: drop the
 * app's own "Copied" toast on 13+). So: the clip is marked EXTRA_IS_SENSITIVE, which hides the
 * copied content inside that system popup (dots instead of the code/message), and the app shows
 * only its in-place tick morph — never an extra toast on top. Callers must not Toasts.show after this.
 */
fun copySilent(ctx: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

// ---------------- 10: toast (our own; never the system popup), skeleton, empty state ----------------
object Toasts { var msg by mutableStateOf<String?>(null); private var n = 0
    fun show(m: String) { msg = m; n++ } ; val id get() = n }
@Composable fun ToastHost(modifier: Modifier = Modifier) {
    val m = Toasts.msg; val id = Toasts.id
    LaunchedEffect(id) { if (m != null) { delay(2200); Toasts.msg = null } }
    AnimatedVisibility(m != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        Text(m ?: "", color = pal.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(16.dp).clip(RoundedCornerShape(50)).background(pal.text).padding(horizontal = 18.dp, vertical = 11.dp))
    }
}
@Composable fun Skeleton(lines: Int = 3, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "sk"); val a by inf.animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) { repeat(lines) { i -> Box(Modifier.fillMaxWidth(if (i == lines - 1) 0.6f else 1f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(pal.card2.copy(alpha = a))) } }
}
@Composable fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(pal.card2), contentAlignment = Alignment.Center) { Icon(icon, null, tint = pal.muted, modifier = Modifier.size(24.dp)) }
        Text(title, color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
        Text(sub, color = pal.muted, fontSize = 13.5.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}


// ---------------- 13: code block (always dark, GitHub-dark palette) ----------------
private val KW = setOf("import", "as", "from", "def", "return", "if", "else", "for", "in", "while", "class", "fun", "val", "var", "const", "let", "function", "print", "true", "false", "null", "None", "True", "False", "private", "object", "when", "async", "await", "new")
fun highlight(code: String): AnnotatedString = buildAnnotatedString {
    val re = Regex("(#[^\\n]*|//[^\\n]*)|(f?\"[^\"\\n]*\"|'[^'\\n]*')|\\b(\\d+(?:\\.\\d+)?)\\b|\\b([A-Za-z_]\\w*)(?=\\()|\\b([A-Za-z_]\\w*)\\b")
    var last = 0
    for (m in re.findAll(code)) {
        append(code.substring(last, m.range.first)); val s = m.value
        val st = when { m.groups[1] != null -> SpanStyle(Color(0xFF8B949E), fontStyle = FontStyle.Italic); m.groups[2] != null -> SpanStyle(Color(0xFFA5D6FF)); m.groups[3] != null -> SpanStyle(Color(0xFF79C0FF))
            m.groups[4] != null && s !in KW -> SpanStyle(Color(0xFFD2A8FF)); s in KW -> SpanStyle(Color(0xFFFF7B72)); else -> null }
        if (st != null) withStyle(st) { append(s) } else append(s); last = m.range.last + 1
    }
    append(code.substring(last))
}
/** inSelection: true when an outer SelectionContainer (Markdown) already owns selection, so we never nest two. */
@Composable fun CodeBlock(lang: String, file: String, code: String, diff: Boolean = false, inSelection: Boolean = false, top: Dp = 10.dp) {
    val ctx = LocalContext.current; var wrap by remember { mutableStateOf(false) }; var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    val lines = code.trimEnd().split("\n")
    Column(Modifier.padding(top = top).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF0D1117)).border(1.dp, pal.line, RoundedCornerShape(18.dp))) {
        Row(Modifier.fillMaxWidth().background(Color(0xFF161B22)).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(lang.uppercase(), color = Color(0xFFE6EDF3), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF21262D)).padding(horizontal = 10.dp, vertical = 3.dp))
            Text(file, color = Color(0xFF8B949E), fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 1)
            if (!diff) Text(if (wrap) "No wrap" else "Wrap", color = Color(0xFFC9D1D9), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { wrap = !wrap }.padding(horizontal = 10.dp, vertical = 12.dp))
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { copySilent(ctx, "code", code); copied = true }.padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (copied) Ic.Check else Ic.ContentCopy, null, tint = Color(0xFFC9D1D9), modifier = Modifier.size(16.dp)); Text(if (copied) " Copied" else " Copy", color = Color(0xFFC9D1D9), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }
        }
        val mono = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 21.sp, color = Color(0xFFE6EDF3))
        Row(Modifier.padding(vertical = 14.dp)) {
            if (!diff) Column(Modifier.widthIn(min = 42.dp).padding(end = 12.dp), horizontalAlignment = Alignment.End) { lines.indices.forEach { Text((it + 1).toString(), style = mono.copy(color = Color(0xFF484F58), fontSize = 12.5.sp)) } }
            if (!diff) Box(Modifier.width(1.dp).height((lines.size * 21).dp).background(Color(0xFF21262D)))
            // Code text itself is long-press selectable/copyable; the header Copy button copies
            // the whole block silently (tick morph only, Android popup, never an app toast).
            val codeCol: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())).padding(start = if (diff) 0.dp else 16.dp)) {
                    if (diff) lines.forEach { l -> val bg = when { l.startsWith("+") -> Color(0x242EA043); l.startsWith("-") -> Color(0x24F85149); else -> Color.Transparent }
                        Text(l, style = mono, softWrap = false, modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp)) }
                    else lines.forEach { l -> Text(highlight(l.ifEmpty { " " }), style = mono, softWrap = wrap, modifier = Modifier.padding(end = 16.dp)) }
                }
            }
            if (inSelection) Box(Modifier.weight(1f)) { codeCol() } else SelectionContainer(Modifier.weight(1f)) { codeCol() }
        }
    }
}


// ---------------- 12: motion-graphic video card (real file only; the old mock share sheet is gone) ----------------
/** Real rendered video (motion graphic etc.): in-app player, Android share sheet, save to gallery. */
@Composable fun VideoCard(file: java.io.File) = VideoFileCard26(file)

/** No file, no fake player: an honest empty state instead of the old mock card with toast-only Share/Save. */
@Composable fun VideoCard() {
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.chip).border(0.8.dp, pal.composerLine, RoundedCornerShape(20.dp)).padding(16.dp)) {
        Text("No video file yet", color = pal.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Ask Axion to make a motion graphic video. The rendered MP4 will appear here with Play, Share and Save.", color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * Real markdown table. Columns get content-sized widths (never squeezed into overlap): when the
 * natural widths fit, they scale up to fill the bubble; when they do not, the table scrolls
 * sideways inside its rounded frame. Header is bold on a chip wash, hairlines between every
 * row and column, zebra rows, alignment honoured from the separator row (:---, ---:, :-:).
 */
@Composable fun DataTable(head: List<String>, rows: List<List<String>>, aligns: List<TextAlign> = emptyList(), top: Dp = 12.dp) {
    val p = pal
    val cols = maxOf(head.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val headN = List(cols) { head.getOrElse(it) { "" } }
    val rowsN = rows.map { r -> List(cols) { r.getOrElse(it) { "" } } }
    // Natural width per column from its longest cell (header counts double: it is uppercase bold).
    val desired = List(cols) { c ->
        val longest = maxOf(headN[c].length * 11 / 10, rowsN.maxOfOrNull { it[c].length } ?: 0)
        (longest * 7.4f + 30f).coerceIn(104f, 248f)
    }
    BoxWithConstraints(Modifier.padding(top = top).fillMaxWidth()) {
        val dividers = 0.8f * (cols - 1)
        val avail = maxWidth.value
        val total = desired.sum() + dividers
        val widths = if (total <= avail) desired.map { it * (avail - dividers) / desired.sum() } else desired
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(p.composer).border(0.8.dp, p.composerLine, shape)
            .then(if (total > avail) Modifier.horizontalScroll(rememberScrollState()) else Modifier)) {
            Row(Modifier.background(p.chip).height(IntrinsicSize.Min)) {
                headN.forEachIndexed { i, h ->
                    if (i > 0) Box(Modifier.width(0.8.dp).fillMaxHeight().background(p.composerLine))
                    Text(inlineMd(h.uppercase(), p.codeWash, p.text), color = p.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp, lineHeight = 16.sp, textAlign = aligns.getOrElse(i) { TextAlign.Start },
                        modifier = Modifier.width(widths[i].dp).padding(horizontal = 14.dp, vertical = 11.dp))
                }
            }
            rowsN.forEachIndexed { ri, r ->
                HorizontalDivider(thickness = 0.8.dp, color = p.composerLine)
                Row(Modifier.height(IntrinsicSize.Min).background(if (ri % 2 == 1) p.chip.copy(alpha = 0.45f) else Color.Transparent)) {
                    r.forEachIndexed { i, c ->
                        if (i > 0) Box(Modifier.width(0.8.dp).fillMaxHeight().background(p.composerLine))
                        Text(inlineMd(c, p.codeWash, p.text), color = p.text, fontSize = 14.sp, lineHeight = 20.sp,
                            textAlign = aligns.getOrElse(i) { TextAlign.Start },
                            modifier = Modifier.width(widths[i].dp).padding(horizontal = 14.dp, vertical = 11.dp))
                    }
                }
            }
        }
    }
}

/** Brand for a made-thing link (Notion page, n8n workflow, Netlify deploy...), or null for an ordinary link. */
private fun madeBrand(url: String): Pair<String, String>? {
    val h = host26(url).lowercase()
    val map = listOf(
        "notion.so" to ("notion" to "Notion"), "notion.site" to ("notion" to "Notion"),
        "n8n.cloud" to ("" to "n8n"), "n8n.io" to ("" to "n8n"),
        "netlify.app" to ("netlify" to "Netlify"), "netlify.com" to ("netlify" to "Netlify"),
        "vercel.app" to ("vercel" to "Vercel"), "vercel.com" to ("vercel" to "Vercel"),
        "github.com" to ("github" to "GitHub"), "supabase.co" to ("supabase" to "Supabase"),
        "figma.com" to ("figma" to "Figma"), "airtable.com" to ("airtable" to "Airtable"),
        "zapier.com" to ("zapier" to "Zapier"), "slack.com" to ("slack" to "Slack"),
        "docs.google.com" to ("googledocs" to "Google Docs"), "drive.google.com" to ("googledrive" to "Google Drive"),
        "sheets.google.com" to ("googlesheets" to "Google Sheets"), "calendar.google.com" to ("googlecalendar" to "Google Calendar"))
    return map.firstOrNull { h == it.first || h.endsWith("." + it.first) }?.second
}

/** Chat card for a made thing on a service: real brand logo (favicon when no bundled mark, e.g. n8n), title, Open + copy. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MadeLinkCard(l: Link293) {
    val brand = madeBrand(l.url) ?: run { LinkCard293(l); return }
    val p = pal; val ctx = LocalContext.current
    val host = host26(l.url)
    val path = runCatching { java.net.URI(l.url).path.orEmpty() }.getOrDefault("")
    val kind = when {
        path.contains("workflow", true) -> "Workflow"
        path.contains("deploy", true) -> "Deploy"
        brand.second == "Notion" -> "Page"
        brand.second == "n8n" -> "Workflow"
        else -> "Link"
    }
    val title = l.label.ifBlank { brand.second + " " + kind.lowercase() }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(p.chip).border(0.8.dp, p.composerLine, RoundedCornerShape(16.dp))
        .combinedClickable(onClick = { runCatching { Web.open(l.url) }.onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(l.url))) } } },
            onLongClick = { copyText(ctx, l.url, "Link copied") })
        .padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (brand.first.isNotBlank() && (Logos[brand.first] != null || BrandMarks.all[brand.first] != null)) LogoTile(brand.first, brand.second, 42.dp)
        else Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(p.composer), contentAlignment = Alignment.Center) { Favicon.Icon(host, 24.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = p.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(brand.second + " · " + host, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PillButton("Open", icon = Ic.OpenInNew) {
            runCatching { Web.open(l.url) }.onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(l.url))) } } }
    }
}

// ---------------- 02: markdown for finished replies ----------------
// Headings, merged paragraphs, nested/check lists, quotes, rules, tables, inline code/bold/
// italic/strike/links and fences — spaced like a finished document, sized by the Customize
// message-size token, and long-press selectable as one piece (system copy toolbar, no toast).
private const val BT = "`"
fun hasMd(t: String) = Regex("(^|\\n)(#{1,4} |[-*+] |\\d+[.)] |> |\\||---\\s*$)|(\\*\\*|~~)|`").containsMatchIn(t)

private fun inlineMd(s: String, codeBg: Color, codeFg: Color): AnnotatedString = runCatching { buildAnnotatedString {
    val re = Regex("""\*\*([^*]+)\*\*|~~([^~]+)~~|\*([^*\n]+)\*|(?<![\w])_([^_\n]+)_(?![\w])|`([^`]+)`|\[([^\]]+)\]\(([^)]+)\)""")
    var last = 0
    for (m in re.findAll(s)) { append(s.substring(last, m.range.first))
        when {
            m.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groups[1]!!.value) }
            m.groups[2] != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(m.groups[2]!!.value) }
            m.groups[3] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groups[3]!!.value) }
            m.groups[4] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groups[4]!!.value) }
            m.groups[5] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, color = codeFg, fontSize = 0.92.em)) { append(m.groups[5]!!.value) }
            else -> withStyle(SpanStyle(color = Coral, textDecoration = TextDecoration.Underline)) { append(m.groups[6]!!.value) }
        }
        last = m.range.last + 1 }
    append(s.substring(last)) } }.getOrElse { AnnotatedString(s) }

private fun tableCells(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").replace("\\|", "\u0001").split("|").map { it.trim().replace("\u0001", "|") }
private fun isTableSep(line: String): Boolean {
    if (!line.contains("|") || !line.contains("-")) return false
    val cells = tableCells(line)
    return cells.isNotEmpty() && cells.all { it.matches(Regex(":?-{2,}:?")) }
}

@Composable fun Markdown(text: String, color: Color, family: FontFamily, videos: Boolean = true) {
    val (body293, links293) = remember(text) { Links293.extract(text) }
    if (links293.isNotEmpty()) {
        // Made things (Notion/n8n/Netlify...) get a brand card with Open; ordinary sources keep the compact Links section.
        val (made, rest) = links293.partition { madeBrand(it.url) != null }
        Column { Markdown(body293.ifBlank { " " }, color, family, videos); made.forEach { MadeLinkCard(it) }; LinksSection293(rest) }; return }
    val p = pal; val lines = text.trim().split("\n"); val fence = BT + BT + BT
    val fs = Tok.msgSp
    val base = androidx.compose.ui.text.TextStyle(color = color, fontSize = fs.sp, lineHeight = (fs * 1.58f).sp, fontFamily = family)
    val indSp = with(androidx.compose.ui.platform.LocalDensity.current) { LocalLeadIndent.current.toSp() }
    val listRe = Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$""")
    fun special(idx: Int): Boolean {
        if (idx >= lines.size) return true
        val l = lines[idx]
        return l.isBlank() || l.startsWith("#") || l.startsWith(">") || l.startsWith(fence) || listRe.matches(l) ||
            l.trim().matches(Regex("(-{3,}|\\*{3,}|_{3,})")) || (l.contains("|") && idx + 1 < lines.size && isTableSep(lines[idx + 1])) ||
            (l.trimStart().startsWith("|") && idx + 1 < lines.size && lines[idx + 1].trimStart().startsWith("|"))
    }
    // One selection for the whole reply: long-press, drag the handles, Copy from Android's toolbar.
    // Parse state lives inside the content lambda so a lone inner recompose re-parses from zero.
    // Column root is load-bearing: callers put Markdown inside a bubble Box, and two root
    // children (text + file cards) would stack on top of each other in that Box.
    Column {
    SelectionContainer {
        Column {
            var i = 0; var first = true; var prevList = false
            while (i < lines.size) {
                val l = lines[i]
                val gap = if (first) 0.dp else 11.dp
                when {
                    l.isBlank() -> { i++; continue }
                    // table: header + separator (alignment honoured), or legacy pipe rows
                    l.contains("|") && i + 1 < lines.size && (isTableSep(lines[i + 1]) || (l.trimStart().startsWith("|") && lines[i + 1].trimStart().startsWith("|"))) -> {
                        val head = tableCells(l); i++
                        var aligns = emptyList<TextAlign>()
                        if (i < lines.size && isTableSep(lines[i])) {
                            aligns = tableCells(lines[i]).map { c -> when { c.startsWith(":") && c.endsWith(":") -> TextAlign.Center; c.endsWith(":") -> TextAlign.End; else -> TextAlign.Start } }
                            i++
                        }
                        val rows = mutableListOf<List<String>>()
                        while (i < lines.size && lines[i].isNotBlank() && lines[i].contains("|") && !isTableSep(lines[i])) { rows += tableCells(lines[i]); i++ }
                        DataTable(head, rows, aligns, top = if (first) 2.dp else 14.dp); prevList = false
                    }
                    l.startsWith(fence) -> {
                        val lang = l.drop(3).trim().ifBlank { "Code" }; val sb = StringBuilder(); i++
                        while (i < lines.size && !lines[i].startsWith(fence)) { sb.appendLine(lines[i]); i++ }
                        if (i < lines.size) i++
                        CodeBlock(lang, "snippet", sb.toString(), inSelection = true, top = if (first) 2.dp else 14.dp); prevList = false
                    }
                    l.trim().matches(Regex("(-{3,}|\\*{3,}|_{3,})")) -> {
                        HorizontalDivider(Modifier.padding(top = if (first) 4.dp else 16.dp, bottom = 4.dp), 0.8.dp, p.line); i++; prevList = false
                    }
                    l.startsWith("#### ") || l.startsWith("### ") || l.startsWith("## ") || l.startsWith("# ") -> {
                        val lvl = l.takeWhile { it == '#' }.length
                        val st = when (lvl) {
                            1 -> base.copy(fontSize = (fs + 6).sp, lineHeight = (fs + 11).sp, fontWeight = FontWeight.Bold)
                            2 -> base.copy(fontSize = (fs + 3.5f).sp, lineHeight = (fs + 8).sp, fontWeight = FontWeight.Bold)
                            3 -> base.copy(fontSize = (fs + 1.5f).sp, lineHeight = (fs + 6).sp, fontWeight = FontWeight.SemiBold)
                            else -> base.copy(fontWeight = FontWeight.SemiBold)
                        }
                        Text(inlineMd(l.drop(lvl + 1).trim(), p.codeWash, p.text), style = st,
                            modifier = Modifier.padding(top = if (first) 0.dp else if (lvl <= 2) 20.dp else 16.dp))
                        i++; prevList = false
                    }
                    l.startsWith(">") -> {
                        val sb = StringBuilder()
                        while (i < lines.size && lines[i].startsWith(">")) { if (sb.isNotEmpty()) sb.append(" "); sb.append(lines[i].removePrefix(">").trim()); i++ }
                        Row(Modifier.padding(top = gap).height(IntrinsicSize.Min)) {
                            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Coral))
                            Text(inlineMd(sb.toString(), p.codeWash, p.text), style = base.copy(color = p.muted), modifier = Modifier.padding(start = 12.dp))
                        }
                        prevList = false
                    }
                    listRe.matches(l) -> {
                        val m = listRe.matchEntire(l)!!
                        val indent = (m.groupValues[1].replace("\t", "  ").length / 2).coerceAtMost(3)
                        val marker = m.groupValues[2]; var body = m.groupValues[3]
                        val check = when { body.startsWith("[ ] ") -> false; body.startsWith("[x] ", true) -> true; else -> null }
                        if (check != null) body = body.drop(4)
                        val num = marker.first().isDigit()
                        Row(Modifier.padding(top = if (first) 0.dp else if (prevList) 5.dp else 11.dp, start = (indent * 18).dp)) {
                            when {
                                check != null -> Text(if (check) "☑" else "☐", style = base.copy(color = if (check) Coral else p.muted), modifier = Modifier.width(24.dp))
                                num -> Text(marker.removeSuffix(")") + ".", style = base.copy(color = p.muted, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.width((marker.length * 9 + 10).dp))
                                else -> Text(if (indent == 0) "•" else "◦", style = base.copy(color = p.muted), modifier = Modifier.width(18.dp))
                            }
                            Text(inlineMd(body, p.codeWash, p.text), style = base)
                        }
                        i++; prevList = true
                    }
                    else -> {
                        // Merge soft-wrapped lines into one paragraph (one gap, even line height).
                        val sb = StringBuilder(l.trim()); i++
                        while (i < lines.size && !special(i)) { sb.append(" ").append(lines[i].trim()); i++ }
                        val st = if (first) base.copy(textIndent = androidx.compose.ui.text.style.TextIndent(firstLine = indSp)) else base
                        Text(inlineMd(sb.toString(), p.codeWash, p.text), style = st, modifier = Modifier.padding(top = gap))
                        prevList = false
                    }
                }
                first = false
            }
        }
    }
    if (videos) FileRefs25(text)
    }
}
