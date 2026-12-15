@file:OptIn(ExperimentalMaterial3Api::class)
package com.mazharansari.lumi

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Page(title: String, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, actions = actions)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp), content = content)
    }
}


@Composable
fun SettingsScreen() {
    val p = pal; var info by remember { mutableStateOf(false) }
    val go = { k: String -> S.push(Screen.Page(k)) }
    val scroll = rememberScrollState()
    val collapsed by remember { derivedStateOf { scroll.value > 90 } }
    val titleA by animateFloatAsState(if (collapsed) 1f else 0f, tween(180), label = "t")
    CompositionLocalProvider(LocalChevron provides false) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", Modifier.graphicsLayer { }, actions = { IconBtn(Ic.Info, "About", iconSize = 21.dp) { info = true } }, titleAlpha = titleA)
        Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = 28.dp)) {
            Text("Settings", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 14.dp).graphicsLayer { alpha = 1f - titleA })
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(22.dp))).background(p.card).press { go("account") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(52.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(S.fullName.ifBlank { "Your profile" }, color = p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text("Edit profile, photo and name", color = p.muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(14.dp))).background(p.card).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Key, null, tint = p.text, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (S.providerKeys.isEmpty()) "Connect a free AI key" else "${S.providerKeys.size} provider${if (S.providerKeys.size > 1) "s" else ""} connected",
                        color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (S.providerKeys.isEmpty()) "Gemini, Groq, OpenRouter & more" else "Auto-switch when a limit hits", color = p.muted, fontSize = 13.sp)
                }
                Box(Modifier.height(30.dp).clip(RoundedCornerShape(8.dp)).background(p.text).clickable { go("providers") }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(if (S.providerKeys.isEmpty()) "Connect" else "Manage", color = p.onText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            SectionLabel("AI & Connections")
            Group {
                SRow("Antigravity", Ic.AutoAwesome, sub = "Google sign-in for coding & builds") { go("antigravity") }; Hair()
                SRow("Connectors", Ic.Hub, sub = "GitHub, Notion, Google & connected apps") { go("connectors") }; Hair()
                SRow("Skills", Ic.AutoAwesome, sub = "Auto-routed skills for chat & bots", value = Skills.list.size.takeIf { it > 0 }?.toString()) { go("skills") }; Hair()
                SRow("Your ${Brand.NAME}", Ic.PersonOutline, sub = "Memory, work role & reply preferences") { go("assistant") }
            }
            SectionLabel("Appearance & Voice")
            Group {
                SRow("Customize", Ic.Palette, sub = "Theme, colours, fonts, visi avatars & motion") { go("customize") }; Hair()
                SRow("Voice & Live Call", Ic.GraphicEq, sub = "Gemini Live, Kokoro & natural speech") { go("voice") }; Hair()
                SRow(Brand.NAME + " Browser", Ic.Globe, sub = "Theme, address bar & search engine") { go("browsercustomize") }
            }
            SectionLabel("App & Privacy")
            Group {
                SRow("Capabilities", Ic.Tune, sub = "Web search, tools & approvals") { go("capabilities") }; Hair()
                SRow("Notifications", Ic.NotificationsNone) { go("notifications") }; Hair()
                SRow("Privacy & Data", Ic.Shield) { go("privacy") }; Hair()
                SRow("About & Diagnostics", Ic.PhoneAndroid) { go("app") }
            }
            SectionLabel("Developer (Advanced)")
            Group {
                SRow("Developer tools", Ic.Code, sub = "Axion Linux · Python, Node, C++, PHP…") { go("devtools") }; Hair()
                SRow("Terminal", Ic.Terminal, sub = "Linux shell — run commands directly") { go("terminal") }
            }
        }
    }
    }
    if (info) AlertDialog({ info = false }, confirmButton = { TextButton({ info = false }) { Text("OK", color = Coral) } }, containerColor = p.card,
        title = { Text(Brand.NAME, fontFamily = SerifF, color = p.text) }, text = { Text("Replies come from your connected AI providers.", color = p.muted) })
}

@Composable
fun ChoiceSheet(title: String, key: String, options: List<String>, def: String, onDismiss: () -> Unit) {
    val h = haptic(); val p = pal
    Sheet(onDismiss) {
        SheetHeader(title, onDismiss); Spacer(8.dp)
        Group { options.forEachIndexed { i, o -> if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
            SRow(o, trailing = { if (S.ch(key, def) == o) Icon(Ic.Check, null, tint = Coral) }) { h(Fx.H.SELECT); S.choice[key] = o; S.save(); onDismiss() } } }
    }
}

@Composable
fun SettingsPage(key: String) {
    val p = pal; val ctx = LocalContext.current; val h = haptic()
    var choice by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) }
    var defs by remember { mutableStateOf("") }
    fun pick(title: String, k: String, opts: List<String>) { choice = Triple(title, k, opts); defs = opts.first() }
    when (key) {
        "account" -> { var nameD by remember { mutableStateOf(false) }; var nickD by remember { mutableStateOf(false) }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null && Profile.save(ctx, uri)) h(Fx.H.MEDIUM) }
            Page("Profile") {
                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.press { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Avatar(112.dp)
                        Box(Modifier.align(Alignment.BottomEnd).size(34.dp).clip(CircleShape).background(p.card).border(1.dp, p.line, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Ic.PhotoCamera, "Change photo", tint = p.text, modifier = Modifier.size(18.dp)) }
                    }
                    Spacer(14.dp)
                    Text(S.fullName.ifBlank { "Your profile" }, color = p.text, fontSize = 22.sp, fontFamily = SerifF)
                    Text((if (S.nickname.isBlank()) "Add a name for the assistant to call you" else "The assistant calls you " + S.nickname), color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Choose photo", icon = Ic.Image, solid = true) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        if (Profile.file(ctx).exists() || Profile.ver < 0) PillButton("Remove", solid = false) { Profile.remove(ctx) }
                    }
                }
                Group { SRow("Name", Ic.PersonOutline, value = S.fullName) { nameD = true }; SRow("Nickname", Ic.Edit, value = S.nickname) { nickD = true } }
                Text("Your profile stays on this device. There is no account or sign-in.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
            }
            if (nameD) TextDialog("Name", S.fullName, { nameD = false }) { S.fullName = it; S.save() }
            if (nickD) TextDialog("Nickname", S.nickname, { nickD = false }) { S.nickname = it; S.save() }
        }
        "assistant" -> { var pref by remember { mutableStateOf(S.ch("prefs", "")) }
            Page("Your Assistant") {
                Group { SRow("What best describes your work?", Ic.WorkOutline, value = S.ch("work", "Business")) { pick("Your work", "work", listOf("Business", "Engineering", "Design", "Education", "Marketing", "Other")) } }
                SectionLabel("Personal preferences")
                OutlinedTextField(pref, { pref = it; S.choice["prefs"] = it; S.save() }, Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(min = 140.dp),
                    placeholder = { Text("e.g. keep answers short, use simple English") }, shape = RoundedCornerShape(18.dp), colors = fieldColors())
                Spacer(14.dp)
                Group { ToggleRow("memory", "Memory", "Learn facts you share and use saved memories in replies", Ic.History, true) }
            }
        }
        "capabilities" -> Page("Capabilities") {
            Group {
                ToggleRow("websearch", "Web search", "Let the model search the web (DuckDuckGo) and read pages when a question needs current information. Off: no web search or page fetching is offered to the model.", Ic.Language, true)
            }
            Spacer(14.dp)
            Group { SRow("Tool access", Ic.Build, value = S.ch("tools", "Auto")) { pick("Tool access", "tools", listOf("Auto", "Off")) }
                SRow("Always allowed tools", Ic.Check, sub = "View or revoke tools you chose Always for", value = Approvals.entries().size.takeIf { it > 0 }?.toString()) { S.push(Screen.Page("approvals")) } }
        }
        "notifications" -> Page("Notifications") {
            Group {
                ToggleRow("notifyDone", "Long task finished", "Notify when a reply that took a while finishes while you are in another app", Ic.NotificationsNone, true)
                Hair()
                ToggleRow("notifyApproval", "Approval requests", "Notify with Approve and Reject buttons when the agent needs your approval while you are in another app", Ic.NotificationsNone, true)
            }
            Spacer(14.dp)
            Group { SRow("System notification settings", Ic.Settings) { runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)) } } }
        }
        "privacy" -> { var clear by remember { mutableStateOf(false) }
            Page("Privacy") {
                Text("Your chats are stored only on this device. Incognito chats are never saved.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                Group {
                    SRow("Export data", Ic.Download) { shareText(ctx, "lumi-chats.txt", S.mainChats.joinToString("\n\n") { c -> "# " + c.title + "\n" + c.msgs.joinToString("\n") { (if (it.role == Role.USER) "You: " else Brand.NAME + ": ") + it.text } }) }; Hair()
                    SRow("Delete all chats", Ic.DeleteOutline, danger = true, chevron = false) { clear = true }
                }
            }
            if (clear) ConfirmDialog("Delete all chats?", "Every chat in your history will be deleted. Bots and projects are kept.", "Delete all", { clear = false }) {
                S.chats.removeAll { it.botId == null && it.projectId == null }; S.currentChat = null; S.save() }
        }
        "app" -> Page("App") {
            Group { SRow("Version", Ic.Info, value = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "", chevron = false); SRow("Diagnostics", Ic.Info, sub = "Version, keys status, logs; share a report") { S.push(Screen.Page("diagnostics")) }; SRow("Replay welcome", Ic.AutoAwesome) { S.flags["onboarded28"] = false; S.save(); S.stack.clear() }; SRow("Open-source licenses", Ic.Description) { S.push(Screen.Page("licenses")) }; Hair(); SRow("App info", Ic.PhoneAndroid) { runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) } } }
        }
        "voice" -> VoicePage2 { t, k, o -> pick(t, k, o) }
        "licenses" -> { val lic = remember { runCatching { ctx.assets.open("licenses/bot-avatars-LICENSE.txt").bufferedReader().readText() }.getOrDefault("") }
            val ring = remember { runCatching { ctx.assets.open("ring/LICENSE-voice-ring.txt").bufferedReader().readText() }.getOrDefault("") }
            val lucide = remember { runCatching { ctx.assets.open("licenses/keyline-LICENSE.txt").bufferedReader().readText() }.getOrDefault("") }
            Page("Open-source licenses") {
                listOf("Keyline Icons (MIT)" to ("UI icons: Keyline Icons, stroke style, from the app icon pack and github.com/keyline-icons/keyline-icons (icons/stroke/).\n\n" + lucide),
                    "LobeHub Icons (MIT)" to "AI provider logos from @lobehub/icons-static-svg. MIT License, Copyright (c) LobeHub. Permission is hereby granted, free of charge, to any person obtaining a copy of this software, to deal in the Software without restriction, subject to including the copyright notice and this permission notice. THE SOFTWARE IS PROVIDED AS IS, WITHOUT WARRANTY OF ANY KIND.",
                    "gilbarbara/logos (CC0 1.0)" to "Slack, OneDrive, LinkedIn, monday.com and VS Code marks from github.com/gilbarbara/logos, released under CC0 1.0.",
                    "libraries.dev packages (MIT)" to "Ported to Compose from the original sources: thinking-orbs 0.3.2, border-beam 1.4.1, img-fx 0.5.1 and bot-avatars 0.2.2 (Copyright (c) 2026 Jakub Antalik). MIT License. Permission is hereby granted, free of charge, to any person obtaining a copy of this software, to deal in the Software without restriction, subject to including the copyright notice and this permission notice. THE SOFTWARE IS PROVIDED AS IS, WITHOUT WARRANTY OF ANY KIND.",
                    "svgl (MIT)" to "Canva mark from github.com/pheralb/svgl, MIT License, Copyright (c) pheralb. Brand marks remain trademarks of their owners.",
                    "Simple Icons (CC0 1.0)" to "Brand logos come from Simple Icons, dedicated to the public domain under CC0 1.0 Universal. https://simpleicons.org\n\nAll product names, logos and brands are trademarks of their respective owners. They are used only to identify the services; their use does not imply endorsement or affiliation.",
                    "bot-avatars 0.2.2 (shapes, colours and face anchors of the bot avatars)" to lic,
                    "voice-ring 0.2.0 (MIT, live call visual)" to ("The live-call ring is voice-ring by Jakub Antalik (libraries.dev), bundled unmodified in assets/ring with React (MIT). The native fallback ring is a Compose port.\n\n" + ring),
                    "Lip-sync level analysis" to "The audio level analysis used for the call visual (yachiyo/LipSync.kt) is adapted from yachiyo-claw (github.com/Wayne1145/yachiyo-claw), licensed GPL-3.0.",
                    "Line Waves (React Bits)" to "The first-run background is a native Compose re-implementation of the Line Waves background from React Bits (https://reactbits.dev/backgrounds/line-waves), written for this app; no React Bits code is bundled.",
                    "Haze by Chris Banes (glass blur)" to "Licensed under the Apache License, Version 2.0. https://www.apache.org/licenses/LICENSE-2.0",
                    "AndroidX / Jetpack Compose" to "Licensed under the Apache License, Version 2.0.").forEach { (n, t) ->
                    SectionLabel(n)
                    Text(t, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.card).padding(14.dp))
                }
            } }
        "agents" -> AgentsPage()
        "antigravity" -> AntigravityPage()
        "providers" -> ProvidersPage()
        "diagnostics" -> DiagnosticsPage()
        "approvals" -> ApprovalsPage()
        "memory" -> MemoryPage()
        "skills" -> SkillsPage()
        "mcp" -> McpPage()
        "howconnect" -> HowItConnectsPage()
        "connectors" -> ConnectorsPageAuthorize()
        "devtools" -> DevToolsReal()
        "browser" -> BrowserPage()
        "browsercustomize" -> BrowserCustomizePage()
        "terminal" -> TerminalPage()
        "preview" -> PreviewPage()
        "codeview" -> CodeViewerPage25()
        "projectfiles" -> ProjectFilesPage()
        "customize" -> CustomizePage()
        else -> if (key.startsWith("connector:")) ConnectorDetailPage(key.removePrefix("connector:")) else Page(key) {}
    }
    choice?.let { (t, k, o) -> ChoiceSheet(t, k, o, defs) { choice = null } }
}

@Composable
fun ThemeThumb(m: ThemeMode) {
    Canvas(Modifier.fillMaxSize()) {
        fun paint(pl: Pal) { drawRect(pl.bg); drawRoundRect(pl.card, Offset(size.width * .14f, size.height * .18f), androidx.compose.ui.geometry.Size(size.width * .72f, size.height * .14f), androidx.compose.ui.geometry.CornerRadius(12f))
            drawRoundRect(pl.bubble, Offset(size.width * .4f, size.height * .42f), androidx.compose.ui.geometry.Size(size.width * .46f, size.height * .1f), androidx.compose.ui.geometry.CornerRadius(12f))
            drawRoundRect(pl.muted.copy(alpha = .5f), Offset(size.width * .14f, size.height * .6f), androidx.compose.ui.geometry.Size(size.width * .6f, size.height * .05f), androidx.compose.ui.geometry.CornerRadius(8f))
            drawRoundRect(pl.card, Offset(size.width * .1f, size.height * .8f), androidx.compose.ui.geometry.Size(size.width * .8f, size.height * .11f), androidx.compose.ui.geometry.CornerRadius(30f)) }
        when (m) {
            ThemeMode.LIGHT -> paint(LightPal); ThemeMode.DARK -> paint(DarkPal)
            ThemeMode.SYSTEM -> { paint(LightPal); val tri = Path().apply { moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawContext.canvas.save(); drawContext.canvas.clipPath(tri); paint(DarkPal); drawContext.canvas.restore() }
        }
    }
}

// ---------------- providers ----------------
@Composable
fun ProvidersPage() {
    val p = pal; val ctx = LocalContext.current; val h = haptic(); val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }; var base by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf<String?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var open by remember { mutableStateOf<String?>(null) }; var sheet by remember { mutableStateOf<String?>(null) }; var keysFor by remember { mutableStateOf<String?>(null) }
    // Connect Free Key deep link: Gemini/Groq cards auto-expand on arrival.
    val focus = remember { S.choice.remove("providersFocus")?.split(",")?.map { it.trim() }?.toSet() ?: emptySet() }
    // Mistral/Cohere/Together keys have no identifying prefix and "sk-" can be OpenAI or DeepSeek:
    // those are never guessed - the user picks the provider, then the key is verified with it.
    var picked by remember { mutableStateOf<String?>(null) }
    var pq by remember { mutableStateOf("") }
    val autoId = if (key.isBlank()) null else S.detectKnown(key)
    val ambiguous = key.isNotBlank() && autoId == null
    val detected = S.providers.firstOrNull { it.id == (picked ?: autoId ?: if (key.trim().startsWith("sk-")) "openai" else null) }
    fun openUrl(u: String) { if (u.isNotEmpty()) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
    fun connect() {
        val d = detected ?: run { error = "This key has no provider prefix (Mistral, Cohere and Together keys look like this). Pick its provider above first - it will not be saved under a guessed provider."; return }
        if (d.id == "custom" && !base.startsWith("http")) { error = "Add the base URL for a custom provider."; return }
        error = null; connecting = d.id
        scope.launch {
            // Auto-detect stays, but the key is checked with the provider before it is saved:
            // a wrong key shows an error here instead of a false "Connected".
            val k = key.trim()
            Llm.verify(d.id, if (d.id == "ollama") "" else k, if (d.id == "ollama") k else base)
                .onSuccess { models ->
                    if (Vault.key(d.id) != null && Vault.key(d.id) != k && d.id != "custom" && d.id != "ollama") { if (Vault.addExtra(d.id, k)) { Llm.keyState[d.id] = "verified"; Toasts.show(d.name + ": added as account " + Vault.keys(d.id).size + ". Requests rotate on rate limits."); key = "" } else error = "This key is already saved." }
                    else if (Vault.put(d.id, k, base)) { Llm.keyState[d.id] = "verified"; h(Fx.H.MEDIUM); Fx.chime(); open = d.id
                        if (models.isNotEmpty()) Llm.put(d.id, models)
                        Toasts.show("Connected · " + d.name + if (models.isNotEmpty()) " · " + models.size + (if (d.id in Llm.PAID_ONLY) " paid models" else " free models") else "")
                        key = ""; base = "" } else error = "Secure storage is unavailable on this device."
                }
                .onFailure { error = it.message ?: "Could not verify this key. It was not saved." }
            connecting = null }
    }
    keysFor?.let { ProviderKeysSheet(it) { keysFor = null } }
    // Fresh check on open: a revoked/expired key must stop saying Connected.
    LaunchedEffect(Unit) { Llm.verifySaved() }
    Page("Providers") {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(22.dp))).background(p.card).clickable { OpenRouterAuth.start(ctx) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (OpenRouterAuth.busy) "Waiting for OpenRouter" else when (Llm.keyState["openrouter"]) { "verified" -> "OpenRouter connected"; "checking" -> "OpenRouter — checking saved key…"; "rejected" -> "OpenRouter key rejected — sign in again"; "unreachable" -> "OpenRouter — could not check (internet?)"; else -> "Sign in with OpenRouter" }, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("One tap, no copying keys. Uses OpenRouter's official sign-in; the key it creates is saved on this phone.", color = p.muted, fontSize = 13.sp)
            }
            Icon(Ic.OpenInNew, null, tint = p.muted, modifier = Modifier.size(20.dp))
        }
        Text("Paste any API key: Axion detects the provider and picks the best model by itself. Add several; when one hits its limit, Axion switches to the next automatically. Keys are stored encrypted on this device only.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Tok.r(22.dp))).background(p.card).padding(16.dp)) {
            OutlinedTextField(key, { key = it.trim(); error = null; picked = null }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(16.dp), colors = fieldColors())
            AnimatedVisibility(key.isNotBlank()) {
                Column {
                    if (ambiguous) {
                        Text(if (key.trim().startsWith("sk-")) "A key starting with sk- can be OpenAI or DeepSeek. Which one is it?"
                             else "This key has no provider prefix. Which provider is it for?",
                            color = p.text, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                        Row(Modifier.padding(top = 8.dp).fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (if (key.trim().startsWith("sk-")) listOf("openai", "deepseek") else listOf("mistral", "cohere", "together", "deepseek", "custom"))
                                .mapNotNull { id -> S.providers.firstOrNull { it.id == id } }.forEach { pr ->
                                    val sel = detected?.id == pr.id
                                    Text(pr.name, Modifier.clip(RoundedCornerShape(50)).background(if (sel) p.text else p.card2)
                                        .clickable { picked = pr.id; error = null }.padding(horizontal = 12.dp, vertical = 8.dp),
                                        color = if (sel) p.onText else p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                }
                        }
                    } else Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        detected?.let { ProvMark(it, 26.dp) }; Text("  Detected: ${detected?.name ?: ""}", color = p.text, fontSize = 14.sp)
                    }
                    if (detected?.id == "custom") OutlinedTextField(base, { base = it.trim() }, Modifier.padding(top = 10.dp).fillMaxWidth(), label = { Text("Base URL") }, placeholder = { Text("https://api.example.com/v1") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                }
            }
            error?.let { Text(it, color = p.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(12.dp)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (key.isBlank()) p.card2 else p.text).clickable(enabled = key.isNotBlank() && connecting == null) { connect() }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(connecting != null, label = "c") { c -> if (c) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = p.onText, strokeWidth = 2.dp); Text("  Checking key...", color = p.onText, fontSize = 15.sp) }
                    else Text("Connect", color = if (key.isBlank()) p.muted else p.onText, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(Tok.r(12.dp))).background(p.card).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Search, null, tint = p.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (pq.isEmpty()) Text("Search providers", color = p.muted, fontSize = 15.sp)
                androidx.compose.foundation.text.BasicTextField(pq, { pq = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = p.text, fontSize = 15.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(p.text), modifier = Modifier.fillMaxWidth())
            }
        }
        // Connected providers first, then the rest by Free / Paid (Mazhar 2026-12-15).
        listOf("Connected", "Needs attention", "Free", "Paid").forEach { label ->
            val rows = S.providers.filter { pr -> (pq.isBlank() || pr.name.contains(pq, true)) && when (label) {
                // Connected = provider accepted the key on a fresh check, nothing less.
                "Connected" -> S.providerKeys[pr.id] != null && Llm.keyState[pr.id] == "verified"
                "Needs attention" -> S.providerKeys[pr.id] != null && Llm.keyState[pr.id] != "verified"
                "Free" -> pr.free && S.providerKeys[pr.id] == null
                else -> !pr.free && S.providerKeys[pr.id] == null } }
            if (rows.isNotEmpty()) {
            SectionLabel(label)
            Group {
                rows.forEachIndexed { i, pr ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), 0.6.dp, p.line)
                    val masked = S.providerKeys[pr.id]
                    Column(Modifier.animateContentSize(sp3())) {
                        Row(Modifier.fillMaxWidth().clickable { if (masked != null) keysFor = pr.id else sheet = pr.id }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProvMark(pr, 42.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(pr.name, color = p.text, fontSize = 16.sp)
                                if (masked == null && pr.keyUrl.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(6.dp)).clickable { openUrl(pr.keyUrl) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Get key", color = Color(0xFF5B8CFF), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Icon(Ic.OpenInNew, null, tint = Color(0xFF5B8CFF), modifier = Modifier.size(13.dp).padding(start = 3.dp))
                                    Text("  ·  " + if (pr.free) "free tier" else "paid", color = p.muted, fontSize = 14.sp)
                                }
                                Text(if (masked != null) masked + when (Llm.keyState[pr.id]) {
                                    "verified" -> " · verified just now"
                                    "checking" -> " · checking with " + pr.name + "…"
                                    "rejected" -> " · key rejected — tap to fix"
                                    "unreachable" -> " · could not check — internet?"
                                    else -> " · not checked yet" }
                                else if (pr.id == "custom") "Any OpenAI-compatible endpoint" else "Not connected",
                                color = if (masked != null && Llm.keyState[pr.id] == "rejected") p.danger
                                    else if (masked != null && Llm.keyState[pr.id] == "verified") p.green else p.muted, fontSize = 13.sp)
                            }
                            if (masked != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Vault.keys(pr.id).size.let { if (it > 1) "$it keys" else "1 key" }, color = p.green, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.green.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp))
                                Spacer(Modifier.width(6.dp))
                                Icon(Ic.CheckCircle, "Connected", tint = p.green, modifier = Modifier.size(20.dp))
                            } else Text("Connect", color = p.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        if (open == pr.id || pr.id in focus) Column(Modifier.padding(start = 64.dp, end = 16.dp, bottom = 14.dp)) {
                            if (masked != null) {
                                Text("Models", color = p.muted, fontSize = 13.sp)
                                pr.models.forEach { m -> val sel = S.model == pr.id + ":" + m
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { h(Fx.H.SELECT); S.model = pr.id + ":" + m; S.save() }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(m, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f)); if (sel) Icon(Ic.Check, null, tint = Coral, modifier = Modifier.size(18.dp)) } }
                                Spacer(8.dp)
                            }
                            if (masked == null) {
                                OutlinedTextField(key, { key = it.trim(); error = null; picked = pr.id }, Modifier.fillMaxWidth(), label = { Text(pr.name + " API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(16.dp), colors = fieldColors())
                                Spacer(8.dp)
                                PillButton(if (connecting == pr.id) "Checking key..." else "Connect " + pr.name, icon = Ic.Key) { picked = pr.id; connect() }
                                Spacer(8.dp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (masked != null) PillButton("Add another key", icon = Ic.Add) { keysFor = pr.id }
                                if (pr.keyUrl.isNotEmpty()) PillButton("Get Key", icon = Ic.OpenInNew, solid = false) { openUrl(pr.keyUrl) }
                                if (masked != null) PillButton("Remove", icon = Ic.LinkOff, solid = false) { h(Fx.H.MEDIUM); Vault.remove(pr.id); if (S.model.startsWith(pr.id + ":")) S.model = ""; S.save() }
                            }
                            if (masked != null) Text("Tap the provider row to see all its keys. Requests rotate across keys automatically.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
            }
        }
        // Coding agents live inside Providers (Mazhar): one clean place for
        // keys and the agents that use them. INSIDE Page: outside it had no
        // status-bar inset and no scroll, so it overlapped the clock and the
        // page felt stuck (2.9.20 screenshot).
        SectionLabel("Agents")
        AgentsSection()
    }
    sheet?.let { id -> S.providers.firstOrNull { it.id == id }?.let { ProviderSheet(it) { sheet = null } } }
}

@Composable
fun ProvMark(pr: Provider, size: androidx.compose.ui.unit.Dp) = LogoTile(if (BrandMarks.all.containsKey(pr.id)) pr.id else provSlug[pr.id] ?: "", pr.name, size)
