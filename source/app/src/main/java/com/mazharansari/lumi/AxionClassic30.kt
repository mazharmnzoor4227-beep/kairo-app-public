package com.mazharansari.lumi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Classic Axion (first Axion) design, brought back at Mazhar's order
 * 2026-12-15: Providers / Antigravity / Developer tools in the old
 * professional style — clean cards, status badges, account rows with
 * names, step-by-step Google sign-in sheet. Same backend as before;
 * Antigravity gains real multiple accounts (each account's agy
 * credential folder is snapshotted and swapped in when active).
 */

/** Small status badge, classic style. */
@Composable
fun ClassicBadge(text: String, color: Color) =
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }

@Composable
fun ClassicNote(text: String, modifier: Modifier = Modifier) =
    Text(text, color = pal.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = modifier)

@Composable
fun ClassicCard(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(14.dp)))
        .background(pal.card).padding(16.dp), content = content)

/** Multiple Antigravity accounts: agy keeps credentials in
 *  ~/.gemini/antigravity-cli inside Axion Linux. Each account here is a
 *  snapshot of that folder; making an account active swaps its snapshot
 *  in, so agy really runs as that Google account. Names/emails are the
 *  user's own labels, shown on every row like the first Axion. */
object AgyAccounts {
    data class Acc(val id: String, val name: String, val email: String)
    val list = mutableStateListOf<Acc>()
    var activeId by mutableStateOf("")
    var autoSwitch by mutableStateOf(true)
    private var loaded = false
    private val liveDir get() = File(Linux.rootfs, "root/.gemini/antigravity-cli")
    private fun snapDir(id: String) = File(S.app.filesDir, "agy-accounts/" + id)

    fun load() {
        if (loaded) return; loaded = true
        runCatching {
            val a = JSONArray(S.choice["agyAccounts"] ?: "[]")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                list.add(Acc(o.getString("id"), o.optString("name"), o.optString("email"))) }
        }
        activeId = S.choice["agyActive"] ?: ""
        autoSwitch = S.choice["agyAutoSwitch"] != "0"
    }
    private fun save() {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("email", it.email)) }
        S.choice["agyAccounts"] = a.toString(); S.choice["agyActive"] = activeId
        S.choice["agyAutoSwitch"] = if (autoSwitch) "1" else "0"; S.save()
    }
    fun updateAutoSwitch(on: Boolean) { autoSwitch = on; save() }
    private fun copyDir(from: File, to: File) {
        if (!from.isDirectory) return
        to.deleteRecursively(); to.mkdirs()
        from.walkTopDown().forEach { f ->
            val rel = f.relativeTo(from).path; if (rel.isEmpty()) return@forEach
            val d = File(to, rel)
            if (f.isDirectory) d.mkdirs() else { d.parentFile?.mkdirs()
                f.inputStream().use { i -> d.outputStream().use { o -> i.copyTo(o) } } }
        }
    }
    /** Snapshot the currently signed-in credentials under the active account. */
    fun snapshotActive() { if (activeId.isNotBlank()) copyDir(liveDir, snapDir(activeId)) }
    /** Prepare a fresh sign-in: keep the current account safe, clear the slot. */
    suspend fun prepareAdd() = withContext(Dispatchers.IO) { snapshotActive(); liveDir.deleteRecursively() }
    /** After agy confirms sign-in, record it as a named account and make it active. */
    suspend fun record(name: String, email: String): Acc = withContext(Dispatchers.IO) {
        val id = "a" + System.currentTimeMillis().toString(36)
        val acc = Acc(id, name.ifBlank { "Account " + (list.size + 1) }, email.trim())
        copyDir(liveDir, snapDir(id))
        list.add(acc); activeId = id; save(); acc
    }
    suspend fun makeActive(acc: Acc) = withContext(Dispatchers.IO) {
        snapshotActive()
        liveDir.deleteRecursively()
        copyDir(snapDir(acc.id), liveDir)
        activeId = acc.id; save()
        Antigravity.signedIn = null; Antigravity.checkSignIn()
    }
    fun rename(acc: Acc, name: String, email: String) {
        val i = list.indexOfFirst { it.id == acc.id }; if (i < 0) return
        list[i] = acc.copy(name = name.ifBlank { acc.name }, email = email.trim()); save()
    }
    fun remove(acc: Acc) {
        snapDir(acc.id).deleteRecursively(); list.removeAll { it.id == acc.id }
        if (activeId == acc.id) activeId = list.firstOrNull()?.id ?: ""
        save()
    }
    fun active(): Acc? = list.firstOrNull { it.id == activeId }
}

/** Antigravity page, classic style: CLI card, Accounts with names,
 *  Add account (Google sign-in steps), Switching, Where it runs. */
@Composable
fun AntigravityPage() {
    val p = pal; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    var showLogin by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf<AgyAccounts.Acc?>(null) }
    LaunchedEffect(Unit) {
        AgyAccounts.load(); Linux.refresh(); Antigravity.refresh()
        if (Linux.installed && Antigravity.installedVersion.isNotBlank()) Llm.ensureAntigravity()
        if (Linux.installed) Antigravity.checkLatest()
    }
    val cliReady = Linux.installed && Antigravity.installedVersion.isNotBlank()
    Page("Antigravity") {
        ClassicNote("Google's Antigravity agent, signed in with several Google accounts. When one account hits its limit, Axion switches to the next and continues the same task.",
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        ClassicCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoTile("antigravity", "Antigravity", 40.dp); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Antigravity CLI", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(when {
                        Antigravity.busy -> Antigravity.step.ifBlank { "Installing…" }
                        cliReady -> "agy " + Antigravity.installedVersion + " · Ready in Axion Linux" +
                            when (Antigravity.signedIn) { true -> " · signed in"; false -> " · not signed in"; else -> "" }
                        !Linux.installed -> "Set up Axion Linux first (Developer tools, about 4 MB)"
                        else -> "Not installed · about 100 MB download, about 280 MB on disk"
                    }, color = if (Antigravity.signedIn == true) p.green else p.muted, fontSize = 13.sp, lineHeight = 17.sp)
                    if (Antigravity.updateAvailable)
                        Text("Update available · agy " + Antigravity.latestVersion, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (cliReady && !Antigravity.busy) ClassicBadge("Ready", p.green)
            }
            if (Antigravity.busy) {
                LinearProgressIndicator(progress = { Antigravity.progress },
                    Modifier.fillMaxWidth().padding(top = 12.dp), color = p.text, trackColor = p.line)
                if (Antigravity.step.isNotBlank()) ClassicNote(Antigravity.step, Modifier.padding(top = 8.dp))
            }
            if (Linux.installed && !Antigravity.busy) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(when {
                        Antigravity.installedVersion.isBlank() -> "Set up Antigravity"
                        Antigravity.updateAvailable -> "Update"
                        else -> "Reinstall"
                    }) { scope.launch { Antigravity.install() } }
                    if (cliReady) PillButton("Check sign-in", solid = false) { scope.launch { Antigravity.checkSignIn() } }
                }
            }
        }

        SectionLabel("Accounts")
        Group {
            if (AgyAccounts.list.isEmpty())
                Text(if (Antigravity.signedIn == true)
                    "Signed in. Add this account below with its name so it shows here, or add another Google account."
                    else "No account yet. Add one — sign in with Google, paste the one-time code, done.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(16.dp))
            AgyAccounts.list.forEachIndexed { i, a ->
                if (i > 0) Hair()
                Row(Modifier.fillMaxWidth().clickable { manage = a }.padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(p.card2), contentAlignment = Alignment.Center) {
                        Text(a.name.take(1).uppercase(), color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = p.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (a.email.isNotBlank()) Text(a.email, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (a.id == AgyAccounts.activeId) ClassicBadge("Active", p.green)
                }
            }
            if (AgyAccounts.list.isNotEmpty()) Hair()
            SRow("Add Antigravity account", Ic.Add,
                sub = if (cliReady) "Sign in with Google — paste the one-time code" else "Sets up Antigravity first") {
                if (cliReady) showLogin = true
                else if (Linux.installed && !Antigravity.busy) scope.launch { Antigravity.install() }
                else S.push(Screen.Page("devtools"))
            }
        }

        SectionLabel("Switching")
        Group {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-switch", color = p.text, fontSize = 16.sp)
                    Text("On a limit, the next account continues the task.", color = p.muted, fontSize = 13.sp)
                }
                Switch(AgyAccounts.autoSwitch, { AgyAccounts.updateAutoSwitch(it) })
            }
        }
        SectionLabel("Where it runs")
        Group {
            SRow("Builds", Ic.Build, sub = "Every build runs on these accounts. Chat uses your API keys, with Antigravity as a reply route.", chevron = false) {}
            Hair()
            SRow("Developer tools", Ic.Code, sub = "Linux, toolchains and install progress") { S.push(Screen.Page("devtools")) }
        }
        ClassicNote("Sign-in is Google's own: Axion never sees your password. Antigravity needs an eligible Google account — if Google says the account is not eligible, Axion cannot bypass that.",
            Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        Spacer(Modifier.height(16.dp))
    }
    if (showLogin) AgyLoginSheet { showLogin = false }
    manage?.let { a -> AgyManageSheet(a) { manage = null } }
}

/** Classic 3-step Google sign-in sheet. */
@Composable
private fun AgyLoginSheet(onDismiss: () -> Unit) {
    val p = pal; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(false) }
    var recorded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        AgyAccounts.prepareAdd(); started = true
        Antigravity.startLogin()
        if (Antigravity.loginUrl.isNotBlank()) openUrl(ctx, Antigravity.loginUrl)
    }
    Sheet(onDismiss) {
        SheetHeader("Add Antigravity account", onDismiss)
        ClassicNote("Sign in with the Google account you want to add. Axion never sees your password or token — Google gives a one-time code that you paste here.",
            Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        @Composable fun Step(n: Int, title: String, active: Boolean, done: Boolean, content: @Composable ColumnScope.() -> Unit = {}) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (done) p.green else if (active) p.text else p.card2), contentAlignment = Alignment.Center) {
                    if (done) Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    else Text("$n", color = if (active) p.onText else p.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = if (active || done) p.text else p.muted, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    content()
                }
            }
        }
        val urlReady = Antigravity.loginUrl.isNotBlank()
        Step(1, "Open Google sign-in", active = !Antigravity.loginDone, done = Antigravity.loginDone) {
            when {
                Antigravity.loginBusy && !urlReady -> Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = p.text, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp)); ClassicNote("Opening Google sign-in…") }
                urlReady && !Antigravity.loginDone -> Column(Modifier.padding(top = 8.dp)) {
                    PillButton("Open in browser") { openUrl(ctx, Antigravity.loginUrl) } }
                else -> {}
            }
        }
        Step(2, "Paste the code Google shows", active = urlReady && !Antigravity.loginDone, done = Antigravity.loginDone) {
            if (urlReady && !Antigravity.loginDone) Column(Modifier.padding(top = 8.dp)) {
                OutlinedTextField(code, { code = it.trim() }, Modifier.fillMaxWidth(),
                    label = { Text("Paste the code from Google") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors())
                Spacer(Modifier.height(10.dp))
                PillButton(if (Antigravity.loginBusy) "Connecting…" else "Continue") {
                    if (code.isNotBlank() && !Antigravity.loginBusy) scope.launch { Antigravity.submitCode(code) } }
            }
        }
        Step(3, if (Antigravity.loginDone) "Connected" else "Account added", active = false, done = Antigravity.loginDone) {
            if (Antigravity.loginDone && !recorded) Column(Modifier.padding(top = 8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(),
                    label = { Text("Account name (e.g. Mazhar)") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(),
                    label = { Text("Google email (shown on the account row)") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors())
                Spacer(Modifier.height(10.dp))
                PillButton("Save account") { scope.launch {
                    AgyAccounts.record(name, email); recorded = true; onDismiss()
                    Toasts.show("Antigravity account added") } }
            }
        }
        if (Antigravity.loginStep.isNotBlank())
            Text(Antigravity.loginStep, color = if (Antigravity.loginDone) p.green else p.muted,
                fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Cancel", solid = false) { Antigravity.cancelLogin(); onDismiss() }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AgyManageSheet(a: AgyAccounts.Acc, onDismiss: () -> Unit) {
    val p = pal; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(a.name) }
    var email by remember { mutableStateOf(a.email) }
    Sheet(onDismiss) {
        SheetHeader(a.name, onDismiss)
        if (a.email.isNotBlank()) ClassicNote(a.email, Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(8.dp))
        Group {
            if (a.id != AgyAccounts.activeId)
                SRow("Make active", Ic.Check, sub = "Antigravity runs as this account") {
                    scope.launch { AgyAccounts.makeActive(a); onDismiss(); Toasts.show(a.name + " is now the active Antigravity account") } }
            else SRow("Active account", Ic.CheckCircle, sub = "Antigravity is running as this account", chevron = false) {}
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") },
                singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Google email") },
                singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Save") { AgyAccounts.rename(a, name, email); onDismiss() }
                PillButton("Remove account", solid = false) { AgyAccounts.remove(a); onDismiss() }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Connector detail, big-brand style (Claude/ChatGPT connectors):
 *  what it does, permissions, real tools, connect / proper disconnect. */
@Composable
fun ConnectorDetailPage(slug: String) {
    val p = pal
    if (slug == "github") { GithubDetailPage(); return }
    val c = OneClick.list.firstOrNull { it.slug == slug }
    if (c == null) { Page("Connector") { ClassicNote("This connector is no longer available.", Modifier.padding(24.dp)) }; return }
    val srv = OneClick.server(c); val on = OneClick.connected(c)
    var confirmOff by remember { mutableStateOf(false) }
    Page(c.name) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoTile(c.slug, c.name, 64.dp)
            Text(c.name, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Text(c.desc, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, start = 32.dp, end = 32.dp))
            Spacer(Modifier.height(10.dp))
            when {
                on -> ClassicBadge("Connected · Ready · " + (srv?.tools?.length() ?: 0) + " tools", p.green)
                OneClick.installing == c.slug || srv?.status in listOf("Opening sign-in", "Checking sign-in", "Verifying") ->
                    ClassicBadge(if (srv?.status == "Verifying" || srv?.status == "Checking sign-in") "Verifying…" else "Installing…", p.muted)
                OneClick.needsReconnect(c) -> ClassicBadge("Needs reconnect", p.danger)
                else -> ClassicBadge("Not connected", p.muted)
            }
        }
        SectionLabel("What Axion can do with " + c.name)
        ClassicCard {
            ClassicNote(when (c.slug) {
                "notion" -> "Search, read and create Notion pages and databases from chat and bots."
                "vercel" -> "List projects, check deployments and read build logs; deploy work you ask for."
                "cloudflare" -> "Work with Workers, KV, R2 and D1 in your Cloudflare account."
                "supabase" -> "Inspect projects and databases and run SQL you approve."
                "netlify" -> "Check sites, deploys and build logs."
                "canva" -> "Work with your Canva designs and assets."
                "huggingface" -> "Search models, datasets, Spaces and papers."
                "context7" -> "Fetch up-to-date, version-correct library documentation so the agent writes correct code and UI."
                else -> c.desc + " — through " + c.name + "'s official connector."
            })
            if (on && srv != null && srv.tools.length() > 0) {
                Spacer(Modifier.height(10.dp))
                Text("Tools the agent can use", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                for (i in 0 until minOf(srv.tools.length(), 24)) {
                    val t = srv.tools.optJSONObject(i) ?: continue
                    Text("•  " + t.optString("name"), color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
                }
                if (srv.tools.length() > 24) ClassicNote("…and " + (srv.tools.length() - 24) + " more", Modifier.padding(top = 4.dp))
            }
        }
        if (on || OneClick.needsReconnect(c)) {
            var testMsg by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                PillButton("Test connector", solid = false, modifier = Modifier.fillMaxWidth()) {
                    testMsg = "Testing " + c.name + "…"
                    scope.launch {
                        val srv2 = OneClick.server(c)
                        val ok = srv2 != null && runCatching {
                            kotlinx.coroutines.withTimeoutOrNull(15000) { Mcp.connect(srv2, LiveLog(), interactive = false) } == true
                        }.getOrDefault(false)
                        testMsg = if (ok) "✓ " + c.name + " connected hai — agent ke paas " + (srv2?.tools?.length() ?: 0) +
                            " tools hain. Chat mein bolo: \"" + c.name + " mein …\" aur agent khud kaam karega."
                        else "✗ " + c.name + " test fail — sign-in expire ho sakta hai. Disconnect karke dobara Install karo."
                    }
                }
                if (testMsg.isNotBlank()) Text(testMsg, color = if (testMsg.startsWith("✓")) p.green else p.muted,
                    fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
        SectionLabel("Permissions")
        Group {
            SRow("Sign-in", Ic.Key, sub = "OAuth on " + c.name + "'s own page. Axion never sees your password.", chevron = false) {}; Hair()
            SRow("Reads", Ic.Search, sub = "The agent can read what this connector exposes when you ask.", chevron = false) {}; Hair()
            SRow("Writes ask first", Ic.Shield, sub = "Creating, editing or deleting asks your approval before it runs.", chevron = false) {}; Hair()
            SRow("Disconnect anytime", Ic.LinkOff, sub = "Disconnecting revokes Axion's access token for " + c.name + ".", chevron = false) {}
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (!on && (OneClick.installing == c.slug || srv?.status in listOf("Opening sign-in", "Checking sign-in", "Verifying")))
                PillButton(if (srv?.status == "Verifying" || srv?.status == "Checking sign-in") "Verifying…" else "Installing…", solid = false, modifier = Modifier.fillMaxWidth()) {}
            else if (!on) PillButton(if (OneClick.needsReconnect(c)) "Reconnect " + c.name else "Install " + c.name, modifier = Modifier.fillMaxWidth()) { OneClick.connect(c) }
            else if (!confirmOff) PillButton("Disconnect", solid = false, modifier = Modifier.fillMaxWidth()) { confirmOff = true }
            else ClassicCard {
                Text("Disconnect " + c.name + "?", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                ClassicNote("The agent will no longer be able to use " + c.name + " in chat or bots, and Axion's access token will be revoked. Your " + c.name + " account and data are not deleted. You can reconnect anytime.",
                    Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Cancel", solid = false) { confirmOff = false }
                    PillButton("Disconnect") { OneClick.disconnect(c); confirmOff = false }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun GithubDetailPage() {
    val p = pal; val ctx = LocalContext.current; val on = Links.connected("github")
    var confirmOff by remember { mutableStateOf(false) }
    Page("GitHub") {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoTile("github", "GitHub", 64.dp)
            Text("GitHub", color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Text("Repos, issues, pull requests and APK builds", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(10.dp))
            when {
                on -> ClassicBadge("Connected · Ready" + (S.choice["connName:github"]?.let { " as $it" } ?: ""), p.green)
                Broker.pending == "github" -> ClassicBadge("Verifying…", p.muted)
                else -> ClassicBadge("Not connected", p.muted)
            }
        }
        SectionLabel("What Axion can do with GitHub")
        ClassicCard { ClassicNote("Create and read repositories, commit files, open issues and pull requests, and build your Android APKs on GitHub Actions — the agent does the work itself when you ask.") }
        SectionLabel("Permissions")
        Group {
            SRow("Sign-in", Ic.Key, sub = "Authorize on GitHub's own page. Axion never sees your password.", chevron = false) {}; Hair()
            SRow("Writes ask first", Ic.Shield, sub = "Pushes, deletes and visibility changes ask your approval.", chevron = false) {}; Hair()
            SRow("Disconnect anytime", Ic.LinkOff, sub = "Disconnecting removes Axion's GitHub access on this phone.", chevron = false) {}
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (!on && Broker.pending == "github") PillButton("Verifying…", solid = false, modifier = Modifier.fillMaxWidth()) {}
            else if (!on) PillButton("Connect GitHub", modifier = Modifier.fillMaxWidth()) {
                if (S.flag("conn:github")) { S.flags["conn:github"] = false; S.save() }
                Broker.toggle(ctx, "github", "GitHub", "") }
            else if (!confirmOff) PillButton("Disconnect", solid = false, modifier = Modifier.fillMaxWidth()) { confirmOff = true }
            else ClassicCard {
                Text("Disconnect GitHub?", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                ClassicNote("The agent will no longer be able to use GitHub — no repos, commits or APK builds — until you reconnect. Your GitHub account and repositories are not deleted.",
                    Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Cancel", solid = false) { confirmOff = false }
                    PillButton("Disconnect") { Links.disconnect("github"); Toasts.show("GitHub disconnected"); confirmOff = false }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
    Links.sheet?.let { sl -> ConnectSheet(sl, "GitHub") { Links.sheet = null } }
}
