package com.mazharansari.lumi

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazharansari.lumi.yachiyo.Audio23
import com.mazharansari.lumi.yachiyo.Kokoro
import com.mazharansari.lumi.yachiyo.PcmPlayer
import com.mazharansari.lumi.yachiyo.StreamTts
import kotlinx.coroutines.launch

/**
 * Read-aloud player bar (Mazhar, 2026-12-14: professional, app ke black-white design ke saath).
 * Pehle purple accent circle + patli purple line thi, jo baaki black-white UI (white send/Preview
 * pill, dark composer) se alag lagti thi aur bar background mein ghul jata tha. Ab: elevated
 * card2 surface, saaf 24dp corners, 1dp line border, white play button (onText icon), title +
 * engine alag lines mein, live equalizer bars, moti progress line thumb + % ke saath, speed aur
 * close dono saaf pill/circle buttons mein. Ye in-window overlay hai (Dialog window nahi —
 * Chat.kt composer ke upar rakhta hai), is liye PopupBlurBehind yahan kaam nahi karega; peeche
 * blur chahiye to Chat.kt mein background par popupBlurBackground(Speaker.playing != null) lagega.
 */
@Composable
fun ReadAloudCard(modifier: Modifier = Modifier) {
    val id = Speaker.playing ?: return
    val p = pal
    val prog by Audio23.progress.collectAsState()
    val speed by Audio23.speed.collectAsState()
    val shownProg by animateFloatAsState(prog.coerceIn(0f, 1f), tween(300), label = "rp")
    var paused by remember(id) { mutableStateOf(false) }
    // Naram entry: neeche se halka uth kar fade-in, achanak jhatke se nahi.
    val enter = remember(id) { Animatable(0f) }
    LaunchedEffect(id) { enter.animateTo(1f, tween(240)) }
    val engine = StreamTts.lastEngine.takeIf { it.isNotBlank() }
    val shape = RoundedCornerShape(Tok.r(24.dp))
    Column(modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth()
        .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 28f }
        .shadow(18.dp, shape).clip(shape).background(p.card2).border(1.dp, p.line, shape)
        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Play/pause: composer ke white send button jaisa — text-colour circle, onText icon.
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.text)
                .press { paused = !paused; Audio23.paused = paused }, contentAlignment = Alignment.Center) {
                Icon(if (paused) Ic.PlayArrow else Ic.Pause, if (paused) "Play" else "Pause",
                    tint = p.onText, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (paused) "Paused" else "Reading aloud", color = p.text, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!paused) EqBars(p.text, Modifier.padding(start = 8.dp))
                }
                Text(engine ?: if (paused) "Tap play to continue" else "Preparing voice…",
                    color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp))
            }
            // Speed: saaf pill, fixed min width taake 1× → 1.25× par layout na hile. Tap = agli speed.
            Box(Modifier.height(36.dp).widthIn(min = 58.dp).clip(CircleShape).background(p.card)
                .border(1.dp, p.line, CircleShape)
                .press {
                    val opts = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                    val n = opts[(opts.indexOf(speed).coerceAtLeast(0) + 1) % opts.size]
                    Audio23.speed.value = n; S.choice["readSpeed"] = n.toString(); S.save(); PcmPlayer.current?.speed(n)
                }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text((if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×",
                    color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.width(6.dp))
            // Band karna: alag circle button, pehle wala chhota muted × nazar hi nahi aata tha.
            Box(Modifier.size(36.dp).clip(CircleShape).background(p.card).border(1.dp, p.line, CircleShape)
                .press { Speaker.stop() }, contentAlignment = Alignment.Center) {
                Icon(Ic.Close, "Stop reading", tint = p.text, modifier = Modifier.size(16.dp)) }
        }
        // Progress: 4dp track, white fill, gol thumb, saath % — kitna parha gaya saaf pata chale.
        Row(Modifier.padding(top = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f).height(10.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.line))
                if (shownProg > 0.001f) {
                    Box(Modifier.fillMaxWidth(shownProg).height(4.dp).clip(CircleShape)
                        .background(if (paused) p.muted else p.text))
                    Box(Modifier.offset(x = (maxWidth - 10.dp) * shownProg).size(10.dp).clip(CircleShape)
                        .background(if (paused) p.muted else p.text).border(2.dp, p.card2, CircleShape))
                } else if (!paused) {
                    // Pehla audio aane tak: chhota segment track par chalta rahe (buffering saaf dikhe).
                    val inf = rememberInfiniteTransition(label = "buf")
                    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "bufT")
                    Box(Modifier.offset(x = (maxWidth - 44.dp) * t).width(44.dp).height(4.dp).clip(CircleShape).background(p.muted))
                }
            }
            Text(if (prog > 0.001f) (prog.coerceIn(0f, 1f) * 100).toInt().toString() + "%" else "0%",
                color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 10.dp).widthIn(min = 32.dp))
        }
    }
}

/** Teen chhoti equalizer bars — awaz chal rahi hai ye title ke saath zinda ishara. */
@Composable
private fun EqBars(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "eq")
    val phase by inf.animateFloat(0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(900, easing = LinearEasing)), label = "eqP")
    Row(modifier.height(14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
        for (i in 0..2) {
            val h = 5f + 4f * (1f + kotlin.math.sin(phase + i * 1.1f)) // 5–13dp
            Box(Modifier.width(3.dp).height(h.dp).clip(CircleShape).background(color))
        }
    }
}

/** Voice page section: the offline Kokoro voice, downloaded once with progress. */
@Composable
fun KokoroSection() {
    val ctx = LocalContext.current; val p = pal; val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(Kokoro.ready(ctx)) }
    SectionLabel("Kokoro (offline, on this phone)")
    Group {
        Column(Modifier.padding(16.dp)) {
            Text(if (ready) "Downloaded. Speaks English offline, before the phone voice." else "A natural English voice that runs on the phone, no internet or key. One-time download, about 100 MB.",
                color = p.muted, fontSize = 12.sp)
            val pr = Kokoro.progress
            if (pr >= 0f) {
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(p.line)) {
                    Box(Modifier.fillMaxWidth(if (pr > 1f) 1f else pr).fillMaxHeight().clip(CircleShape).background(p.text)) }
                Text(if (pr > 1f) "Unpacking…" else "Downloading… " + (pr * 100).toInt() + "%", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            } else if (Kokoro.status.isNotBlank()) Text(Kokoro.status, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!ready && pr < 0f) Pill("Download voice") { scope.launch { ready = Kokoro.download(ctx) } }
                if (ready) { Pill("Test") { Speaker.toggle(ctx, -77L, "Hello, I am Kairo. This voice runs entirely on your phone.") }
                    Pill("Delete") { Kokoro.delete(ctx); ready = false } }
            }
            if (ready) Box(Modifier.padding(top = 10.dp)) { Segmented(listOf("af_bella", "af_sarah", "am_adam", "bf_emma", "bm_george"), S.ch("kokoroVoice", "af_bella")) { S.choice["kokoroVoice"] = it; S.save() } }
        }
    }
}

@Composable
private fun Pill(t: String, onClick: () -> Unit) = Text(t, color = pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
    modifier = Modifier.clip(CircleShape).background(pal.card2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
