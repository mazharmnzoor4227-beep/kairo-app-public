package com.mazharansari.lumi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.mazharansari.lumi.yachiyo.Audio23
import com.mazharansari.lumi.yachiyo.BargeIn
import com.mazharansari.lumi.yachiyo.GeminiLive
import com.mazharansari.lumi.yachiyo.StreamTts
import com.mazharansari.lumi.yachiyo.MouthFrame
import com.mazharansari.lumi.yachiyo.YachiyoVoice
import com.mazharansari.lumi.yachiyo.CallLog
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.*

enum class CallState(val label: String) { LISTENING("Listening"), THINKING("Thinking"), SPEAKING("Speaking") }

/** Voice orb for the call screen (our own Compose rebuild of the voice-orb / thinking-orbs idea; accent only):
 *  listening = sphere swells with mic level; thinking = a ring of dots orbits and the core slows; speaking = soft
 *  rhythmic glow pulses. Fluid inner light masses as in ThinkingOrb. Draw-phase only. */
@Composable
fun VoiceOrb(state: CallState, level: Float, size: Dp, modifier: Modifier = Modifier) {
    val a = Coral
    val inf = rememberInfiniteTransition(label = "vo")
    val clock = inf.animateFloat(0f, 1000f, infiniteRepeatable(tween(1_000_000, easing = LinearEasing)), label = "t")
    val lv by animateFloatAsState(level.coerceIn(0f, 1f), spring(0.8f, 300f), label = "lv")
    val think by animateFloatAsState(if (state == CallState.THINKING) 1f else 0f, tween(500), label = "th")
    val speak by animateFloatAsState(if (state == CallState.SPEAKING) 1f else 0f, tween(500), label = "sp")
    Canvas(modifier.size(size)) {
        val t = clock.value; val c = center; val R = this.size.minDimension * 0.28f
        val pulse = speak * (0.5f + 0.5f * sin(t * 6f)) * (0.5f + 0.5f * sin(t * 2.3f))
        val r = R * (1f + 0.10f * lv * (1f - think) + 0.07f * pulse + 0.02f * sin(t * 1.6f))
        drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.22f + 0.18f * pulse + 0.12f * lv), Color.Transparent), c, r * 2.1f), r * 2.1f, c)
        clipPath(Path().apply { addOval(Rect(c, r)) }) {
            drawCircle(Brush.radialGradient(listOf(lerp(a, Color.White, 0.15f), lerp(a, Color.Black, 0.45f)), c + Offset(-r * 0.25f, -r * 0.3f), r * 1.4f), r, c)
            val sp = 1f - 0.6f * think
            for (i in 0 until 3) {
                val col = lerp(a, Color.White, 0.25f + 0.2f * i)
                val p = c + Offset(sin(t * (0.9f + i * 0.4f) * sp + i * 2f) * r * 0.55f, cos(t * (1.3f + i * 0.3f) * sp + i) * r * 0.5f)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.75f), col.copy(alpha = 0f)), p, r * 0.95f), r * 0.95f, p, blendMode = BlendMode.Screen)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), c + Offset(-r * 0.35f, -r * 0.45f), r * 0.45f), r * 0.45f, c + Offset(-r * 0.35f, -r * 0.45f))
        }
        drawCircle(Color.White.copy(alpha = 0.16f), r, c, style = Stroke(1.dp.toPx()))
        if (think > 0.01f) for (k in 0 until 18) { val ang = t * 1.4f + k * (2f * PI.toFloat() / 18f); val rr = r * 1.38f
            val tw = 0.3f + 0.7f * (0.5f + 0.5f * sin(t * 4f - k * 0.7f))
            drawCircle(a.copy(alpha = think * 0.8f * tw), (1.2f + 1.3f * tw).dp.toPx(), c + Offset(cos(ang) * rr, sin(ang) * rr)) }
    }
}

@Composable
private fun CallBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val bg = when { danger -> Color(0xFFE5484D); on -> Color.White; else -> Color.White.copy(alpha = 0.10f) }
    Box(Modifier.size(58.dp).clip(CircleShape).background(bg).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (danger) Color.White else if (on) Color(0xFF111114) else Color.White, modifier = Modifier.size(24.dp)) }
}

/** 2.9 live call: a clean dark stage with the voice-ring centrepiece (libraries.dev voice-ring, native fallback), driven by
 *  the real mic level while listening and the playback level while speaking. Gemini Live first, the voice route otherwise. */
@Composable
fun VoiceCall(persona: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) { CallLevels.reset(); S.callMode = true; onDispose { YachiyoVoice.stop(); S.callMode = false; CallLevels.reset() } }
    var state by remember { mutableStateOf(CallState.LISTENING) }
    var gem by remember { mutableStateOf<GeminiLive?>(null) }
    var muted by remember { mutableStateOf(false) }; var speaker by remember { mutableStateOf(true) }; var captions by remember { mutableStateOf(true) }
    var cap by remember { mutableStateOf("") }; var capMine by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("Connecting") }; var err by remember { mutableStateOf<String?>(null) }; var liveModel by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }; var sttLabel by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var voiceName by remember { mutableStateOf(S.ch("geminiVoice", "Kore")) }
    var callVoice by remember { mutableStateOf(S.ch("callVoice", "Fola")) }
    var callSpeed by remember { mutableStateOf(S.ch("callSpeed", "1")) }
    var menu by remember { mutableStateOf(false) }
    var secs by remember { mutableIntStateOf(0) }
    var permOk by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var permAsked by remember { mutableStateOf(false) }
    LaunchedEffect(err == null) { while (err == null) { delay(1000); secs++ } }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permOk = it; permAsked = true }
    LaunchedEffect(Unit) { if (!permOk) perm.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) { VoiceUi.call = true; Audio23.beginCall(ctx, speaker); onDispose { VoiceUi.call = false; Audio23.endCall(ctx) } }
    var route by remember { mutableStateOf(CallRoute.pick()) }
    // Sign-in state unknown (fresh process): probe agy once before deciding, so a signed-in
    // account gets the account route and a signed-out phone gets the login message, not "add a key".
    var resolved by remember { mutableStateOf(!(route != "gemini" && Antigravity.signedIn == null && !Antigravity.signInProbed && Antigravity.installed())) }
    LaunchedEffect(attempt) {
        if (!resolved) {
            status = "Checking Antigravity sign-in"
            kotlinx.coroutines.withTimeoutOrNull(12000) { Llm.ensureAntigravity() }
            route = CallRoute.pick(); resolved = true
        }
    }
    var classic by remember { mutableStateOf<ClassicCall?>(null) }
    LaunchedEffect(hint) { if (hint.isNotBlank()) { delay(6000); hint = "" } }
    LaunchedEffect(permOk, permAsked, attempt, voiceName, route, resolved) {
        if (!resolved) return@LaunchedEffect
        if (!permOk) { if (permAsked) err = "Allow the microphone to talk (Android Settings, Apps, " + Brand.NAME + ", Permissions)"; return@LaunchedEffect }
        err = null; cap = ""; capMine = true; hint = ""
        when (route) {
            "none" -> { err = "agylogin"; status = ""; return@LaunchedEffect }
            "classic", "antigravity" -> {
                val agy = route == "antigravity"
                status = ""; liveModel = if (agy) "Antigravity account, no API key" else CallRoute.voiceName()
                CallLog.start((if (agy) "Antigravity account call (agy -p, phone speech, phone voice), voice=" + callVoice + ", speed=" + callSpeed else "Voice route call, voice=" + liveModel))
                val c = ClassicCall(ctx, persona, forceAntigravity = agy) { type, text ->
                    when (type) {
                        "listening" -> state = CallState.LISTENING
                        "thinking" -> state = CallState.THINKING
                        "speaking" -> state = CallState.SPEAKING
                        "you" -> { cap = text; capMine = true }
                        "reply" -> { cap = text; capMine = false }
                        "status" -> hint = text
                        "stt" -> sttLabel = text
                        "error" -> when (text) { "nokey" -> { err = "agylogin"; route = "none" }; "agylogin" -> { err = "agylogin"; route = "none" }; "nostt" -> err = "nostt"; else -> hint = "Voice paused: " + text.take(80) }
                    }
                }
                c.muted = muted; classic = c; c.start()
                try { kotlinx.coroutines.awaitCancellation() } finally { c.stop(); classic = null }
            }
            else -> {
                status = "Connecting"; sttLabel = ""
                CallLog.start("Gemini Live call, voice=" + voiceName + ", keys=" + Vault.keys("gemini").size)
                val g = GeminiLive(persona, voiceName) { type, text ->
                    if (type != "you" && type != "reply") CallLog.add("live " + type + " " + text.take(300))
                    when (type) {
                        "status" -> status = text.removeSuffix("…").let { if (it.startsWith("Connecting")) "Connecting" else it }
                        "ready" -> { liveModel = text; status = ""; state = CallState.LISTENING }
                        "you" -> { if (!capMine) { cap = ""; capMine = true }; cap += text; state = CallState.LISTENING }
                        "reply" -> { if (capMine) { cap = ""; capMine = false }; cap += text; state = CallState.SPEAKING }
                        "speaking" -> state = CallState.SPEAKING
                        "tool" -> { hint = text; state = CallState.THINKING }
                        "turn", "interrupted" -> state = CallState.LISTENING
                        "error" -> { CallLog.add("gemini live failed, falling back: " + text)
                            // Name the real cause (429 quota / 401-403 auth) instead of a generic "unavailable".
                            val cause = when (GeminiLive.classify(null, text)) {
                                GeminiLive.Kind.QUOTA -> "Gemini quota or rate limit reached (429)"
                                GeminiLive.Kind.AUTH -> "Gemini rejected your key (401/403) — check it in Providers"
                                GeminiLive.Kind.MODEL -> "That Gemini Live model is not available for this key"
                                GeminiLive.Kind.OTHER -> "Gemini Live unavailable"
                            }
                            if (CallRoute.canFallback()) { route = CallRoute.fallback(); status = ""; hint = cause + if (route == "antigravity") " — using your Antigravity account" else " — using the voice route" } else { status = ""; err = cause + ". " + text.take(140) } }
                    }
                }
                g.muted = muted; gem = g; g.start()
                try { kotlinx.coroutines.awaitCancellation() } finally { g.stop(); gem = null }
            }
        }
    }
    LaunchedEffect(muted) { gem?.muted = muted; classic?.muted = muted }
    // Speaking lasts until the audio has actually drained, not just until the server says the turn is complete.
    var shown by remember { mutableStateOf(CallState.LISTENING) }
    LaunchedEffect(state) { while (true) { shown = if (state == CallState.LISTENING && CallLevels.outRecent()) CallState.SPEAKING else state; delay(120) } }
    BackHandler { onClose() }
    val ink = Color(0xFF0B0B0F)
    Box(Modifier.fillMaxSize().background(ink)) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Coral.copy(alpha = 0.10f), Color.Transparent), radius = 900f)))
        Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.MoreVert, "Call options", tint = Color.White, bg = Color.White.copy(alpha = 0.10f)) { menu = true }
            androidx.compose.material3.DropdownMenu(menu, { menu = false }, containerColor = glassMenuColor(pal.card)) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("Share call log") }, onClick = { menu = false
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_SUBJECT, "Axion call log").putExtra(android.content.Intent.EXTRA_TEXT, CallLog.read().takeLast(60000))
                    ctx.startActivity(android.content.Intent.createChooser(i, "Share call log").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) })
                val nat = S.ch("callVisual", "Auto") == "Native"
                androidx.compose.material3.DropdownMenuItem(text = { Text(if (nat) "Visual: use the voice ring (WebView)" else "Visual: use the simple native ring") }, onClick = { menu = false; S.choice["callVisual"] = if (nat) "Auto" else "Native"; S.save(); Toasts.show("Applies to the next call") })
                if (route == "classic" && CallStt.cloud().isNotEmpty()) { val cl = S.ch("callStt", "Auto") == "Cloud"
                    androidx.compose.material3.DropdownMenuItem(text = { Text(if (cl) "Speech input: phone first" else "Speech input: cloud (" + CallStt.cloud().first() + ")") }, onClick = { menu = false; S.choice["callStt"] = if (cl) "Auto" else "Cloud"; S.save(); attempt++ }) }
                if (route == "classic" || route == "antigravity") {
                    CallVoices.all.forEach { v -> androidx.compose.material3.DropdownMenuItem(text = { Text("Voice: " + v.name + if (v.name == callVoice) "  (current)" else "") },
                        onClick = { menu = false; callVoice = v.name; S.choice["callVoice"] = v.name; S.save() }) }
                    listOf("0.75", "1", "1.25", "1.5", "2").forEach { sp -> androidx.compose.material3.DropdownMenuItem(text = { Text("Speed: " + sp + "x" + if (sp == callSpeed) "  (current)" else "") },
                        onClick = { menu = false; callSpeed = sp; S.choice["callSpeed"] = sp; S.save() }) }
                }
                VISI_FIGURES.forEach { f -> androidx.compose.material3.DropdownMenuItem(text = { Text("Avatar: " + f + if (f == (S.choice["call.visiFigure"] ?: "visitor")) "  (current)" else "") },
                    onClick = { menu = false; S.choice["call.visiFigure"] = f; S.save() }) }
                VISI_FEELINGS.forEach { f -> androidx.compose.material3.DropdownMenuItem(text = { Text("Mood: " + f + if (f == (S.choice["call.visiMood"] ?: "warm")) "  (current)" else "") },
                    onClick = { menu = false; S.choice["call.visiMood"] = f; S.save() }) }
                if (route == "gemini") GeminiLive.VOICES.forEach { v -> androidx.compose.material3.DropdownMenuItem(text = { Text("Voice: " + v + if (v == voiceName) "  (current)" else "") },
                    onClick = { menu = false; if (v != voiceName) { voiceName = v; S.choice["geminiVoice"] = v; S.save() } }) }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val label = when { err != null -> "Not connected"; muted -> "Muted"; status.isNotBlank() -> status; else -> shown.label }
                AnimatedContent(label, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) }, label = "st") { s ->
                    Text(s, color = Color.White.copy(alpha = 0.78f), fontSize = 15.sp, letterSpacing = 0.3.sp) }
                Text("%02d:%02d".format(secs / 60, secs % 60), color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.size(40.dp))
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 120.dp), contentAlignment = Alignment.Center) {
            val ring = minOf(maxWidth, maxHeight * 0.72f, 420.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                VisiCallAvatar(if (muted) CallState.LISTENING else shown, ring)
                val sub = when { err != null -> ""; route == "gemini" -> if (liveModel.isNotBlank()) "Gemini Live, " + liveModel else ""; route == "antigravity" -> listOf(sttLabel, liveModel, callVoice + " voice, " + callSpeed + "x").filter { it.isNotBlank() }.joinToString(", "); else -> listOf(sttLabel, liveModel, callVoice + " voice, " + callSpeed + "x").filter { it.isNotBlank() }.joinToString(", ") }
                if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.32f), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                AnimatedVisibility(hint.isNotBlank() && err == null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                    Text(hint, color = Color(0xFFFFD7B5).copy(alpha = 0.85f), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 32.dp, end = 32.dp)) }
            }
        }
        err?.let { e -> Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp, start = 24.dp, end = 24.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val open = e == "agylogin"
            Text(when (e) { "agylogin" -> "Sign in to Antigravity to talk \u2014 no API key needed"; "nostt" -> "No speech recognizer on this phone, so the call cannot hear you"; else -> e }, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, modifier = Modifier.weight(1f, false))
            Text(if (open) "  Sign in" else "  Retry", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { if (open) { onClose(); S.push(Screen.Page("antigravity")) } else { resolved = false; route = CallRoute.pick(); attempt++ } })
        } }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if ((route == "antigravity" || route == "classic") && err == null) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CallVoices.all.forEach { v ->
                        val on = v.name == callVoice
                        Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                            .clickable { callVoice = v.name; S.choice["callVoice"] = v.name; S.save() }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(v.name, color = if (on) Color(0xFF111114) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Speed", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                    listOf("0.75", "1", "1.25", "1.5", "2").forEach { sp ->
                        val on = sp == callSpeed
                        Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                            .clickable { callSpeed = sp; S.choice["callSpeed"] = sp; S.save() }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text(sp + "x", color = if (on) Color(0xFF111114) else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            AnimatedVisibility(captions && cap.isNotBlank() && err == null, enter = fadeIn(tween(240)), exit = fadeOut(tween(180))) {
                Text(cap.takeLast(220), color = Color.White.copy(alpha = if (!capMine) 0.92f else 0.6f), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, maxLines = 3,
                    modifier = Modifier.padding(bottom = 18.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                CallBtn(if (muted) Ic.MicSlash else Ic.MicNone, if (muted) "Unmute" else "Mute", muted) { muted = !muted }
                CallBtn(Ic.ClosedCaptions, if (captions) "Hide captions" else "Show captions", captions) { captions = !captions }
                CallBtn(Ic.SpeakerHigh, "Speaker", speaker) { speaker = !speaker; Audio23.route(ctx, speaker) }
                CallBtn(Ic.PhoneX, "End call", false, danger = true) { onClose() }
            }
        }
    }
}

/** Reply text safe to speak: hidden reasoning removed (an unfinished think block counts as nothing yet), tags and markdown stripped. */
fun callText(raw: String): String {
    if (raw.contains("<think>") && !raw.contains("</think>")) return ""
    var t = Llm.stripThink(raw).replace(Regex("<[^>]*>"), "")
    val open = t.lastIndexOf('<'); if (open >= 0 && open > t.length - 12) t = t.substring(0, open)
    return t.replace(Regex("[*_#>\u0060]"), "").trimStart()
}
