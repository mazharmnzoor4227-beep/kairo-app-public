import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
def edit(p, pairs):
    s=open(p).read()
    for a,b in pairs:
        assert a in s, p+' :: '+a[:90]
        s=s.replace(a,b,1)
    open(p,'w').write(s)

edit('Main.kt', [(
'''    LaunchedEffect(Reveal.tick) {
        val act = Reveal.pending ?: return@LaunchedEffect
        Reveal.pending = null
        snap = runCatching { view.drawToBitmap().asImageBitmap() }.getOrNull()
        act(); radius.snapTo(0f)
        val o = Reveal.origin; val w = view.width.toFloat(); val h = view.height.toFloat()
        val maxR = listOf(hypot(o.x, o.y), hypot(w - o.x, o.y), hypot(o.x, h - o.y), hypot(w - o.x, h - o.y)).max()
        if (snap != null) radius.animateTo(maxR, tween(560, easing = FastOutSlowInEasing))
        snap = null
    }''',
'''    // 2.8.1: one reveal at a time. A new tick cancels the running one; the overlay is always removed (finally),
    // and a new snapshot is only taken after the old overlay is gone, so rapid theme taps never stack or stick.
    LaunchedEffect(Reveal.tick) {
        val act = Reveal.pending ?: return@LaunchedEffect
        Reveal.pending = null
        snap = null
        try {
            androidx.compose.runtime.withFrameNanos { }
            snap = runCatching { view.drawToBitmap().asImageBitmap() }.getOrNull()
            act(); radius.snapTo(0f)
            val o = Reveal.origin; val w = view.width.toFloat(); val h = view.height.toFloat()
            val maxR = listOf(hypot(o.x, o.y), hypot(w - o.x, o.y), hypot(o.x, h - o.y), hypot(w - o.x, h - o.y)).max()
            if (snap != null) radius.animateTo(maxR, tween(480, easing = FastOutSlowInEasing))
        } finally { snap = null }
    }''')])

# Glass: works on every Android version (translucent scrim below 12), menus and sheets
edit('Glass.kt', [
 ('fun glassOn(): Boolean = glassCapable && S.flag("glass", true)', 'fun glassOn(): Boolean = S.flag("glass", true)\n/** Menu / popup colour: translucent when Liquid glass is on. */\nfun glassMenuColor(card: Color): Color = if (glassOn()) card.copy(alpha = if (glassCapable) 0.82f else 0.9f) else card\nfun glassSheetColor(bg: Color): Color = if (glassOn()) bg.copy(alpha = 0.86f) else bg'),
 ('''    val surf = if (state == null) base.background(tint)''', '''    val surf = if (state == null || !glassOn()) base.background(tint)
    else if (!glassCapable) base.background(tint.copy(alpha = 0.78f))'''),
])
n=0
for f in os.listdir('.'):
    if not f.endswith('.kt'): continue
    s=open(f).read(); o=s
    s=re.sub(r'(DropdownMenu\([^)]*?containerColor = )(p|pal)\.card\b', r'\1glassMenuColor(\2.card)', s)
    s=re.sub(r'(ModalBottomSheet\([^)]*?containerColor = )(p|pal)\.bg\b', r'\1glassSheetColor(\2.bg)', s)
    if s!=o: open(f,'w').write(s); n+=s.count('glassMenuColor(')+s.count('glassSheetColor(')
print('menus/sheets', n)
