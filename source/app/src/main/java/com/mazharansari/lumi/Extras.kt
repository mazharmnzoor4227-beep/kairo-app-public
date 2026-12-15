@file:OptIn(ExperimentalMaterial3Api::class)
package com.mazharansari.lumi

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Provider id -> Simple Icons slug ("" = monogram tile; Simple Icons has no mark for it). */
val provSlug = mapOf("groq" to "", "gemini" to "googlegemini", "openrouter" to "openrouter", "openai" to "", "anthropic" to "anthropic",
    "xai" to "", "deepseek" to "deepseek", "mistral" to "mistralai", "together" to "", "cerebras" to "", "cohere" to "", "perplexity" to "perplexity", "ollama" to "ollama", "custom" to "")

private fun open(ctx: android.content.Context, u: String) { if (u.isNotEmpty()) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }

/** Per-provider bottom sheet: logo, key field with paste, Connect (animated) -> Connected + models, Get Key. */
@Composable
fun ProviderSheet(pr: Provider, onDismiss: () -> Unit) {
    val p = pal; val ctx = LocalContext.current; val h = haptic(); val scope = rememberCoroutineScope()
    val local = pr.id == "ollama"
    var key by remember { mutableStateOf("") }; var base by remember { mutableStateOf(if (local) "http://localhost:11434" else "") }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf<String?>(null) }
    val connected = S.providerKeys[pr.id] != null
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = glassSheetColor(p.bg), scrimColor = Color.Black.copy(alpha = 0.35f), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        PopupBlurBehind()
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).animateContentSize(Motion.soft())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoTile(if (BrandMarks.all.containsKey(pr.id)) pr.id else provSlug[pr.id] ?: "", pr.name, 64.dp)
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(pr.name, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    AnimatedContent(connected, label = "st") { c -> Text(if (c) "Connected · " + (S.providerKeys[pr.id] ?: "") else if (local) "Runs on your computer or phone" else "Not connected", color = if (c) p.green else p.muted, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(18.dp))
            if (!connected) {
                if (!local) OutlinedTextField(key, { key = it.trim(); err = null }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(16.dp), colors = fieldColors(),
                    trailingIcon = { TextButton({ val cm = ctx.getSystemService(ClipboardManager::class.java); val t = cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim(); if (!t.isNullOrEmpty()) { key = t; h(Fx.H.LIGHT) } }) { Text("Paste", color = Coral) } })
                if (local || pr.id == "custom") OutlinedTextField(base, { base = it.trim() }, Modifier.padding(top = 10.dp).fillMaxWidth(), label = { Text("Base URL") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                err?.let { Text(it, color = p.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                Spacer(Modifier.height(14.dp))
                val can = (local && base.startsWith("http")) || key.length >= 8
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (can) p.text else p.card2).clickable(enabled = can && !busy) {
                    busy = true; err = null
                    // Real check first: the provider's model list must accept this key. Only then is it saved,
                    // so "Connected" below is never shown for a wrong or unverified key.
                    scope.launch {
                        Llm.verify(pr.id, if (local) "" else key, base)
                            .onSuccess { models ->
                                // Ollama's URL is stored as its key, the form Llm.base("ollama") reads.
                                if (Vault.put(pr.id, if (local) base.trim() else key, base)) {
                                    h(Fx.H.MEDIUM); Fx.chime()
                                    if (pr.id !in Llm.PAID_ONLY) Llm.put(pr.id, models)
                                } else err = "Secure storage is unavailable on this device."
                            }
                            .onFailure { err = it.message ?: "Could not verify this key. It was not saved." }
                        busy = false
                    }
                }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    AnimatedContent(busy, label = "b") { b -> if (b) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = p.onText, strokeWidth = 2.dp); Text("  Checking key...", color = p.onText, fontSize = 15.sp) }
                        else Text("Connect", color = if (can) p.onText else p.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                }
            } else {
                Text("Models", color = p.muted, fontSize = 13.sp)
                pr.models.forEachIndexed { i, m -> val sel = S.model == pr.id + ":" + m
                    Row(Modifier.stagger(i).fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { h(Fx.H.SELECT); S.model = pr.id + ":" + m; S.save() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f)); if (sel) Icon(Ic.Check, null, tint = Coral, modifier = Modifier.size(18.dp)) } }
                Spacer(Modifier.height(10.dp))
                PillButton("Remove key", icon = Ic.LinkOff, solid = false) { h(Fx.H.MEDIUM); Vault.remove(pr.id); if (S.model.startsWith(pr.id + ":")) S.model = "lumi-55"; S.save() }
            }
            if (pr.keyUrl.isNotEmpty()) { Spacer(Modifier.height(10.dp)); PillButton(if (local) "Download Ollama" else "Get Key", Modifier.fillMaxWidth(), icon = Ic.OpenInNew, solid = false) { open(ctx, pr.keyUrl) } }
        }
    }
}

// ---------------- connectors ----------------
data class Conn2(val slug: String, val name: String, val desc: String, val url: String, val cat: String)
val connectorCatalog = listOf(
    Conn2("github", "GitHub", "Repos, issues and pull requests", "https://github.com/settings/tokens", "Developer"),
    Conn2("gitlab", "GitLab", "Projects, merge requests and CI", "https://gitlab.com/-/user_settings/personal_access_tokens", "Developer"),
    Conn2("vercel", "Vercel", "Deployments and domains", "https://vercel.com/account/tokens", "Developer"),
    Conn2("netlify", "Netlify", "Sites and deploys", "https://app.netlify.com/user/applications", "Developer"),
    Conn2("cloudflare", "Cloudflare", "Workers, DNS and pages", "https://dash.cloudflare.com/profile/api-tokens", "Developer"),
    Conn2("supabase", "Supabase", "Databases and auth", "https://supabase.com/dashboard/account/tokens", "Developer"),
    Conn2("huggingface", "Hugging Face", "Models, datasets and Spaces", "https://huggingface.co/settings/tokens", "Developer"),
    Conn2("sentry", "Sentry", "Errors and performance", "https://sentry.io/settings/account/api/auth-tokens/", "Developer"),
    Conn2("notion", "Notion", "Pages and databases", "https://www.notion.so/my-integrations", "Productivity"),
    Conn2("airtable", "Airtable", "Bases and records", "https://airtable.com/create/tokens", "Productivity"),
    Conn2("linear", "Linear", "Issues and projects", "https://linear.app/settings/api", "Project management"),
    Conn2("trello", "Trello", "Boards and cards", "https://trello.com/power-ups/admin", "Project management"),
    Conn2("asana", "Asana", "Tasks and projects", "https://app.asana.com/0/my-apps", "Project management"),
    Conn2("clickup", "ClickUp", "Tasks and docs", "https://app.clickup.com/settings/apps", "Project management"),
    Conn2("slack", "Slack", "Channels and messages", "https://api.slack.com/apps", "Communication"),
    Conn2("discord", "Discord", "Servers and channels", "https://discord.com/developers/applications", "Communication"),
    Conn2("telegram", "Telegram", "Bots and chats", "https://t.me/BotFather", "Communication"),
    Conn2("figma", "Figma", "Design files and comments", "https://www.figma.com/developers/api#access-tokens", "Design"),
    Conn2("hubspot", "HubSpot", "CRM contacts and deals", "https://app.hubspot.com/", "Business"),
    Conn2("todoist", "Todoist", "Tasks and projects", "https://app.todoist.com/app/settings/integrations/developer", "Productivity"),
)

@Composable
fun ConnectorsPage2() {
    val p = pal; val ctx = LocalContext.current; var q by remember { mutableStateOf("") }; var custom by remember { mutableStateOf(false) }
    // Honest state: every connector that claims to be connected is re-checked against its service
    // when this page opens. A token the service now rejects stops showing "Connected" (Links.state),
    // and a one-click MCP server is re-listed quietly (no browser pop-up) so its tool count is real.
    LaunchedEffect(Unit) {
        Links.verifyAll()
        // Parallel re-check: sequential connects made the page crawl.
        OneClick.list.mapNotNull { OneClick.server(it) }.filter { McpOAuth.signedIn(it.id) }
            .forEach { srv -> Llm.bg.launch { runCatching { kotlinx.coroutines.withTimeoutOrNull(10000) { Mcp.connect(srv, LiveLog(), interactive = false) } } } }
    }
    Page("Connectors") {
        OutlinedTextField(q, { q = it }, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth(), placeholder = { Text("Search " + connectorCatalog.size + " connectors") }, singleLine = true,
            leadingIcon = { Icon(Ic.Search, null, Modifier.size(20.dp)) }, shape = RoundedCornerShape(50), colors = fieldColors())
        Text("Connected services become tools the assistant and your bots can use: reads run on their own, changes ask you first. Tokens are verified with the service and stored encrypted on this phone.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        val oc = OneClick.list.filter { q.isBlank() || it.name.contains(q, true) || it.desc.contains(q, true) }
        if (oc.isNotEmpty()) {
            SectionLabel("One-click sign in")
            Text("Tap Connect, approve access on the service's own page, and you are back here connected. No keys to copy.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            Group {
                oc.forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                    val srv = OneClick.server(c); val on = OneClick.connected(c)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LogoTile(c.slug, c.name, 42.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(c.name, color = p.text, fontSize = 16.sp)
                            Text(when {
                                on -> "Connected" + (S.choice["connName:" + c.slug]?.let { " as $it" } ?: "") + " · " + srv!!.tools.length() + " tools ready"
                                srv != null && McpOAuth.signedIn(srv.id) -> "Signed in, tools not listed yet — tap Connect to retry"
                                srv != null && srv.status == "Sign-in needed" -> "Sign-in expired, tap Connect"
                                srv != null && srv.status.isNotBlank() && srv.status != "Opening sign-in" -> srv.status
                                else -> c.desc
                            }, color = if (on) p.green else p.muted, fontSize = 13.sp, maxLines = 1)
                        }
                        Text(if (on) "Disconnect" else "Connect", color = if (on) p.muted else p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(50)) else Modifier.background(p.text)).press {
                                if (on) OneClick.disconnect(c) else OneClick.connect(c)
                            }.padding(horizontal = 14.dp, vertical = 7.dp))
                    }
                }
            }
            SectionLabel("Connect with a token")
        }
        // One row per service: services with one-click sign-in above are NOT
        // repeated in the token list below (that duplicate made the page look fake).
        val oneClickSlugs = OneClick.list.map { it.slug }.toSet()
        val list = connectorCatalog.filter { it.slug !in oneClickSlugs }
        val shown = list.filter { q.isBlank() || it.name.contains(q, true) || it.cat.contains(q, true) || it.desc.contains(q, true) }
        if (shown.isEmpty()) Text("No connectors match \"" + q + "\"", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
        shown.groupBy { it.cat }.forEach { (cat, items) ->
            SectionLabel(cat)
            Group {
                items.forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                    val on = Links.connected(c.slug)
                    val bad = S.flag("conn:" + c.slug) && Links.state[c.slug] == "bad"
                    val ocOn = !on && OneClick.list.firstOrNull { it.slug == c.slug }?.let { OneClick.connected(it) } == true
                    Row(Modifier.stagger(i).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LogoTile(c.slug, c.name, 42.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(c.name, color = p.text, fontSize = 16.sp)
                            Text(when { on -> "Connected" + (S.choice["connName:" + c.slug]?.let { " as $it" } ?: ""); bad -> "Connection expired, reconnect"; ocOn -> "Connected (one-click sign-in above)"; else -> c.desc }, color = if (on || ocOn) p.green else if (bad) p.danger else p.muted, fontSize = 13.sp)
                        }
                        Text(if (on) "Disconnect" else if (bad) "Reconnect" else "Connect", color = if (on) p.muted else p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(50)) else Modifier.background(p.text)).press {
                                if (on) { Links.disconnect(c.slug); Toasts.show(c.name + " disconnected") } else Links.sheet = c.slug
                            }.padding(horizontal = 14.dp, vertical = 7.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    Links.sheet?.let { sl -> ConnectSheet(sl, connectorCatalog.firstOrNull { it.slug == sl }?.name ?: sl) { Links.sheet = null } }
}

// ---------------- home hero: rotating globe with orbiting app logos ----------------
private val heroSlugs = listOf("googlegemini", "github", "notion", "figma", "googledrive", "anthropic", "supabase", "vercel", "huggingface", "perplexity", "mistralai", "deepseek")

@Composable
fun HeroOrbit(modifier: Modifier = Modifier) {
    val p = pal
    val logos = heroSlugs.mapNotNull { Logos[it] }
    val painters = logos.map { rememberVectorPainter(it.vec) }
    val tints = logos.map { val c = Color(it.color); if (p.dark && c.luminance() < 0.12f) Color.White else c }
    val inf = rememberInfiniteTransition(label = "hero")
    val clock = inf.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "c")
    val lineC = p.text.copy(alpha = 0.10f); val tile = if (p.dark) Color(0xFF2A2926) else Color.White
    Box(modifier.size(260.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = clock.value; val c = Offset(size.width / 2f, size.height / 2f); val R = size.minDimension * 0.2f
            val spin = s * 0.35f; val tilt = 0.42f
            // sphere body with lighting
            drawCircle(Brush.radialGradient(listOf(Coral.copy(alpha = 0.30f), Coral.copy(alpha = 0.10f), Color.Transparent), c - Offset(R * 0.35f, R * 0.4f), R * 1.5f), R, c)
            drawCircle(Coral.copy(alpha = 0.35f), R, c, style = Stroke(1.2.dp.toPx()))
            // longitudes (rotating) and latitudes, projected orthographically with tilt
            for (k in 0 until 6) {
                val a = spin + k * PI.toFloat() / 6f
                val path = androidx.compose.ui.graphics.Path()
                for (j in 0..40) { val th = -PI.toFloat() / 2f + j * PI.toFloat() / 40f
                    val x = cos(th) * sin(a); val y = sin(th); val z = cos(th) * cos(a)
                    val py = y * cos(tilt) - z * sin(tilt)
                    val pt = Offset(c.x + x * R, c.y + py * R); if (j == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y) }
                drawPath(path, Coral.copy(alpha = 0.22f), style = Stroke(0.8.dp.toPx()))
            }
            for (k in 1..4) { val y = -0.8f + k * 0.32f; val rr = kotlin.math.sqrt(1f - y * y)
                val h = rr * R * sin(tilt) * 2f
                drawOval(Coral.copy(alpha = 0.18f), Offset(c.x - rr * R, c.y + y * R * cos(tilt) - h / 2f), Size(rr * R * 2f, h), style = Stroke(0.8.dp.toPx())) }
            // orbits
            val orbits = listOf(R * 1.55f to 0.5f, R * 2.2f to -0.32f)
            orbits.forEach { (r, _) -> drawOval(lineC, Offset(c.x - r, c.y - r * 0.38f), Size(r * 2f, r * 0.76f), style = Stroke(1.dp.toPx())) }
            val n = painters.size
            data class Pt(val pos: Offset, val z: Float, val i: Int)
            val pts = (0 until n).map { i ->
                val (r, speed) = orbits[i % 2]; val a = s * speed * 0.6f + i * 2f * PI.toFloat() / n * 2f
                Pt(Offset(c.x + cos(a) * r, c.y + sin(a) * r * 0.38f), sin(a), i)
            }.sortedBy { it.z }
            pts.forEach { pt ->
                val depth = (pt.z + 1f) / 2f; val sz = (22f + 10f * depth) * density
                // pulse travelling along the connection line to the centre
                drawLine(lineC, pt.pos, c, 1.dp.toPx())
                val f = ((s * 0.8f + pt.i * 0.37f) % 1f)
                drawCircle(Coral.copy(alpha = 0.8f * (1f - f) * (0.4f + 0.6f * depth)), 2.2.dp.toPx(), Offset(pt.pos.x + (c.x - pt.pos.x) * f, pt.pos.y + (c.y - pt.pos.y) * f))
                if (pt.z < -0.2f && kotlin.math.abs(pt.pos.x - c.x) < R) return@forEach   // hidden behind the globe
                drawCircle(Color.Black.copy(alpha = 0.10f * (0.5f + depth)), sz * 0.62f, pt.pos + Offset(0f, sz * 0.12f))
                drawCircle(tile.copy(alpha = 0.6f + 0.4f * depth), sz * 0.6f, pt.pos)
                translate(pt.pos.x - sz * 0.32f, pt.pos.y - sz * 0.32f) {
                    with(painters[pt.i]) { draw(Size(sz * 0.64f, sz * 0.64f), alpha = 0.55f + 0.45f * depth, colorFilter = ColorFilter.tint(tints[pt.i])) }
                }
            }
        }
        LumiMark(40.dp, spin = true, pulse = true)
    }
}
