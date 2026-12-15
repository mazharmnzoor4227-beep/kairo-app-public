package com.mazharansari.lumi

import androidx.compose.foundation.clickable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 2.4: Developer tools run inside Kairo's own Linux (Alpine in PRoot). Termux is not required. */
@Composable
fun DevToolsReal() {
    val p = pal; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    var agyCode by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        Linux.refresh(); Antigravity.refresh(); LinuxTools.refreshAll()
        // Real sign-in state on open (once per process), so the card and model picker agree.
        if (Linux.installed && Antigravity.installedVersion.isNotBlank()) Llm.ensureAntigravity()
        // Small manifest/API checks so an old Antigravity or Sculta shows its update right away,
        // without waiting for Check for updates. The apk tools are checked by that button (apk update).
        if (Linux.installed) { Antigravity.checkLatest(); LinuxTools.checkScultaLatest() }
    }
    Page("Developer tools") {
        Text("Kairo has its own Linux: Alpine Linux running inside the app through PRoot. The Terminal, the agent's shell commands, previews and live links use it. No Termux needed.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        SectionLabel("Agents")
        Group { SRow("Coding agents", Ic.SmartToy, sub = "Claude, Codex, Antigravity, OpenCode, Gemini CLI, Qwen, Pi, Custom ACP") { S.push(Screen.Page("agents")) } }
        SectionLabel("Kairo Linux")
        Group {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Ic.Terminal, "Alpine Linux"); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Alpine Linux", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(if (Linux.installed) "Installed · Alpine " + Linux.releaseVersion + " · " + Linux.abi else if (Linux.prootOk()) "Not set up" else "Not available on this CPU (" + Linux.abi + ")",
                            color = if (Linux.installed) p.green else p.muted, fontSize = 13.sp)
                    }
                    if (!Linux.installed) PillButton(if (Linux.busy) "Setting up…" else "Set up Linux") { if (!Linux.busy) scope.launch { Linux.setup(); LinuxTools.refreshAll() } }
                    else PillButton("Remove", solid = false) { if (!Linux.busy) { Linux.remove(); LinuxTools.state.clear(); LinuxTools.available.clear(); LinuxTools.hasUpdate.clear(); LinuxTools.progress.clear(); LinuxTools.step.clear(); LinuxTools.error.clear(); LinuxTools.test.clear(); Antigravity.refresh() } }
                }
                if (Linux.busy || Linux.step.startsWith("Setup failed")) {
                    if (Linux.busy) LinearProgressIndicator(progress = { Linux.progress }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = p.text, trackColor = p.line)
                    if (Linux.busy) Text("Cancel", color = p.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp).clickable { Linux.cancel() }.padding(vertical = 4.dp))
                    Text(Linux.step, color = if (Linux.step.startsWith("Setup failed")) p.danger else p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                if (Linux.installed) {
                    Text("Tools come from Alpine's latest-stable branch: Install and Update always get today's latest stable version, and each tool shows its installed version.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Open terminal", solid = false) { S.push(Screen.Page("terminal")) }
                    }
                }
            }
        }
        if (Linux.log.isNotEmpty() && (!Linux.installed || Linux.busy)) LogBox(Linux.log)

        SectionLabel("Antigravity CLI")
        Group {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoTile("antigravity", "Google Antigravity", 42.dp); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Google Antigravity (agy)", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(when {
                            !Linux.installed -> "Set up Kairo Linux above first (about 4 MB)"
                            Antigravity.installedVersion.isNotBlank() -> "Installed · agy " + Antigravity.installedVersion + when (Antigravity.signedIn) { true -> " · signed in"; false -> " · not signed in"; else -> "" } +
                                (if (Antigravity.latestVersion.isNotBlank() && !Antigravity.updateAvailable) " · latest" else "")
                            else -> "Not installed" + (if (Antigravity.latestVersion.isNotBlank()) " · latest agy " + Antigravity.latestVersion else "") + " · official Google build for Alpine, about 100 MB download (resumable), about 280 MB on disk"
                        }, color = if (Antigravity.signedIn == true && !Antigravity.updateAvailable) p.green else p.muted, fontSize = 13.sp)
                        if (Antigravity.updateAvailable)
                            Text("Update available · agy " + Antigravity.latestVersion + " (you have " + Antigravity.installedVersion + ")", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (Linux.installed && !Antigravity.busy)
                        PillButton(when {
                            Antigravity.installedVersion.isBlank() -> "Install"
                            Antigravity.updateAvailable -> "Update"
                            Antigravity.latestVersion.isNotBlank() -> "Reinstall"
                            else -> "Update"
                        }, solid = Antigravity.installedVersion.isBlank() || Antigravity.updateAvailable) { scope.launch { Antigravity.install() } }
                }
                if (Antigravity.busy) {
                    LinearProgressIndicator(progress = { Antigravity.progress }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = p.text, trackColor = p.line)
                    Text("Cancel", color = p.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp).clickable { Antigravity.cancel() }.padding(vertical = 4.dp))
                }
                if (Antigravity.step.isNotBlank())
                    Text(Antigravity.step, color = if (Antigravity.step.startsWith("Install failed")) p.danger else p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (Linux.installed && Antigravity.installedVersion.isNotBlank() && !Antigravity.busy) {
                    Spacer(Modifier.height(10.dp))
                    // Clean sign-in flow, no terminal: startLogin() runs agy's own login, the Google
                    // page opens in the browser, and the code is pasted back into this card.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(if (Antigravity.loginBusy) "Opening Google…" else "Sign in with Google") {
                            if (!Antigravity.loginBusy) scope.launch {
                                Antigravity.startLogin()
                                if (Antigravity.loginUrl.isNotBlank()) openUrl(ctx, Antigravity.loginUrl)
                            }
                        }
                        PillButton("Check sign-in", solid = false) { if (!Antigravity.loginBusy) scope.launch { Antigravity.checkSignIn() } }
                    }
                    if (Antigravity.loginStep.isNotBlank())
                        Text(Antigravity.loginStep, color = if (Antigravity.loginDone || Antigravity.signedIn == true) p.green else p.muted,
                            fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                    if (Antigravity.loginUrl.isNotBlank() && !Antigravity.loginDone) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(agyCode, { agyCode = it.trim() }, Modifier.fillMaxWidth(),
                            label = { Text("Paste the code from Google") }, singleLine = true,
                            shape = RoundedCornerShape(16.dp), colors = fieldColors())
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton(if (Antigravity.loginBusy) "Connecting…" else "Connect") {
                                if (agyCode.isNotBlank() && !Antigravity.loginBusy) scope.launch {
                                    Antigravity.submitCode(agyCode)
                                    if (Antigravity.loginDone) agyCode = ""
                                }
                            }
                            Text("Open sign-in page again", color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { openUrl(ctx, Antigravity.loginUrl) }.padding(vertical = 8.dp, horizontal = 6.dp))
                        }
                        Text("Cancel sign-in", color = p.danger, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 6.dp).clickable { Antigravity.cancelLogin(); agyCode = "" }.padding(vertical = 4.dp))
                    }
                    if (Antigravity.signedIn == true)
                        Text("Connected. Antigravity is now in the model picker" +
                            (if (S.model == Llm.AGY_SEL) " and is your current chat model." else "."),
                            color = p.green, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                }
                Text("Sign-in is Google's own: tap Sign in with Google, sign in in the browser, then paste the code back here. Antigravity needs an eligible Google account — if Google says the account is not eligible, Kairo cannot bypass that. Once signed in, app/website/build work automatically runs through Antigravity in Kairo Linux; normal chat uses a small model and Notion/n8n work a heavy model, with automatic fallback if a route fails.",
                    color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
        if (Antigravity.log.isNotEmpty() && (Antigravity.busy || Antigravity.step.startsWith("Install failed"))) LogBox(Antigravity.log)

        if (Linux.installed) {
            SectionLabel("Tools")
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(if (LinuxTools.busy) "Working…" else "Install all") { if (!LinuxTools.busy) scope.launch { LinuxTools.install(linuxTools.filter { !it.optional }.map { it.id }) } }
                PillButton("Check for updates", solid = false) { if (!LinuxTools.busy) scope.launch { LinuxTools.checkUpdates() } }
                PillButton("Update all", solid = false) { if (!LinuxTools.busy) scope.launch { LinuxTools.updateAll() } }
                if (LinuxTools.busy) PillButton("Cancel", solid = false) { LinuxTools.cancel() }
                PillButton("Refresh", solid = false) { scope.launch { LinuxTools.refreshAll() } }
            }
            LinuxTools.updates?.let { Text(it, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
            linuxTools.groupBy { it.group }.forEach { (group, tools) ->
                SectionLabel(group)
                Group {
                    tools.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp), 0.6.dp, p.line)
                        ToolRow(t,
                            onInstall = { if (!LinuxTools.busy) scope.launch { LinuxTools.install(listOf(t.id)) } },
                            onTest = { scope.launch { LinuxTools.testTool(t) } })
                    }
                }
            }
            if (LinuxTools.log.isNotEmpty()) { SectionLabel("Log"); LogBox(LinuxTools.log) }
        }
        SectionLabel("Android apps (APK)")
        Group { Text("APK builds don't run on the phone. Kairo builds Android apps on GitHub Actions: ask in chat, for example \"build my app APK\", after connecting GitHub.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(16.dp)) }
        Text("Linux runs Alpine Linux (various free licences) inside PRoot, which is GPL-2.0 licensed. Sculta (forma) is GPL-3.0 licensed.", color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Spacer(Modifier.height(24.dp))
    }
}

/** Same 42dp tile as LogoTile, for tools with no brand mark in Logos/BrandMarks (OpenSSH, curl, Bash):
 *  neutral surface, hairline border, one clean Keyline icon in black/white. No cartoon, no initials. */
@Composable
private fun IconTile(icon: ImageVector, name: String) {
    val p = pal; val shape = RoundedCornerShape(12.dp)
    Box(Modifier.size(42.dp).clip(shape).background(if (p.dark) Color(0xFF262624) else Color.White).border(0.5.dp, p.line, shape),
        contentAlignment = Alignment.Center) {
        Icon(icon, name, tint = p.text, modifier = Modifier.size(22.dp))
    }
}

/** The tool's own logo beside its name; icon tile only where no brand mark exists. */
@Composable
private fun ToolTile(t: LinuxTool) {
    if (t.slug.isNotBlank() && (Logos[t.slug] != null || BrandMarks.all.containsKey(t.slug))) LogoTile(t.slug, t.name, 42.dp)
    else IconTile(when (t.id) { "ssh" -> Ic.Key; "curl" -> Ic.Download; "bash" -> Ic.Terminal; "sculta" -> Ic.Blocks; else -> Ic.Code }, t.name)
}

/** One tool: logo, name, what it is for, honest status. While installing: percent, progress bar and
 *  the plain-words step (what package, how many of how many) — same clean style as the Antigravity card. */
@Composable
private fun ToolRow(t: LinuxTool, onInstall: () -> Unit, onTest: () -> Unit) {
    val p = pal
    val st = LinuxTools.state[t.id] ?: "Checking…"
    val prog = LinuxTools.progress[t.id]
    val installing = st == "Installing…" || prog != null
    val latest = LinuxTools.available[t.id]
    val update = LinuxTools.hasUpdate[t.id] == true && !installing
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolTile(t); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(t.name + if (t.optional) " · optional" else "", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (t.desc.isNotBlank()) Text(t.desc, color = p.muted, fontSize = 12.sp)
                Text(when {
                    installing -> LinuxTools.step[t.id] ?: "Installing…"
                    st == "Checking…" -> st
                    st == "Not installed" -> st + (if (latest != null) " · latest " + latest else "")
                    else -> "Installed · " + st + when {
                        update -> ""
                        latest != null -> " · latest " + latest
                        else -> ""
                    }
                }, color = when {
                    installing -> p.text
                    st == "Not installed" || st == "Checking…" -> p.muted
                    update -> p.muted
                    else -> p.green
                }, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                if (update && latest != null)
                    Text("Update available · " + latest + " (you have " + st + ")", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
            }
            when {
                installing && prog != null -> Text((prog * 100).toInt().toString() + "%", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                st == "Not installed" -> PillButton("Install", solid = false) { onInstall() }
                update -> PillButton("Update") { onInstall() }
                st != "Checking…" -> Icon(Ic.CheckCircle, "Installed", tint = p.green, modifier = Modifier.size(20.dp))
            }
        }
        if (installing && prog != null)
            LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = p.text, trackColor = p.line)
        if (!installing) LinuxTools.error[t.id]?.let {
            Text(it, color = p.danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, start = 54.dp))
        }
        if (t.id == "sculta" && !installing && st != "Not installed" && st != "Checking…")
            Text("Agent usage: forma eval --strict --out model.glb --render model.png model.forma", color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 6.dp, start = 54.dp))
        if (t.test != null && !installing && st != "Not installed" && st != "Checking…")
            Row(Modifier.padding(top = 8.dp, start = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Test", solid = false) { onTest() }
                LinuxTools.test[t.id]?.let { r -> Text("  " + r, color = if (r.startsWith("Pass")) p.green else if (r.startsWith("Fail")) p.danger else p.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
            }
    }
}

@Composable
private fun LogBox(lines: List<String>) {
    val p = pal; val scroll = rememberScrollState()
    LaunchedEffect(lines.size) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp)).background(p.card2).padding(10.dp)
        .verticalScroll(scroll)) {
        lines.toList().takeLast(200).forEach { Text(it, color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp) }
    }
}
