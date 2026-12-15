package com.mazharansari.lumi

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------- favicons (Google favicon service, cached, globe fallback) ----------------
object Fav {
    val cache = mutableStateMapOf<String, ImageBitmap?>()
    suspend fun load(domain: String) {
        if (cache.containsKey(domain)) return
        cache[domain] = null
        val bmp = withContext(Dispatchers.IO) { runCatching {
            val c = java.net.URL("https://www.google.com/s2/favicons?domain=" + domain + "&sz=64").openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 6000
            c.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
        }.getOrNull() }
        cache[domain] = bmp
    }
}

@Composable
fun Favicon(domain: String, size: Dp = 18.dp) {
    LaunchedEffect(domain) { Fav.load(domain) }
    val img = Fav.cache[domain]
    Box(Modifier.size(size + 6.dp).clip(RoundedCornerShape(6.dp)).background(pal.card2), contentAlignment = Alignment.Center) {
        Crossfade(img, label = "fav") { b -> if (b != null) Image(b, null, Modifier.size(size)) else Icon(IcR.Globe, null, tint = pal.muted, modifier = Modifier.size(size * 0.8f)) }
    }
}

// ---------------- Axion Browser (our own browser: home, tabs, customize) ----------------
class WebTab(val id: Int, start: String) {
    var url by mutableStateOf(start); var title by mutableStateOf(""); var progress by mutableIntStateOf(0)
    var canBack by mutableStateOf(false); var canFwd by mutableStateOf(false); var view: WebView? = null
}

/** Every browser setting, saved in S.choice/S.flags (persisted) and applied live. */
object BrowserPrefs {
    val engines = listOf("Axion Search", "Google", "Bing", "Brave", "Mojeek")
    val themes = listOf("Match app", "Dark", "Light", "Midnight", "Ocean", "Sunset", "Forest")
    val homes = listOf("Axion Home", "Blank", "YouTube", "Wikipedia", "GitHub")
    val textSizes = listOf("85%", "100%", "115%", "130%")
    val barPositions = listOf("Top", "Bottom")
    fun engine() = S.ch("bwEngine", engines[0])
    fun theme() = S.ch("bwTheme", themes[0])
    fun home() = S.ch("bwHome", homes[0])
    fun textZoom() = S.ch("bwTextSize", "100%").removeSuffix("%").toIntOrNull() ?: 100
    fun barBottom() = S.ch("bwBarPos", "Top") == "Bottom"
    fun searchUrl(q: String): String {
        val e = java.net.URLEncoder.encode(q, "UTF-8")
        return when (engine()) {
            "Google" -> "https://www.google.com/search?q=" + e
            "Bing" -> "https://www.bing.com/search?q=" + e
            "Brave" -> "https://search.brave.com/search?q=" + e
            "Mojeek" -> "https://www.mojeek.com/search?q=" + e
            else -> "https://html.duckduckgo.com/html/?q=" + e
        }
    }
    fun homeUrl(): String = when (home()) {
        "Blank" -> "about:blank"
        "YouTube" -> "https://www.youtube.com"
        "Wikipedia" -> "https://www.wikipedia.org"
        "GitHub" -> "https://github.com"
        else -> Web.HOME
    }
    /** Browser palette: match the app, or a named theme of its own. */
    @Composable fun pal(): Pal {
        val app = pal
        return when (theme()) {
            "Dark" -> DarkPal.copy(accent = app.accent)
            "Light" -> LightPal.copy(accent = app.accent)
            "Midnight" -> DarkPal.copy(bg = Color(0xFF070B1A), card = Color(0xFF101830), card2 = Color(0xFF1A2447), line = Color(0xFF26325E), bubble = Color(0xFF101830), accent = Color(0xFF7C9CFF))
            "Ocean" -> DarkPal.copy(bg = Color(0xFF04141C), card = Color(0xFF0A2432), card2 = Color(0xFF10344A), line = Color(0xFF1B4A66), bubble = Color(0xFF0A2432), accent = Color(0xFF2DD4BF))
            "Sunset" -> DarkPal.copy(bg = Color(0xFF1A0E0A), card = Color(0xFF2B1810), card2 = Color(0xFF3D2318), line = Color(0xFF5A3524), bubble = Color(0xFF2B1810), accent = Color(0xFFFF8A5C))
            "Forest" -> DarkPal.copy(bg = Color(0xFF07130C), card = Color(0xFF10241A), card2 = Color(0xFF183626), line = Color(0xFF26503A), bubble = Color(0xFF10241A), accent = Color(0xFF4ADE80))
            else -> app
        }
    }
    fun applyTo(view: WebView) {
        view.settings.textZoom = textZoom()
        view.settings.javaScriptEnabled = S.flag("bwJs", true)
        view.settings.loadsImagesAutomatically = S.flag("bwImages", true)
        view.settings.builtInZoomControls = S.flag("bwZoom", true)
        view.settings.setSupportZoom(S.flag("bwZoom", true))
        android.webkit.CookieManager.getInstance().setAcceptCookie(S.flag("bwCookies", true))
    }
    fun applyAll() { Web.tabs.forEach { t -> t.view?.let { applyTo(it); it.reload() } } }
}

object Web {
    private var seq = 0
    val tabs = mutableStateListOf<WebTab>()
    var cur by mutableIntStateOf(0)
    var desktop by mutableStateOf(false)
    const val HOME = "kairo://home"
    fun newTab(url: String = BrowserPrefs.homeUrl()) { tabs.add(WebTab(++seq, url)); cur = tabs.lastIndex }
    fun open(url: String) { newTab(resolve(url)); S.push(Screen.Page("browser")) }
    fun openExternal(ctx: android.content.Context, url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toasts.show("No browser app found for this link") }
    }
    fun close(i: Int) { tabs.getOrNull(i)?.view?.destroy(); tabs.removeAt(i); if (tabs.isEmpty()) newTab(); cur = cur.coerceIn(0, tabs.lastIndex) }
    fun resolve(input: String): String { val t = input.trim()
        return when {
            t.isEmpty() || t == HOME -> HOME
            t.startsWith("http://") || t.startsWith("https://") || t.startsWith("file://") || t == "about:blank" -> t
            !t.contains(' ') && t.contains('.') -> "https://" + t
            else -> BrowserPrefs.searchUrl(t)
        } }
    const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
}

@SuppressLint("SetJavaScriptEnabled")
fun makeWebView(ctx: android.content.Context, tab: WebTab?, desktop: Boolean): WebView = WebView(ctx).apply {
    settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.builtInZoomControls = true; settings.displayZoomControls = false
    settings.useWideViewPort = true; settings.loadWithOverviewMode = true
    // Normal-browser speed (Mazhar: browser bahut slow): full HTTP cache,
    // database, cookies, hardware rendering, offscreen pre-raster.
    settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
    settings.databaseEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    settings.loadsImagesAutomatically = true; settings.blockNetworkImage = false
    runCatching { settings.safeBrowsingEnabled = true }
    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
    runCatching { setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false) }
    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    if (desktop || S.flag("bwDesktop", false)) settings.userAgentString = Web.DESKTOP_UA
    if (tab != null) BrowserPrefs.applyTo(this)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean { val s = request.url.scheme ?: ""; return s != "http" && s != "https" && s != "file" }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { tab?.url = url }
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { tab?.url = url; tab?.canBack = view.canGoBack(); tab?.canFwd = view.canGoForward() }
        override fun onPageFinished(view: WebView, url: String) {
            if (tab != null && S.flag("bwDarkWeb", false)) view.evaluateJavascript(
                "(function(){var s=document.getElementById('kairo-dark');if(!s){s=document.createElement('style');s.id='kairo-dark';s.textContent='html{filter:invert(1) hue-rotate(180deg);background:#111}img,video,canvas{filter:invert(1) hue-rotate(180deg)}';document.documentElement.appendChild(s);}})()", null)
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) { val cur = tab?.progress ?: 0; if (p == 100 || p == 0 || kotlin.math.abs(p - cur) >= 5) tab?.progress = p }
        override fun onReceivedTitle(view: WebView, t: String?) { tab?.title = t ?: "" }
    }
}

@Composable
fun AxionBrowserHome(p: Pal, onGo: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val fm = LocalFocusManager.current
    Column(Modifier.fillMaxSize().background(p.bg).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        LumiMark(64.dp, color = p.accent)
        Text(Brand.NAME + " Browser", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
        Text("Search the web, your way", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 26.dp).fillMaxWidth().height(54.dp).clip(RoundedCornerShape(50)).background(p.card)
            .border(1.dp, p.line, RoundedCornerShape(50)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Search, null, tint = p.muted, modifier = Modifier.size(20.dp))
            BasicTextField(q, { q = it }, Modifier.weight(1f).padding(start = 10.dp), singleLine = true,
                textStyle = TextStyle(color = p.text, fontSize = 16.sp), cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (q.isNotBlank()) { onGo(Web.resolve(q)); fm.clearFocus() } }),
                decorationBox = { inner -> if (q.isEmpty()) Text("Search or type a web address", color = p.muted, fontSize = 16.sp); inner() })
        }
        if (S.flag("bwShortcuts", true)) {
            val sites = listOf("YouTube" to "https://www.youtube.com", "GitHub" to "https://github.com",
                "Wikipedia" to "https://www.wikipedia.org", "Reddit" to "https://www.reddit.com",
                "X" to "https://x.com", "Instagram" to "https://www.instagram.com",
                "ChatGPT" to "https://chatgpt.com", "News" to "https://news.google.com")
            Column(Modifier.padding(top = 30.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                sites.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { (name, url) ->
                            Column(Modifier.width(72.dp).clip(RoundedCornerShape(16.dp)).clickable { onGo(url) }.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Favicon(android.net.Uri.parse(url).host ?: "", 26.dp)
                                Text(name, color = p.text, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(BrowserPrefs.engine() + "  ·  " + BrowserPrefs.theme(), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 18.dp))
    }
}

@Composable
fun BrowserPage() {
    val p = BrowserPrefs.pal(); val ctx = LocalContext.current; val fm = LocalFocusManager.current
    if (Web.tabs.isEmpty()) Web.newTab()
    val tab = Web.tabs[Web.cur.coerceIn(0, Web.tabs.lastIndex)]
    var edit by remember(tab.id) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }; var switcher by remember { mutableStateOf(false) }
    val isHome = tab.url == Web.HOME
    fun go(url: String) { tab.url = url; tab.title = ""; if (url != Web.HOME) tab.view?.loadUrl(url) }
    BackHandler { if (!isHome && tab.view?.canGoBack() == true) tab.view?.goBack() else S.pop() }
    @Composable fun AddressBar() {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Close browser", size = 44.dp, iconSize = 22.dp) { S.pop() }
            Row(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(50)).background(p.card).border(0.5.dp, p.line, RoundedCornerShape(50)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (tab.url.startsWith("https")) IcR.Lock else IcR.Globe, null, tint = p.muted, modifier = Modifier.size(18.dp))
                BasicTextField(edit ?: if (isHome) "" else tab.url.removePrefix("https://").removePrefix("http://").removeSuffix("/"), { edit = it }, Modifier.weight(1f).padding(start = 8.dp),
                    singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { edit?.let { go(Web.resolve(it)) }; edit = null; fm.clearFocus() }),
                    decorationBox = { inner -> if (edit == null && isHome) Text(Brand.NAME + " Browser", color = p.muted, fontSize = 14.sp); inner() })
                if (tab.progress in 1..99 && !isHome) IconBtn(Ic.X, "Stop", size = 44.dp, iconSize = 18.dp) { tab.view?.stopLoading() }
                else if (!isHome) IconBtn(Ic.Refresh, "Reload", size = 44.dp, iconSize = 18.dp) { tab.view?.reload() }
            }
            Box(Modifier.padding(start = 6.dp).size(34.dp).clip(RoundedCornerShape(9.dp)).border(1.4.dp, p.text, RoundedCornerShape(9.dp)).clickable { switcher = true }, contentAlignment = Alignment.Center) {
                Text(Web.tabs.size.toString(), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            Box { IconBtn(Ic.MoreVert, "Menu", size = 44.dp, iconSize = 22.dp) { menu = true }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = glassMenuColor(p.card)) {
                    PopupBlurBehind()
                    DropdownMenuItem({ Text("New tab") }, { menu = false; Web.newTab() }, leadingIcon = { Icon(Ic.Add, null, Modifier.size(21.dp)) })
                    DropdownMenuItem({ Text(Brand.NAME + " Home") }, { menu = false; go(Web.HOME) }, leadingIcon = { Icon(Ic.Home, null, Modifier.size(21.dp)) })
                    DropdownMenuItem({ Text("Customize browser") }, { menu = false; S.push(Screen.Page("browsercustomize")) }, leadingIcon = { Icon(Ic.Palette, null, Modifier.size(21.dp)) })
                    if (!isHome) {
                        DropdownMenuItem({ Text("Open in Chrome") }, { menu = false; Web.openExternal(ctx, tab.url) }, leadingIcon = { Icon(Ic.OpenInNew, null, Modifier.size(21.dp)) })
                        DropdownMenuItem({ Text("Share") }, { menu = false; ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url), null)) }, leadingIcon = { Icon(Ic.Share, null, Modifier.size(21.dp)) })
                        DropdownMenuItem({ Text("Copy link") }, { menu = false; copyText(ctx, tab.url, "Link copied") }, leadingIcon = { Icon(Ic.ContentCopy, null, Modifier.size(21.dp)) })
                    }
                    DropdownMenuItem({ Text("Desktop site") }, { menu = false; Web.desktop = !Web.desktop
                        Web.tabs.forEach { t -> t.view?.settings?.userAgentString = if (Web.desktop) Web.DESKTOP_UA else null; t.view?.reload() } },
                        leadingIcon = { Icon(Ic.Code, null, Modifier.size(21.dp)) }, trailingIcon = { Checkbox(Web.desktop, null, colors = CheckboxDefaults.colors(checkedColor = p.accent)) })
                } }
        }
        val prog by animateFloatAsState(tab.progress / 100f, tween(200), label = "pg")
        Box(Modifier.fillMaxWidth().height(2.dp)) { if (tab.progress in 1..99 && !isHome) Box(Modifier.fillMaxHeight().fillMaxWidth(prog).background(p.accent)) }
    }
    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        if (!BrowserPrefs.barBottom()) AddressBar()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (isHome) AxionBrowserHome(p) { go(it) }
            else key(tab.id) {
                AndroidView({ c -> (tab.view ?: makeWebView(c, tab, Web.desktop).also { tab.view = it }).also {
                    (it.parent as? android.view.ViewGroup)?.removeView(it)
                    if (it.url == null) it.loadUrl(tab.url)
                } }, Modifier.fillMaxSize())
            }
        }
        if (BrowserPrefs.barBottom()) AddressBar()
        if (S.flag("bwBottomBar", true)) Row(Modifier.fillMaxWidth().background(p.bg).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            IconBtn(Ic.ArrowBack, "Back", tint = if (tab.canBack && !isHome) p.text else p.muted.copy(alpha = 0.4f)) { tab.view?.goBack() }
            IconBtn(Ic.ArrowForward, "Forward", tint = if (tab.canFwd && !isHome) p.text else p.muted.copy(alpha = 0.4f)) { tab.view?.goForward() }
            if (S.flag("bwHomeBtn", true)) IconBtn(Ic.Home, Brand.NAME + " Home") { go(Web.HOME) }
            IconBtn(Ic.Refresh, "Reload") { if (!isHome) tab.view?.reload() }
            IconBtn(Ic.Add, "New tab") { Web.newTab() }
            if (S.flag("bwShareBtn", true) && !isHome) IconBtn(Ic.Share, "Share") { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url), null)) }
        }
    }
    if (switcher) @OptIn(ExperimentalMaterial3Api::class) ModalBottomSheet({ switcher = false }, containerColor = glassSheetColor(p.bg), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        PopupBlurBehind()
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tabs", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            PillButton("New tab", icon = Ic.Add, solid = false) { Web.newTab(); switcher = false } }
        LazyColumn(Modifier.padding(vertical = 8.dp).heightIn(max = 460.dp)) {
            items(Web.tabs.toList(), key = { it.id }) { t -> val i = Web.tabs.indexOf(t)
                Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(if (i == Web.cur) p.accent.copy(alpha = 0.12f) else p.card)
                    .clickable { Web.cur = i; switcher = false }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (t.url == Web.HOME) Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { LumiMark(22.dp, color = p.accent) }
                    else Favicon(android.net.Uri.parse(t.url).host ?: "", 16.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.title.ifEmpty { if (t.url == Web.HOME) Brand.NAME + " Browser" else "New tab" }, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (t.url == Web.HOME) "Home" else android.net.Uri.parse(t.url).host ?: t.url, color = p.muted, fontSize = 12.sp, maxLines = 1) }
                    IconBtn(Ic.X, "Close tab", size = 44.dp, iconSize = 18.dp) { Web.close(i) }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Full browser customize: theme, address bar, buttons, home, engine, dark web, text size. */
@Composable
fun BrowserCustomizePage() {
    val p = pal
    var pick by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) }
    Page(Brand.NAME + " Browser") {
        SectionLabel("Look")
        Group {
            SRow("Browser theme", Ic.Palette, value = BrowserPrefs.theme()) { pick = Triple("Browser theme", "bwTheme", BrowserPrefs.themes) }
            Hair(); SRow("Address bar", Ic.Tune, sub = "Where the address bar sits", value = S.ch("bwBarPos", "Top")) { pick = Triple("Address bar", "bwBarPos", BrowserPrefs.barPositions) }
            Hair(); ToggleRow("bwDarkWeb", "Dark mode for websites", "Darken pages that have no dark theme of their own", Ic.DarkMode, false)
            Hair(); SRow("Text size", Ic.TextFields, value = S.ch("bwTextSize", "100%")) { pick = Triple("Text size", "bwTextSize", BrowserPrefs.textSizes) }
        }
        SectionLabel("Home and search")
        Group {
            SRow("Home page", Ic.Home, value = BrowserPrefs.home()) { pick = Triple("Home page", "bwHome", BrowserPrefs.homes) }
            Hair(); SRow("Search engine", Ic.Search, value = BrowserPrefs.engine()) { pick = Triple("Search engine", "bwEngine", BrowserPrefs.engines) }
            Hair(); ToggleRow("bwShortcuts", "Home shortcuts", "Quick site shortcuts on the " + Brand.NAME + " Browser home page", Ic.Globe, true)
        }
        SectionLabel("Buttons")
        Group {
            ToggleRow("bwBottomBar", "Bottom button bar", "Back, forward, home, reload and new tab below the page", Ic.Tune, true)
            Hair(); ToggleRow("bwHomeBtn", "Home button", null, Ic.Home, true)
            Hair(); ToggleRow("bwShareBtn", "Share button", null, Ic.Share, true)
        }
        SectionLabel("Browsing")
        Group {
            ToggleRow("bwDesktop", "Desktop site by default", "Ask websites for their desktop layout", Ic.Code, false)
            Hair(); ToggleRow("bwJs", "JavaScript", "Needed by most websites", Ic.Code, true)
            Hair(); ToggleRow("bwImages", "Load images", null, Ic.Image, true)
            Hair(); ToggleRow("bwZoom", "Pinch to zoom", null, Ic.Search, true)
            Hair(); ToggleRow("bwCookies", "Cookies", "Let sites remember sign-ins", Ic.Shield, true)
        }
        Spacer(16.dp)
        Group { SRow("Open " + Brand.NAME + " Browser", Ic.Globe) { S.push(Screen.Page("browser")) } }
    }
    pick?.let { (title, key, opts) ->
        ChoiceSheet(title, key, opts, opts.first()) { pick = null; BrowserPrefs.applyAll() }
    }
}

// ---------------- preview page (bundled sample site in a WebView with width toggles) ----------------
object PreviewState { var url by mutableStateOf("file:///android_asset/preview/index.html"); var title by mutableStateOf("Preview") }

/** User agent per preview mode: Desktop gets a real desktop UA, Tablet a tablet UA (no "Mobile"
 *  token), Phone the WebView default mobile UA. */
private fun previewUa(mode: String): String? = when (mode) {
    "Desktop" -> Web.DESKTOP_UA
    "Tablet" -> "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    else -> null
}

/** Forces the page layout viewport to [target] CSS px, scaled by [scale] so it exactly fills the
 *  frame width. width and initial-scale agree (frameWidth / scale == target), so nothing is
 *  cropped and nothing is double-shrunk; pinch zoom-in stays available up to 5x. */
private fun previewViewportJs(target: Int, scale: Float): String =
    "(function(){var c='width=" + target + ", initial-scale=" + scale + ", minimum-scale=" + scale +
    ", maximum-scale=5.0, user-scalable=yes';" +
    "var m=document.querySelector('meta[name=\"viewport\"]');" +
    "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}" +
    "if(m.getAttribute('content')!==c)m.setAttribute('content',c);})();"

/**
 * Preview WebView. The mode is a real viewport-width simulation inside a normal-sized WebView —
 * never a huge (1280dp x ~2100dp) frame shrunk with graphicsLayer: AndroidView surfaces do not
 * scale/clip reliably that way (half the page vanished, half the screen stayed empty, and the
 * oversized view swallowed taps meant for the mode switch), and loadWithOverviewMode shrank the
 * page a second time on top. Here the frame is always exactly the available size and the page
 * itself lays out at 390 / 820 / 1280 CSS px, re-applied after every page load.
 */
@SuppressLint("SetJavaScriptEnabled")
private fun makePreviewWebView(ctx: android.content.Context, ua: String?, viewport: () -> Pair<Int, Float>): WebView =
    makeWebView(ctx, null, false).apply {
        settings.userAgentString = ua
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false   // the viewport meta above owns the scale; overview would shrink twice
        settings.setSupportZoom(true); settings.builtInZoomControls = true; settings.displayZoomControls = false
        settings.textZoom = 100
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val sc = request.url.scheme ?: ""; return sc != "http" && sc != "https" && sc != "file"
            }
            override fun onPageFinished(view: WebView, url: String) {
                val (t, sc) = viewport(); view.evaluateJavascript(previewViewportJs(t, sc), null)
            }
        }
    }

@Composable
fun PreviewPage() {
    val p = pal; val conf = LocalConfiguration.current
    val mode = "Phone" // mobile-only preview (Mazhar 2026-12-14): no Tablet/PC modes
    var wv by remember { mutableStateOf<WebView?>(null) }
    var appliedMode by remember { mutableStateOf<String?>(null) }
    val full = ArtifactView25.fullScreen
    val target = when (mode) { "Tablet" -> 820; "Desktop" -> 1280; else -> 390 }
    // Frame is never wider than the screen: on a phone every mode fills the full width and the
    // viewport scale (frameW / target) does the fitting; on a wide screen Phone stays 390dp wide.
    val avail = (conf.screenWidthDp - 24f).coerceAtLeast(280f)
    val frameW = minOf(avail, target.toFloat())
    val scale = frameW / target
    val modeNow by rememberUpdatedState(mode)
    val viewportNow by rememberUpdatedState(target to scale)
    DisposableEffect(Unit) { onDispose { ArtifactView25.fullScreen = false } }
    BackHandler(full) { S.pop() }
    // Mode switch always works: the switch row sits above a normal-sized frame (nothing oversized
    // can cover it), and switching re-applies UA + viewport and reloads so the page really
    // re-lays-out at the new width. The first composition only records the mode (no double load).
    LaunchedEffect(mode) {
        val view = wv ?: return@LaunchedEffect
        if (appliedMode == null || appliedMode == mode) { appliedMode = mode; return@LaunchedEffect }
        appliedMode = mode
        view.settings.userAgentString = previewUa(mode)
        view.evaluateJavascript(previewViewportJs(target, scale), null)
        view.reload()
    }
    if (full) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView({ c -> makePreviewWebView(c, previewUa(modeNow)) { viewportNow }
                .also { wv = it; appliedMode = modeNow; it.loadUrl(PreviewState.url) } }, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconBtn(Ic.Refresh, "Reload", tint = Color.White, bg = Color.Black.copy(alpha = 0.45f)) { wv?.reload() }
                IconBtn(Ic.Close, "Close preview", tint = Color.White, bg = Color.Black.copy(alpha = 0.45f)) { S.pop() }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { LiveLinkBar() }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Back") { S.pop() }
            Column(Modifier.weight(1f)) { Text(PreviewState.title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Mobile preview · " + target + " px", color = p.muted, fontSize = 12.sp) }
            IconBtn(Ic.Refresh, "Reload") { wv?.reload() }
            IconBtn(Ic.OpenInNew, "Open in browser") { Web.open(PreviewState.url) }
        }
        LiveLinkBar()
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.width(frameW.dp).fillMaxHeight()
                .clip(RoundedCornerShape(18.dp)).border(1.dp, p.line, RoundedCornerShape(18.dp))) {
                AndroidView({ c -> makePreviewWebView(c, previewUa(modeNow)) { viewportNow }
                    .also { wv = it; appliedMode = modeNow; it.loadUrl(PreviewState.url) } }, Modifier.fillMaxSize())
            }
        }
    }
}
