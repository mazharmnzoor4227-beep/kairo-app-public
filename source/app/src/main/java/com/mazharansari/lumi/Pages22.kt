package com.mazharansari.lumi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

fun copyText(ctx: Context, t: String, toast: String = "Copied") { copySilent(ctx, "text", t); if (android.os.Build.VERSION.SDK_INT < 33) Toasts.show(toast) }
fun openUrl(ctx: Context, u: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
fun runTermux(ctx: Context, cmd: String) {
    val ok = androidx.core.content.ContextCompat.checkSelfPermission(ctx, "com.termux.permission.RUN_COMMAND") == android.content.pm.PackageManager.PERMISSION_GRANTED && runCatching {
        ctx.startService(Intent().setClassName("com.termux", "com.termux.app.RunCommandService").setAction("com.termux.RUN_COMMAND")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash").putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd)).putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)); true }.getOrDefault(false)
    if (!ok) { copyText(ctx, cmd, "Command copied. Paste it in Termux."); ctx.packageManager.getLaunchIntentForPackage("com.termux")?.let { runCatching { ctx.startActivity(it) } } }
}

@Composable
fun LiveLogView(log: LiveLog) {
    val p = pal
    AnimatedVisibility(log.lines.isNotEmpty() || log.busy) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card2).padding(12.dp).animateContentSize()) {
            log.lines.takeLast(40).forEach { (k, t) -> Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                Text(when (k) { "ok", "done" -> "✓"; "err" -> "✕"; "dl" -> "↓"; "info" -> "·"; else -> "›" }, color = when (k) { "ok", "done" -> p.green; "err" -> p.danger; else -> Coral }, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(16.dp))
                Text(t, color = if (k == "err") p.danger else p.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp) } }
            if (log.busy) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(12.dp), color = Coral, strokeWidth = 1.5.dp); Text("  working…", color = p.muted, fontSize = 12.sp) }
        }
    }
}

@Composable
fun SkillsPage() {
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }; val log = remember { LiveLog() }
    var write by remember { mutableStateOf(false) }; var view by remember { mutableStateOf<Skill?>(null) }
    val skillTest = remember { mutableStateMapOf<String, String>() }
    val importPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { log.lines.clear(); log.busy = true; scope.launch { SkillImport.importFile(ctx, u, log); log.busy = false } } }
    var docBusy by remember { mutableStateOf(false) }; var docStep by remember { mutableStateOf("") }
    val drafts = remember { mutableStateListOf<SkillDraft>() }; var docErr by remember { mutableStateOf<String?>(null) }
    val docPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { docBusy = true; docErr = null; drafts.clear(); docStep = "Opening…"
        scope.launch { try { val (doc, imgs) = SkillImport.readDoc(ctx, u) { docStep = it }; drafts.addAll(SkillImport.generate(doc, imgs, SkillImport.displayName(ctx, u)) { docStep = it }); docStep = "Preview" }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { docErr = e.message ?: "Could not create skills" }
            docBusy = false } } }
    LaunchedEffect(Unit) { Skills.load() }
    Page("Skills") {
        Text("Skills teach " + Brand.NAME + " specific tasks. The agent loads a skill when your request matches its description.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).padding(16.dp)) {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), placeholder = { Text("GitHub repo, folder or SKILL.md URL") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(if (log.busy) "Installing" else "Install", Ic.Add, Modifier.weight(1f), primary = true) { if (url.isNotBlank() && !log.busy) { log.lines.clear(); log.busy = true; scope.launch { Skills.install(url, log); log.busy = false; url = "" } } }
                ActionTile("Write", Ic.Edit, Modifier.weight(1f)) { write = true }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Import file", Ic.Description, Modifier.weight(1f)) { if (!log.busy) importPick.launch(arrayOf("*/*")) }
                ActionTile("From document", Ic.Notes, Modifier.weight(1f)) { if (!docBusy) docPick.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "text/markdown")) }
            }
            Text("Import file: SKILL.md, .md, .txt, .zip or JSON. From document: your model drafts skills from a PDF, Word or text file.", color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp))
        }
        LiveLogView(log)
        if (docBusy || docErr != null || drafts.isNotEmpty()) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (docBusy) CircularProgressIndicator(Modifier.size(14.dp), color = Coral, strokeWidth = 1.5.dp)
                Text((if (docBusy) "  " else "") + (docErr ?: if (docBusy) docStep else "Preview: " + drafts.count { it.keep } + " of " + drafts.size + " skill(s) will be saved"), color = if (docErr != null) p.danger else p.text, fontSize = 13.sp)
            }
            drafts.toList().forEach { d ->
                Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card2).padding(10.dp)) {
                    OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = fieldColors())
                    OutlinedTextField(d.desc, { d.desc = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Description (when to use)") }, shape = RoundedCornerShape(12.dp), colors = fieldColors())
                    OutlinedTextField(d.md, { d.md = it }, Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 140.dp, max = 320.dp), label = { Text("SKILL.md") }, shape = RoundedCornerShape(12.dp), colors = fieldColors(), textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp))
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Switch(d.keep, { d.keep = it }, colors = SwitchDefaults.colors(checkedTrackColor = Coral)); Text(if (d.keep) "  Keep" else "  Discard", color = p.muted, fontSize = 13.sp)
                    }
                }
            }
            if (!docBusy && drafts.isNotEmpty()) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Save kept skills") { val k = drafts.filter { it.keep }; k.forEach { SkillImport.keep(it) }; drafts.clear(); Toasts.show("Saved " + k.size + " skill(s)") }
                PillButton("Discard all", solid = false) { drafts.clear() }
            }
            if (docErr != null && !docBusy) PillButton("Close", Modifier.padding(top = 8.dp), solid = false) { docErr = null }
        }
        SectionLabel("Installed")
        if (Skills.list.isEmpty()) Text("No skills yet. Try https://github.com/anthropics/skills", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp))
        else Group { Skills.list.forEachIndexed { i, s -> if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
            Row(Modifier.fillMaxWidth().clickable { view = s }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(s.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium); Text(s.desc, color = p.muted, fontSize = 12.sp, maxLines = 2, lineHeight = 16.sp)
                    // Workstream 8: which bots this skill auto-routed to (tap the row to change).
                    val assigned = SkillRoute.assignedBots(s.name)
                    if (assigned.isNotEmpty()) Row(Modifier.padding(top = 5.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        assigned.forEach { b -> Text(b.name, color = Coral, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.card2).padding(horizontal = 8.dp, vertical = 3.dp)) }
                    } }
                Switch(s.enabled, { Skills.setEnabled(s, it) }, colors = SwitchDefaults.colors(checkedTrackColor = Coral))
            } } }
        Spacer(Modifier.height(24.dp))
    }
    view?.let { s -> Sheet({ view = null }) {
        SheetHeader(s.name, { view = null })
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(s.source.ifBlank { "custom" }, color = p.muted, fontSize = 12.sp)
            // Workstream 8: auto-routed bot assignments, tappable to toggle.
            if (S.bots.isNotEmpty()) {
                Text("Bots using this skill", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    S.bots.forEach { b ->
                        val on = S.choice["bot.skills:" + b.id]?.split(",")?.contains(s.name) == true
                        Text(b.name, color = if (on) Color.White else p.text, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Coral else p.card2)
                                .clickable { SkillRoute.setAssigned(b.id, s.name, !on) }.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
            }
            Text(runCatching { File(s.dir, "SKILL.md").readText() }.getOrDefault("").take(6000), color = p.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp, modifier = Modifier.padding(vertical = 10.dp).heightIn(max = 380.dp).verticalScrollSafe())
            skillTest[s.name]?.let { r -> Text(r, color = if (r.startsWith("Pass")) p.green else p.danger, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 6.dp)) }
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Test") { skillTest[s.name] = Skills.test(s) }
                if (s.source.startsWith("http")) PillButton("Update", solid = false) { view = null; log.lines.clear(); log.busy = true; scope.launch { Skills.install(s.source, log); log.busy = false } }
                PillButton("Delete", solid = false) { Skills.delete(s); view = null; Toasts.show("Deleted " + s.name) }
            }
        }
    } }
    if (write) { var n by remember { mutableStateOf("") }; var d by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
        Sheet({ write = false }) { SheetHeader("New skill", { write = false })
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(n, { n = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
                OutlinedTextField(d, { d = it }, Modifier.fillMaxWidth(), label = { Text("When to use it (description)") }, shape = RoundedCornerShape(14.dp), colors = fieldColors())
                OutlinedTextField(b, { b = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp), label = { Text("Instructions (Markdown)") }, shape = RoundedCornerShape(14.dp), colors = fieldColors())
                PillButton("Save skill", Modifier.fillMaxWidth().padding(bottom = 16.dp)) { if (n.isNotBlank() && d.isNotBlank()) { Skills.custom(n.trim(), d.trim().replace("\n", " "), b); write = false } }
            } } }
}

@Composable fun Modifier.verticalScrollSafe(): Modifier = this.then(Modifier.verticalScroll(rememberScrollState()))

@Composable
fun McpPage() {
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    val log = remember { LiveLog() }
    Page("MCP servers") {
        Text("Add a remote MCP server (Streamable HTTP or SSE), for example your own Oracle Cloud MCP endpoint. If it needs sign-in, its login / authorize page opens. Its tools become real tool calls in chat and bots; you approve each call unless you turn on auto-approve.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).padding(14.dp).animateContentSize()) {
            OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().heightIn(max = 180.dp), placeholder = { Text("https://…/mcp, mcpServers JSON, or GitHub URL") }, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Public servers:", color = p.muted, fontSize = 12.sp)
                listOf("DeepWiki" to "https://mcp.deepwiki.com/mcp", "Context7" to "https://mcp.context7.com/mcp", "Hugging Face" to "https://huggingface.co/mcp").forEach { (n, u) ->
                    Text(n, color = p.text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.card2).clickable { input = u }.padding(horizontal = 10.dp, vertical = 5.dp)) }
            }
            PillButton(if (log.busy) "Connecting…" else "Add and connect", Modifier.padding(top = 10.dp), icon = Ic.Link) {
                if (input.isBlank() || log.busy) return@PillButton
                log.lines.clear(); log.busy = true
                scope.launch { runCatching {
                    val found = Mcp.parse(input, log)
                    for (s in found) {
                        Mcp.servers.add(s); Mcp.save()
                        if (s.stdio.isNotEmpty()) log.add("info", s.name + " is a local stdio server (" + s.stdio + "). Axion can run it inside its own Linux; open the server below and tap Run in Axion Linux.")
                        else Mcp.connect(s, log)
                    }
                    input = ""
                }.onFailure { log.add("err", it.message ?: "Couldn't add") }; log.busy = false }
            }
        }
        LiveLogView(log)
        SectionLabel("Servers")
        if (Mcp.servers.isEmpty()) Text("No servers yet.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp))
        Mcp.servers.toList().forEachIndexed { idx, s -> var open by remember(s.id) { mutableStateOf(false) }
            Group(Modifier.padding(bottom = 10.dp)) {
                Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(s.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(if (s.stdio.isNotEmpty()) "Local stdio server · runs in Axion Linux" else s.url, color = p.muted, fontSize = 12.sp, maxLines = 1)
                        Text(s.status.ifBlank { s.tools.length().toString() + " tools" }, color = if (s.status == "Error") p.danger else p.green, fontSize = 12.sp) }
                    Switch(s.enabled, { s.enabled = it; Mcp.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Coral))
                }
                AnimatedVisibility(open) { Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    if (s.stdio.isNotEmpty()) { val port = 8800 + idx; val cmd = Mcp.bridge(s.stdio, port)
                        Text("Runs in Axion Linux (supergateway turns stdio into Streamable HTTP on localhost):", color = p.muted, fontSize = 12.sp)
                        Text(cmd, color = p.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PillButton("Run in Axion Linux", solid = false) { log.lines.clear(); log.busy = true; scope.launch { val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LinuxMcp.start(s.stdio, port) }; if (r == "ok") { s.stdio = ""; s.url = "http://127.0.0.1:$port/mcp"; s.transport = "http"; Mcp.save(); Mcp.connect(s, log) } else log.add("err", r); log.busy = false } }
                            PillButton("Use localhost") { s.stdio = ""; s.url = "http://127.0.0.1:$port/mcp"; s.transport = "http"; Mcp.save(); log.lines.clear(); log.busy = true; scope.launch { Mcp.connect(s, log); log.busy = false } } }
                    } else {
                        val autoKey = "auto:mcp:" + s.name
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("Auto-approve tool calls", color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f)); Switch(S.flag(autoKey), { S.flags[autoKey] = it; S.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Coral)) }
                        Text((0 until s.tools.length()).joinToString(" · ") { s.tools.getJSONObject(it).getString("name") }.ifBlank { "No tools listed" }, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PillButton("Reconnect", solid = false) { log.lines.clear(); log.busy = true; scope.launch { Mcp.connect(s, log); log.busy = false } }
                            PillButton("Delete", solid = false) { Mcp.drop(s.id); Vault.setSecret("mcp_" + s.id, null); Mcp.servers.remove(s); Mcp.save() } }
                    }
                } }
            }
        }
        Text("Authorize only: a server that needs sign-in opens its own login / authorize page when you connect (the connectors use the same flow). No token or key is pasted here.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Spacer(Modifier.height(24.dp))
    }
}

/** One line per connection type: how it connects. */
@Composable
fun HowItConnectsPage() {
    val p = pal
    val rows = listOf(
        "Model providers" to "Paste an API key in Providers; it's detected, stored encrypted, and extra keys rotate on rate limits.",
        "Connectors" to "Authorize only: tap Connect, log in or sign up on the service's own page and approve access. Its real MCP tools then work in chat and bots. No token or key is pasted.",
        "GitHub" to "Authorize: one-tap through the broker once registered, or the device flow (enter the code on github.com/login/device; needs your OAuth App client ID).",
        "Oracle Cloud" to "No single public authorize connector: Oracle MCP endpoints are per-resource (Integration project, Autonomous Database, Database Tools). Add your endpoint URL under MCP servers and authorize there.",
        "Google / GitHub one-tap" to "Through the Axion broker Worker, only once its OAuth apps and secrets are registered.",
        "MCP servers" to "A remote Streamable HTTP or SSE URL; OAuth browser sign-in when the server asks for it. Stdio servers run inside Axion Linux.",
        "Skills" to "Installed from a GitHub URL or written by you; stored on this device.",
        "Voice" to "Higgs (Boson key), ElevenLabs (API key) or the phone voice, chosen in Settings > Voice.",
        "Preview and live link" to "Static sites use a built-in server on 127.0.0.1:8790; Node projects run their dev server inside Axion Linux. A public link comes from cloudflared in Axion Linux.",
        "APK builds" to "GitHub Actions on your repo builds the APK; the app downloads the artifact and opens the installer.",
    )
    Page("How things connect") { Group { rows.forEachIndexed { i, (t, d) -> if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { Text(t, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium); Text(d, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) } } }
        Spacer(Modifier.height(24.dp)) }
}

/** GitHub one-click: Device Flow card used inside the GitHub connect sheet. */
@Composable
fun GitHubDeviceCard() {
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var cid by remember { mutableStateOf(DeviceFlow.clientId()) }
    Column(Modifier.animateContentSize()) {
        Text("Sign in with GitHub (device code)", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (DeviceFlow.clientId().isBlank()) {
            Text("Needs the Client ID of your own GitHub OAuth App with Device Flow enabled (github.com/settings/developers). It isn't secret.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
            OutlinedTextField(cid, { cid = it.trim() }, Modifier.padding(top = 8.dp).fillMaxWidth(), placeholder = { Text("OAuth App Client ID (Ov23…)") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Save ID") { if (cid.length > 8) { S.choice["ghClientId"] = cid; S.save() } }
                PillButton("Register app", icon = Ic.OpenInNew, solid = false) { openUrl(ctx, "https://github.com/settings/applications/new") }
            }
        } else {
            DeviceFlow.code?.let { c -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(c, color = p.text, fontSize = 26.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                PillButton("Copy", solid = false) { copyText(ctx, c) } } }
            if (DeviceFlow.status.isNotBlank()) Text(DeviceFlow.status, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (DeviceFlow.busy) "Waiting for approval…" else "Get code", icon = Ic.Key) { if (!DeviceFlow.busy) scope.launch { DeviceFlow.start { u -> openUrl(ctx, u) } } }
                if (DeviceFlow.code != null) PillButton("Open GitHub", icon = Ic.OpenInNew, solid = false) { openUrl(ctx, "https://github.com/login/device") }
            }
            Text("Change client ID", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp).clickable { S.choice.remove("ghClientId"); S.save() })
        }
    }
}

/** Live link bar for the Preview page: local URL, public cloudflared link (via Termux), copy/open. */
@Composable
fun LiveLinkBar() {
    val p = pal; val ctx = LocalContext.current
    val scope = rememberCoroutineScope(); var linkBusy by remember { mutableStateOf(false) }
    if (Projects.current == null) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card2).padding(10.dp).animateContentSize()) {
        val pub = Projects.publicUrl
        Text(pub ?: Projects.localUrl, color = p.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pub != null) { PillButton("Copy link", solid = false) { copyText(ctx, pub) }; PillButton("Open", solid = false) { openUrl(ctx, pub) } }
            else PillButton(if (linkBusy) "Starting…" else "Create public link", icon = Ic.Globe) { if (!linkBusy) { linkBusy = true; scope.launch {
                val port = LinuxPreview.devPort ?: Projects.PORT
                val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LinuxPreview.startTunnel(port) }
                if (r.startsWith("https://")) { Projects.publicUrl = r; runCatching { ArtifactAuto.registerLink(r, Projects.current ?: "") } } else Toasts.show(r.take(160)); linkBusy = false } } }
        }
        if (pub == null) Text(if (LinuxPreview.status.isNotBlank()) LinuxPreview.status else "Public link: Axion Linux runs a free cloudflared quick tunnel; the link appears here when it's ready.", color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Per-bot skills (stored as a comma list; absent = all enabled). MCP/connectors are NOT
 *  picked per bot any more: every bot gets every connected connector's tools, so an MCP
 *  on/off chip here would promise a filter that does not exist. */
@Composable
fun BotToolsPicker(botKey: String, sel: SnapshotStateMap<String, Boolean>) {
    val p = pal
    if (Skills.list.isEmpty()) return
    SectionLabel("Skills", Modifier.offset(x = (-20).dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Skills.list.map { "s:" + it.name to it.name }.forEach { (k, n) -> val on = sel[k] ?: true
            Text(n, color = if (on) Color.White else p.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Coral else p.card2).clickable { sel[k] = !on }.padding(horizontal = 12.dp, vertical = 7.dp)) }
    }
}
fun saveBotTools(botId: String, sel: Map<String, Boolean>) {
    S.choice["bot.skills:" + botId] = Skills.list.filter { sel["s:" + it.name] ?: true }.joinToString(",") { it.name }
    S.choice.remove("bot.mcp:" + botId)   // stale per-bot MCP filter: no longer honoured anywhere
}
fun loadBotTools(botId: String?): SnapshotStateMap<String, Boolean> = mutableStateMapOf<String, Boolean>().also { m -> if (botId == null) return@also
    S.choice["bot.skills:" + botId]?.split(",")?.let { on -> Skills.list.forEach { m["s:" + it.name] = it.name in on } } }

@Composable
fun ApkInstallCard() {
    val f = GitAgent.lastApk ?: return; val ctx = LocalContext.current; val p = pal
    Row(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card2).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(f.name, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium); Text((f.length() / 1024).toString() + " KB · from GitHub Actions", color = p.muted, fontSize = 12.sp) }
        PillButton("Install") { if (!ctx.packageManager.canRequestPackageInstalls()) runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))) } else GitAgent.install(ctx, f) }
    }
}


/** The app's main bot: the indigo Hexagon from the MIT bot-avatars set (blinks and darts its eyes on its own). */
const val MAIN_BOT = 4  // the original main bot: the indigo hexagon
val LocalLeadIndent = androidx.compose.runtime.staticCompositionLocalOf { 0.dp }

/** Header-sized main bot with a slow breathing scale; switches to its working face while a reply streams. */
@Composable
fun MainBotHeader() {
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "mb")
    val s by inf.animateFloat(0.96f, 1.04f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "s")
    val busy = S.streaming.values.any { it } || ToolRun.steps.values.any { l -> l.any { it.status == "running" || it.status == "approve" } }
    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        BotAvatar(MAIN_BOT, 48.dp, if (busy) BotState.WORKING else BotState.DEFAULT, mouth = true)
    }
}
fun Modifier.graphicsLayerScale(s: Float) = this.then(Modifier.graphicsLayer { scaleX = s; scaleY = s })

/** All keys of one provider: masked, labelled, set primary, test, remove, add. */
@Composable
fun ProviderKeysSheet(id: String, onDismiss: () -> Unit) {
    var renameLabel by remember { mutableStateOf<String?>(null) }
    val p = pal; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val pr = S.providers.firstOrNull { it.id == id } ?: return
    var tick by remember { mutableStateOf(0) }; var add by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }; var addError by remember { mutableStateOf<String?>(null) }
    renameLabel?.let { key -> TextDialog("Key label", S.choice["keylabel:" + key] ?: "", { renameLabel = null }) { S.choice["keylabel:" + key] = it.trim(); S.save(); renameLabel = null; tick++ } }
    val tests = remember { mutableStateMapOf<String, String>() }
    val keys = remember(tick) { Vault.keys(id) }
    Sheet(onDismiss) {
        SheetHeader(pr.name + " keys", onDismiss)
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (keys.isEmpty()) Text("No keys yet.", color = p.muted, fontSize = 14.sp)
            keys.forEachIndexed { i, k -> val tag = k.takeLast(4)
                Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card2).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(S.choice["keylabel:$id:$tag"] ?: ("Account " + (i + 1)), color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(Vault.mask(k) + (if (i == 0) " · primary" else ""), color = p.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                        tests[k]?.let { Text(it, color = if (it == "Works") p.green else p.danger, fontSize = 12.sp) }
                    }
                    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Test", solid = false) { tests[k] = "Testing…"; scope.launch { tests[k] = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { val b = Llm.base(id) ?: error("?"); val c = Llm.conn(if (id == "anthropic") "$b/models" else "$b/models", k, id, null); if (c.responseCode in 200..299) "Works" else Llm.errText(c).take(60) }.getOrElse { it.message ?: "Failed" } } } }
                        if (i > 0) PillButton("Make primary", solid = false) { Vault.makePrimary(id, k); tick++ }
                        PillButton("Rename", solid = false) { renameLabel = "$id:$tag" }
                        PillButton("Remove", solid = false) { if (i == 0) { val rest = keys.drop(1); Vault.remove(id); rest.firstOrNull()?.let { Vault.put(id, it) }; rest.drop(1).forEach { Vault.addExtra(id, it) } } else Vault.removeExtra(id, k); tick++ }
                    }
                }
            }
            OutlinedTextField(add, { add = it.trim() }, Modifier.padding(top = 8.dp).fillMaxWidth(), placeholder = { Text("Add another " + pr.name + " key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), colors = fieldColors())
            addError?.let { Text(it, color = p.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Verified with the provider before saving, exactly like the first key:
                // a wrong extra key must never enter the rotation.
                PillButton(if (adding) "Checking key…" else "Add key", icon = Ic.Add) {
                    if (add.length > 8 && !adding) { adding = true; addError = null
                        val k = add
                        scope.launch {
                            Llm.verify(id, k).onSuccess { models ->
                                if (keys.isEmpty()) { Vault.put(id, k); if (models.isNotEmpty()) Llm.put(id, models) }
                                else if (!Vault.addExtra(id, k)) addError = "This key is already saved."
                                else Toasts.show(pr.name + ": key " + Vault.keys(id).size + " added. Requests rotate across keys.")
                                if (addError == null) add = ""
                                tick++
                            }.onFailure { addError = it.message ?: "Could not verify this key. It was not saved." }
                            adding = false
                        } } }
                if (pr.keyUrl.isNotEmpty()) PillButton("Get Key", icon = Ic.OpenInNew, solid = false) { openUrl(ctx, pr.keyUrl) }
            }
            Text("Add as many " + pr.name + " keys as you like. Requests rotate across them and move to the next key automatically on rate limits, quota or a rejected key.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}
