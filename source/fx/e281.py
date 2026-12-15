import os,re
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Onboarding28.kt').read()
i=s.index('/** Full-screen live welcome background'); j=s.index('@Composable\nfun Onboarding28(')
new = r'''/** Full-screen live welcome background (MetalForge frost window, bundled offline). Released when onboarding closes.
 *  2.8.1: served over https://appassets.androidplatform.net like the Yachiyo avatar (not file://), hardware accelerated,
 *  console errors and JS errors logged to Diagnostics, and checked for a running engine. Only when the effect truly
 *  cannot start (no WebGL2, script error, renderer gone) a canvas 2D frost stand-in is shown, never a flat grey. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FrostBackground(modifier: Modifier = Modifier) {
    var fallback by remember { mutableStateOf(false) }
    var wv by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) { onDispose { wv?.apply { stopLoading(); loadUrl("about:blank"); removeAllViews(); destroy() }; wv = null } }
    Box(modifier.fillMaxSize().background(Color(0xFFEDECE8))) {
        key(fallback) { AndroidView(factory = { c -> WebView(c).apply {
            val view = this
            setBackgroundColor(android.graphics.Color.rgb(237, 236, 232))
            setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false; overScrollMode = WebView.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            val assets = c.applicationContext.assets
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            fun fail(why: String) { if (!fallback) { Diag.log("welcome background: falling back to 2D frost: " + why); main.post { fallback = true } } }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                    if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) Diag.log("welcome background console: " + m.message().take(300))
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view0: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    val u = request.url; val scheme = u.scheme?.lowercase()
                    if (scheme != "https" && scheme != "http") return null
                    if (u.host != "appassets.androidplatform.net") return android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Blocked", emptyMap(), "".byteInputStream())
                    val path = u.path ?: return null
                    if (!path.startsWith("/assets/bg/intro/")) return null
                    val name = path.removePrefix("/assets/")
                    return try { android.webkit.WebResourceResponse("text/html", "utf-8", assets.open(name)) }
                    catch (e: Exception) { android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Missing", emptyMap(), "".byteInputStream()) }
                }
                override fun onPageFinished(v: WebView, url: String) {
                    Diag.log("welcome background loaded " + url.substringAfterLast('/') + ", hw=" + v.isHardwareAccelerated)
                    if (fallback) return
                    // Health check at 2.5 s and 6 s: the effect must have a WebGL canvas and a running engine.
                    val check = "(function(){try{var t=document.createElement('canvas');var w2=!!t.getContext('webgl2');var w1=!!t.getContext('webgl');" +
                        "var fw=document.querySelector('frost-window');var cv=fw&&fw.shadowRoot&&fw.shadowRoot.querySelector('canvas');" +
                        "return JSON.stringify({w2:w2,w1:w1,fw:!!fw,engine:!!(fw&&fw.engine),canvas:cv?(cv.width+'x'+cv.height):'none',err:(window.__frostErr||'')})}catch(e){return JSON.stringify({err:String(e)})}})()"
                    for (delay in listOf(2500L, 6000L)) main.postDelayed({
                        if (fallback || !view.isAttachedToWindow) return@postDelayed
                        runCatching { view.evaluateJavascript(check) { r ->
                            val js = runCatching { org.json.JSONObject(org.json.JSONArray("[" + r + "]").getString(0)) }.getOrNull()
                            if (js == null) return@evaluateJavascript
                            val ok = js.optBoolean("engine") && js.optString("canvas") != "none"
                            Diag.log("welcome background check " + delay + "ms: webgl2=" + js.optBoolean("w2") + " webgl1=" + js.optBoolean("w1") + " engine=" + js.optBoolean("engine") + " canvas=" + js.optString("canvas") + (if (js.optString("err").isNotBlank()) " error=" + js.optString("err") else ""))
                            if (!ok && (delay == 6000L || !js.optBoolean("w2") || js.optString("err").isNotBlank()))
                                fail(if (!js.optBoolean("w2")) "WebGL2 is not available in this WebView (the effect needs WebGL2)" else js.optString("err").ifBlank { "the effect did not start" })
                        } }
                    }, delay)
                }
                override fun onReceivedError(v: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                    if (req.isForMainFrame) fail("page failed to load: " + err.description)
                }
                override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { fail("WebView renderer stopped"); return true }
            }
            // Capture JS errors before the effect's scripts run.
            addJavascriptInterface(object { @android.webkit.JavascriptInterface fun err(m: String) { Diag.log("welcome background JS error: " + m.take(300)) } }, "KairoFrostLog")
            loadUrl("https://appassets.androidplatform.net/assets/bg/intro/" + (if (fallback) "frost-fallback.html" else "frost-background.html")); wv = this
        } }, modifier = Modifier.fillMaxSize()) }
    }
}

'''
s=s[:i]+new+s[j:]
# inject error hook: the page is his, unchanged; hook via evaluate on start instead
s=s.replace('''            // Capture JS errors before the effect's scripts run.
            addJavascriptInterface(object { @android.webkit.JavascriptInterface fun err(m: String) { Diag.log("welcome background JS error: " + m.take(300)) } }, "KairoFrostLog")
''','')
open('Onboarding28.kt','w').write(s)
print('ok')
