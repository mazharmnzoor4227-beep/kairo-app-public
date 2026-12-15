package com.mazharansari.lumi

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 2.9.3: links in a finished reply become numbered [n] chips in the text and compact cards in a Links section at the end. */
data class Link293(val n: Int, val url: String, val label: String)

object Links293 {
    private val md = Regex("\\[([^\\]\\n]*)\\]\\((https?://[^)\\s]+)\\)")
    private val bare = Regex("(?<![\\w/(\\[=])<?(https?://[^\\s<>)\\]]+)>?")
    private val fence = "\u0060\u0060\u0060"
    private val labelLine = Regex("^\\s*(?:[-*\\u2022]\\s*)?(?:\\*\\*)?(?:link|url|source|sources|website|web link|video link|link \\(search\\)|search link)\\s*(?:\\([^)]*\\))?(?:\\*\\*)?\\s*[:\\-]\\s*(?:\\[\\d+\\])?\\s*$", RegexOption.IGNORE_CASE)

    fun has(t: String) = t.contains("http://") || t.contains("https://")

    private fun clean(u: String) = u.trimEnd('.', ',', ';', ':', '!', '?', '\'', '"')

    /** Returns the text with links replaced by [n] chips, and the collected links (deduplicated, in order). Code fences are left untouched. */
    fun extract(text: String): Pair<String, List<Link293>> {
        if (!has(text)) return text to emptyList()
        val links = ArrayList<Link293>()
        fun idx(url: String, label: String): Int {
            val i = links.indexOfFirst { it.url == url }
            if (i >= 0) { if (links[i].label.isBlank() && label.isNotBlank()) links[i] = links[i].copy(label = label); return links[i].n }
            links.add(Link293(links.size + 1, url, label)); return links.size
        }
        val out = StringBuilder(); var inFence = false
        val lines = text.split("\n")
        for ((k, raw) in lines.withIndex()) {
            var l = raw
            if (l.trimStart().startsWith(fence)) { inFence = !inFence; out.append(l) }
            else if (inFence) out.append(l)
            else {
                val hadUrl = has(l)
                l = md.replace(l) { m ->
                    val lab = m.groupValues[1].trim(); val u = clean(m.groupValues[2])
                    // A label that is itself a URL or a generic word is dropped; a real label stays.
                    val keep = lab.isNotBlank() && !lab.startsWith("http") && !lab.matches(Regex("(?i)(link|here|url|source|click here)"))
                    (if (keep) lab + " " else "") + "[" + idx(u, if (keep) lab else "") + "]"
                }
                l = bare.replace(l) { m -> "[" + idx(clean(m.groupValues[1]), "") + "]" }
                if (hadUrl) {
                    l = l.replace(Regex("\\s*\\(\\s*(\\[\\d+\\])\\s*\\)"), " $1").replace(Regex("[ \\t]{2,}"), " ")
                    if (labelLine.matches(l.substringBefore("[")) && l.trim().matches(Regex("\\[\\d+\\]"))) l = ""
                    if (l.isBlank() && hadUrl) l = ""
                }
                out.append(l)
            }
            if (k < lines.size - 1) out.append("\n")
        }
        var t = out.toString().replace(Regex("\n{3,}"), "\n\n")
        // Drop a trailing heading like "Sources" / "Links" that the model wrote itself; the app adds its own section.
        t = t.replace(Regex("\n\\s*(?:#{1,3}\\s*)?(?:\\*\\*)?(?:Links|Sources|References)\\s*:?(?:\\*\\*)?\\s*$", RegexOption.IGNORE_CASE), "")
        return t.trim() to links
    }
}

private fun shortUrl293(u: String): String {
    val h = host26(u); val rest = u.substringAfter("://").substringAfter('/', "").trimEnd('/')
    return if (rest.isEmpty()) h else h + "/" + (if (rest.length > 42) rest.take(40) + "..." else rest)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun LinkCard293(l: Link293) {
    val p = pal; val ctx = LocalContext.current
    val host = host26(l.url)
    val title = l.label.ifBlank { host }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card).border(1.dp, p.line, RoundedCornerShape(14.dp))
        .combinedClickable(onClick = { runCatching { Web.open(l.url) }.onFailure { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(l.url))) } } },
            onLongClick = { copyText(ctx, l.url, "Link copied") })
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(p.card2), contentAlignment = Alignment.Center) { Favicon(host, 16.dp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shortUrl293(l.url), color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("[" + l.n + "]", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable fun LinksSection293(links: List<Link293>) {
    if (links.isEmpty()) return
    val p = pal
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (links.size == 1) "LINK" else "LINKS", color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp))
        links.forEach { LinkCard293(it) }
    }
}
