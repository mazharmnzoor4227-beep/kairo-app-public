@file:OptIn(ExperimentalMaterial3Api::class)
package com.mazharansari.lumi

import androidx.compose.ui.zIndex

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.drawToBitmap
import kotlinx.coroutines.launch
import kotlin.math.hypot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Keep the last crash report on device so it can be shown and copied on next launch.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { java.io.File(filesDir, "crash.txt").writeText(e.stackTraceToString().take(12000)) }
            prev?.uncaughtException(t, e)
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)  // edge-to-edge: Compose receives the IME inset and animates it
        S.init(this)
        runCatching { Linux.reconcile() }
        intent?.data.let { if (!OpenRouterAuth.handle(it)) McpOAuth.handle(it) }
        // Own recomposer whose effect context pins MotionDurationScale to 1, so animations play even when the
        // system animator scale is 0 / reduced (Developer options, "Remove animations").
        val clock = androidx.compose.runtime.PausableMonotonicFrameClock(androidx.compose.ui.platform.AndroidUiDispatcher.Main[androidx.compose.runtime.MonotonicFrameClock]!!)
        val ctx = androidx.compose.ui.platform.AndroidUiDispatcher.Main + clock + FixedMotion
        val rec = androidx.compose.runtime.Recomposer(ctx)
        val job = kotlinx.coroutines.CoroutineScope(ctx).launch { rec.runRecomposeAndApplyChanges() }
        lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) { androidx.lifecycle.Lifecycle.Event.ON_START -> clock.resume(); androidx.lifecycle.Lifecycle.Event.ON_STOP -> clock.pause()
                androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> { rec.cancel(); job.cancel() }; else -> {} } })
        setContentView(androidx.compose.ui.platform.ComposeView(this).apply { setParentCompositionContext(rec); setContent { AppRoot() } })
    }
    override fun onStart() { super.onStart(); S.foreground = true; runCatching { Notify29.onAppForeground() } }
    override fun onStop() { super.onStop(); S.foreground = false; runCatching { Notify29.onAppBackground() }; S.save(); S.saveNow() }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); if (!OpenRouterAuth.handle(intent.data)) McpOAuth.handle(intent.data) }
}

/** Circular theme reveal: snapshot the old frame (on demand only), switch theme, then cut a growing hole in the snapshot. */
object Reveal {
    var origin by mutableStateOf(Offset.Zero)
    var tick by mutableIntStateOf(0)
    var pending: (() -> Unit)? = null
    fun run(at: Offset, change: () -> Unit) { origin = at; pending = change; tick++ }
}

@Composable
fun AppRoot() {
    val dark = when (S.theme) { ThemeMode.LIGHT -> false; ThemeMode.DARK -> true; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    val view = LocalView.current; val ctx = androidx.compose.ui.platform.LocalContext.current
    var snap by remember { mutableStateOf<ImageBitmap?>(null) }
    val radius = remember { Animatable(0f) }
    // Perf: crash report is read off the main thread instead of during first composition.
    var crash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { crash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { java.io.File(ctx.filesDir, "crash.txt").takeIf { it.isFile }?.readText() }.getOrNull() } }
    // 2.8.1: one reveal at a time. A new tick cancels the running one; the overlay is always removed (finally),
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
    }
    LumiTheme(if (dark) DarkPal else LightPal) {
        SideEffect {
            val w = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
        Box(Modifier.fillMaxSize().background(pal.bg)) {
            val top = S.stack.lastOrNull()
            AnimatedContent(top, transitionSpec = {
                if (S.navForward) slideInHorizontally(sp3()) { it } togetherWith (slideOutHorizontally(sp3()) { -it / 4 } + fadeOut(tween(250)))
                else (slideInHorizontally(sp3()) { -it / 4 } + fadeIn(tween(250))) togetherWith slideOutHorizontally(sp3()) { it }
            }, contentKey = { it?.toString() ?: "root" }, label = "nav") { s ->
                Box(Modifier.fillMaxSize().background(pal.bg)) { if (s == null) MainTabs() else ScreenFor(s) }
            }
        }
        var introDismissed by remember { mutableStateOf(false) }
        if (!S.flag("onboarded28") && !introDismissed) Box(Modifier.fillMaxSize().zIndex(5f)) { Onboarding28 { introDismissed = true } }
        snap?.let { img ->
            Canvas(Modifier.fillMaxSize()) {
                val hole = Path().apply { addOval(Rect(Reveal.origin, radius.value)) }
                clipPath(hole, ClipOp.Difference) { drawImage(img) }
            }
        }
        crash?.let { report ->
            AlertDialog({ crash = null }, containerColor = pal.card, shape = RoundedCornerShape(24.dp),
                title = { Text("${Brand.NAME} closed unexpectedly", color = pal.text) },
                text = { Text("A crash report was saved on this device. Copy it and send it to the developer so it can be fixed.", color = pal.muted) },
                confirmButton = { TextButton({
                    ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
                    java.io.File(ctx.filesDir, "crash.txt").delete(); crash = null }) { Text("Copy report", color = Coral) } },
                dismissButton = { TextButton({ java.io.File(ctx.filesDir, "crash.txt").delete(); crash = null }) { Text("Dismiss", color = pal.text) } })
        }
    }
    BackHandler(S.stack.isNotEmpty()) { if (S.stack.lastOrNull() is Screen.BotChat) S.tab = 2; S.pop() }
}

@Composable
fun ScreenFor(s: Screen) {
    when (s) {
        Screen.Search -> SearchScreen()
        Screen.AllChats -> AllChatsScreen()
        Screen.Settings -> SettingsScreen()
        is Screen.Page -> SettingsPage(s.key)
        is Screen.BotChat -> BotChatScreen(s.id, s.chatId)
        is Screen.BotEdit -> BotEditScreen(s.id)
        is Screen.ProjectDetail -> ProjectDetailScreen(s.id)
        is Screen.ChatView -> ChatViewScreen(s.chatId)
        is Screen.ArtifactView -> ArtifactScreen(s.id)
    }
}

// ---------------- main tabs + drawer ----------------
@Composable
fun MainTabs() {
    val p = pal; val scope = rememberCoroutineScope(); val dens = LocalDensity.current
    val drawer = remember { Animatable(0f) }
    // critically damped: no overshoot below 0 / above 1 (v1.0 crashed on a negative corner radius here)
    val dSpring = remember { spring<Float>(dampingRatio = 1f, stiffness = 420f) }
    val open: () -> Unit = remember { { scope.launch { drawer.animateTo(1f, dSpring) } } }
    val close: () -> Unit = remember { { scope.launch { drawer.animateTo(0f, dSpring) } } }
    // Perf: drawer progress is read only in layer/draw lambdas; composition sees just this boolean.
    // (Reading drawer.value here recomposed the whole tab content, chat list included, per frame.)
    val drawerOpen by remember { derivedStateOf { drawer.value > 0.001f } }
    BackHandler(drawer.targetValue > 0f) { close() }
    BackHandler(drawer.targetValue == 0f && S.stack.isEmpty() && S.tab != 0) { S.tab = 0 }
    val lists = remember { List(4) { androidx.compose.foundation.lazy.LazyListState() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.bg)) {
        val w = constraints.maxWidth.toFloat(); val dw = w * 0.85f
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val navPad = 62.dp + navBottom
        Box(Modifier.fillMaxSize().graphicsLayer {
            val dv = drawer.value.coerceIn(0f, 1f)
            val s = lerp(1f, 0.94f, dv); scaleX = s; scaleY = s; translationX = dv * w * 0.14f
            shape = RoundedCornerShape((dv * 28f).coerceAtLeast(0f).dp); clip = dv > 0f
        }.background(p.bg)) {
            val navHaze = rememberGlass()
            AnimatedContent(S.tab, Modifier.glassSource(navHaze), transitionSpec = { (fadeIn(tween(220, 60)) + slideInVertically(Motion.fade()) { it / 40 }) togetherWith fadeOut(tween(120)) }, label = "tab") { t ->
                Box(Modifier.fillMaxSize().background(p.bg)) {
                    when (t) {
                        0 -> HomeScreen(navPad, open)
                        1 -> ProjectsTab(lists[1], navPad)
                        2 -> BotsTab(lists[2], navPad)
                        else -> ArtifactsTab(lists[3], navPad)
                    }
                }
            }
            if (!VoiceUi.call) BottomNav(Modifier.align(Alignment.BottomCenter), navHaze)
        }
        if (drawerOpen) {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = (0.5f * drawer.value.coerceIn(0f, 1f)).coerceIn(0f, 1f))) }
                .clickable(remember { MutableInteractionSource() }, null) { close() })
            val dState = rememberDraggableState { d -> scope.launch { drawer.snapTo((drawer.value + d / dw).coerceIn(0f, 1f)) } }
            Box(Modifier.width(with(dens) { dw.toDp() }).fillMaxHeight().graphicsLayer { translationX = -dw * (1f - drawer.value.coerceIn(0f, 1f)) }
                .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)).background(p.bg)
                .draggable(dState, Orientation.Horizontal, onDragStopped = { v -> if (v < -300f || drawer.value < 0.6f) close() else open() })) {
                DrawerContent(close)
            }
        }
    }
}

@Composable
fun BottomNav(modifier: Modifier, haze: dev.chrisbanes.haze.HazeState? = null) {
    val p = pal; val h = haptic()
    val tabs = remember { listOf<Pair<ImageVector, String>>(Ic.ChatBubbleOutline to "Chat", Ic.FolderOpen to "Projects", Ic.SmartToy to "Bots", Ic.FilterNone to "Artifacts") }
    val item = 64.dp; val gap = 8.dp
    // stretchy tab pill: the edge facing the move leads, the other trails
    val target = S.tab
    val prevTab = remember { mutableIntStateOf(target) }
    val movingRight = target >= prevTab.intValue
    SideEffect { prevTab.intValue = target }
    // Pill edges are States read in the layout phase below, so the stretch animation relayouts
    // just the pill instead of recomposing the whole nav bar on every frame.
    val leftState = animateDpAsState((item + gap) * target, if (movingRight) Motion.trail() else Motion.lead(), label = "l")
    val rightState = animateDpAsState((item + gap) * target + item, if (movingRight) Motion.lead() else Motion.trail(), label = "rr")
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { shadowElevation = 12f; shape = RoundedCornerShape(50); clip = true }
            .glass(haze, RoundedCornerShape(50), p.card).padding(6.dp)) {
            Box(Modifier.layout { measurable, _ ->
                val l = leftState.value.roundToPx(); val r = rightState.value.roundToPx()
                val wdt = (r - l).coerceAtLeast((item * 0.5f).roundToPx()); val hgt = 44.dp.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(wdt, hgt))
                layout(placeable.width, placeable.height) { placeable.place(l, 0) }
            }.clip(RoundedCornerShape(50)).background(Coral.copy(alpha = 0.12f)))
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                tabs.forEachIndexed { i, (ic, label) ->
                    val sel = S.tab == i
                    val fg by animateColorAsState(if (sel) Coral else p.muted, tween(200), label = "fg")
                    val pop by animateFloatAsState(if (sel) 1f else 0.92f, Motion.pop(), label = "pop")
                    Box(Modifier.size(item, 44.dp).clip(RoundedCornerShape(50)).clickable(remember { MutableInteractionSource() }, null) {
                        if (S.tab != i) { h(Fx.H.SELECT); S.tab = i }
                    }, contentAlignment = Alignment.Center) { Icon(ic, label, tint = fg, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = pop; scaleY = pop }) }
                }
            }
        }
    }
}

@Composable
fun DrawerContent(close: () -> Unit) {
    val p = pal; var pinnedOpen by remember { mutableStateOf(true) }; var dq by remember { mutableStateOf("") }
    val go = { a: () -> Unit -> close(); a() }
    // Perf: mainChats (filter + sort) and the full-text hit scan ran three times per recompose.
    // Compute the three lists once per query / chat-data change.
    val chatVer = S.chats.size * 1000003L + S.chats.sumOf { it.msgs.size } + S.chats.count { it.pinned } * 131L + (S.chats.maxOfOrNull { it.updated } ?: 0L)
    val (pinned, recents, anyHit) = remember(dq, chatVer) {
        val hit = { c: Chat -> dq.isBlank() || c.title.contains(dq, true) || c.msgs.any { m -> m.text.contains(dq, true) } }
        val all = S.allHistory
        Triple(all.filter { it.pinned && hit(it) }, all.filter { !it.pinned && hit(it) }.take(if (dq.isBlank()) 8 else 60), all.any(hit))
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Brand.NAME, fontFamily = SerifF, fontSize = 26.sp, color = p.text, modifier = Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Coral).press { go { S.incognito = false; S.currentChat = null; S.tab = 0 } }
                .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.EditNote, "New chat", tint = OnCoral, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New chat", color = OnCoral, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)) { SearchField(dq, "Search chats") { dq = it } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (pinned.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable { pinnedOpen = !pinnedOpen }.padding(start = 24.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("PINNED CHATS", color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
                val r by animateFloatAsState(if (pinnedOpen) 0f else -90f, sp3(), label = "r")
                Icon(Ic.KeyboardArrowDown, null, tint = p.muted, modifier = Modifier.size(18.dp).rotate(r))
            }
            AnimatedVisibility(pinnedOpen) {
                Column {
                    pinned.forEach { c -> ChatLine(c, pinIcon = true, close) }
                }
            }
            // History grouped by day, every row labelled (Main chat / bot /
            // project) so it is always clear kaun si chat kya hai.
            val dayMs = 86_400_000L
            val startToday = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
            listOf("Today" to recents.filter { it.updated >= startToday },
                   "Yesterday" to recents.filter { it.updated in (startToday - dayMs) until startToday },
                   "Previous 7 days" to recents.filter { it.updated in (startToday - 7 * dayMs) until (startToday - dayMs) },
                   "Older" to recents.filter { it.updated < startToday - 7 * dayMs })
                .forEach { (label, chats) ->
                    if (chats.isNotEmpty()) {
                        Text(label.uppercase(), color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp))
                        chats.forEach { c -> ChatLine(c, false, close) }
                    }
                }
            if (recents.isEmpty() && pinned.isEmpty() && dq.isBlank())
                Text("No chats yet. Tap New chat to start.", color = p.muted, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            if (dq.isNotBlank() && !anyHit) Text("No chats match “" + dq + "”.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            DrawerRow("View all chats", Ic.ChatBubbleOutline, "All main, bot & project chats") { go { S.push(Screen.AllChats) } }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), thickness = 0.6.dp, color = p.line)
            Text("WORKSPACE", color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp))
            DrawerRow("Providers", Ic.Key, "Gemini, Groq, OpenRouter & API keys") { go { S.push(Screen.Page("providers")) } }
            DrawerRow("Connectors", Ic.Hub, "GitHub, Notion, Google & apps") { go { S.push(Screen.Page("connectors")) } }
            DrawerRow("Skills", Ic.AutoAwesome, "Auto-routed agent skills") { go { S.push(Screen.Page("skills")) } }
            DrawerRow("Memory", Ic.Brain, "What Axion remembers about you") { go { S.push(Screen.Page("memory")) } }
            DrawerRow("Browser", Ic.Globe, "Axion's built-in browser") { go { S.push(Screen.Page("browser")) } }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), thickness = 0.6.dp, color = p.line)
            Text("APPEARANCE", color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp))
            DrawerRow("Customize & Avatars", Ic.Palette, "Themes, colours & visi avatars") { go { S.push(Screen.Page("customize")) } }
            Spacer(16.dp)
        }
        HorizontalDivider(thickness = 0.6.dp, color = p.line)
        Row(Modifier.fillMaxWidth().press { go { S.push(Screen.Page("account")) } }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(38.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(S.fullName.ifBlank { "Your profile" }, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("Profile and name", color = p.muted, fontSize = 12.sp)
            }
            IconBtn(Ic.Palette, "Customize") { go { S.push(Screen.Page("customize")) } }
            IconBtn(Ic.Settings, "Settings") { go { S.push(Screen.Settings) } }
        }
    }
}

@Composable
fun DrawerRow(t: String, icon: ImageVector?, sub: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(14.dp)).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = pal.text, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(t, color = pal.text, fontSize = 16.sp)
            if (sub != null) Text(sub, color = pal.muted, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Ic.KeyboardArrowRight, null, tint = pal.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun ChatLine(c: Chat, pinIcon: Boolean, close: () -> Unit) {
    val p = pal
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(14.dp))
        .press(onLong = { c.pinned = !c.pinned; S.save() }) { close(); c.unread = false; val bot = S.bot(c.botId); if (bot != null) S.push(Screen.BotChat(bot.id, c.id)) else if (c.projectId != null) S.push(Screen.ChatView(c.id)) else { S.incognito = false; S.currentChat = c.id; S.tab = 0 } }
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pinIcon) { Icon(IcR.PushPin, null, tint = p.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(c.title, color = p.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(when {
                c.botId != null -> (S.bot(c.botId)?.name ?: "Bot") + " bot"
                c.projectId != null -> "Project chat"
                else -> "Main chat"
            } + if (c.unread) " · new reply" else "", color = if (c.unread) p.green else p.muted, fontSize = 12.sp, maxLines = 1)
        }
        Text(ago(c.updated), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

// ---------------- home ----------------
@Composable
fun HomeScreen(navPad: androidx.compose.ui.unit.Dp, openDrawer: () -> Unit) {
    val p = pal; val h = haptic(); val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val chat = if (S.incognito) S.incognitoChat else S.chat(S.currentChat)
    // Perf: derived boolean, so message-list churn does not recompose the home screen.
    val active by remember(chat) { derivedStateOf { chat != null && chat.msgs.isNotEmpty() } }
    // ONE progress value drives ghost flight, morph, background, texts and header X (forward and reverse).
    // Perf: prog is read only in layer/draw lambdas below. Reading it in composition recomposed the
    // whole home screen (chat pane + message list included) on every morph frame.
    val prog = remember { Animatable(if (S.incognito) 1f else 0f) }
    LaunchedEffect(S.incognito) { prog.animateTo(if (S.incognito) 1f else 0f, spring(dampingRatio = 0.74f, stiffness = 190f)) }
    val pos = remember { object { var ghost = Offset.Zero; var root = Offset.Zero } }
    var focused by remember { mutableStateOf(false) }
    var homeGazeX by remember { mutableFloatStateOf(0f) }
    var homeGazeY by remember { mutableFloatStateOf(0f) }
    val avSz = HeaderAv.size.dp
    var menu by remember { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    val toggleGhost = { h(Fx.H.SELECT); if (S.incognito) S.incognitoChat.msgs.clear(); S.incognito = !S.incognito }
    BoxWithConstraints(Modifier.fillMaxSize()
        .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(p.bg, if (p.dark) Color.Black else p.bg, prog.value.coerceIn(0f, 1f))) }
        .onGloballyPositioned { pos.root = it.boundsInRoot().topLeft }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                fun updateGaze(pt: Offset) {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    homeGazeX = ((pt.x / w) * 2f - 1f).coerceIn(-1f, 1f)
                    homeGazeY = ((pt.y / h) * 2f - 1f).coerceIn(-1f, 1f)
                }
                updateGaze(down.position)
                while (true) {
                    val ev = awaitPointerEvent()
                    ev.changes.firstOrNull { it.pressed }?.let { updateGaze(it.position) }
                    if (ev.changes.none { it.pressed }) break
                }
            }
        }) {
        val W = constraints.maxWidth.toFloat(); val Hh = constraints.maxHeight.toFloat()
        val dens = LocalDensity.current
        val centerY = (Hh - with(dens) { (navPad + 80.dp).toPx() }) / 2f - with(dens) { 34.dp.toPx() }
        ChatPane(chat, "Ask ${Brand.NAME}", navPad, dashed = S.incognito, topPad = (avSz + 32.dp).coerceAtLeast(108.dp), onFocus = { focused = it },
            newChat = { if (S.incognito) S.incognitoChat else Chat("c" + S.nid(), "New chat", updated = System.currentTimeMillis()).also { S.currentChat = it.id } },
            empty = {
                Column(Modifier.fillMaxSize().padding(top = (avSz + 40.dp).coerceAtLeast(156.dp), start = 20.dp, end = 20.dp)
                    .graphicsLayer { val t = prog.value.coerceIn(0f, 1f); alpha = 1f - t; translationY = t * 30f },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    // Mazhar 2026-12-15: no big orb in the middle. The AI Orb
                    // lives in the header (red-circle spot) and does the home
                    // thinking/working animation there.
                    Text("What should we build today?", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(6.dp)
                    Text("Ask anything, or give me a task.", fontSize = 14.sp, color = p.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Column(Modifier.align(Alignment.Center).padding(top = 132.dp, start = 40.dp, end = 40.dp)
                    .graphicsLayer { val a = ((prog.value.coerceIn(0f, 1f) - 0.45f) / 0.55f).coerceIn(0f, 1f); alpha = a; translationY = (1f - a) * 24f },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Incognito", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(6.dp)
                    Text("Incognito chats stay out of your history and search, and aren't used to personalise ${Brand.NAME}.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(10.dp)
                    Text("Learn more", color = p.muted, fontSize = 13.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        modifier = Modifier.clickable(enabled = S.incognito) { S.push(Screen.Page("privacy")) })
                }
            },
            header = {
                // warm darker band behind status bar + header, lighter content sheet with large rounded top corners below it
                // single app background: the header sits on the same surface as the chat
                val circ = if (p.dark) Color(0xFF2E2D2A) else Color.White
                // No black band/layer behind the header (Mazhar 2026-12-15):
                // menu left, small orb centre alone, buttons right, chat shows through.
                Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                    Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.align(Alignment.Center).padding(top = 6.dp)) { HeaderAvatarInteractive(homeGazeX, homeGazeY) }
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp).layout { measurable, constraints ->
                        val hgt = 60.dp.roundToPx()
                        val placeable = measurable.measure(constraints.copy(minHeight = hgt, maxHeight = hgt))
                        layout(placeable.width, hgt) { placeable.place(0, 0) }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        AnimatedContent(focused && !active, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "lead") { f ->
                            if (f) IconBtn(Ic.ArrowBack, "Close keyboard") { fm.clearFocus() }
                            else Box(Modifier.size(48.dp).clip(CircleShape).drawBehind { drawRect(circ.copy(alpha = 1f - prog.value.coerceIn(0f, 1f))) }.press(onClick = openDrawer), contentAlignment = Alignment.Center) { MenuGlyph(p.text) }
                        }
                        if (active && !S.incognito) {
                            Spacer(Modifier.weight(1f))
                            IconBtn(Ic.EditNote, "New chat") { S.currentChat = null }
                            Box {
                                IconBtn(Ic.MoreVert, "More") { menu = true }
                                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = glassMenuColor(p.card)) {
                                    DropdownMenuItem({ Text("Rename") }, { menu = false; rename = true }, leadingIcon = { Icon(Ic.Edit, null, Modifier.size(21.dp)) })
                                    DropdownMenuItem({ Text(if (chat?.pinned == true) "Unpin" else "Pin") }, { menu = false; chat?.let { it.pinned = !it.pinned }; S.save() }, leadingIcon = { Icon(Ic.PushPin, null, Modifier.size(21.dp)) })
                                    DropdownMenuItem({ Text("Delete", color = p.danger) }, { menu = false; del = true }, leadingIcon = { Icon(Ic.DeleteOutline, null, Modifier.size(21.dp), tint = p.danger) })
                                }
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                            AnimatedVisibility(!focused && !S.incognito, enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
                                Row { IconBtn(Ic.Search, "Search chats", bg = circ, size = 48.dp, iconSize = 21.dp) { S.push(Screen.Search) }; Spacer(Modifier.width(6.dp)) }
                            }
                            // ghost / X button. The ghost itself is drawn by the flying overlay whenever prog > 0,
                            // so there is exactly one ghost on screen at any time (no flicker).
                            Box(Modifier.size(48.dp).clip(CircleShape)
                                .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(circ, p.card2, prog.value.coerceIn(0f, 1f))) }
                                .onGloballyPositioned { pos.ghost = it.boundsInRoot().center }
                                .press(onClick = toggleGhost), contentAlignment = Alignment.Center) {
                                Box(Modifier.graphicsLayer { alpha = if (!S.incognito && (prog.value <= 0.001f || active)) 1f else 0f }) { GhostGlyph(p.text) }
                                Icon(Ic.Close, "Leave incognito", tint = p.text, modifier = Modifier.size(22.dp).graphicsLayer { val t = prog.value.coerceIn(0f, 1f); alpha = ((t - 0.5f) / 0.5f).coerceIn(0f, 1f); rotationZ = (1f - t) * -90f })
                            }
                        }
                    }
                    }
                }
            })
        if (!active) {
            val half = with(dens) { 11.dp.toPx() }
            Box(Modifier.graphicsLayer {
                val pr = prog.value; val t = pr.coerceIn(0f, 1f)
                alpha = if (pr > 0.001f) 1f else 0f
                val sx = pos.ghost.x - pos.root.x; val sy = pos.ghost.y - pos.root.y
                // curved flight: x eases out fast, y eases in -> arc from the header corner down to the centre
                val ex = 1f - (1f - t) * (1f - t); val ey = t * t * (3f - 2f * t)
                val x = sx + (W / 2f - sx) * ex; val y = sy + ((centerY - with(dens) { 64.dp.toPx() }) - sy) * ey // land ABOVE the Incognito title, never over the text
                val sc = 1f + 0.65f * pr
                translationX = x - half; translationY = y - half; scaleX = sc; scaleY = sc
                rotationZ = -28f * kotlin.math.sin(Math.PI.toFloat() * t)
            }) { GhostGlyph(p.text) }
        }
    }
    if (rename && chat != null) TextDialog("Rename chat", chat.title, { rename = false }) { chat.title = it; S.save() }
    if (del && chat != null) ConfirmDialog("Delete chat?", "This chat will be permanently deleted.", "Delete", { del = false }) { S.chats.remove(chat); S.currentChat = null; S.save() }
}

fun Modifier.border1(c: Color) = this.border(1.dp, c, RoundedCornerShape(50))

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val p = pal
    AlertDialog(onDismiss, confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm, color = p.danger) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = p.text) } }, title = { PopupBlurBehind(); Text(title, color = p.text) }, text = { Text(text, color = p.muted) },
        containerColor = p.card, shape = RoundedCornerShape(24.dp))
}

@Composable
fun TextDialog(title: String, init: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val p = pal; var v by remember { mutableStateOf(init) }
    AlertDialog(onDismiss, confirmButton = { TextButton({ if (v.isNotBlank()) onSave(v.trim()); onDismiss() }) { Text("Save", color = Coral) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = p.text) } }, title = { PopupBlurBehind(); Text(title, color = p.text) },
        text = { OutlinedTextField(v, { v = it }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors()) }, containerColor = p.card, shape = RoundedCornerShape(24.dp))
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(focusedBorderColor = Coral, unfocusedBorderColor = pal.line, cursorColor = Coral,
    focusedTextColor = pal.text, unfocusedTextColor = pal.text, focusedContainerColor = pal.card, unfocusedContainerColor = pal.card, focusedLabelColor = pal.muted, unfocusedLabelColor = pal.muted)
