@file:OptIn(ExperimentalMaterial3Api::class)
package com.mazharansari.lumi

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class TermScheme(val name: String, val bg: Long, val fg: Long, val dim: Long, val user: Long, val path: Long, val accent: Long, val err: Long)
val termSchemes = listOf(
    TermScheme("Axion", 0xFF141413, 0xFFE8E6E3, 0xFF8C8A84, 0xFF8B8DF8, 0xFF7DD3FC, 0xFF6366F1, 0xFFFF8E8E),
    TermScheme("Ubuntu", 0xFF300A24, 0xFFFFFFFF, 0xFFB9A7B4, 0xFF8AE234, 0xFF729FCF, 0xFFE95420, 0xFFEF2929),
    TermScheme("Dracula", 0xFF282A36, 0xFFF8F8F2, 0xFF6272A4, 0xFF50FA7B, 0xFFBD93F9, 0xFFFF79C6, 0xFFFF5555),
    TermScheme("Solarized", 0xFF002B36, 0xFF93A1A1, 0xFF586E75, 0xFF859900, 0xFF268BD2, 0xFFB58900, 0xFFDC322F),
)

class Line(val text: String, val kind: Int = 0) // 0 out, 1 prompt echo, 2 error, 3 dim, 4 accent
class TermTab(val id: Int) {
    val lines = mutableStateListOf(Line("Axion Terminal: a real Android shell as the app user (no root). Type 'help'.", 3))
    var cwd by mutableStateOf("~"); val history = mutableListOf<String>(); var hIdx = 0
}

object Term {
    private var seq = 0
    val tabs = mutableStateListOf(TermTab(++seq)); var cur by mutableIntStateOf(0)
    fun newTab() { tabs.add(TermTab(++seq)); cur = tabs.lastIndex }
    val fs: MutableMap<String, MutableList<String>> = mutableMapOf("~" to mutableListOf("projects/", "notes.txt", ".bashrc"), "~/projects" to mutableListOf("lumi/", "site/", "README.md"), "~/projects/lumi" to mutableListOf("app/", "build.gradle.kts", "settings.gradle.kts"), "~/projects/site" to mutableListOf("index.html", "style.css"))
    val files = mutableMapOf("~/notes.txt" to "Remember: ship 1.5, check the preview page.", "~/.bashrc" to "export PS1='\\u@lumi:\\w\\$ '\nalias ll='ls -la'", "~/projects/README.md" to "# Projects\nlumi  - Android app\nsite  - static website", "~/projects/site/index.html" to "<!doctype html><title>Site</title><h1>Hello</h1>")
    val commands = listOf("help", "ls", "cd", "pwd", "cat", "echo", "clear", "neofetch", "apt", "pkg", "whoami", "date", "uname", "history", "mkdir", "touch", "exit", "agy")
    /** A command another screen asked the terminal to run on open (e.g. Antigravity sign-in). */
    var pendingCmd: String? = null
    fun pref(k: String, d: String) = S.choice["t." + k] ?: d
    fun set(k: String, v: String) { S.choice["t." + k] = v; S.save() }
}


/** A real shell per tab: /system/bin/sh as the app user (no root), working in the app's home folder.
 *  Built-ins: clear, history, exit, help. "termux <cmd>" runs in Termux (bash, its packages) and captures the output. */
class RealShell(val t: TermTab) {
    private var proc: Process? = null
    private var writer: java.io.Writer? = null
    @Volatile var busy = false
    private val home = java.io.File(S.app.filesDir, "home").apply { mkdirs() }
    var linux = false
    fun pretty(p: String) = if (p.startsWith(home.absolutePath)) "~" + p.removePrefix(home.absolutePath) else p
    private fun ensure() {
        if (proc?.isAlive == true) return
        // 2.4: Axion's own Linux (Alpine in PRoot) by default; the Android shell when Linux isn't set up or was chosen.
        linux = Linux.installed && Term.pref("env", "linux") == "linux" && Linux.prootOk()
        val pb = if (linux) ProcessBuilder(Linux.shellArgs(null)).redirectErrorStream(true) else ProcessBuilder("/system/bin/sh").directory(home).redirectErrorStream(true)
        if (linux) Linux.env(pb)
        // Only the Android shell gets Android paths. Inside Alpine, HOME must stay /root and TMPDIR /tmp:
        // overriding them with host paths (which do not exist inside the rootfs) broke anything that writes
        // under ~, including agy's sign-in files under ~/.gemini.
        else { pb.environment()["HOME"] = home.absolutePath; pb.environment()["TERM"] = "dumb"; pb.environment()["TMPDIR"] = S.app.cacheDir.absolutePath }
        val p = pb.start(); proc = p; writer = p.outputStream.bufferedWriter()
        Thread {
            runCatching { p.inputStream.bufferedReader().forEachLine { raw ->
                // Interactive TUIs (opencode auth search etc.) paint with ANSI
                // + carriage returns; this line terminal shows the final text
                // of each line, escape codes stripped, never raw garble.
                val l = raw.substringAfterLast('\r')
                    .replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
                    .replace(Regex("\u001B\\][^\u0007]*\u0007"), "")
                if (l.startsWith(MARK)) { val parts = l.removePrefix(MARK).trim().split(" ", limit = 2)
                    val code = parts.getOrNull(0)?.toIntOrNull() ?: 0; parts.getOrNull(1)?.let { t.cwd = pretty(it) }
                    if (code != 0) t.lines.add(Line("exit " + code, 3)); busy = false }
                else t.lines.add(Line(l, 0))
                if (t.lines.size > 4000) t.lines.removeRange(0, 500)
            } }
            busy = false
        }.apply { isDaemon = true; start() }
    }
    fun run(cmd: String) {
        ensure(); busy = true
        runCatching { writer!!.write(cmd + "; echo \"" + MARK + " " + "$" + "? " + "$" + "(pwd)\"\n"); writer!!.flush() }
            .onFailure { t.lines.add(Line("shell: " + it.message, 2)); busy = false; proc = null }
    }
    /** Interactive command that reads the next typed line itself (agy login asks for a pasted code).
     *  No end-marker echo is queued behind it, or agy would read that echo line as the code. The code the
     *  user types next goes through run(), whose marker then clears busy once agy exits. */
    fun runInteractive(cmd: String) {
        ensure(); busy = true
        runCatching { writer!!.write(cmd + "\n"); writer!!.flush() }
            .onFailure { t.lines.add(Line("shell: " + it.message, 2)); busy = false; proc = null }
    }
    /** Ctrl-C: the embedded shell has no job control, so the shell restarts (the folder is kept). */
    fun restart() { runCatching { proc?.destroyForcibly() }; proc = null; busy = false }
    fun interrupt() { val d = t.cwd; runCatching { proc?.destroyForcibly() }; proc = null; busy = false; t.lines.add(Line("^C (shell restarted)", 3))
        ensure(); if (d != "~") run("cd " + d.replaceFirst("~", home.absolutePath)) }
    fun list(): List<String> = runCatching { val dir = if (t.cwd.startsWith("~")) java.io.File(home.absolutePath + t.cwd.removePrefix("~")) else java.io.File(t.cwd)
        dir.listFiles()?.map { it.name + if (it.isDirectory) "/" else "" } ?: emptyList() }.getOrDefault(emptyList())
    companion object { const val MARK = "__KAIRO_END__" }
}

private val shells = HashMap<Int, RealShell>()
fun shellFor(t: TermTab) = shells.getOrPut(t.id) { RealShell(t) }

/** Runs [cmd] inside Termux in the background and returns its stdout/stderr through a PendingIntent result. */
fun termuxCapture(t: TermTab, cmd: String) {
    val ctx = S.app
    if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, "com.termux.permission.RUN_COMMAND") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        t.lines.add(Line("termux: Axion needs the Termux RUN_COMMAND permission (App info, Permissions, Additional) and allow-external-apps=true in ~/.termux/termux.properties.", 2)); return }
    val action = "com.mazharansari.lumi.TERMUX_RESULT_" + System.nanoTime()
    val rx = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            runCatching { c.unregisterReceiver(this) }
            val b = i.getBundleExtra("result")
            if (b == null) { t.lines.add(Line("termux: no result", 2)); return }
            b.getString("stdout").orEmpty().trimEnd().lines().filter { it.isNotEmpty() }.forEach { t.lines.add(Line(it)) }
            b.getString("stderr").orEmpty().trimEnd().lines().filter { it.isNotEmpty() }.forEach { t.lines.add(Line(it, 2)) }
            val code = b.getInt("exitCode", 0); val err = b.getString("errmsg").orEmpty()
            if (err.isNotBlank()) t.lines.add(Line("termux: " + err, 2)) else if (code != 0) t.lines.add(Line("exit " + code, 3))
        }
    }
    androidx.core.content.ContextCompat.registerReceiver(ctx, rx, android.content.IntentFilter(action), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    val flags = android.app.PendingIntent.FLAG_ONE_SHOT or (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
    val pi = android.app.PendingIntent.getBroadcast(ctx, (System.nanoTime() and 0xFFFF).toInt(), android.content.Intent(action).setPackage(ctx.packageName), flags)
    runCatching {
        ctx.startService(android.content.Intent().setClassName("com.termux", "com.termux.app.RunCommandService").setAction("com.termux.RUN_COMMAND")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash").putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true).putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi))
        t.lines.add(Line("→ sent to Termux, waiting for output…", 3))
    }.onFailure { runCatching { ctx.unregisterReceiver(rx) }; t.lines.add(Line("termux: " + (it.message ?: "Termux is not installed"), 2)) }
}

suspend fun runCmd(t: TermTab, raw: String) {
    val cmd = raw.trim(); val c = cmd.substringBefore(' ')
    fun out(s: String, k: Int = 0) { t.lines.add(Line(s, k)) }
    when {
        // A program is running and reading stdin (TUI search, login code):
        // the typed line goes to it raw — never wrapped, never a marker.
        shellFor(t).busy && cmd.isNotEmpty() && c != "exit" ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shellFor(t).runInteractive(raw) }
        cmd.isEmpty() -> {}
        c == "help" -> { out(if (Linux.installed) "Axion Terminal: Axion Linux (Alpine in PRoot) by default, the Android shell as fallback. No root, no Termux needed." else "Axion Terminal: the Android shell (/system/bin/sh). Set up Axion Linux in Settings, Developer tools for apk, git, node, python.", 4)
            out("  Home is the app's private folder. Standard tools: ls cd cat cp mv rm mkdir grep ps ping (where allowed) …")
            out("  linux / android   switch this terminal between Axion Linux (Alpine, default when set up) and the Android shell")
            out("  termux <cmd>   run in Termux if you have it (optional fallback)")
            out("  agy login --no-browser   sign in to Antigravity: tap the printed Google link, sign in, paste the code here")
            out("  agy models   ·   agy -p \"your task\"   use Antigravity (install it in Settings, Developer tools)")
            out("  clear  history  exit   ·  Ctrl-C restarts the shell (no job control)")
            out("Limits: no root, no full-screen programs (vi, top, the agy TUI needs a real TTY), Android blocks most system paths.", 3) }
        c == "clear" -> t.lines.clear()
        c == "history" -> t.history.forEachIndexed { i, h -> out((i + 1).toString().padStart(4) + "  " + h) }
        c == "exit" -> { val i = Term.tabs.indexOf(t); shells.remove(t.id)?.interrupt(); if (Term.tabs.size > 1) { Term.tabs.removeAt(i); Term.cur = Term.cur.coerceIn(0, Term.tabs.lastIndex) } else t.lines.clear() }
        c == "linux" || c == "android" -> { Term.set("env", c); shells.values.forEach { it.restart() }; shells.clear()
            if (c == "linux" && !Linux.installed) out("Linux is not set up yet. Open Settings, Developer tools, Set up Linux.", 2) else out("Switched to " + (if (c == "linux") "Axion Linux (Alpine)" else "the Android shell") + ".", 4) }
        c == "termux" -> { val rest = cmd.removePrefix("termux").trim(); if (rest.isEmpty()) out("usage: termux <command>", 2) else termuxCapture(t, rest) }
        // agy sign-in reads the pasted code from stdin, so it must not have the end-marker queued behind it.
        // Interactive login/TUI programs read stdin themselves: never queue
        // anything behind them. OpenCode setup lives in the app card
        // (Providers > Agents > OpenCode > Set up), no terminal needed.
        cmd.contains("auth login") || c in listOf("opencode","claude","codex","gemini","qwen","pi","vim","vi","nano","top","htop","less") -> {
            if (cmd.startsWith("opencode")) out("Tip: OpenCode setup is one tap in Providers, Agents, OpenCode, Set up — no terminal login needed.", 3)
            out("Interactive program: type your answer/search and press Enter. Ctrl-C stops it.", 3)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shellFor(t).runInteractive(cmd + "; echo \"" + RealShell.MARK + " " + "$" + "? " + "$" + "(pwd)\"") } }
        cmd.startsWith("agy login") -> { out("Tap the Google link agy prints, sign in with an eligible Google account, then paste the code here and press Enter.", 3)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shellFor(t).runInteractive(cmd) } }
        cmd == "agy" -> { out("The full agy screen needs a real terminal (TTY), which this line terminal is not. Use: agy login --no-browser, agy models, or agy -p \"your task\".", 3)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shellFor(t).runInteractive(cmd) } }
        else -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shellFor(t).run(cmd) }
    }
}

@Composable
fun TerminalPage() {
    val sch = termSchemes.firstOrNull { it.name == Term.pref("scheme", "Axion") } ?: termSchemes[0]
    val bgA = Term.pref("opacity", "1").toFloatOrNull() ?: 1f
    val fsz = Term.pref("size", "13").toFloatOrNull() ?: 13f
    val font = Term.pref("font", "Mono"); val cursor = Term.pref("cursor", "Block")
    val spacing = when (font) { "Mono tight" -> (-0.4).sp; "Mono wide" -> 0.6.sp; else -> 0.sp }
    val fg = Color(sch.fg); val bg = Color(sch.bg)
    val tab = Term.tabs[Term.cur.coerceIn(0, Term.tabs.lastIndex)]
    var input by remember(tab.id) { mutableStateOf(TextFieldValue("")) }
    var ctrl by remember { mutableStateOf(false) }; var settings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val list = rememberLazyListState(); val fr = remember { FocusRequester() }
    val ctx = LocalContext.current
    LaunchedEffect(tab.lines.size, tab.id) { if (tab.lines.isNotEmpty()) list.scrollToItem(tab.lines.size) }
    LaunchedEffect(Unit) { Term.pendingCmd?.let { cmd -> Term.pendingCmd = null
        tab.lines.add(Line("kairo@android:" + tab.cwd + "$ " + cmd, 1)); tab.history.add(cmd); tab.hIdx = tab.history.size
        scope.launch { runCmd(tab, cmd) } } }
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fsz.sp, lineHeight = (fsz * 1.45f).sp, letterSpacing = spacing, color = fg)
    fun submit() { val cmd = input.text; tab.lines.add(Line("kairo@android:" + tab.cwd + "$ " + cmd, 1)); if (cmd.isNotBlank()) { tab.history.add(cmd); tab.hIdx = tab.history.size }
        input = TextFieldValue(""); scope.launch { runCmd(tab, cmd) } }
    fun key(k: String) {
        val t = input.text; val s = input.selection.start
        when (k) {
            "Tab" -> { val w = t.substringAfterLast(' '); val cand = if (!t.contains(' ')) Term.commands.filter { it.startsWith(w) } else shellFor(tab).list().filter { it.startsWith(w) }
                if (cand.size == 1) { val nt = t.dropLast(w.length) + cand[0] + (if (!t.contains(' ')) " " else ""); input = TextFieldValue(nt, TextRange(nt.length)) } else if (cand.size > 1) tab.lines.add(Line(cand.joinToString("   "), 3)) }
            "Ctrl" -> ctrl = !ctrl
            "Esc" -> input = TextFieldValue("")
            "Left" -> input = input.copy(selection = TextRange((s - 1).coerceAtLeast(0)))
            "Right" -> input = input.copy(selection = TextRange((s + 1).coerceAtMost(t.length)))
            "Up" -> if (tab.history.isNotEmpty()) { tab.hIdx = (tab.hIdx - 1).coerceAtLeast(0); val h = tab.history[tab.hIdx]; input = TextFieldValue(h, TextRange(h.length)) }
            "Down" -> { tab.hIdx = (tab.hIdx + 1).coerceAtMost(tab.history.size); val h = tab.history.getOrElse(tab.hIdx) { "" }; input = TextFieldValue(h, TextRange(h.length)) }
            else -> { val nt = t.substring(0, s) + k + t.substring(s); input = TextFieldValue(nt, TextRange(s + k.length)) }
        }
        runCatching { fr.requestFocus() }
    }
    Column(Modifier.fillMaxSize().background(pal.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Back") { S.pop() }
            Column(Modifier.weight(1f)) { Text("Terminal", color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(if (Linux.installed && Term.pref("env", "linux") == "linux") "Axion Linux (Alpine) · type help" else "Android shell · set up Linux in Developer tools", color = pal.muted, fontSize = 12.sp) }
            IconBtn(Ic.Add, "New tab") { Term.newTab() }
            IconBtn(Ic.Tune, "Terminal settings") { settings = true }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Term.tabs.forEachIndexed { i, tt -> val on = i == Term.cur
                Row(Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) pal.card else pal.card2.copy(alpha = 0.5f)).border(0.5.dp, if (on) pal.line else Color.Transparent, RoundedCornerShape(10.dp)).clickable { Term.cur = i }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("bash " + (i + 1), color = if (on) pal.text else pal.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    if (Term.tabs.size > 1) Icon(IcR.X, "Close", tint = pal.muted, modifier = Modifier.padding(start = 6.dp).size(18.dp).clickable { Term.tabs.removeAt(i); Term.cur = Term.cur.coerceIn(0, Term.tabs.lastIndex) }) else Spacer(Modifier.width(8.dp)) } }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(6.dp)).background(bg.copy(alpha = bgA)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { runCatching { fr.requestFocus() } }.padding(12.dp)) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                itemsIndexed(tab.lines) { _, l ->
                    if (l.kind == 1) { val i = l.text.indexOf('$')
                        Row { Text(l.text.substringBefore(':'), style = style.copy(color = Color(sch.user), fontWeight = FontWeight.Bold)); Text(":" + l.text.substring(l.text.indexOf(':') + 1, i), style = style.copy(color = Color(sch.path))); Text(l.text.substring(i), style = style) } }
                    else { // A printed sign-in URL (agy login) is tappable, so the code flow needs no copy-paste of the link.
                        val url = Regex("https://\\S+").find(l.text)?.value?.trimEnd('.', ',', ')', '"', '\'')
                        Text(l.text, style = style.copy(color = when (l.kind) { 2 -> Color(sch.err); 3 -> Color(sch.dim); 4 -> Color(sch.accent); else -> fg }),
                            modifier = if (url != null) Modifier.clickable { openUrl(ctx, url) } else Modifier) }
                }
                item {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("kairo@android", style = style.copy(color = Color(sch.user), fontWeight = FontWeight.Bold)); Text(":" + tab.cwd, style = style.copy(color = Color(sch.path))); Text("$ ", style = style)
                        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                        val blink = rememberInfiniteTransition(label = "c").animateFloat(1f, 0f, infiniteRepeatable(tween(530, easing = { if (it < 0.5f) 0f else 1f }), RepeatMode.Reverse), label = "b")
                        BasicTextField(input, { input = if (ctrl && it.text.length == input.text.length + 1) { ctrl = false; val ch = it.text[it.selection.start - 1].lowercaseChar()
                                when (ch) { 'c' -> { shellFor(tab).interrupt(); tab.lines.add(Line("kairo@android:" + tab.cwd + "$ " + input.text + "^C", 1)); TextFieldValue("") }; 'l' -> { tab.lines.clear(); input }; else -> input } } else it },
                            Modifier.weight(1f).focusRequester(fr).drawWithContent { drawContent()
                                val lr = layout ?: return@drawWithContent; val r = lr.getCursorRect(input.selection.start.coerceAtMost(input.text.length)); val cw = size.height.coerceAtMost(fsz * density * 0.62f)
                                val col = fg.copy(alpha = blink.value * 0.85f)
                                when (cursor) { "Underline" -> drawRect(col, Offset(r.left, r.bottom - 2.dp.toPx()), Size(cw, 2.dp.toPx())); "Bar" -> drawRect(col, Offset(r.left, r.top), Size(2.dp.toPx(), r.height)); else -> drawRect(col.copy(alpha = blink.value * 0.55f), Offset(r.left, r.top), Size(cw, r.height)) } },
                            textStyle = style, cursorBrush = SolidColor(Color.Transparent), onTextLayout = { layout = it }, singleLine = true,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { submit() }))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Esc", "Tab", "Ctrl", "|", "/", "-", "~", "Left", "Up", "Down", "Right").forEach { k ->
                val label = when (k) { "Left" -> "←"; "Right" -> "→"; "Up" -> "↑"; "Down" -> "↓"; else -> k }
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (k == "Ctrl" && ctrl) Coral else pal.card).border(0.5.dp, pal.line, RoundedCornerShape(10.dp)).press { key(k) }.padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = if (k == "Ctrl" && ctrl) Color.White else pal.text, fontSize = 14.sp, fontFamily = FontFamily.Monospace) } }
        }
    }
    if (settings) ModalBottomSheet({ settings = false }, containerColor = glassSheetColor(pal.bg), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Terminal appearance", color = pal.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Colour scheme", color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { termSchemes.forEach { s -> val on = s.name == sch.name
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color(s.bg)).border(if (on) 2.dp else 0.5.dp, if (on) Coral else pal.line, RoundedCornerShape(12.dp)).clickable { Term.set("scheme", s.name) }.padding(8.dp)) {
                    Text("$ ls", color = Color(s.user), fontSize = 11.sp, fontFamily = FontFamily.Monospace); Text("app/", color = Color(s.path), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    Text(s.name, color = Color(s.fg), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) } } }
            Text("Font size · " + fsz.toInt() + " sp", color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp))
            Slider(fsz, { Term.set("size", it.toInt().toString()) }, valueRange = 10f..20f, steps = 9, colors = SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral))
            Text("Font", color = pal.muted, fontSize = 13.sp)
            ChipRow(listOf("Mono", "Mono tight", "Mono wide"), font) { Term.set("font", it) }
            Text("Cursor", color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            ChipRow(listOf("Block", "Underline", "Bar"), cursor) { Term.set("cursor", it) }
            Text("Background opacity · " + (bgA * 100).toInt() + "%", color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Slider(bgA, { Term.set("opacity", it.toString()) }, valueRange = 0.4f..1f, colors = SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral))
        }
    }
}

@Composable
fun ChipRow(opts: List<String>, sel: String, onSel: (String) -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { opts.forEach { o -> val on = o == sel
        Text(o, color = if (on) Color.White else pal.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Coral else pal.card2).clickable { onSel(o) }.padding(horizontal = 14.dp, vertical = 8.dp)) } }
}
