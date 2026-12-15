package com.mazharansari.lumi

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/* v1.8 pack ports: 01 attach sheet / chips / PDF card / share sheet, 08 create-bot sheet, ghost accept chip. */

/** [slug] = bundled real brand logo (Logos/BrandMarks) shown instead of the generic [icon]; share targets use it. */
class AttachOpt(val label: String, val icon: ImageVector, val slug: String = "", val onClick: () -> Unit)

/** Pack 01 "Add to message" sheet: 4-column grid of tiles. */
@Composable
fun AttachSheet(opts: List<AttachOpt>, onDismiss: () -> Unit) {
    val p = pal
    Sheet(onDismiss) {
        PopupBlurBehind()
        SheetHeader("Add to message", onDismiss)
        Spacer(Modifier.height(6.dp))
        opts.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                row.forEach { o ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).press { onDismiss(); o.onClick() }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Coral.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                            Icon(o.icon, null, tint = Coral, modifier = Modifier.size(24.dp)) }
                        Text(o.label, color = p.text, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

fun attIcon(a: String): ImageVector = when {
    a.endsWith(".pdf", true) -> Ic.Description
    a.startsWith("Photo") || a.startsWith("Camera") || a.endsWith(".png", true) || a.endsWith(".jpg", true) -> Ic.Image
    a.startsWith("Location") -> Ic.LocationOn
    a.startsWith("Web") -> Ic.Globe
    a.endsWith(".mp3", true) || a.endsWith(".m4a", true) || a.endsWith(".wav", true) || a.startsWith("Audio") -> Ic.GraphicEq
    else -> Ic.Description
}

/** Pack 01 removable chips above the composer input. */
@Composable
fun AttachChips(items: MutableList<String>) {
    val p = pal
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 4.dp, top = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.toList().forEach { a ->
            Row(Modifier.clip(RoundedCornerShape(50)).background(p.card2).border(0.6.dp, p.line, RoundedCornerShape(50)).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(attIcon(a), null, tint = Coral, modifier = Modifier.size(16.dp))
                Text(a, fontSize = 13.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp).padding(start = 6.dp))
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { items.remove(a) }, contentAlignment = Alignment.Center) {
                    Icon(Ic.Close, "Remove " + a, tint = p.muted, modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

/** Splits the "\n[a, b]" attachment suffix that the composer appends. */
fun splitAtts(t: String): Pair<String, List<String>> {
    val i = t.lastIndexOf("\n[")
    if (!t.endsWith("]")) return t to emptyList()
    if (i < 0) return if (t.startsWith("[")) "" to t.substring(1, t.length - 1).split(", ").filter { it.isNotBlank() } else t to emptyList()
    return t.substring(0, i) to t.substring(i + 2, t.length - 1).split(", ").filter { it.isNotBlank() }
}

@Composable
fun AttCard(a: String) {
    if (a.endsWith(".pdf", true)) { PdfCard(a); return }
    val p = pal
    Row(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(16.dp)).background(p.card).border(0.6.dp, p.line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(attIcon(a), null, tint = Coral, modifier = Modifier.size(18.dp))
        Text(a, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp).padding(start = 8.dp))
    }
}

/** Pack 01 PDF preview card: file tile, name and meta, page thumbnail, Open / Share. */
@Composable
fun PdfCard(name: String) {
    val p = pal; var share by remember { mutableStateOf(false) }
    val pages = remember(name) { 2 + abs(name.hashCode() % 11) }
    Column(Modifier.padding(bottom = 6.dp).width(260.dp).clip(RoundedCornerShape(18.dp)).background(p.card).border(0.6.dp, p.line, RoundedCornerShape(18.dp))) {
        Box(Modifier.fillMaxWidth().height(118.dp).background(p.card2).padding(horizontal = 40.dp, vertical = 12.dp)) {
            Column(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(Color.White).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(0.6f).height(7.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF2B2B33)))
                listOf(1f, 0.92f, 0.97f, 0.7f, 0.88f, 0.5f).forEach { w -> Box(Modifier.fillMaxWidth(w).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFD5D5DD))) }
            }
        }
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(p.danger.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Text("PDF", color = p.danger, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(name, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("PDF · " + pages + " pages", color = p.muted, fontSize = 12.sp)
            }
            IconBtn(Ic.Share, "Share") { share = true }
        }
    }
    if (share) ShareSheet(name) { share = false }
}

private class ShareOpt(val label: String, val icon: ImageVector, val slug: String = "", val act: () -> Unit)

/** Share sheet grid: every target shows its REAL brand logo and really shares. The old sheet drew a
 *  chat bubble for WhatsApp and an arrow for Telegram, and Save/Print/Copy-link were toast-only fakes
 *  (the link was invented) — those are gone; "More" is the real Android chooser for everything else. */
@Composable
fun ShareSheet(text: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    fun send(pkg: String?, app: String) = runCatching {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (pkg != null) i.setPackage(pkg)
        ctx.startActivity(if (pkg == null) Intent.createChooser(i, "Share") else i)
    }.onFailure { Toasts.show(app + " isn't installed") }
    val opts = listOf(
        ShareOpt("WhatsApp", Ic.ChatBubbleOutline, "whatsapp") { send("com.whatsapp", "WhatsApp") },
        ShareOpt("Telegram", Ic.ArrowForward, "telegram") { send("org.telegram.messenger", "Telegram") },
        ShareOpt("Gmail", Ic.Mail, "gmail") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("com.google.android.gm").putExtra(Intent.EXTRA_TEXT, text)) }
                .recoverCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_TEXT, text)) }
                .onFailure { Toasts.show("No email app") } },
        ShareOpt("X", Ic.Share, "x") { send("com.twitter.android", "X") },
        // No app toast on Android 13+: the system clipboard popup is the one confirmation (no double copy).
        ShareOpt("Copy text", Ic.ContentCopy) { copySilent(ctx, Brand.NAME, text); if (android.os.Build.VERSION.SDK_INT < 33) Toasts.show("Copied") },
        ShareOpt("More", Ic.MoreHoriz) { send(null, "Share") })
    AttachSheetLike("Share", opts.map { AttachOpt(it.label, it.icon, it.slug, it.act) }, onDismiss)
}

@Composable
private fun AttachSheetLike(title: String, opts: List<AttachOpt>, onDismiss: () -> Unit) {
    val p = pal
    Sheet(onDismiss) {
        PopupBlurBehind()
        SheetHeader(title, onDismiss)
        Spacer(Modifier.height(6.dp))
        opts.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                row.forEach { o ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).press { onDismiss(); o.onClick() }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(p.card2), contentAlignment = Alignment.Center) {
                            val logo = Logos[o.slug]; val mk = BrandMarks.all[o.slug]
                            when {
                                mk != null -> Icon(mk.vec, o.label, tint = if (mk.mono) p.text else Color.Unspecified, modifier = Modifier.size(26.dp))
                                logo != null -> Icon(logo.vec, o.label, tint = if (o.slug == "x") p.text else Color(logo.color), modifier = Modifier.size(26.dp))
                                else -> Icon(o.icon, null, tint = p.text, modifier = Modifier.size(22.dp))
                            }
                        }
                        Text(o.label, color = p.text, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** Ghost suggestion accept chip: tap it, or swipe it sideways, to take the suggestion (Tab still works). */
@Composable
fun GhostAccept(full: String?, typed: String, onAccept: (String) -> Unit) {
    val p = pal
    var last by remember { mutableStateOf("") }
    if (full != null) last = full
    AnimatedVisibility(full != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        var drag by remember { mutableFloatStateOf(0f) }
        Row(Modifier.padding(start = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(50)).background(Coral.copy(alpha = 0.10f))
            .pointerInput(last) { detectHorizontalDragGestures(onDragEnd = { if (abs(drag) > 48f) onAccept(last); drag = 0f }) { _, d -> drag += d } }
            .clickable { onAccept(last) }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.ArrowForward, null, tint = Coral, modifier = Modifier.size(16.dp))
            Text(if (last.length > typed.length) last.substring(minOf(typed.length, last.length)) else last, color = p.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 6.dp))
            Text("  tap or swipe", color = p.muted, fontSize = 11.sp)
        }
    }
}

/** Pack 08 create-bot sheet: 6-column avatar picker, name, instruction, Create. */
@Composable
fun BotCreateSheet(onDismiss: () -> Unit) {
    val p = pal; val h = haptic()
    var name by remember { mutableStateOf("") }; var instr by remember { mutableStateOf("") }; var av by remember { mutableIntStateOf(0) }
    Sheet(onDismiss) {
        PopupBlurBehind()
        SheetHeader("New bot", onDismiss)
        Column(Modifier.padding(horizontal = 20.dp).imePadding()) {
          // Fields scroll, Create button sticky at bottom — a long
          // instruction must never push the button off screen.
          Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { BotAvatar(av, 80.dp, BotState.DEFAULT, mouth = true) }
            Text("Avatar", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            BotShapes.all.indices.toList().chunked(6).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    row.forEach { i ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Box(Modifier.clip(CircleShape).border(2.dp, if (av == i) Coral else Color.Transparent, CircleShape).press { h(Fx.H.SELECT); av = i }.padding(2.dp)) {
                                BotAvatar(i, 44.dp, if (av == i) BotState.WORKING else BotState.DEFAULT) }
                        }
                    }
                    repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("e.g. Marketing Bot") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(instr, { instr = it }, Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 170.dp), label = { Text("Instruction") }, placeholder = { Text("You are a marketing expert. Your job is...") }, shape = RoundedCornerShape(16.dp), colors = fieldColors())
            Spacer(Modifier.height(14.dp))
          }
            Button({ val nb = Bot("b" + S.nid(), name.trim(), instr.trim().ifEmpty { "You are a helpful assistant." }, av, Brain.modelFor(name, instr)); S.bots.add(0, nb); BotBrain.provision(nb); S.save(); h(Fx.H.MEDIUM); Toasts.show(nb.name + " created · " + Brain.detect(name, instr).label + " brain"); onDismiss() },
                Modifier.fillMaxWidth().height(50.dp), enabled = name.isNotBlank(), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = OnCoral)) { Text("Create bot", fontWeight = FontWeight.SemiBold) }
            TextButton({ onDismiss(); S.push(Screen.BotEdit(null)) }, Modifier.align(Alignment.CenterHorizontally)) { Text("More options", color = p.muted) }
            Spacer(Modifier.height(12.dp))
        }
    }
}
