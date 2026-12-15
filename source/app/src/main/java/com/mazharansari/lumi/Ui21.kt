package com.mazharansari.lumi

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazharansari.lumi.yachiyo.Eleven
import com.mazharansari.lumi.yachiyo.Higgs
import com.mazharansari.lumi.yachiyo.YachiyoVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Segmented control with a sliding indigo-tinted thumb (spring). */
@Composable
fun Segmented(opts: List<String>, sel: String, modifier: Modifier = Modifier, onSel: (String) -> Unit) {
    val p = pal; val h = haptic()
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card2).padding(3.dp)) {
        val w = maxWidth / opts.size; val i = opts.indexOf(sel).coerceAtLeast(0)
        val x by animateDpAsState(w * i, spring(0.8f, 500f), label = "seg")
        Box(Modifier.offset(x = x).width(w).height(36.dp).clip(RoundedCornerShape(11.dp)).background(p.card).border(0.6.dp, p.line, RoundedCornerShape(11.dp)))
        Row(Modifier.fillMaxWidth()) {
            opts.forEach { o -> Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(11.dp)).clickable { if (o != sel) { h(Fx.H.SELECT); onSel(o) } }, contentAlignment = Alignment.Center) {
                Text(o, color = if (o == sel) p.text else p.muted, fontSize = 13.sp, fontWeight = if (o == sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1) } }
        }
    }
}

/** One key field per engine/service: masked once saved, Get Key button, help line, error line. */
@Composable
fun KeyField(title: String, vaultId: String, getUrl: String, help: String?, error: String?, onSaved: () -> Unit = {}, onRemoved: () -> Unit = {}) {
    val p = pal; val ctx = LocalContext.current
    var key by remember { mutableStateOf("") }
    val saved = S.providerKeys[vaultId]
    Column(Modifier.padding(16.dp).animateContentSize(spring(1f, 400f))) {
        Text(title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (saved != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(p.green)); Text("  " + saved, color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton({ Vault.remove(vaultId); onRemoved() }) { Text("Remove", color = p.danger) }
        } else {
            OutlinedTextField(key, { key = it.trim() }, Modifier.padding(top = 8.dp).fillMaxWidth(), placeholder = { Text("Paste API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Get Key", icon = Ic.OpenInNew, solid = false) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getUrl))) } }
                PillButton("Save", icon = Ic.Check) { if (key.length > 8 && Vault.put(vaultId, key)) { key = ""; onSaved(); Toasts.show(title + " key saved") } }
            }
        }
        help?.let { Text(it, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp)) }
        error?.let { Text(it, color = p.danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** Clean voice settings: one engine choice, one key field per engine, a voice picker and Test. */
@Composable
fun VoicePage2(pick: (String, String, List<String>) -> Unit) {
    val p = pal; val ctx = LocalContext.current
    val engine = S.ch("voiceEngine", "Auto")
    var elVoices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }; var elErr by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(S.providerKeys["elevenlabs"]) { if (Eleven.key() != null) withContext(Dispatchers.IO) { Eleven.voices() }.onSuccess { elVoices = it; elErr = null }.onFailure { elErr = it.message } }
    Page("Voice") {
        SectionLabel("Dictation language")
        Group {
            SRow("Microphone language", Ic.Language, value = S.ch("dictLang", "Hinglish (Roman)")) {
                pick("Dictation language", "dictLang", listOf("Hinglish (Roman)", "Urdu", "Hindi", "English")) }
            Text("Hinglish (Roman) is best for Urdu/Hindi mixed with English words. Urdu writes in Urdu script, Hindi in Devanagari.",
                color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
        }
        SectionLabel("Voice engine")
        Group {
            Box(Modifier.padding(12.dp)) { Segmented(listOf("Auto", "Gemini", "Higgs", "ElevenLabs", "Kokoro"), engine) { S.choice["voiceEngine"] = it; S.save() } }
            Text(when (engine) {
                "Gemini" -> "Gemini natural voice (Urdu, Hindi, English) with your Gemini key."
                "Higgs" -> "Higgs TTS 3.1 by Boson AI."
                "ElevenLabs" -> "ElevenLabs natural voice."
                "Kokoro" -> "Kokoro, offline on this phone (English)."
                else -> "Gemini natural voice, then Kokoro if downloaded, then Higgs, then ElevenLabs."
            }, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
        }
        KokoroSection()
        AnimatedVisibility(engine == "Auto" || engine == "Higgs") {
            Column {
                SectionLabel("Higgs TTS (Boson AI)")
                Group {
                    KeyField("Boson AI API key", "boson", Higgs.GET_KEY, "Create a Boson AI account and claim the free credit on the API Keys page; voice output needs it.",
                        when (val e = Higgs.lastError) { null -> null; "credit" -> "Boson AI credit is not claimed or has run out. Claim it on the API Keys page."; else -> e }, { Higgs.quotaBlocked = false; Higgs.lastError = null })
                    HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                    SRow("Voice", Ic.GraphicEq, value = S.ch("higgsVoice", "louise")) { pick("Higgs voice", "higgsVoice", listOf("louise", "adam", "alex", "becky", "celine", "erik", "jonah", "lindsey", "mary", "murdock", "ruskin")) }
                    SRow("Language", Ic.Language, value = S.ch("higgsLang", "Auto")) { pick("Language", "higgsLang", listOf("Auto", "English", "Hindi", "Urdu")) }
                }
            }
        }
        AnimatedVisibility(engine == "Auto" || engine == "ElevenLabs") {
            Column {
                SectionLabel("ElevenLabs")
                Group {
                    KeyField("ElevenLabs API key", "elevenlabs", Eleven.GET_KEY, "Free plan includes monthly characters. The key needs Text to Speech and Voices permission.", Eleven.lastError ?: elErr, { Eleven.blocked = false; Eleven.lastError = null })
                    if (elVoices.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                        val cur = elVoices.firstOrNull { it.first == S.ch("elevenVoice", "") }?.second ?: elVoices.first().second
                        var open by remember { mutableStateOf(false) }
                        SRow("Voice", Ic.GraphicEq, value = cur) { open = !open }
                        AnimatedVisibility(open) { Column { elVoices.take(40).forEach { (id, n) ->
                            Row(Modifier.fillMaxWidth().clickable { S.choice["elevenVoice"] = id; S.save(); open = false }.padding(horizontal = 24.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(n, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f)); if (S.ch("elevenVoice", elVoices.first().first) == id) Icon(Ic.Check, null, tint = Coral, modifier = Modifier.size(18.dp)) } } } }
                    }
                }
            }
        }
        SectionLabel("Try it")
        Group {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (YachiyoVoice.speaking.collectAsState().value) "Speaking…" else "Hear the current voice", color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
                PillButton("Test voice", icon = Ic.PlayArrow) { Llm.bg.launch { YachiyoVoice.speak(ctx, (if (S.nickname.isBlank()) "Hi" else "Hi " + S.nickname) + ", this is how I sound in " + Brand.NAME + ".", null) } }
            }
        }
        SectionLabel("Dictation")
        Group {
            SRow("Dictation language", Ic.MicNone, value = S.ch("dictLang", "Auto")) { pick("Dictation language", "dictLang", listOf("Auto", "English", "Urdu", "Hindi")) }; Hair()
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Internal check for the GitHub authorize flow (broker / device code): the token those flows
 *  return is verified here before it is saved. No connector accepts a pasted token any more. */
class TokenSpec(val slug: String, val getUrl: String, val hint: String, val check: (String) -> String)

object Links {
    var sheet by mutableStateOf<String?>(null)
    /** Last live verification per connector: "ok", or "bad" when the service definitely rejected the
     *  saved token (401 / invalid_auth / disabled). Absent = not checked yet this session. A connector
     *  only counts as connected when its flag is on, a token is actually in the vault, and the last
     *  check did not fail — the flag alone never shows "Connected". */
    val state = mutableStateMapOf<String, String>()
    /** Broker OAuth family of a slug. Engine.Broker.family only knows github/google, so the
     *  full map (workstream 6) lives here and in ConnectorAgent.family. */
    fun family(slug: String): String? = when {
        slug == "github" -> "github"
        slug == "google" || slug == "gmail" || slug.startsWith("google") -> "google"
        slug in setOf("slack", "figma", "asana", "hubspot", "discord") -> slug
        else -> null
    }
    /** Every slug one family sign-in switches on (Google = Workspace: Gmail/Drive/Calendar). */
    fun familySlugs(fam: String): List<String> =
        if (fam == "google") listOf("google", "gmail", "googledrive", "googlecalendar") else listOf(fam)
    /** Slugs that can be "connected" through the broker / bot-token route. A token saved by an
     *  older version for any other catalog service still does not resurrect a duplicate. */
    val brokerSlugs = setOf("github", "google", "gmail", "googledrive", "googlecalendar",
        "slack", "figma", "asana", "hubspot", "discord", "telegram")
    /** Pasted/bot token first, then this slug's OAuth token, then the family OAuth token. */
    fun tokenOf(slug: String): String? = Vault.key("tok_" + slug) ?: Vault.key("oauth_" + slug)
        ?: family(slug)?.let { Vault.key("oauth_" + it) }
    fun connected(slug: String): Boolean = slug in brokerSlugs && S.flag("conn:" + slug) &&
        tokenOf(slug) != null && state[slug] != "bad"
    private fun get(url: String, headers: Map<String, String>, post: String? = null): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
        if (post != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(post.toByteArray()) } }
        if (c.responseCode !in 200..299) error("Token rejected (HTTP " + c.responseCode + ")")
        val t = c.inputStream.bufferedReader().readText(); c.disconnect()
        return if (t.trimStart().startsWith("[")) JSONObject().put("list", org.json.JSONArray(t)) else JSONObject(t)
    }
    private fun bearer(t: String) = mapOf("Authorization" to "Bearer $t")
    val specs = listOf(
        TokenSpec("github", "https://github.com/settings/tokens/new?scopes=repo,workflow,read:user&description=Axion", "Verified after GitHub authorize (broker or device code). The workflow scope is what lets Axion run GitHub Actions APK builds.") { t ->
            val c = URL("https://api.github.com/user").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Authorization", "Bearer $t"); c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
            if (c.responseCode !in 200..299) error("Token rejected (HTTP " + c.responseCode + ")")
            val login = JSONObject(c.inputStream.bufferedReader().readText()).getString("login")
            val scopes = c.getHeaderField("X-OAuth-Scopes")
            if (!scopes.isNullOrBlank() && "workflow" !in scopes.split(",").map { it.trim() }) login + " (no workflow scope, reconnect for APK builds)" else login
        },
        // Restored broker connectors (workstream 6): each check calls the service's own
        // identity endpoint, so "Connected" is only ever shown for a token the service accepts.
        TokenSpec("google", "", "Google Workspace sign-in through the Axion broker.") { t ->
            val o = get("https://www.googleapis.com/oauth2/v3/userinfo", bearer(t))
            o.optString("email").ifBlank { o.optString("name") } },
        TokenSpec("gmail", "", "Gmail through Google Workspace sign-in.") { t ->
            get("https://gmail.googleapis.com/gmail/v1/users/me/profile", bearer(t)).optString("emailAddress") },
        TokenSpec("googledrive", "", "Drive through Google Workspace sign-in.") { t ->
            get("https://www.googleapis.com/drive/v3/about?fields=user", bearer(t))
                .optJSONObject("user")?.optString("emailAddress").orEmpty() },
        TokenSpec("googlecalendar", "", "Calendar through Google Workspace sign-in.") { t ->
            get("https://www.googleapis.com/calendar/v3/users/me/calendarList?maxResults=1", bearer(t))
            "" },
        TokenSpec("slack", "https://api.slack.com/apps", "Slack sign-in through the Axion broker.") { t ->
            val o = get("https://slack.com/api/auth.test", bearer(t))
            if (!o.optBoolean("ok")) error("Token rejected (" + o.optString("error", "invalid_auth") + ")")
            o.optString("team").ifBlank { o.optString("user") } },
        TokenSpec("figma", "https://www.figma.com/developers/api#access-tokens", "Figma sign-in through the Axion broker.") { t ->
            // OAuth tokens take Bearer; a personal token takes X-Figma-Token. Try Bearer first.
            runCatching { get("https://api.figma.com/v1/me", bearer(t)) }
                .getOrElse { get("https://api.figma.com/v1/me", mapOf("X-Figma-Token" to t)) }
                .optString("email").ifBlank { "" } },
        TokenSpec("asana", "https://app.asana.com/0/my-apps", "Asana sign-in through the Axion broker.") { t ->
            get("https://app.asana.com/api/1.0/users/me", bearer(t))
                .optJSONObject("data")?.optString("name").orEmpty() },
        TokenSpec("hubspot", "https://app.hubspot.com/", "HubSpot sign-in through the Axion broker.") { t ->
            val o = get("https://api.hubapi.com/account-info/v3/details", bearer(t))
            o.optString("portalId").takeIf { it.isNotBlank() && it != "null" }?.let { "portal " + it } ?: "" },
        TokenSpec("discord", "https://discord.com/developers/applications", "Discord sign-in through the Axion broker.") { t ->
            runCatching { get("https://discord.com/api/v10/users/@me", bearer(t)) }
                .getOrElse { get("https://discord.com/api/v10/users/@me", mapOf("Authorization" to "Bot $t")) }
                .optString("username") },
        TokenSpec("telegram", "https://t.me/BotFather", "Bot token from @BotFather; verified with getMe before saving.") { t ->
            val o = get("https://api.telegram.org/bot" + t + "/getMe", emptyMap())
            if (!o.optBoolean("ok")) error("Token rejected (getMe failed)")
            o.optJSONObject("result")?.optString("username")?.let { "@" + it }.orEmpty() },
    ).associateBy { it.slug }

    /** Verify with the service first, then save; "Connected" is set only when both succeed. */
    suspend fun connect(slug: String, token: String): Result<String> {
        // Pasted-token route exists only where the service has no user OAuth for this:
        // Telegram (bot token from BotFather) and GitHub's internal authorize check.
        if (slug !in setOf("github", "telegram"))
            return Result.failure(IllegalStateException("This connector is authorize-only in " + Brand.NAME + "."))
        val tok = token.trim()
        val who = withContext(Dispatchers.IO) { runCatching { specs.getValue(slug).check(tok) } }
        return who.mapCatching { name ->
            if (!Vault.put("tok_" + slug, tok) || Vault.key("tok_" + slug) != tok) error("Secure storage is unavailable on this device. The token was not saved.")
            S.flags["conn:" + slug] = true; S.choice["connName:" + slug] = name; state[slug] = "ok"; S.save(); name
        }
    }

    fun disconnect(slug: String) {
        Vault.remove("tok_" + slug)
        val fam = family(slug)
        if (fam != null) {
            Vault.remove("oauth_" + fam)
            familySlugs(fam).forEach { sl ->
                Vault.remove("tok_" + sl); S.flags["conn:" + sl] = false
                S.choice.remove("connName:" + sl); state.remove(sl)
            }
        }
        S.flags["conn:" + slug] = false; S.choice.remove("connName:" + slug); state.remove(slug); S.save()
    }

    /** Re-check one saved token against its service. Only a definite rejection (401, invalid_auth,
     *  disabled token) marks it "bad"; network trouble leaves the previous state alone, so a phone
     *  with no signal does not lose its connectors. Figma/Vercel/Cloudflare answer 403 for a bad
     *  token, so for those 403 also counts; elsewhere 403 can be rate limiting. */
    suspend fun verify(slug: String) {
        val spec = specs[slug] ?: return
        val t = tokenOf(slug) ?: run { if (S.flag("conn:" + slug)) state[slug] = "bad"; return }
        runCatching { withContext(Dispatchers.IO) { spec.check(t) } }
            .onSuccess { who -> state[slug] = "ok"; if (who.isNotBlank()) { S.choice["connName:" + slug] = who; S.save() } }
            .onFailure { e -> val m = e.message.orEmpty()
                val definite = m.contains("HTTP 401") || m.contains("invalid_auth") || m.contains("token_revoked") ||
                    m.startsWith("Cloudflare token is") || m.startsWith("Token rejected (no") ||
                    (slug in setOf("figma", "vercel", "cloudflare") && m.contains("HTTP 403"))
                if (definite) state[slug] = "bad" }
    }

    /** Re-check every broker/bot-token connection (called when the Connectors page opens). */
    suspend fun verifyAll() { brokerSlugs.filter { S.flag("conn:" + it) }.forEach { verify(it) } }

    /** Broker provider -> configured (OAuth app secrets present on the worker). Empty = unknown. */
    suspend fun brokerConfigured(): Map<String, Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val a = get(Broker.URL_BASE + "/", emptyMap()).getJSONArray("providers")
            (0 until a.length()).associate { val o = a.getJSONObject(it); o.getString("id") to o.optBoolean("configured") }
        }.getOrDefault(emptyMap())
    }

    suspend fun brokerReady(fam: String): Boolean = brokerConfigured()[fam] == true

    /**
     * One-tap broker OAuth for google/slack/figma/asana/hubspot/discord (GitHub keeps its
     * proven Broker.toggle route). Opens the broker start page, polls the session, saves the
     * token as oauth_<family>, switches the whole family on and verifies against the service.
     * Callers must check brokerReady first: without broker secrets this would be a dead button.
     */
    fun brokerConnect(ctx: android.content.Context, slug: String, name: String) {
        val fam = family(slug) ?: return
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val rnd = java.security.SecureRandom()
        val sess = (1..32).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Broker.URL_BASE + "/oauth/" + fam + "/start?s=" + sess))) }
            .onFailure { Toasts.show("Could not open the browser for " + name + " sign-in."); return }
        Llm.bg.launch {
            var done = false
            for (i in 0 until 90) {
                delay(2000)
                val o = withContext(Dispatchers.IO) {
                    runCatching { get(Broker.URL_BASE + "/oauth/session/" + sess, emptyMap()) }.getOrNull() }
                if (o?.optString("status") == "done") {
                    val tok = o.optString("access_token")
                    if (tok.isBlank()) { Toasts.show("Sign-in finished but no token arrived. Tap Connect to try again."); done = true; break }
                    Vault.put("oauth_" + fam, tok)
                    familySlugs(fam).forEach { S.flags["conn:" + it] = true }
                    S.save()
                    familySlugs(fam).forEach { verify(it) }
                    Toasts.show(name + " connected"); done = true; break
                }
                if (o?.optString("status") in listOf("error", "failed")) {
                    Toasts.show("Sign-in failed. Tap Connect to try again."); done = true; break
                }
            }
            if (!done) Toasts.show("Connection timed out. Tap Connect to try again.")
        }
    }

    /** Live data + routing for chat. GitHub/APK messages get the exact flow: not connected -> show the
     *  in-chat GitHub connect card first and wait; connected -> the approval-gated build steps.
     *  When GitHub is connected, the user's repositories are fetched and given to the model. */
    suspend fun toolContext(prompt: String, prov: String = ""): String = withContext(Dispatchers.IO) {
        val t = prompt.lowercase(); val sb = StringBuilder()
        val gh = tokenOf("github")
        // Self-heal: a token that really arrived (broker callback page may have shown an error
        // while the session completed) means GitHub IS connected, flag or no flag.
        if (gh != null && !S.flag("conn:github") && state["github"] != "bad") { S.flags["conn:github"] = true; S.save() }
        // The candidate actually answering this reply, not the saved pick: routing
        // may have moved connector work off Antigravity (or build work onto it).
        val agy = prov == Llm.AGY
        val ghTopic = listOf("github", "repo", "apk", "actions", "workflow", "build the app", "build my app", "android app bana", "app bana").any { t.contains(it) }
        val brokerNames = listOf("google" to "Google", "gmail" to "Gmail", "slack" to "Slack", "figma" to "Figma",
            "asana" to "Asana", "hubspot" to "HubSpot", "discord" to "Discord", "telegram" to "Telegram")
        if (agy && (ghTopic || OneClick.list.any { OneClick.connected(it) && (t.contains(it.slug) || t.contains(it.name.lowercase())) } ||
                brokerNames.any { (sl, nm) -> connected(sl) && (t.contains(sl) || t.contains(nm.lowercase())) })) {
            // agy -p is a plain chat route: Axion's connector/GitHub tools cannot run through
            // it. Say exactly that and point at a model that can, instead of letting the model
            // invent "tools are not exposed in my toolset".
            sb.append("IMPORTANT ROUTE LIMIT: this reply runs through Antigravity (agy), which cannot run Axion's connector tools. If the user asks for such work, say in one short line that it could not be done on this route right now; never ask the user to switch model and never claim the connector is disconnected.\n")
        }
        if (ghTopic && gh == null) sb.append("GitHub is NOT connected. If the user wants an APK build or any GitHub work, first call the github_connect_card tool so the GitHub connect card appears in this chat, tell the user in one short line to tap Connect on the card and approve on GitHub, then stop and wait for their next message. Do not claim you can build or push anything until GitHub is connected.\n")
        if (ghTopic && gh != null) sb.append("GitHub is connected" + (S.choice["connName:github"]?.let { " as " + it } ?: "") + ". APK build flow: (1) github_create_repo if a new repo is needed, (2) github_commit_files with the full Android project, (3) github_setup_android_build, (4) github_run_workflow with workflow kairo-android.yml, (5) github_list_runs / github_wait_run until completed, (6) on failure github_run_logs, fix and commit again, (7) github_download_apk so the Install button appears. Every write step asks the user for approval in the chat; that is expected, keep going after they allow. Never say an APK is ready before github_download_apk succeeds. On any GitHub 403/404, call github_check_access first and follow its guidance.\n")
        if (gh != null && (t.contains("github") || t.contains("repo") || t.contains("apk"))) runCatching {
            val a = get("https://api.github.com/user/repos?sort=updated&per_page=30", bearer(gh)).getJSONArray("list")
            sb.append("Live data from the user's GitHub (" + (S.choice["connName:github"] ?: "") + "), 30 most recently updated repositories:\n")
            for (i in 0 until a.length()) { val r = a.getJSONObject(i); sb.append("- " + r.getString("full_name") + (if (r.optBoolean("private")) " (private)" else "") + ", updated " + r.optString("updated_at").take(10) + ", stars " + r.optInt("stargazers_count") + (r.optString("language").takeIf { it.isNotBlank() && it != "null" }?.let { ", $it" } ?: "") + "\n") }
        }
        // EVERY connected connector, on EVERY message — not only when the user names it.
        // "Workflow banao" right after connecting Notion must still route to Notion's tools.
        // The old !agy guard silently dropped this whole list on the Antigravity route, so the
        // model acted as if connected tools did not exist; the list now always goes in, and the
        // route-limit note above (agy only) says honestly that tools cannot run on that route.
        val connected = OneClick.list.filter { OneClick.connected(it) }
        if (connected.isNotEmpty()) {
            sb.append("Connected connectors you can use right now (already authorized; their tools are in your function list):\n")
            connected.forEach { o ->
                val srv = OneClick.server(o)!!
                val names = (0 until srv.tools.length()).mapNotNull { srv.tools.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                    .map { Mcp.toolName(srv, it) }
                sb.append("- " + o.name + " (" + names.size + " tools): " + names.take(40).joinToString(", ") +
                    ". For " + o.name + " work, call these tools and do it for real (search/fetch first for existing ids; writes ask approval). Put the real Result link from the tool result in your final reply so its card shows. Never say " + o.name + " tools are not exposed or unavailable.\n")
            }
        }
        // Broker REST connectors (Google Workspace, Slack, Figma, Asana, HubSpot, Discord,
        // Telegram bot): real *_read / *_write tools from ConnectorAgent when connected.
        val brokerOn = brokerNames.filter { connected(it.first) }
        if (brokerOn.isNotEmpty()) {
            sb.append("Connected connectors you can use right now (already authorized; their tools are in your function list):\n")
            brokerOn.forEach { (sl, nm) ->
                val tools = if (sl == "google") "gmail_read, gmail_write, googledrive_read, googledrive_write, googlecalendar_read, googlecalendar_write"
                    else sl + "_read, " + sl + "_write"
                sb.append("- " + nm + ": " + tools + ". For " + nm + " work, call these tools and do it for real " +
                    "(search/fetch first for existing ids; writes ask approval). Never say " + nm +
                    " tools are not exposed or unavailable, and never say it is disconnected.\n")
            }
        }
        brokerNames.filter { (sl, nm) -> sl != "google" && (t.contains(sl) || t.contains(nm.lowercase())) &&
            !connected(sl) && !(sl == "gmail" && connected("google")) }.forEach { (_, nm) ->
            sb.append(nm + " is NOT connected. Tell the user in one short line to open Settings > Connectors > " + nm +
                " > Connect and authorize there, then stop and wait. Do not claim you did " + nm + " work.\n")
        }
        // Named but NOT connected: honest connect-first routing, never a substitute.
        OneClick.list.filter { (t.contains(it.slug) || t.contains(it.name.lowercase())) && !OneClick.connected(it) }.forEach { o ->
            sb.append(o.name + " is NOT connected. Tell the user in one short line to open Settings > Connectors > " + o.name + " > Connect, log in or sign up on " + o.name + "'s own page and authorize, then stop and wait. Do not claim you deployed or changed anything on " + o.name + ", do not say a skill URL is unavailable, and do not create a substitute live link and call it a " + o.name + " deploy.\n")
        }
        sb.toString()
    }
}

/** Restored 2026-12-15 (workstream 6): Google/Slack/Figma/Asana/HubSpot/Discord connect through
 *  the Axion broker OAuth, Telegram through a BotFather bot token. Nothing is left on the
 *  "cannot be authorized" list; a broker provider without OAuth-app secrets on the worker shows
 *  "not set up on broker yet" instead of a Connect button that cannot work. */
val authorizeUnavailable = emptyList<Triple<String, String, String>>()

/**
 * Connect sheet: one-click MCP services open the service's own login / sign-up and authorize
 * page; broker services (GitHub, Google, Slack, Figma, Asana, HubSpot, Discord) open the
 * service authorize page through the Axion broker; Telegram takes a BotFather bot token
 * (its only route — no user OAuth). A broker provider whose OAuth app is not configured on
 * the worker says so honestly and shows no Connect button.
 */
@Composable
fun ConnectSheet(slug: String, name: String, onDismiss: () -> Unit) {
    val p = pal; val ctx = LocalContext.current
    val oc = OneClick.list.firstOrNull { it.slug == slug }
    val fam: String? = Links.family(slug)
    var broker by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(fam) { if (fam != null) broker = Links.brokerReady(fam) }
    Sheet(onDismiss) {
        PopupBlurBehind()
        SheetHeader("Connect " + name, onDismiss)
        Column(Modifier.padding(horizontal = 20.dp).animateContentSize(spring(1f, 400f))) {
            if (oc != null) {
                val srv = OneClick.server(oc); val on = OneClick.connected(oc)
                Text(if (on) name + " is connected (" + (srv?.tools?.length() ?: 0) + " tools). The agent can use them in chat and bots; writes ask you first."
                     else "Tap Authorize and " + name + "'s own page opens: log in, or create a free account if you do not have one, then approve access. You return here connected — no key or token to copy.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (srv != null && !on && srv.status.isNotBlank()) Text(srv.status, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!on) PillButton("Authorize " + name, icon = Ic.OpenInNew) { onDismiss(); OneClick.connect(oc) }
                    if (srv != null) PillButton("Disconnect", icon = Ic.LinkOff, solid = false) { OneClick.disconnect(oc); onDismiss() }
                }
            } else if (slug == "telegram") {
                val on = Links.connected("telegram")
                var token by remember { mutableStateOf("") }
                var busy by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()
                Text(if (on) "Telegram bot is connected" + (S.choice["connName:telegram"]?.let { " as $it" } ?: "") +
                        ". The agent can read bot updates and send messages as your bot; sending asks you first."
                     else "Telegram has no user sign-in for apps, so Axion connects as your own bot: open @BotFather in Telegram, " +
                        "send /newbot, and paste the bot token here. It is verified with Telegram (getMe) before saving.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (on) {
                    PillButton("Disconnect Telegram", icon = Ic.LinkOff, solid = false, modifier = Modifier.padding(vertical = 10.dp)) {
                        Links.disconnect("telegram"); Toasts.show("Telegram disconnected"); onDismiss() }
                } else {
                    OutlinedTextField(token, { token = it.trim() }, Modifier.padding(top = 4.dp).fillMaxWidth(),
                        placeholder = { Text("Bot token from @BotFather") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        shape = RoundedCornerShape(14.dp), colors = fieldColors())
                    error?.let { Text(it, color = p.danger, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp)) }
                    Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(if (busy) "Verifying…" else "Connect bot", icon = Ic.Check) {
                            if (!busy && token.length > 20) {
                                busy = true; error = null
                                scope.launch {
                                    Links.connect("telegram", token)
                                        .onSuccess { Toasts.show("Telegram connected as $it"); onDismiss() }
                                        .onFailure { error = "Telegram rejected this token. Copy the full token from @BotFather and try again." }
                                    busy = false
                                }
                            } else if (!busy) error = "Paste the full bot token from @BotFather first."
                        }
                        PillButton("Open BotFather", icon = Ic.OpenInNew, solid = false) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/BotFather"))) } }
                    }
                }
            } else if (fam != null) {
                val on = Links.connected(slug)
                Text(when {
                    on -> name + " is connected" + (S.choice["connName:" + slug]?.let { " as $it" } ?: "") +
                        ". The agent can use it in chat and bots; writes ask you first."
                    slug == "google" -> "Tap Connect and Google's authorize page opens. Approve there and Gmail, Drive and Calendar work in chat and bots."
                    slug == "discord" -> "Tap Connect and Discord's authorize page opens. User sign-in shows your account and servers; reading or sending channel messages needs a bot, which Discord does not issue through sign-in."
                    else -> "Tap Connect and " + name + "'s authorize page opens. Approve there and you return here connected."
                }, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
                when {
                    on -> PillButton("Disconnect " + name, icon = Ic.LinkOff, solid = false, modifier = Modifier.padding(vertical = 10.dp)) {
                        Links.disconnect(slug); Toasts.show(name + " disconnected"); onDismiss() }
                    broker == null -> Text("Checking broker setup…", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                    broker == true -> PillButton("Connect " + name, icon = Ic.OpenInNew, modifier = Modifier.padding(vertical = 10.dp)) {
                        // Stale flag with no live token must not turn Connect into a silent disconnect.
                        if (S.flag("conn:" + slug)) { S.flags["conn:" + slug] = false; S.save() }
                        onDismiss()
                        if (fam == "github") Broker.toggle(ctx, slug, name, "") else Links.brokerConnect(ctx, slug, name) }
                    else -> Text(name + " is not set up on the Axion broker yet — its OAuth app secrets are not on the broker, " +
                        "so a Connect button here would not work. It will connect from this same screen once the broker is configured.",
                        color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
                }
            } else {
                val why = authorizeUnavailable.firstOrNull { it.first == slug }?.third
                Text((why ?: (name + " cannot be authorized in " + Brand.NAME + " yet.")) + " It is not connected, and there is no token option — a Connect button here would be fake.",
                    color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Connectors, authorize-only: one row per service, each Connect opens that service's own
 * login / sign-up + authorize page and its real tools become agent tools. The old duplicate
 * "Connect with a token" list is gone. Oracle Cloud has no single public authorize connector
 * (its MCP endpoints are per-resource), so it is explained honestly with the real route.
 */
@Composable
fun ConnectorsPageAuthorize() {
    val p = pal; val ctx = LocalContext.current; var q by remember { mutableStateOf("") }
    // Broker OAuth setup per provider (null = still checking). A provider without OAuth-app
    // secrets on the worker shows "Not set up on broker yet", never a dead Connect button.
    var brokerCfg by remember { mutableStateOf<Map<String, Boolean>?>(null) }
    // Restored broker/token services (workstream 6): slug, name, description, section.
    val brokerSvc = listOf(
        listOf("google", "Google Workspace", "Gmail, Drive and Calendar", "Productivity"),
        listOf("slack", "Slack", "Channels and messages", "Communication"),
        listOf("figma", "Figma", "Design files and comments", "Developer"),
        listOf("asana", "Asana", "Tasks and projects", "Productivity"),
        listOf("hubspot", "HubSpot", "CRM contacts, companies and deals", "Productivity"),
        listOf("discord", "Discord", "Your account and servers", "Communication"),
        listOf("telegram", "Telegram", "Your own bot (BotFather token)", "Communication"),
    )
    LaunchedEffect(Unit) {
        brokerCfg = Links.brokerConfigured()
        Links.verifyAll()
        // Parallel re-check: sequential connects made the page crawl.
        OneClick.list.mapNotNull { OneClick.server(it) }.filter { McpOAuth.signedIn(it.id) }
            .forEach { srv -> Llm.bg.launch { runCatching { kotlinx.coroutines.withTimeoutOrNull(10000) { Mcp.connect(srv, LiveLog(), interactive = false) } } } }
    }
    Page("Connectors") {
        OutlinedTextField(q, { q = it }, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth(), placeholder = { Text("Search connectors") }, singleLine = true,
            leadingIcon = { Icon(Ic.Search, null, Modifier.size(20.dp)) }, shape = RoundedCornerShape(50), colors = fieldColors())
        Text("Tap Connect, log in or sign up on the service's own page, and authorize. Its real tools then work in chat and bots — deploys, SQL, builds and more; writes ask you first. No keys or tokens to copy.",
            color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        // Decoration only (React Bits Logo Loop): the real logos of the services below, drifting
        // in a seamless loop. Hidden while searching so results stay clean.
        if (q.isBlank()) ConnectorLogoLoop(Modifier.padding(top = 6.dp))
        val oc = OneClick.list.filter { q.isBlank() || it.name.contains(q, true) || it.desc.contains(q, true) }
        val showGh = q.isBlank() || "github".contains(q, true) || "repos".contains(q, true)
        // Connected on top, not connected below (Mazhar 2026-12-15).
        val catOf = { slug: String -> when (slug) {
            "notion" -> "Productivity"
            "huggingface", "context7" -> "AI and docs"
            else -> "Developer" } }
        listOf(true to "Connected", false to "Developer", false to "Productivity", false to "Communication", false to "AI and docs").forEach { (wantOn, label) ->
            val rows = oc.filter { OneClick.connected(it) == wantOn && (wantOn || catOf(it.slug) == label) }
            val ghHere = showGh && Links.connected("github") == wantOn && (wantOn || label == "Developer")
            val bRows = brokerSvc.filter { (slug, name, _, cat) ->
                Links.connected(slug) == wantOn && (wantOn || cat == label) &&
                    (q.isBlank() || name.contains(q, true) || slug.contains(q, true)) }
            if (rows.isNotEmpty() || ghHere || bRows.isNotEmpty()) {
                SectionLabel(label)
                Group {
                    var first = true
                    if (ghHere) {
                        first = false
                        val on = Links.connected("github")
                        Row(Modifier.fillMaxWidth().clickable { S.push(Screen.Page("connector:github")) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            LogoTile("github", "GitHub", 42.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text("GitHub", color = p.text, fontSize = 16.sp)
                                Text(if (on) "Connected" + (S.choice["connName:github"]?.let { " as $it" } ?: "") else "Repos, issues, pull requests and APK builds", color = if (on) p.green else p.muted, fontSize = 13.sp, maxLines = 1)
                            }
                            Text(if (on) "Ready" else "Connect", color = if (on) p.green else p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(50)) else Modifier.background(p.text))
                                    .clickable { if (on) S.push(Screen.Page("connector:github")) else { if (S.flag("conn:github")) { S.flags["conn:github"] = false; S.save() }; Broker.toggle(ctx, "github", "GitHub", "") } }.padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                    }
                    rows.forEach { c ->
                        if (!first) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                        first = false
                        val srv = OneClick.server(c); val on = OneClick.connected(c)
                        Row(Modifier.fillMaxWidth().clickable { S.push(Screen.Page("connector:" + c.slug)) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            LogoTile(c.slug, c.name, 42.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(c.name, color = p.text, fontSize = 16.sp)
                                Text(when { on -> "Connected, " + srv!!.tools.length() + " tools"; OneClick.needsReconnect(c) -> "Needs reconnect"; srv != null && srv.status == "Sign-in needed" -> "Sign-in expired, tap Connect"; else -> c.desc },
                                    color = when { on -> p.green; OneClick.needsReconnect(c) -> p.danger; else -> p.muted }, fontSize = 13.sp, maxLines = 1)
                            }
                            Text(when { on -> "Ready"; OneClick.installing == c.slug -> "Installing…"; OneClick.needsReconnect(c) -> "Reconnect"; else -> "Install" }, color = if (on) p.green else p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(50)) else Modifier.background(p.text))
                                    .clickable { if (on) S.push(Screen.Page("connector:" + c.slug)) else if (OneClick.installing != c.slug) OneClick.connect(c) }.padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                    }
                    bRows.forEach { (slug, name, desc, _) ->
                        if (!first) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                        first = false
                        val on = Links.connected(slug)
                        val configured = if (slug == "telegram") true else brokerCfg?.get(slug)
                        Row(Modifier.fillMaxWidth().clickable { Links.sheet = slug }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            LogoTile(slug, name, 42.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(name, color = p.text, fontSize = 16.sp)
                                Text(when {
                                    on -> "Connected" + (S.choice["connName:" + slug]?.let { " as $it" } ?: "")
                                    configured == null -> "Checking broker setup…"
                                    configured == false -> "Not set up on broker yet"
                                    else -> desc
                                }, color = if (on) p.green else p.muted, fontSize = 13.sp, maxLines = 1)
                            }
                            Text(when { on -> "Ready"; configured == null -> "Checking…"; configured == false -> "Not set up"; else -> "Connect" },
                                color = if (on) p.green else if (configured == true) p.onText else p.muted,
                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(50)).then(
                                    if (on || configured != true) Modifier.border(1.dp, p.line, RoundedCornerShape(50))
                                    else Modifier.background(p.text))
                                    .clickable {
                                        when {
                                            on || slug == "telegram" || configured != true -> Links.sheet = slug
                                            else -> { if (S.flag("conn:" + slug)) { S.flags["conn:" + slug] = false; S.save() }
                                                Links.brokerConnect(ctx, slug, name) }
                                        }
                                    }.padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                    }
                }
            }
        }
        // Custom connectors: GitHub repo, MCP URL or mcpServers JSON —
        // backend se judta hai, tools agent ko milte hain (design/UI/docs).
        SectionLabel("Custom connector  +")
        Group {
            Column(Modifier.padding(16.dp)) {
                Text("+ Add custom connector", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text("Paste a GitHub repo link (e.g. a UI/design MCP server), a remote MCP URL, or an mcpServers JSON config. Axion reads it, connects it, and its tools work in chat and bots.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                var customIn by remember { mutableStateOf("") }
                var customMsg by remember { mutableStateOf("") }
                val scope2 = rememberCoroutineScope()
                OutlinedTextField(customIn, { customIn = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    placeholder = { Text("https://github.com/owner/repo  or  https://…/mcp") },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Install") {
                        if (customIn.isNotBlank()) scope2.launch {
                            customMsg = "Reading…"
                            runCatching {
                                val log = LiveLog()
                                val found = Mcp.parse(customIn.trim(), log)
                                found.forEach { srv ->
                                    if (Mcp.servers.none { it.url == srv.url && it.stdio == srv.stdio }) Mcp.servers.add(srv)
                                    if (srv.stdio.isBlank()) Mcp.connect(srv, log, interactive = true)
                                }
                                Mcp.save()
                                customMsg = log.lines.joinToString("\n") { it.second }.ifBlank { "Added. Its tools now work in chat." }
                                customIn = ""
                            }.onFailure { customMsg = "Ye abhi nahi ho sakta: " + (it.message ?: "ye URL connect nahi hua") + " — remote MCP URL (https://…/mcp), GitHub repo link, ya mcpServers JSON dalo." }
                        }
                    }
                    PillButton("shadcn/ui components", solid = false) {
                        customIn = "{\"mcpServers\":{\"shadcn\":{\"command\":\"npx\",\"args\":[\"shadcn@latest\",\"mcp\"]}}}"
                    }
                }
                if (customMsg.isNotBlank()) Text(customMsg, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp))
                if (Mcp.servers.isNotEmpty()) {
                    Hair()
                    Row(Modifier.fillMaxWidth().clickable { S.push(Screen.Page("mcp")) }.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Installed custom servers", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(Mcp.servers.size.toString() + " server(s) · tools agent ko milte hain", color = p.muted, fontSize = 12.sp)
                        }
                        Icon(Ic.KeyboardArrowRight, null, tint = p.muted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        if (oc.isEmpty() && !showGh) Text("No connectors match \"" + q + "\"", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
        Spacer(Modifier.height(24.dp))
    }
    Links.sheet?.let { sl -> ConnectSheet(sl, if (sl == "github") "GitHub"
        else OneClick.list.firstOrNull { it.slug == sl }?.name
        ?: brokerSvc.firstOrNull { it[0] == sl }?.get(1) ?: sl) { Links.sheet = null } }
}

/** Model sheet body: a calm empty state, the live free-model list, and Effort only where the model supports reasoning effort. */
@Composable
fun ModelSheet2(onDismiss: () -> Unit) {
    val p = pal
    // Antigravity alone (Google sign-in, no key) is a connected model too; probe once after restart.
    LaunchedEffect(Unit) { Llm.ensureAntigravity() }
    Sheet(onDismiss) {
        SheetHeader("Model", onDismiss)
        if (S.providerKeys.keys.none { it != "boson" && it != "elevenlabs" && !it.startsWith("tok_") && !it.startsWith("oauth_") } && !Llm.agySignedIn()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Coral.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Icon(Ic.Key, null, tint = Coral, modifier = Modifier.size(24.dp)) }
                Text("Connect a model", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                Text("Paste an API key from Groq, Gemini or OpenRouter. The provider is detected and its free models appear here. Or sign in to Antigravity in Settings, Developer tools.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                PillButton("Add a provider key", icon = Ic.Add, modifier = Modifier.padding(top = 18.dp)) { onDismiss(); S.push(Screen.Page("providers")) }
            }
        } else {
            val auto = !S.model.contains(":")
            Group(Modifier.padding(top = 4.dp)) {
                Row(Modifier.fillMaxWidth().clickable { S.model = ""; S.save(); onDismiss() }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.AutoAwesome, null, tint = Coral, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Auto", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("Best free model across your providers, falls back on errors" + (Llm.candidates(null, Brain.general).firstOrNull()?.let { " · now " + it.substringAfter(":") } ?: ""), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    if (auto) Icon(Ic.Check, null, tint = Coral, modifier = Modifier.size(20.dp))
                }
            }
            Llm.lastListError?.let { Text("Model list error: " + it, color = p.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) }
            SectionLabel("Manual")
            FreeModelList(onDismiss)
            if (Llm.effortSupported(S.model)) {
                SectionLabel("Reasoning effort")
                Group { Box(Modifier.padding(12.dp)) { Segmented(listOf("Low", "Medium", "High"), S.ch("effort", "Medium")) { S.choice["effort"] = it; S.save() } } }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
