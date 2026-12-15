package com.mazharansari.lumi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-chat GitHub card. The agent shows it through the github_connect_card tool (Git22.kt) when the
 * user asks for an APK build or GitHub work: not connected -> one Connect button that goes straight
 * to GitHub's authorize page (broker OAuth when the broker is configured, otherwise Device Flow
 * when a client ID is available, otherwise the connect sheet with the honest options). While the
 * broker has no GitHub credentials at all, the card shows the one-time owner setup instead: the
 * owner taps through GitHub's manifest flow once and the broker stores the GitHub App credentials
 * itself (no client ID/secret copying; see backend/README.md). Connected -> the verified account,
 * recent repos and the latest Actions run; in GitHub App mode it also checks the app is installed
 * on the user's repositories, because the user token reaches nothing until it is.
 *
 * Chat hook (one line in Chat.kt AiMsg, next to ApkInstallCard):
 *     if (isLast && !m.streaming) GitHubConnectCard()
 */
object GitHubCard {
    var show by mutableStateOf(false)
    var repo by mutableStateOf("")
    var reason by mutableStateOf("")
}

private class GhStatus(val login: String, val workflowOk: Boolean?, val repos: List<String>, val run: String?)

private fun ghGet(path: String, token: String): Pair<JSONObject, String?> {
    val c = URL("https://api.github.com" + path).openConnection() as HttpURLConnection
    c.connectTimeout = 15000; c.readTimeout = 20000
    c.setRequestProperty("Authorization", "Bearer $token")
    c.setRequestProperty("Accept", "application/vnd.github+json")
    c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
    if (c.responseCode !in 200..299) error("GitHub HTTP " + c.responseCode)
    val scopes = c.getHeaderField("X-OAuth-Scopes")
    val txt = c.inputStream.bufferedReader().readText()
    return (if (txt.trimStart().startsWith("[")) JSONObject().put("list", org.json.JSONArray(txt)) else JSONObject(txt)) to scopes
}

private suspend fun ghStatus(repo: String): GhStatus? = withContext(Dispatchers.IO) {
    val first = GitAgent.token() ?: return@withContext null
    // Broker tokens expire after 8 hours; refresh once through the broker before giving up.
    ghStatusWith(first, repo) ?: GitAgent.refreshViaBroker(first)?.takeIf { it != first }?.let { ghStatusWith(it, repo) }
}

private fun ghStatusWith(token: String, repo: String): GhStatus? =
    runCatching {
        val (me, scopes) = ghGet("/user", token)
        val login = me.getString("login")
        val workflowOk = scopes?.takeIf { it.isNotBlank() }?.let { sc -> "workflow" in sc.split(",").map { it.trim() } }
        val repos = runCatching {
            val a = ghGet("/user/repos?sort=updated&per_page=3", token).first.getJSONArray("list")
            (0 until a.length()).map { a.getJSONObject(it).getString("full_name") }
        }.getOrDefault(emptyList())
        val run = repo.trim().takeIf { it.isNotBlank() }?.let { r ->
            val full = if (r.contains("/")) r else login + "/" + r
            runCatching {
                val runs = ghGet("/repos/" + full + "/actions/runs?per_page=1", token).first.optJSONArray("workflow_runs")
                if (runs == null || runs.length() == 0) "No Actions runs yet in " + full
                else runs.getJSONObject(0).let { o -> "Latest build in " + full + ": " + o.optString("status") + (o.optString("conclusion").takeIf { it.isNotBlank() && it != "null" }?.let { " / " + it } ?: "") }
            }.getOrNull()
        }
        GhStatus(login, workflowOk, repos, run)
    }.getOrNull()

@Composable
fun GitHubConnectCard() {
    if (!GitHubCard.show) return
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val token = GitAgent.token()
    val flagOn = S.flag("conn:github") // read so broker/device connects recompose this card
    val connected = token != null && Links.state["github"] != "bad"
    var sheet by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var oneTap by remember { mutableStateOf<Boolean?>(null) }
    var status by remember { mutableStateOf<GhStatus?>(null) }
    var broker by remember { mutableStateOf<GitHubSetup.Info?>(null) }
    var installed by remember { mutableStateOf<Boolean?>(null) }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(connected, flagOn, tick) {
        broker = GitHubSetup.brokerInfo()
        if (connected) {
            // Status first: it refreshes an expired 8-hour broker token, so verify below does not
            // mark a merely-expired connection "bad" (which would also cancel this effect).
            status = ghStatus(GitHubCard.repo); Links.verify("github")
            val b = broker
            installed = if (b?.mode == "app" && b.slug != null) GitHubSetup.installedOnAccount(b.slug) else null
        } else {
            oneTap = (broker?.configured == true) || DeviceFlow.clientId().isNotBlank()
            // A token is saved but the last check marked it bad: re-check (refreshing an
            // expired 8-hour broker token first) instead of showing "expired" forever.
            if (token != null) { status = ghStatus(GitHubCard.repo); if (status != null) Links.verify("github") }
        }
    }

    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(p.card2).border(0.8.dp, p.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile("github", "GitHub", 42.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (connected) "GitHub connected" else "Connect GitHub", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(when {
                    connected -> "as " + (status?.login ?: S.choice["connName:github"] ?: "…")
                    Links.state["github"] == "bad" -> "Connection expired, reconnect to continue"
                    else -> "For APK builds on GitHub Actions"
                }, color = if (connected) p.green else p.muted, fontSize = 13.sp)
            }
            Icon(Ic.Close, "Dismiss", tint = p.muted, modifier = Modifier.size(20.dp).clickable { GitHubCard.show = false })
        }
        if (!connected) {
            Text(GitHubCard.reason.ifBlank { "APK builds run on GitHub Actions. Connect once and approve on GitHub; after that I can push code, run the build and bring the APK back here. Every step asks your approval first." },
                color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
            DeviceFlow.code?.let { code ->
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(code, color = p.text, fontSize = 24.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    PillButton("Copy", solid = false) { copyText(ctx, code) }
                }
                Text("Enter this code on the GitHub page that opened, then come back here.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
            if (DeviceFlow.status.isNotBlank()) Text(DeviceFlow.status, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            if (broker?.configured == false && broker?.setupUrl != null) {
                Text("One-time owner setup: the broker has no GitHub credentials yet. The owner taps below, signs in to GitHub and taps Create GitHub App — no client ID or secret to copy, the broker stores them itself. After that, every user just taps Connect GitHub.",
                    color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.padding(top = 10.dp)) {
                    PillButton("Set up GitHub App", icon = Ic.OpenInNew, solid = false) { openUrl(ctx, broker!!.setupUrl!!) }
                }
            } else if (oneTap == false) Text("One-tap sign-in is not set up yet, so Connect shows the authorize options.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (checking || DeviceFlow.busy) "Opening GitHub…" else "Connect GitHub", icon = Ic.OpenInNew) {
                    if (checking || DeviceFlow.busy) return@PillButton
                    checking = true
                    scope.launch {
                        // Straight to GitHub's authorize page when a real route exists; the sheet
                        // (with the honest setup options) only when neither route is configured.
                        when {
                            Links.brokerReady("github") -> Broker.toggle(ctx, "github", "GitHub", "")
                            DeviceFlow.clientId().isNotBlank() -> DeviceFlow.start { u -> openUrl(ctx, u) }
                            else -> sheet = true
                        }
                        checking = false
                    }
                }
                PillButton("More options", solid = false) { sheet = true }
            }
        } else {
            status?.let { st ->
                if (st.workflowOk == false) Text("This connection has no workflow scope, so Actions builds will fail. Reconnect with repo + workflow + read:user.", color = p.danger, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
                st.run?.let { Text(it, color = p.text, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                if (st.repos.isNotEmpty()) Text("Recent repos: " + st.repos.joinToString(", "), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
            } ?: Text("Checking connection…", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            if (broker?.mode == "app" && installed == false && broker?.installUrl != null) {
                Text("One more step: install " + Brand.NAME + " on your repositories, or it cannot push code or run builds. Choose All repositories so new repos are covered too, then come back and tap Refresh status.",
                    color = p.danger, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(top = 10.dp)) {
                    PillButton("Install on my repos", icon = Ic.OpenInNew) { openUrl(ctx, broker!!.installUrl!!) }
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Refresh status", icon = Ic.Refresh, solid = false) { tick++ }
                if (status?.workflowOk == false) PillButton("Reconnect", icon = Ic.Link) { sheet = true }
            }
        }
    }
    if (sheet) ConnectSheet("github", "GitHub") { sheet = false }
}
