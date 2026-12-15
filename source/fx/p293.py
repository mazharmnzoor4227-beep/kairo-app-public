import re
d='app/src/main/java/com/mazharansari/lumi/'
def rw(f,fn):
    s=open(d+f).read(); s2=fn(s); assert s2!=s,f; open(d+f,'w').write(s2)
rw('Links293.kt', lambda s: s.replace('Browser.open(l.url)','Web.open(l.url)'))
def cards(s):
    # inline: render [n] chips
    a='        if (m.groups[1] != null) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groups[1]!!.value) }'
    assert a in s
    s=s.replace(a, a+'\n        else if (m.groups[3] != null) withStyle(SpanStyle(color = Coral, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)) { append("\\u2009" + m.groups[3]!!.value + "\\u2009") }',1)
    s=s.replace('val re = Regex("\\*\\*([^*]+)\\*\\*|\\u0060([^\\u0060]+)\\u0060")','val re = Regex("\\*\\*([^*]+)\\*\\*|\\u0060([^\\u0060]+)\\u0060|(\\[\\\\d{1,2}\\\\])")',1)
    s=s.replace('withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groups[1]!!.value) }','withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groups[1]!!.value) }',1)
    # markdown body: extract links
    a='@Composable fun Markdown(text: String, color: Color, family: androidx.compose.ui.text.font.FontFamily) {\n'
    assert a in s
    s=s.replace(a, a+'    val (body293, links293) = remember(text) { Links293.extract(text) }\n    if (links293.isNotEmpty()) { Column { Markdown(body293.ifBlank { " " }, color, family); LinksSection293(links293) }; return }\n',1)
    # typography
    s=s.replace('val base = androidx.compose.ui.text.TextStyle(color = color, fontSize = 16.sp, lineHeight = 25.sp, fontFamily = family)','val base = androidx.compose.ui.text.TextStyle(color = color, fontSize = 16.sp, lineHeight = 25.5.sp, fontFamily = family)',1)
    s=s.replace('Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {\n        while (i < lines.size)','Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {\n        while (i < lines.size)',1)
    return s
rw('Cards.kt', cards)
def chat(s):
    a='else if (m.streaming || !hasMd(m.text)) StreamText(m, p.text, if (serif) SerifF else SansF) else Markdown('
    assert a in s
    return s.replace(a,'else if (m.streaming || (!hasMd(m.text) && !Links293.has(m.text))) StreamText(m, p.text, if (serif) SerifF else SansF) else Markdown(',1)
rw('Chat.kt', chat)
def ag(s):
    a='"Style: write like a professional engineer.'
    assert a in s
    add=('"Formatting: lead with the answer, use short paragraphs and clean headings only when useful, and avoid \\"Label: value\\" bullet dumps (Title:, Creator:, Views:) unless the data is a table. '
         'Links: only give real URLs that a tool actually returned in this conversation (for example the real watch or page URL from search or fetch results); never invent, guess or construct URLs such as search-result URLs, and if the real link is not known, say so plainly. '
         'Put links at the end of the reply in a short Sources list, each as a markdown link with the page or site name; never write raw long URLs inline. '
         'Never recommend piracy, torrent, or download or ripper sites that redistribute copyrighted content.\\n\\n" + ')
    return s.replace(a, add+a,1)
rw('Agent26.kt', ag)
open('app/build.gradle.kts','w').write(re.sub(r'versionName = "[^"]+"','versionName = "2.9.3"',re.sub(r'versionCode = \d+','versionCode = 24',open('app/build.gradle.kts').read())))
rw('Settings.kt', lambda s: s.replace('2.9.2','2.9.3'))
print('ok')
