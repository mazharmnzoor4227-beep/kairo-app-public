@file:OptIn(ExperimentalMaterial3Api::class)
package com.mazharansari.lumi

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun Refreshable(content: @Composable () -> Unit) {
    var r by remember { mutableStateOf(false) }; val sc = rememberCoroutineScope()
    PullToRefreshBox(r, { r = true; sc.launch { S.save(); r = false } }, Modifier.fillMaxSize()) { content() }
}

@Composable
fun TabHeader(title: String, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 10.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SearchField(v: String, ph: String, autofocus: Boolean = false, onChange: (String) -> Unit) {
    val fr = remember { FocusRequester() }
    if (autofocus) LaunchedEffect(Unit) { delay(250); runCatching { fr.requestFocus() } }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(pal.card).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Search, null, tint = pal.muted, modifier = Modifier.size(21.dp)); Spacer(Modifier.width(10.dp))
        BasicTextField(v, onChange, Modifier.weight(1f).focusRequester(fr), singleLine = true, textStyle = TextStyle(color = pal.text, fontSize = 16.sp), cursorBrush = SolidColor(Coral),
            decorationBox = { if (v.isEmpty()) Text(ph, color = pal.muted, fontSize = 16.sp); it() })
        if (v.isNotEmpty()) Icon(Ic.Close, "Clear", tint = pal.muted, modifier = Modifier.size(18.dp).clickable { onChange("") })
    }
}

// ---------------- search / all chats ----------------
@Composable
fun SearchScreen() {
    var q by remember { mutableStateOf("") }; val p = pal; var loading by remember { mutableStateOf(false) }
    // No fake skeleton: results are local and instant.
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().padding(start = 8.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Back") { S.pop() }
            Box(Modifier.weight(1f)) { SearchField(q, "Search chats", autofocus = true) { q = it } }
        }
        val chatVer = S.chats.size * 1000003L + S.chats.sumOf { it.msgs.size } + (S.chats.maxOfOrNull { it.updated } ?: 0L)
        val res = remember(q, chatVer) { S.allHistory.filter { q.isBlank() || it.title.contains(q, true) || it.msgs.any { m -> m.text.contains(q, true) } } }
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(vertical = 12.dp)) {
            if (loading) item { Skeleton(4, Modifier.padding(24.dp)) } else itemsIndexed(res, key = { _, c -> c.id }, contentType = { _, _ -> "chat" }) { i, c ->
                Row(Modifier.stagger(i).fillMaxWidth().clickable { c.unread = false; val bot = S.bot(c.botId); if (bot != null) S.push(Screen.BotChat(bot.id, c.id)) else if (c.projectId != null) S.push(Screen.ChatView(c.id)) else { S.incognito = false; S.currentChat = c.id; S.tab = 0; S.home() } }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Schedule, null, tint = p.muted, modifier = Modifier.size(18.dp))
                    Text(c.title, color = p.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                    Text(ago(c.updated), color = p.muted, fontSize = 13.sp)
                }
            }
            if (res.isEmpty() && !loading) item { EmptyState(Ic.Search, "No results", "Nothing in your chats matches \"" + q + "\".", Modifier.padding(top = 40.dp)) }
        }
    }
}

@Composable
fun AllChatsScreen() {
    val p = pal; var del by remember { mutableStateOf<Chat?>(null) }
    val chatVer = S.chats.size * 1000003L + S.chats.sumOf { it.msgs.size } + S.chats.count { it.pinned } * 131L + (S.chats.maxOfOrNull { it.updated } ?: 0L)
    val mainChats = remember(chatVer) { S.allHistory }
    Column(Modifier.fillMaxSize().popupBlurBackground(del != null)) {
        TopBar("Chats") { IconBtn(Ic.Search, "Search") { S.push(Screen.Search) } }
        Refreshable {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(mainChats, key = { _, c -> c.id }, contentType = { _, _ -> "chat" }) { i, c ->
                    Row(Modifier.stagger(i).fillMaxWidth().press(onLong = { del = c }) { c.unread = false; val bot = S.bot(c.botId); if (bot != null) S.push(Screen.BotChat(bot.id, c.id)) else if (c.projectId != null) S.push(Screen.ChatView(c.id)) else { S.incognito = false; S.currentChat = c.id; S.tab = 0; S.home() } }.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (c.pinned) Icon(IcR.PushPin, null, tint = p.muted, modifier = Modifier.padding(end = 10.dp).size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.title, color = p.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.msgs.lastOrNull()?.text ?: "", color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(ago(c.updated), color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
    del?.let { c -> ConfirmDialog("Delete chat?", "\"${c.title}\" will be permanently deleted.", "Delete", { del = null }) { S.chats.remove(c); if (S.currentChat == c.id) S.currentChat = null; S.save() } }
}

// ---------------- projects ----------------
@Composable
fun ProjectsTab(state: LazyListState, navPad: Dp) {
    val p = pal; var q by remember { mutableStateOf<String?>(null) }; var create by remember { mutableStateOf(false) }; var sortByName by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TabHeader("Projects") {
                IconBtn(Ic.Search, "Search projects") { q = if (q == null) "" else null }
                IconBtn(Ic.Tune, "Sort") { sortByName = !sortByName }
            }
            AnimatedVisibility(q != null) { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { SearchField(q ?: "", "Search projects", true) { q = it } } }
            Refreshable {
                val projVer = S.projects.size * 1000003L + S.projects.count { it.pinned } * 131L + (S.projects.maxOfOrNull { it.updated } ?: 0L)
                val all = remember(q, sortByName, projVer) { S.projects.filter { q.isNullOrBlank() || it.name.contains(q!!, true) }.let { l -> if (sortByName) l.sortedBy { it.name } else l.sortedByDescending { it.updated } } }
                val pinned = remember(all) { all.filter { it.pinned } }
                LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = navPad + 90.dp)) {
                    item { SectionLabel("Pinned") }
                    if (pinned.isEmpty()) item {
                        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.card).padding(22.dp)) {
                            Text("Pin projects you use often. They'll show here.", color = p.muted, fontSize = 14.sp)
                        }
                    } else itemsIndexed(pinned, key = { _, x -> "p" + x.id }, contentType = { _, _ -> "project" }) { i, x -> ProjectRow(x, i) }
                    item { SectionLabel("All") }
                    itemsIndexed(all, key = { _, x -> x.id }, contentType = { _, _ -> "project" }) { i, x -> ProjectRow(x, i + 1) }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = navPad + 16.dp)) { PillButton("New project", icon = Ic.Add) { create = true } }
    }
    if (create) NewProjectSheet { create = false }
}

@Composable
fun ProjectRow(x: Project, i: Int) {
    val p = pal
    Row(Modifier.stagger(i).fillMaxWidth().press(onLong = { x.pinned = !x.pinned; S.save() }) { S.push(Screen.ProjectDetail(x.id)) }.padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.FolderOpen, null, tint = p.text, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(x.name, color = p.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(x.desc, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(ago(x.updated), color = p.muted, fontSize = 13.sp)
    }
}

@Composable
fun NewProjectSheet(onDismiss: () -> Unit) {
    var n by remember { mutableStateOf("") }; var d by remember { mutableStateOf("") }; val h = haptic()
    Sheet(onDismiss) {
        PopupBlurBehind()
        SheetHeader("New project", onDismiss)
        Column(Modifier.padding(20.dp)) {
            OutlinedTextField(n, { n = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Spacer(12.dp)
            OutlinedTextField(d, { d = it }, Modifier.fillMaxWidth(), label = { Text("What are you working on?") }, minLines = 3, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Spacer(18.dp)
            PillButton("Create project", Modifier.fillMaxWidth()) {
                if (n.isNotBlank()) { h(Fx.H.SELECT); val pr = Project("p" + S.nid(), n.trim(), d.trim().ifEmpty { "No description" }, "", emptyList(), System.currentTimeMillis())
                    S.projects.add(pr); S.save(); onDismiss(); S.push(Screen.ProjectDetail(pr.id)) }
            }
        }
    }
}

@Composable
fun ProjectDetailScreen(id: String) {
    val x = S.projects.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { S.pop() }; return }
    val p = pal; var edit by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val chatVer = S.chats.size * 1000003L + S.chats.sumOf { it.msgs.size } + (S.chats.maxOfOrNull { it.updated } ?: 0L)
    val chats = remember(id, chatVer) { S.chats.filter { it.projectId == id && it.msgs.isNotEmpty() }.sortedByDescending { it.updated } }
    Box(Modifier.fillMaxSize().popupBlurBackground(edit || del)) {
        Column(Modifier.fillMaxSize()) {
            TopBar(x.name) {
                IconBtn(if (x.pinned) Ic.PushPin else Ic.PushPin, if (x.pinned) "Unpin" else "Pin", tint = if (x.pinned) Coral else p.text) { x.pinned = !x.pinned; S.save() }
                IconBtn(Ic.DeleteOutline, "Delete project") { del = true }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 200.dp)) {
                Text(x.desc, color = p.muted, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp))
                SectionLabel("Instructions")
                Group { SRow(x.instr.ifEmpty { "Add instructions to tailor replies in this project" }, Ic.Notes) { edit = true } }
                SectionLabel("Files")
                Group {
                    if (x.files.isEmpty()) SRow("No files yet", Ic.AttachFile, chevron = false)
                    x.files.forEachIndexed { i, f -> if (i > 0) Hair(); SRow(f, Ic.Description, chevron = false) }
                }
                SectionLabel("Chats")
                Group {
                    if (chats.isEmpty()) SRow("Start a chat below", Ic.ChatBubbleOutline, chevron = false)
                    chats.forEachIndexed { i, c -> if (i > 0) Hair(); SRow(c.title, Ic.ChatBubbleOutline, value = ago(c.updated)) { S.push(Screen.ChatView(c.id)) } }
                }
            }
        }
        Composer("Chat in ${x.name}", false, false, Modifier.align(Alignment.BottomCenter).imeLift(WindowInsets.ime, navPad).padding(bottom = navPad + 8.dp),
            onSend = { t -> val c = Chat("pc" + S.nid(), "New chat", projectId = id, updated = System.currentTimeMillis()); S.send(c, t); x.updated = c.updated; S.push(Screen.ChatView(c.id)) },
            onStop = {}, onPlus = {}, onVoice = {}, onModel = {})
    }
    if (edit) TextDialog("Project instructions", x.instr, { edit = false }) { x.instr = it; S.save() }
    if (del) ConfirmDialog("Delete project?", "\"${x.name}\" and its chats will be deleted.", "Delete", { del = false }) {
        S.chats.removeAll { it.projectId == id }; S.projects.remove(x); S.save(); S.pop() }
}

@Composable
fun ChatViewScreen(chatId: String) {
    val c = S.chat(chatId) ?: run { LaunchedEffect(Unit) { S.pop() }; return }
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    ChatPane(c, "Reply...", navPad, topPad = 110.dp, newChat = { c }, empty = {}, header = { Box(Modifier.background(pal.bg)) { TopBar(c.title) } })
}

// ---------------- bots ----------------
@Composable
fun BotsTab(state: LazyListState, navPad: Dp) {
    val p = pal; var menuFor by remember { mutableStateOf<Bot?>(null) }; var del by remember { mutableStateOf<Bot?>(null) }; var q by remember { mutableStateOf<String?>(null) }; var create by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().popupBlurBackground(menuFor != null || del != null)) {
        Column(Modifier.fillMaxSize()) {
            TabHeader("Bots") { IconBtn(Ic.Search, "Search bots") { q = if (q == null) "" else null } }
            AnimatedVisibility(q != null) { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { SearchField(q ?: "", "Search bots", true) { q = it } } }
            if (S.bots.isEmpty()) Column(Modifier.fillMaxSize().padding(bottom = navPad), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                BotAvatar(0, 88.dp, BotState.SLEEPING); Spacer(18.dp)
                Text("Create a bot with its own instructions and chat.", color = p.muted, fontSize = 15.sp); Spacer(18.dp)
                PillButton("Create bot", icon = Ic.Add) { create = true }
            } else Refreshable {
                val botVer = S.bots.size * 1000003L + S.bots.count { it.pinned } * 131L + S.chats.size * 17L + (S.chats.maxOfOrNull { it.updated } ?: 0L)
                val chatByBot = remember(botVer) { S.chats.filter { it.botId != null }.groupBy { it.botId }
                    .mapValues { (_, v) -> v.maxByOrNull { it.updated }!! } }
                val list = remember(q, botVer) { S.bots.filter { q.isNullOrBlank() || it.name.contains(q!!, true) }
                    .sortedWith(compareByDescending<Bot> { it.pinned }.thenByDescending { b -> chatByBot[b.id]?.updated ?: 0L }) }
                LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = navPad + 90.dp)) {
                    itemsIndexed(list, key = { _, b -> b.id }, contentType = { _, _ -> "bot" }) { i, b ->
                        val c = chatByBot[b.id]
                        Box {
                            Row(Modifier.stagger(i).fillMaxWidth().press(onLong = { menuFor = b }) { val bc = S.botChat(b); bc.unread = false; S.push(Screen.BotChat(b.id, bc.id)) }
                                .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                BotAvatar(b.avatar, 64.dp, if (S.streaming[c?.id ?: ""] == true) BotState.WORKING else BotState.DEFAULT, animate = false, bot = b)
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Text(b.name, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(c?.msgs?.lastOrNull()?.text ?: b.instr, color = p.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(c?.let { clock(it.updated) } ?: "", color = if (c?.unread == true) Coral else p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (b.pinned) Icon(IcR.PushPin, "Pinned", tint = p.muted, modifier = Modifier.size(18.dp))
                                        if (c?.unread == true) Box(Modifier.padding(start = 6.dp).size(10.dp).clip(CircleShape).background(Coral))
                                    }
                                }
                            }
                            DropdownMenu(menuFor == b, { menuFor = null }, shape = RoundedCornerShape(18.dp), containerColor = glassMenuColor(p.card), offset = androidx.compose.ui.unit.DpOffset(80.dp, 0.dp)) {
                                DropdownMenuItem({ Text("Edit") }, { menuFor = null; S.push(Screen.BotEdit(b.id)) }, leadingIcon = { Icon(Ic.Edit, null) })
                                DropdownMenuItem({ Text(if (b.pinned) "Unpin" else "Pin") }, { menuFor = null; b.pinned = !b.pinned; S.save() }, leadingIcon = { Icon(Ic.PushPin, null) })
                                if (!b.id.startsWith("expert-")) DropdownMenuItem({ Text("Delete", color = p.danger) }, { menuFor = null; del = b }, leadingIcon = { Icon(Ic.DeleteOutline, null, tint = p.danger) })
                            }
                        }
                    }
                }
            }
        }
        if (S.bots.isNotEmpty()) Row(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = navPad + 16.dp)) { PillButton("New bot", icon = Ic.Add) { create = true } }
    }
    if (create) BotCreateSheet { create = false }
    del?.let { b -> ConfirmDialog("Delete ${b.name}?", "The bot and its chat will be permanently deleted.", "Delete", { del = null }) {
        S.chats.removeAll { it.botId == b.id }; S.bots.remove(b); S.save() } }
}

@Composable
fun BotEditScreen(id: String?) {
    val b = S.bot(id); val p = pal; val h = haptic()
    var name by remember { mutableStateOf(b?.name ?: "") }; var instr by remember { mutableStateOf(b?.instr ?: "") }
    var av by remember { mutableIntStateOf(b?.avatar ?: 0) }
    var visiFig by remember { mutableStateOf(b?.let { visiFigureForBot(it) } ?: visiFigureForIndex(av)) }
    var visiMood by remember { mutableStateOf(b?.let { visiMoodForBot(it) } ?: "warm") }
    var visiForm by remember { mutableStateOf(b?.let { visiFormForBot(it) } ?: "figure") }
    // Real model only: "provider:model" from a connected provider, or "" = Auto. Old fake ids (lumi-*) become Auto.
    var model by remember { mutableStateOf(b?.model?.takeIf { it.contains(":") } ?: "") }
    LaunchedEffect(Unit) { if (S.providerKeys.isNotEmpty()) Llm.refreshAll(); Llm.ensureAntigravity() }
    val toolSel = remember { loadBotTools(id) }
    val brain = id?.let { BotBrain.get(it) ?: b?.let { bb -> BotBrain.seed(bb); BotBrain.get(it) } }
    var persona by remember { mutableStateOf(brain?.persona ?: "") }; var style by remember { mutableStateOf(brain?.style ?: "") }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (b == null) "New bot" else "Edit bot")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { VisiAvatar(visiFig, visiMood, visiForm, "idle", 104.dp) }
            VisiChoiceChips("Visi character", VISI_FIGURES, visiFig) { visiFig = it; av = VISI_FIGURES.indexOf(it).coerceAtLeast(0) }
            VisiChoiceChips("Resting mood", VISI_FEELINGS, visiMood) { visiMood = it }
            VisiChoiceChips("Form", listOf("figure", "ball"), visiForm) { visiForm = it }
            Spacer(12.dp)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Bot name") }, placeholder = { Text("e.g. Marketing Bot") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Spacer(12.dp)
            OutlinedTextField(instr, { instr = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp), label = { Text("Instructions") },
                placeholder = { Text("You are a marketing expert. Your job is...") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            SectionLabel("Model", Modifier.offset(x = (-20).dp))
            // Auto, or a real model from a connected provider (free and paid; paid ones are labelled).
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tok.r(20.dp))).background(p.card)) {
                Row(Modifier.fillMaxWidth().clickable { h(Fx.H.SELECT); model = "" }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("Best free model across your providers", color = p.muted, fontSize = 12.sp)
                    }
                    if (model.isEmpty()) Icon(Ic.Check, "Selected", tint = Coral, modifier = Modifier.size(18.dp))
                }
                if (Llm.agySignedIn()) {
                    HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                    Row(Modifier.fillMaxWidth().clickable { h(Fx.H.SELECT); model = Llm.AGY_SEL }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Antigravity", color = p.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Google sign-in · build work routes here automatically", color = p.muted, fontSize = 12.sp)
                        }
                        if (model == Llm.AGY_SEL) Icon(Ic.Check, "Selected", tint = Coral, modifier = Modifier.size(18.dp))
                    }
                }
                remember(Llm.cache.size) { Llm.cache.distinctBy { it.provider + ":" + it.id }.take(40) }.forEach { m ->
                    val id = m.provider + ":" + m.id
                    HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                    Row(Modifier.fillMaxWidth().clickable { h(Fx.H.SELECT); model = id }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, color = p.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((S.providers.firstOrNull { it.id == m.provider }?.name ?: m.provider) + if (m.paid) " · paid (your key)" else " · free", color = p.muted, fontSize = 12.sp)
                        }
                        if (model == id) Icon(Ic.Check, "Selected", tint = Coral, modifier = Modifier.size(18.dp))
                    }
                }
                if (Llm.cache.isEmpty() && !Llm.agySignedIn()) Text("No provider models yet. Connect a provider in Settings, Providers and its real models will appear here; until then this bot uses Auto.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
            BotToolsPicker(id ?: "new", toolSel)
            if (b != null) {
                SectionLabel("Brain", Modifier.offset(x = (-20).dp))
                Text("Who the bot is and how it works. Written automatically when the bot was created; edit freely.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                OutlinedTextField(persona, { persona = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Persona") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                Spacer(12.dp)
                OutlinedTextField(style, { style = it }, Modifier.fillMaxWidth().heightIn(min = 90.dp), label = { Text("Working style") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
                Text("Rewrite with AI", color = p.text, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).clickable {
                    S.choice.remove("brain:" + b.id); BotBrain.provision(b); Toasts.show("Rewriting the brain in the background"); S.pop() }.padding(vertical = 6.dp))
                val mem = remember(b.id, Memory.facts.size) { Memory.facts.filter { it.scope == "bot:" + b.id } }
                SectionLabel("Memory (" + mem.sumOf { it.text.length } + "/" + BotBrain.MEMORY_LIMIT + ")", Modifier.offset(x = (-20).dp))
                if (mem.isEmpty()) Text("Nothing remembered yet. The bot saves durable facts here as you chat.", color = p.muted, fontSize = 13.sp)
                mem.forEach { f -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.text, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("Remove", color = p.muted, fontSize = 13.sp, modifier = Modifier.clickable { Memory.remove(f) }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp))
                } }
            }
            Spacer(24.dp)
        }
        PillButton(if (b == null) "Create" else "Save", Modifier.padding(20.dp).fillMaxWidth().navigationBarsPadding()) {
            if (name.isBlank()) return@PillButton
            h(Fx.H.SELECT); Fx.chime()
            if (b == null) { val nb = Bot("b" + S.nid(), name.trim(), instr.trim().ifEmpty { "You are a helpful assistant." }, av, model.ifEmpty { Brain.modelFor(name, instr) }); S.bots.add(0, nb); S.choice["bot.visiFigure:" + nb.id] = visiFig; S.choice["bot.visiMood:" + nb.id] = visiMood; S.choice["bot.visiForm:" + nb.id] = visiForm; saveBotTools(nb.id, toolSel); BotBrain.provision(nb) }
            else { b.name = name.trim(); b.instr = instr.trim(); b.avatar = av; b.model = model; S.choice["bot.visiFigure:" + b.id] = visiFig; S.choice["bot.visiMood:" + b.id] = visiMood; S.choice["bot.visiForm:" + b.id] = visiForm; saveBotTools(b.id, toolSel)
                BotBrain.get(b.id)?.let { br -> if (persona.isNotBlank()) BotBrain.put(b.id, br.copy(persona = persona.trim(), style = style.trim())) }; S.chats.firstOrNull { it.botId == b.id }?.title = b.name }
            S.save(); S.pop()
        }
    }
}

@Composable
fun BotChatScreen(id: String, chatId: String = "") {
    val b = S.bot(id) ?: run { LaunchedEffect(Unit) { S.pop() }; return }
    val c = remember(id, chatId) { S.chat(chatId)?.takeIf { it.botId == b.id } ?: S.botChat(b) }; val p = pal
    LaunchedEffect(c.msgs.size) { c.unread = false }
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize()) {
    ChatPane(c, "Message ${b.name}", navPad, topPad = 110.dp, newChat = { c },
        empty = { Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // No static avatar here: the single draggable VisiBotCompanion is the avatar.
            Text(b.name, fontFamily = SerifF, fontSize = 26.sp, color = p.text); Spacer(8.dp)
            Text(b.instr, color = p.muted, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } },
        header = {
            Row(Modifier.fillMaxWidth().background(p.bg).statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 6.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.ArrowBack, "Back") { S.tab = 2; S.pop() }
                // Workstream 9: clean top bar — bot name only, no avatar here
                // (the avatar lives in the bot list and the draggable companion).
                Text(b.name, Modifier.weight(1f).padding(start = 10.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconBtn(Ic.Add, "New Session") { val ns = S.newBotSession(b); S.pop(); S.push(Screen.BotChat(b.id, ns.id)) }
                IconBtn(Ic.Edit, "Edit bot") { S.push(Screen.BotEdit(b.id)) }
            }
        })
    if (!VoiceUi.call) VisiBotCompanion(b, c, Modifier.align(Alignment.TopEnd).padding(top = 120.dp, end = 10.dp))
    }
}

// ---------------- artifacts ----------------
// Everything made in chats auto-saves here (see ArtifactAuto): projects, previews, live links,
// websites/apps, PDFs, videos, images and files, each with its real preview and tap-to-open.

fun artifactKindLabel(a: Artifact): String = when (a.kind) {
    "project" -> "Project"; "web" -> "Web preview"; "link" -> "Live link"; "code" -> "Code"
    "doc" -> "Document"; "pdf" -> "PDF"; "video" -> "Video"; "image" -> "Image"; "apk" -> "APK"
    else -> a.path.substringAfterLast('.', "").uppercase().ifBlank { "File" } + " file"
}

fun artifactKindIcon(a: Artifact) = when (a.kind) {
    "project" -> Ic.FolderOpen; "web" -> Ic.Globe; "link" -> Ic.Link; "code" -> Ic.Code
    "doc" -> Ic.Description; "pdf" -> Ic.Description; "video" -> Ic.Videocam; "image" -> Ic.Image
    "apk" -> Ic.PhoneAndroid; else -> Ic.AttachFile
}

/** Real thumbnail: PDF first page, video poster frame, the image itself, the site's favicon/logo,
 *  or the first lines of the code/doc. Never a fake drawing when the real thing exists. */
@Composable
fun ArtifactThumb(a: Artifact, modifier: Modifier) {
    val p = pal
    val file = remember(a.id, a.project, a.path) { ArtifactAuto.fileOf(a) }
    val logo = remember(a.id, a.project) {
        if (a.project.isBlank()) null else listOf("favicon.png", "logo.png", "icon.png", "apple-touch-icon.png",
            "public/favicon.png", "public/logo.png", "assets/logo.png", "assets/icon.png")
            .map { File(File(Projects.root, ProjectMeta.key(a.project)), it) }.firstOrNull { it.isFile }
    }
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.id, file?.path, file?.lastModified(), logo?.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    a.kind == "pdf" && file != null -> pdfPageBitmap26(file, 0, 520)?.asImageBitmap()
                    a.kind == "video" && file != null -> {
                        val r = MediaMetadataRetriever(); r.setDataSource(file.path)
                        val b = if (android.os.Build.VERSION.SDK_INT >= 27)
                            r.getScaledFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 640)
                        else r.getFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        r.release(); b?.asImageBitmap()
                    }
                    a.kind == "image" && file != null -> {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.path, o)
                        var sample = 1; while (o.outWidth / sample > 640) sample *= 2
                        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                    }
                    logo != null -> BitmapFactory.decodeFile(logo.path)?.asImageBitmap()
                    else -> null
                }
            }.getOrNull()
        }
    }
    Box(modifier.background(p.card2), contentAlignment = Alignment.Center) {
        val b = bmp
        when {
            b != null && (a.kind == "image" || a.kind == "video") ->
                Image(b, a.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            b != null && a.kind == "pdf" ->
                Image(b, a.title, Modifier.fillMaxHeight().padding(top = 10.dp), contentScale = ContentScale.Fit)
            b != null -> Image(b, a.title, Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
            a.kind == "link" && a.url.isNotBlank() -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Favicon.Icon(host26(a.url), 44.dp)
                Text(host26(a.url), color = p.muted, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, start = 10.dp, end = 10.dp))
            }
            (a.kind == "code" || a.kind == "doc" || a.kind == "web") && a.body.isNotBlank() ->
                Column(Modifier.fillMaxSize().background(if (a.kind == "doc") p.card else Color(0xFF0D1117)).padding(12.dp)) {
                    a.body.lineSequence().filter { it.isNotBlank() && !it.trimStart().startsWith(FENCE25) }.take(7).forEach { l ->
                        Text(l.trim().take(64), color = if (a.kind == "doc") p.muted else Color(0xFF9FB3C8),
                            fontSize = 10.5.sp, lineHeight = 15.sp, maxLines = 1, softWrap = false,
                            fontFamily = if (a.kind == "doc") null else androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(Coral.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center) {
                    Icon(artifactKindIcon(a), null, tint = Coral, modifier = Modifier.size(27.dp))
                }
                Text(artifactKindLabel(a), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (a.path.isNotBlank() && file == null && a.kind != "project" && a.kind != "web")
                    Text("File missing", color = p.danger, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (a.kind == "video") Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.94f)),
            contentAlignment = Alignment.Center) {
            Icon(Ic.PlayArrow, "Play video", tint = Color.Black, modifier = Modifier.size(20.dp))
        }
        Text(artifactKindLabel(a).uppercase(), color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

/** Jumps back to the chat this artifact was made in. */
fun openArtifactChat(a: Artifact) {
    val c = S.chat(a.chatId) ?: run { Toasts.show("That chat is no longer here"); return }
    S.incognito = false
    when {
        c.botId != null -> S.push(Screen.BotChat(c.botId, c.id))
        c.projectId != null -> S.push(Screen.ChatView(c.id))
        else -> { S.currentChat = c.id; S.tab = 0; S.home() }
    }
}

fun shareArtifact(ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, a: Artifact) {
    val f = ArtifactAuto.fileOf(a)
    when {
        f != null -> scope.launch {
            val ok = withContext(Dispatchers.IO) { shareFile26(ctx, f) }
            if (!ok) Toasts.show("Could not share this file")
        }
        a.kind == "project" || (a.kind == "web" && a.project.isNotBlank()) ->
            zipProject26(ctx, File(Projects.root, ProjectMeta.key(a.project)), a.project)
        a.url.isNotBlank() -> shareText(ctx, a.title, a.title + "\n" + a.url)
        a.body.isNotBlank() -> shareText(ctx, a.title, a.body)
        else -> Toasts.show("Nothing to share for this artifact")
    }
}

@Composable
fun ArtifactsTab(state: LazyListState, navPad: Dp) {
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf<String?>(null) }; var menu by remember { mutableStateOf(false) }
    var newest by remember { mutableStateOf(true) }; var filter by remember { mutableStateOf("All") }
    var menuFor by remember { mutableStateOf<Artifact?>(null) }; var del by remember { mutableStateOf<Artifact?>(null) }
    // Things made before auto-save existed (old chats, project folders, APKs) appear too.
    LaunchedEffect(Unit) { runCatching { ArtifactAuto.backfill() } }
    val filters = listOf("All", "Projects", "Files", "PDF", "Video", "Images", "Links", "Code & docs")
    fun inFilter(a: Artifact) = when (filter) {
        "Projects" -> a.kind == "project" || a.kind == "web"
        "Files" -> a.kind == "file" || a.kind == "apk"
        "PDF" -> a.kind == "pdf"; "Video" -> a.kind == "video"; "Images" -> a.kind == "image"
        "Links" -> a.kind == "link"; "Code & docs" -> a.kind == "code" || a.kind == "doc"
        else -> true
    }
    fun open(a: Artifact) {
        val i = S.artifacts.indexOfFirst { it.id == a.id }
        if (i >= 0) { S.artifacts[i] = a.copy(opened = System.currentTimeMillis()); S.save() }
        scope.launch {
            if (!ArtifactAuto.open(a)) Toasts.show("This " + artifactKindLabel(a).lowercase() +
                " is no longer on the phone. Long-press to delete the entry.")
        }
    }
    Box(Modifier.fillMaxSize().popupBlurBackground(menu || menuFor != null || del != null)) {
        Column(Modifier.fillMaxSize()) {
            TabHeader("Artifacts") {
                IconBtn(Ic.Search, "Search artifacts") { q = if (q == null) "" else null }
                Box { IconBtn(Ic.MoreVert, "More") { menu = true }
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = glassMenuColor(p.card)) {
                        DropdownMenuItem({ Text("Newest first") }, { newest = true; menu = false }, trailingIcon = { if (newest) Icon(Ic.Check, null, tint = Coral) })
                        DropdownMenuItem({ Text("Oldest first") }, { newest = false; menu = false }, trailingIcon = { if (!newest) Icon(Ic.Check, null, tint = Coral) })
                    } }
            }
            AnimatedVisibility(q != null) { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { SearchField(q ?: "", "Search artifacts", true) { q = it } } }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.width(12.dp))
                filters.forEach { f -> PillButton(f, solid = filter == f) { filter = f } }
                Spacer(Modifier.width(12.dp))
            }
            val artVer = S.artifacts.size * 1000003L + (S.artifacts.maxOfOrNull { it.opened } ?: 0L) +
                S.artifacts.sumOf { it.url.length + it.title.length }
            val list = remember(q, newest, filter, artVer) {
                S.artifacts.filter { a -> inFilter(a) && (q.isNullOrBlank() || a.title.contains(q!!, true) ||
                    a.project.contains(q!!, true) || a.url.contains(q!!, true) || artifactKindLabel(a).contains(q!!, true)) }
                    .let { if (newest) it.sortedByDescending { a -> a.created } else it.sortedBy { a -> a.created } }
            }
            if (list.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = navPad + 90.dp), contentAlignment = Alignment.Center) { EmptyState(Ic.FilterNone,
                if (S.artifacts.isEmpty()) "No artifacts yet" else "Nothing here",
                if (S.artifacts.isEmpty()) "Projects, previews, live links, PDFs, videos and files you make in chats are saved here automatically."
                else "No artifacts match this filter or search.",
                Modifier.padding(horizontal = 24.dp)) }
            else LazyVerticalGrid(columns = GridCells.Fixed(2), state = rememberLazyGridState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = navPad + 190.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(list, key = { _, a -> a.id }, contentType = { _, _ -> "artifact" },
                    span = { _, _ -> androidx.compose.foundation.lazy.grid.GridItemSpan(if (list.size == 1) 2 else 1) }) { i, a ->
                    Column(Modifier.stagger(i).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.card)
                        .press(onLong = { menuFor = a }) { open(a) }) {
                        Box {
                            ArtifactThumb(a, Modifier.fillMaxWidth().height(if (list.size == 1) 170.dp else 118.dp))
                            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                IconBtn(Ic.MoreVert, "Artifact options", tint = Color.White,
                                    bg = Color.Black.copy(alpha = 0.45f), size = 34.dp, iconSize = 18.dp) { menuFor = a }
                            }
                        }
                        Column(Modifier.padding(13.dp).height(84.dp)) {
                            Text(a.title, color = p.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
                            Text(artifactKindLabel(a) + "  ·  " + ago(a.created) +
                                (if (a.size > 0) "  ·  " + sizeLabel26(a.size) else ""),
                                color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp))
                            S.chat(a.chatId)?.title?.takeIf { it.isNotBlank() }?.let { t ->
                                Text(t, color = p.muted, fontSize = 11.5.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
        }
        Composer("Make a doc or deck", false, false, Modifier.align(Alignment.BottomCenter).imeLift(WindowInsets.ime, navPad).padding(bottom = navPad + 8.dp),
            onSend = { t -> val c = Chat("c" + S.nid(), "New chat", updated = System.currentTimeMillis()); S.incognito = false
                S.send(c, if (listOf("doc", "deck", "write").any { t.contains(it, true) }) t else "Write a doc: $t"); S.currentChat = c.id; S.tab = 0 },
            onStop = {}, onPlus = {}, onVoice = {}, onModel = {})
    }
    menuFor?.let { a ->
        Sheet({ menuFor = null }) {
            PopupBlurBehind()
            SheetHeader(a.title, { menuFor = null })
            Group {
                SRow("Open", Ic.OpenInNew, sub = artifactKindLabel(a)) { menuFor = null; open(a) }
                Hair()
                SRow("Details", Ic.Info) { menuFor = null; S.push(Screen.ArtifactView(a.id)) }
                Hair()
                SRow("Share", Ic.Share) { menuFor = null; shareArtifact(ctx, scope, a) }
                if (a.url.isNotBlank()) { Hair(); SRow("Copy link", Ic.Link, sub = a.url) { menuFor = null; copyText(ctx, a.url, "Link copied") } }
                if (a.chatId.isNotBlank() && S.chat(a.chatId) != null) { Hair(); SRow("Open chat", Ic.ChatBubbleOutline) { menuFor = null; openArtifactChat(a) } }
                Hair()
                SRow("Delete", Ic.DeleteOutline, danger = true) { menuFor = null; del = a }
            }
            Spacer(10.dp)
        }
    }
    del?.let { a -> ConfirmDialog("Delete artifact?",
        "\"${a.title}\" will be removed from Artifacts. The file or project itself stays on the phone.",
        "Delete", { del = null }) { S.removeArtifact(a.id); del = null } }
}

@Composable
fun ArtifactScreen(id: String) {
    val a = S.artifact(id) ?: run { LaunchedEffect(Unit) { S.pop() }; return }
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    LaunchedEffect(id) { val i = S.artifacts.indexOfFirst { it.id == id }
        if (i >= 0 && System.currentTimeMillis() - a.opened > 1000) { S.artifacts[i] = a.copy(opened = System.currentTimeMillis()); S.save() } }
    val file = remember(a.id, a.project, a.path) { ArtifactAuto.fileOf(a) }
    fun open() { scope.launch { if (!ArtifactAuto.open(a)) Toasts.show("This is no longer on the phone.") } }
    Column(Modifier.fillMaxSize().popupBlurBackground(menu || del)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 6.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.Close, "Close") { S.pop() }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(a.title, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artifactKindLabel(a) + "  ·  " + ago(a.created) + (if (a.size > 0) "  ·  " + sizeLabel26(a.size) else ""),
                    color = p.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconBtn(Ic.Share, "Share") { shareArtifact(ctx, scope, a) }
            Box { IconBtn(Ic.MoreVert, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = glassMenuColor(p.card)) {
                    if (a.url.isNotBlank()) DropdownMenuItem({ Text("Copy link") }, { menu = false; copyText(ctx, a.url, "Link copied") }, leadingIcon = { Icon(Ic.Link, null) })
                    if (a.chatId.isNotBlank() && S.chat(a.chatId) != null)
                        DropdownMenuItem({ Text("Open chat") }, { menu = false; openArtifactChat(a) }, leadingIcon = { Icon(Ic.ChatBubbleOutline, null) })
                    if (a.project.isNotBlank()) DropdownMenuItem({ Text("Open in Files") },
                        { menu = false; ProjectFiles.open(a.project, a.path.ifBlank { null }) }, leadingIcon = { Icon(Ic.FolderOpen, null) })
                    DropdownMenuItem({ Text("Delete", color = p.danger) }, { menu = false; del = true }, leadingIcon = { Icon(Ic.DeleteOutline, null, tint = p.danger) })
                } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))) { ArtifactThumb(a, Modifier.fillMaxWidth().height(190.dp)) }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                PillButton(when (a.kind) { "project", "web" -> "Preview"; "link" -> "Open link"; "pdf", "doc" -> "Read"; "video" -> "Play"; else -> "Open" },
                    icon = Ic.PlayArrow, modifier = Modifier.weight(1f)) { open() }
                PillButton("Share", icon = Ic.Share, solid = false, modifier = Modifier.weight(1f)) { shareArtifact(ctx, scope, a) }
                if (a.chatId.isNotBlank() && S.chat(a.chatId) != null)
                    PillButton("Chat", icon = Ic.ChatBubbleOutline, solid = false, modifier = Modifier.weight(1f)) { openArtifactChat(a) }
            }
            if (a.url.isNotBlank()) Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card)
                .clickable { copyText(ctx, a.url, "Link copied") }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Link, null, tint = Coral, modifier = Modifier.size(18.dp))
                Text(a.url, color = p.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 10.dp))
                Text("Copy", color = Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (a.project.isNotBlank()) Text("Project: " + a.project + (if (a.path.isNotBlank()) "  ·  " + a.path else ""),
                color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 10.dp))
            when {
                file != null && a.kind in listOf("pdf", "video", "image", "file", "apk", "3d") -> MadeFileCard26(file)
                a.kind == "doc" && a.body.isNotBlank() -> Column(Modifier.padding(top = 16.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp)).background(p.card).padding(22.dp)) {
                    remember(a.id, a.body) { a.body.lines() }.forEach { l ->
                        when {
                            l.startsWith("# ") -> Text(l.drop(2), fontFamily = SerifF, fontSize = 26.sp, color = p.text, modifier = Modifier.padding(bottom = 10.dp))
                            l.startsWith("## ") -> Text(l.drop(3), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                            l.isBlank() -> Spacer(6.dp)
                            else -> Text(l, fontSize = 16.sp, lineHeight = 24.sp, color = p.text)
                        }
                    }
                }
                (a.kind == "code" || a.kind == "web") && a.body.isNotBlank() -> Column(Modifier.padding(top = 16.dp)
                    .fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0D1117)).padding(14.dp)) {
                    a.body.lineSequence().take(120).forEach { l ->
                        Text(l.ifEmpty { " " }, color = Color(0xFFC9D1D9), fontSize = 11.5.sp, lineHeight = 16.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, softWrap = false)
                    }
                }
                a.path.isNotBlank() && file == null && a.kind !in listOf("project", "web", "link") ->
                    Text("The file behind this artifact is no longer on the phone. You can delete this entry from the menu.",
                        color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
    if (del) ConfirmDialog("Delete artifact?",
        "\"${a.title}\" will be removed from Artifacts. The file or project itself stays on the phone.",
        "Delete", { del = false }) { S.removeArtifact(id); S.pop() }
}

fun toHtml(a: Artifact): String = "<html><head><meta charset='utf-8'><title>" + a.title + "</title></head><body style='font-family:Georgia,serif;max-width:680px;margin:40px auto;padding:0 20px'>" +
    a.body.lines().joinToString("\n") { l -> when { l.startsWith("# ") -> "<h1>" + l.drop(2) + "</h1>"; l.startsWith("## ") -> "<h2>" + l.drop(3) + "</h2>"; l.isBlank() -> ""; else -> "<p>" + l + "</p>" } } + "</body></html>"

fun shareText(ctx: android.content.Context, name: String, body: String) {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, body), name))
}
