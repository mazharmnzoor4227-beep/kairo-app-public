package com.mazharansari.lumi

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

@Composable
fun Onboarding28(onDone: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(S.nickname) }
    val connected = Llm.connected()
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var micOk by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    fun notifEnabled() = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || granted("android.permission.POST_NOTIFICATIONS"))
    var notifOk by remember { mutableStateOf(notifEnabled()) }
    var notifAsked by remember { mutableStateOf(false) }
    fun openNotifSettings() { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    val micL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micOk = it }
    val notL = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notifOk = ok && notifEnabled()
        val act = ctx as? android.app.Activity
        if (!ok && act != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(act, "android.permission.POST_NOTIFICATIONS")) openNotifSettings()
    }
    fun askNotif() {
        when {
            Build.VERSION.SDK_INT >= 33 && !granted("android.permission.POST_NOTIFICATIONS") -> {
                val act = ctx as? android.app.Activity
                if (notifAsked && act != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(act, "android.permission.POST_NOTIFICATIONS")) openNotifSettings()
                else { notifAsked = true; notL.launch("android.permission.POST_NOTIFICATIONS") }
            }
            else -> openNotifSettings()   // Android 12 and lower, or notifications switched off in system settings
        }
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { notifOk = notifEnabled(); micOk = granted(Manifest.permission.RECORD_AUDIO) } }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    fun finish() { S.flags["onboarded28"] = true; S.save(); onDone() }
    fun next() {
        when (step) {
            0 -> { val n = name.trim(); S.nickname = n; if (S.fullName.isBlank()) S.fullName = n; S.save(); step = 1 }
            // No key field in setup by design: sign-in tiles only. Provider keys live in Settings, Providers.
            1 -> step = 2
            2 -> step = 3
            else -> finish()
        }
    }
    BackHandler(step > 0) { step-- }
    Box(Modifier.fillMaxSize()) {
        // Line Waves background (native Canvas, touch-reactive); the sheet and pills sit above it.
        LineWavesBackground()
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) Pill("Back") { step-- }
            Spacer(Modifier.weight(1f))
            if (step < 3) Pill("Skip") { finish() }
        }
        // Translucent sheet: the line waves stay visible through it and above it; text keeps contrast
        // because the monochrome field sits behind a mostly-opaque sheet colour in both themes.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().animateContentSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(pal.bg.copy(alpha = if (pal.dark) 0.74f else 0.80f))
            .border(0.6.dp, pal.text.copy(alpha = 0.14f), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .navigationBarsPadding().imePadding().padding(horizontal = 24.dp, vertical = 22.dp)) {
            AnimatedContent(step, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "ob",
                modifier = Modifier.fillMaxWidth().height(if (step == 1) 430.dp else if (step == 2) 340.dp else 250.dp)) { st ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (st) {
                        0 -> {
                            Title("Welcome to " + Brand.NAME)
                            Body("Chat, code, call and build with the AI models you choose. Your keys stay on this phone.")
                            Spacer(Modifier.height(18.dp))
                            Field(name, { name = it.take(40) }, "Your name (optional)")
                        }
                        1 -> {
                            Title("Connect Antigravity")
                            Body("Continue with Google connects Antigravity CLI directly. No key to paste here; provider keys live in Settings, Providers.")
                            Spacer(Modifier.height(14.dp))
                            var code by remember { mutableStateOf("") }
                            LaunchedEffect(Unit) { Linux.refresh(); Antigravity.refresh() }
                            val agyReady = Linux.installed && Antigravity.installedVersion.isNotBlank()
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(pal.text.copy(alpha = 0.08f))
                                .border(0.6.dp, pal.text.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                                .clickable(enabled = !Linux.busy && !Antigravity.busy && !Antigravity.loginBusy) {
                                    scope.launch {
                                        if (!Linux.installed) Linux.setup()
                                        if (Linux.installed && Antigravity.installedVersion.isBlank()) Antigravity.install()
                                        if (Linux.installed && Antigravity.installedVersion.isNotBlank()) {
                                            Antigravity.startLogin()
                                            if (Antigravity.loginUrl.isNotBlank()) openUrl(ctx, Antigravity.loginUrl)
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                LogoTile("antigravity", "Antigravity", 44.dp)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text("Continue with Google", color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text(when {
                                        Antigravity.loginDone || Antigravity.signedIn == true -> "Connected to Antigravity"
                                        Antigravity.loginUrl.isNotBlank() -> "Browser opened — sign in, copy the code, paste it below"
                                        Linux.busy -> Linux.step.ifBlank { "Setting up Linux..." }
                                        Antigravity.busy -> Antigravity.step.ifBlank { "Installing Antigravity CLI..." }
                                        agyReady -> "Antigravity CLI ready"
                                        Linux.installed -> "Installs Antigravity CLI, then Google sign-in"
                                        else -> "Sets up Linux (about 4 MB), then Antigravity"
                                    }, color = if (Antigravity.loginDone || Antigravity.signedIn == true) pal.green else pal.muted, fontSize = 13.sp, lineHeight = 17.sp)
                                }
                                if (Linux.busy || Antigravity.busy || Antigravity.loginBusy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = pal.text)
                                else Text(if (Antigravity.loginDone || Antigravity.signedIn == true) "Done" else "Open", color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (Linux.busy) LinearProgressIndicator(progress = { Linux.progress }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = pal.text)
                            if (Antigravity.busy) LinearProgressIndicator(progress = { Antigravity.progress }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = pal.text)
                            val stepMsg = when {
                                Antigravity.loginStep.isNotBlank() -> Antigravity.loginStep
                                Antigravity.step.isNotBlank() && (Antigravity.busy || Antigravity.step.startsWith("Install failed")) -> Antigravity.step
                                else -> ""
                            }
                            if (stepMsg.isNotBlank()) Text(stepMsg, color = pal.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                            if (Antigravity.loginUrl.isNotBlank() && !Antigravity.loginDone) {
                                Spacer(Modifier.height(12.dp))
                                Field(code, { code = it.trim() }, "Paste the code from Google")
                                Spacer(Modifier.height(10.dp))
                                Button({ scope.launch { Antigravity.submitCode(code) } }, Modifier.fillMaxWidth().height(50.dp),
                                    enabled = code.isNotBlank() && !Antigravity.loginBusy, shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = pal.text, contentColor = pal.bg)) {
                                    Text(if (Antigravity.loginBusy) "Connecting..." else "Connect", color = pal.bg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                                Text("Open sign-in page again", color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { openUrl(ctx, Antigravity.loginUrl) }.padding(vertical = 8.dp, horizontal = 6.dp))
                            }
                            Text("Needs an eligible Google account. If Google says the account is not eligible, that is Google's decision.",
                                color = pal.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("Maybe later", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { step = 2 }.padding(vertical = 8.dp, horizontal = 6.dp))
                        }
                        2 -> {
                            Title("Set up")
                            Body("Linux powers Antigravity and developer tools. Permissions are optional.")
                            Spacer(Modifier.height(14.dp))
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.text.copy(alpha = 0.08f))
                                .border(0.6.dp, pal.text.copy(alpha = 0.16f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("Set up Linux", color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text(when { Linux.installed -> "Installed and ready"; Linux.busy -> Linux.step.ifBlank { "Setting up..." }; else -> "Alpine Linux, about 4 MB download" }, color = if (Linux.installed) pal.green else pal.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                                if (Linux.installed) Text("Done", color = pal.green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                else if (Linux.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = pal.text)
                                else Text("Install", color = pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Llm.bg.launch { Linux.setup() } }.padding(6.dp))
                            }
                            if (Linux.busy) {
                                LinearProgressIndicator(progress = { Linux.progress }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = pal.text)
                                Text((Linux.progress * 100).toInt().toString() + "%", color = pal.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            PermRow("Microphone", "Voice input and calls", micOk) { micL.launch(Manifest.permission.RECORD_AUDIO) }
                            PermRow("Notifications", "Tell you when long tasks finish", notifOk) { askNotif() }
                        }
                        else -> {
                            Title(if (S.nickname.isNotBlank()) "You are all set, " + S.nickname else "You are all set")
                            Body(if (Llm.connected().isNotEmpty()) "Your models are connected. Start a chat, call, or create a bot with its own memory." else "You can add a key any time in Settings, Providers.")
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.Center) {
                repeat(4) { i -> Box(Modifier.padding(horizontal = 3.dp).size(if (i == step) 18.dp else 6.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(if (i == step) pal.text else pal.muted.copy(alpha = 0.35f))) }
            }
            Button({ next() }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(containerColor = pal.text, contentColor = pal.bg)) {
                Text(when { step == 0 -> "Get started"; step == 1 && connected.isEmpty() -> "Skip for now"; step == 3 -> "Start"; else -> "Continue" }, color = pal.bg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable private fun Title(t: String) = Text(t, color = pal.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 31.sp)
@Composable private fun Body(t: String) = Text(t, color = pal.muted, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 8.dp))
@Composable private fun Pill(t: String, on: () -> Unit) = Text(t, color = Color.White, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = on).padding(horizontal = 14.dp, vertical = 7.dp))
@Composable private fun Field(v: String, set: (String) -> Unit, hint: String) = OutlinedTextField(v, set,
    Modifier.fillMaxWidth().background(pal.bg.copy(alpha = 0.55f), RoundedCornerShape(14.dp)), singleLine = true,
    placeholder = { Text(hint, color = pal.muted) }, shape = RoundedCornerShape(14.dp),
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = pal.text, unfocusedTextColor = pal.text, focusedBorderColor = pal.text, unfocusedBorderColor = pal.muted.copy(alpha = 0.4f), cursorColor = pal.text))
@Composable private fun PermRow(t: String, d: String, on: Boolean, ask: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(t, color = pal.text, fontSize = 16.sp); Text(d, color = pal.muted, fontSize = 13.sp) }
    Switch(on, { if (!on) ask() }, colors = SwitchDefaults.colors(checkedTrackColor = pal.text, checkedThumbColor = pal.bg))
}
