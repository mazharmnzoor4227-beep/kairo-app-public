@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
package com.mazharansari.lumi

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

// ---------------- speech (dictation) and TTS (listen) ----------------
class Speech(private val ctx: Context) {
    var level by mutableFloatStateOf(0f); var partial by mutableStateOf(""); var active by mutableStateOf(false)
    var simulated by mutableStateOf(false)
    private var sr: SpeechRecognizer? = null
    fun start(onFinal: (String) -> Unit) {
        partial = ""; active = true
        val granted = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted || !SpeechRecognizer.isRecognitionAvailable(ctx)) { simulated = true; return }
        simulated = false
        runCatching {
            sr?.destroy()
            sr = SpeechRecognizer.createSpeechRecognizer(ctx).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rms: Float) { level = ((rms + 2f) / 12f).coerceIn(0.05f, 1f) }
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() { level = 0f }
                    override fun onError(e: Int) { active = false; level = 0f }
                    override fun onResults(b: Bundle?) {
                        // Pick the most confident alternative, not blindly the first.
                        val results = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        val scores = b?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        val best = if (scores != null && scores.size == results.size && results.isNotEmpty())
                            results[scores.indices.maxByOrNull { scores[it] } ?: 0]
                        else results.firstOrNull()
                        val t = best?.takeIf { it.isNotBlank() } ?: partial
                        active = false; level = 0f; onFinal(t.trim())
                    }
                    override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) partial = it } }
                    override fun onEvent(t: Int, p: Bundle?) {}
                })
                // Dictation language: default Hinglish (Roman) — Mazhar speaks
                // Urdu/Hindi mixed with English tech words. "Auto" with no
                // language tag fell back to the phone locale and wrote ulta-seedha.
                // en-IN primary keeps Roman script; Android 14+ language switching
                // may move between en-IN / ur-PK / hi-IN mid-sentence.
                val lang = S.ch("dictLang", "Hinglish (Roman)")
                val primary = when {
                    lang.startsWith("Urdu") -> "ur-PK"
                    lang.startsWith("Hindi") -> "hi-IN"
                    lang.startsWith("English") -> "en-GB"
                    else -> "en-IN"
                }
                startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, primary)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, primary)
                    .apply {
                        if (android.os.Build.VERSION.SDK_INT >= 34) {
                            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
                                RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
                                arrayListOf("en-IN", "ur-PK", "hi-IN"))
                        }
                    })
            }
        }.onFailure { simulated = true }
    }
    fun stop() { sr?.stopListening(); if (simulated) active = false }
    fun cancel() { runCatching { sr?.cancel(); sr?.destroy() }; sr = null; active = false; level = 0f }
}

object Speaker {
    var playing by mutableStateOf<Long?>(null)
    private var job: kotlinx.coroutines.Job? = null
    /** Read-aloud, streamed: Higgs live, then ElevenLabs, Kokoro, phone voice. The player card shows progress and speed. */
    fun toggle(ctx: Context, id: Long, text: String) {
        com.mazharansari.lumi.yachiyo.YachiyoVoice.stop(); job?.cancel()
        if (playing == id) { playing = null; return }
        playing = id
        com.mazharansari.lumi.yachiyo.Audio23.speed.value = S.ch("readSpeed", "1").toFloatOrNull() ?: 1f
        val plain = callText(text)
        job = Llm.bg.launch {
            val ch = kotlinx.coroutines.channels.Channel<String>(1); ch.send(plain); ch.close()
            com.mazharansari.lumi.yachiyo.StreamTts.speak(ctx, ch, plain.length)
            if (playing == id) playing = null }
    }
    fun stop() { com.mazharansari.lumi.yachiyo.YachiyoVoice.stop(); job?.cancel(); playing = null
    }
}

@Composable
fun Waveform(sp: Speech, modifier: Modifier = Modifier, color: Color = pal.text, bars: Int = 34, paused: Boolean = false) {
    // Perf: plain ring buffer + one tick state read in the draw phase, instead of a snapshot list
    // mutated twice (removeAt + add) every 70ms.
    val levels = remember(bars) { FloatArray(bars) { 0.06f } }
    val head = remember(bars) { IntArray(1) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(sp.simulated, paused) {
        var t = 0f
        while (true) {
            t += 0.25f
            val v = if (paused) 0.06f else if (sp.simulated) (0.25f + 0.55f * kotlin.math.abs(sin(t)) * Random.nextFloat()).coerceIn(0.06f, 1f) else sp.level.coerceAtLeast(0.06f)
            levels[head[0]] = v; head[0] = (head[0] + 1) % bars; tick++; delay(70)
        }
    }
    Canvas(modifier.height(32.dp)) {
        tick // draw-phase read: redraws the canvas without recomposing
        val gap = size.width / bars; val w = 2.4.dp.toPx()
        for (i in 0 until bars) {
            val l = levels[(head[0] + i) % bars]
            val h = (size.height * l).coerceAtLeast(w)
            val x = gap * i + gap / 2
            drawLine(color, Offset(x, center.y - h / 2), Offset(x, center.y + h / 2), w, StrokeCap.Round)
        }
    }
}

// ---------------- composer ----------------
val GHOSTS = listOf("Summarize this chat in three bullet points", "Write a short product description for", "Explain this code step by step", "Draft a polite reply to this message", "Make a chart of monthly sales", "Search the web for the latest news on", "Create a motion graphic video for", "Generate an image of a sunset over the sea")

/** Stable holder so the composer can skip recomposition when its other inputs are unchanged
 *  (a raw SnapshotStateList parameter is unstable and defeated skipping). */
@Stable
class AttHolder(val list: SnapshotStateList<String> = mutableStateListOf())

@Composable
fun Composer(placeholder: String, dashed: Boolean, streaming: Boolean, modifier: Modifier = Modifier, onSend: (String) -> Unit, onStop: () -> Unit,
             onPlus: () -> Unit, onVoice: () -> Unit = {}, onModel: () -> Unit, attachments: AttHolder = remember { AttHolder() },
             onFocus: (Boolean) -> Unit = {}, haze: dev.chrisbanes.haze.HazeState? = null) {
    val atts = attachments.list
    val p = pal; val ctx = LocalContext.current; val h = haptic()
    // TextFieldValue (not a plain String) so the cursor position is known: the field below
    // grows line by line up to 6 lines, then scrolls inside, following the cursor.
    var tfv by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val text = tfv.text
    fun setText(s: String) { tfv = TextFieldValue(s, TextRange(s.length)) }
    var focused by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }; val fm = LocalFocusManager.current
    val sp = remember { Speech(ctx) }
    DisposableEffect(Unit) { onDispose { sp.cancel() } }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { sp.start { r -> if (r.isNotBlank()) setText((tfv.text + " " + r).trim()) } }
    // ---- keyboard-synced morph: progress follows the IME inset frame by frame (open and close), no delayed animation
    // Perf: the morph progress lives in a State read only in layout/draw/layer lambdas below, so an IME
    // animation frame relayouts the composer instead of recomposing the whole composer (text field,
    // buttons, glass) on every frame. Only the expanded boolean crosses into composition.
    val dens = LocalDensity.current
    // Composer text area: wraps and grows with the text up to 5 rows (PromptBar maxRows = 5,
    // LINE = 22; 5 x 22sp line height,
    // font-scale aware), never taller; longer text (10-25 lines) scrolls inside the box.
    val fieldScroll = rememberScrollState()
    var fieldLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val maxFieldH = with(dens) { (22.sp * 5).toDp() }
    // Keep the cursor visible: typing, deleting, tapping elsewhere in a long text, or a
    // dictation result landing at the end all scroll the box just enough to show the cursor.
    // Manual scrolling alone does not retrigger this (no text/selection/layout change).
    // snapshotFlow, not effect keys: fieldLayout is written during layout (every IME-morph
    // frame the field rewraps), and reading it in composition would recompose the composer
    // per frame, defeating the layout-phase morph. Each new target cancels the last scroll.
    LaunchedEffect(Unit) {
        var job: kotlinx.coroutines.Job? = null
        snapshotFlow { tfv to fieldLayout }.collect { (v, layout) ->
            if (layout == null || sp.active) return@collect // dictation tail-follow below owns the scroll while listening
            val rect = runCatching { layout.getCursorRect(v.selection.end.coerceIn(0, v.text.length)) }.getOrNull() ?: return@collect
            val viewH = with(dens) { (22.sp * 5).toPx() }
            val top = fieldScroll.value.toFloat()
            val target = when {
                rect.bottom > top + viewH -> rect.bottom - viewH
                rect.top < top -> rect.top
                else -> top
            }.toInt().coerceIn(0, fieldScroll.maxValue)
            if (target != fieldScroll.value) { job?.cancel(); job = launch { fieldScroll.animateScrollTo(target) } }
        }
    }
    // Live dictation: the partial transcript grows inside the same box; keep its tail visible.
    LaunchedEffect(sp.active, sp.partial) {
        if (sp.active && sp.partial.isNotEmpty()) {
            androidx.compose.runtime.withFrameMillis { }
            if (fieldScroll.maxValue > 0) fieldScroll.animateScrollTo(fieldScroll.maxValue)
        }
    }
    val imeMax = remember { IntArray(1) }
    val ownerState = remember { mutableStateOf(false) }
    val imeInsets = WindowInsets.ime; val imeAnimInsets = WindowInsets.imeAnimationTarget
    val imeZero by remember(dens, imeInsets) { derivedStateOf { imeInsets.getBottom(dens) == 0 } }
    val imeTargetUp by remember(dens, imeAnimInsets) { derivedStateOf { imeAnimInsets.getBottom(dens) > 0 } }
    LaunchedEffect(focused, imeZero) { if (focused) ownerState.value = true else if (imeZero) ownerState.value = false }
    var wasUp by remember { mutableStateOf(false) }
    LaunchedEffect(imeTargetUp) { if (imeTargetUp) wasUp = true else if (wasUp) { wasUp = false; if (!sp.active) fm.clearFocus() } }
    var noIme by remember { mutableStateOf(false) }
    LaunchedEffect(focused, imeTargetUp) { noIme = false; if (focused && !imeTargetUp) { delay(450); noIme = focused && imeMax[0] == 0 } }
    val imeRawState = remember(dens, imeInsets, imeAnimInsets) { derivedStateOf {
        val now = imeInsets.getBottom(dens); val target = imeAnimInsets.getBottom(dens)
        imeMax[0] = maxOf(imeMax[0], now, target)
        val denom = (if (target > 0) target else imeMax[0]).coerceAtLeast(1)
        if (ownerState.value) (now.toFloat() / denom).coerceIn(0f, 1f) else 0f
    } }
    val imeAnimState = animateFloatAsState(if (android.os.Build.VERSION.SDK_INT >= 30) 0f else imeRawState.value, spring(1f, 380f), label = "imeP")
    val kbc = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(sp.active) { if (sp.active) { kbc?.hide(); fm.clearFocus() } }
    val sticky = text.isNotEmpty() || sp.active || atts.isNotEmpty() || noIme
    val stickyAState = animateFloatAsState(if (sticky) 1f else 0f, spring(1f, 380f), label = "st")
    val prState = remember { derivedStateOf {
        val imeP = if (android.os.Build.VERSION.SDK_INT >= 30) imeRawState.value else imeAnimState.value
        maxOf(stickyAState.value, imeP)
    } }
    val send = { if (text.isNotBlank() || atts.isNotEmpty()) { h(Fx.H.MEDIUM); Fx.tick()
        val att = if (atts.isNotEmpty()) "\n[" + atts.joinToString() + "]" else ""
        onSend(text.trim() + att); setText(""); atts.clear(); fm.clearFocus() } }
    val dashColor = p.muted
    // ---- ReactBits PromptBar, faithful Compose port ----
    // Original source: https://reactbits.dev/micro/prompt-bar , shadcn registry
    // @react-bits/PromptBar-TS-TW (https://reactbits.dev/r/PromptBar-TS-TW.json,
    // PromptBar/PromptBar.tsx). Licence: ReactBits MIT + Commons Clause.
    // Original defaults kept as values below: width 400, radius 16, card padding 12,
    // column gap 8, textarea 14px/22px (16px on coarse pointers -> 16sp here),
    // LINE 22 x maxRows 5, placeholder ink 45%, bottom row gap 4, buttons 28dp
    // rounded 8, icon ink 60% -> ink on hover/on with ink 8% wash (150ms), press
    // scale 0.94 (160ms cubic-bezier(0.23,1,0.32,1)), model/effort 12sp medium
    // ink 70%, chevron 12, sparkles 13, mic 15, send 28dp rounded 8 (not a circle)
    // ink 12% wash -> ink when armed (200ms), press scale 0.96, glyph 16dp morphing
    // arrow -> square over morphDuration 240ms ease cubic-bezier(0.77,0,0.175,1)
    // with squash 0.12 and tilt 8deg, menus 8dp above the card, rounded 12, padding 4,
    // pop 180ms from opacity 0 / translateY 4 / scale 0.98, rows 36dp, glow highlight
    // ink 8% gliding 220ms, attachment chips 26dp rounded 8 ink 8% popping 200ms,
    // effort menu 248dp with the 22dp slider (EDGE 11, thumb 14x28), spark colour
    // #b39dff with the radial wash + rising sparks at max effort.
    // App mappings (real behaviour, no demo data): background #27272a / ink #f5f5f5 /
    // menu #323236 map to the theme tokens p.composer / p.text / a lifted composer
    // tone so light theme and Customize keep working; the model button opens the
    // app's real model sheet instead of the original 200dp inline model menu;
    // effort steps are the app's real Low/Medium/High (the engine only sends those
    // three) instead of Low..Max, saved to S.choice["effort"]; @ rows are the app's
    // real sources (attach sheet, web search, connectors, project); / rows insert
    // the original command names as text, exactly as the original pick() does.
    val cornerR = 16.dp
    val composerShape = RoundedCornerShape(cornerR)
    val menuBg = if (p.dark) Color(0xFF323236) else Color.White
    val spark = Color(0xFFB39DFF)
    var plusOpen by remember { mutableStateOf(false) }
    var effortOpen by remember { mutableStateOf(false) }
    var modelOpen by remember { mutableStateOf(false) }
    var dismissedToken by remember { mutableStateOf<String?>(null) }
    var activeRow by remember { mutableIntStateOf(0) }
    val tokenMatch = remember(text) { Regex("""(^|\s)([@/])([\w-]*)$""").find(text) }
    val tokenKind = tokenMatch?.groupValues?.get(2)?.let { if (it == "@") "at" else "slash" }
    val tokenQuery = tokenMatch?.groupValues?.get(3)?.lowercase().orEmpty()
    val tokenKey = tokenMatch?.let { it.range.first.toString() + tokenKind }
    val openKind = when {
        modelOpen -> "model"
        plusOpen -> "at"
        tokenKind != null && dismissedToken != tokenKey -> tokenKind
        effortOpen -> "effort"
        else -> null
    }
    var lastKind by remember { mutableStateOf<String?>(null) }
    if (openKind != null) lastKind = openKind
    val pluginRows = (if (Links.connected("github")) listOf(PromptRow("plugin:GitHub", "GitHub", "Plugin · connected, tap to use in this chat", Ic.Blocks)) else emptyList()) +
        OneClick.list.filter { OneClick.connected(it) }
            .map { PromptRow("plugin:" + it.name, it.name, "Plugin · connected, tap to use in this chat", Ic.Blocks) }
    val sources = listOf(
        PromptRow("files", "Photos & files", "Upload from this device", Ic.AttachFile, attach = true),
        PromptRow("web", "Web search", "Live results", Ic.Globe)) + pluginRows + listOf(
        PromptRow("connectors", "Plugins", if (pluginRows.isEmpty()) "Connect Notion, GitHub and more" else "All connectors", Ic.Blocks),
        PromptRow("project", "Project", "Open a project", Ic.FolderOpen))
    // Slash menu (Mazhar 2026-12-15 VIP): shortcuts + every installed skill
    // with name and logo. Picking a skill puts /skill-name in the box; the
    // agent then works with that skill's instructions loaded.
    val commands = listOf(
        PromptRow("summarize", "/summarize", "Digest the thread so far", Ic.AutoAwesome),
        PromptRow("compare", "/compare", "Two options side by side", Ic.Refresh),
        PromptRow("draft", "/draft", "Write a first version", Ic.EditNote),
        PromptRow("explain", "/explain", "A plain-language walkthrough", Ic.Info),
        PromptRow("tasks", "/tasks", "Turn this into a to-do list", Ic.Check)) +
        Skills.list.filter { it.enabled }.map { s ->
            PromptRow("skill:" + s.name, "/" + s.name, s.desc.ifBlank { "Installed skill" }, Ic.AutoAwesome) }
    val menuRows = when (lastKind) {
        "at" -> if (plusOpen) sources else sources.filter { it.name.lowercase().contains(tokenQuery) }
        "slash" -> commands.filter { tokenQuery.isBlank() || it.name.removePrefix("/").lowercase().contains(tokenQuery) || it.desc.lowercase().contains(tokenQuery) }
        else -> emptyList()
    }
    val efforts = listOf("Low", "Medium", "High")
    val effortSupported = Llm.effortSupported(S.model)
    val effortIdx = efforts.indexOf(S.ch("effort", "Medium")).let { if (it >= 0) it else 1 }
    val maxed = effortSupported && effortIdx == efforts.lastIndex
    // Typing energy for the max-effort sparks (original: +0.22 per keystroke, cap 1.6).
    val typing = remember { floatArrayOf(0f, 0f) } // energy, strokes
    fun pickRow(row: PromptRow) {
        val head = if (tokenMatch != null && !plusOpen) text.substring(0, tokenMatch.range.first + tokenMatch.groupValues[1].length) else text
        when {
            row.attach -> { setText(head); onPlus() }
            lastKind == "at" && row.key == "web" -> { setText(head); if ("Web search" !in atts) atts.add("Web search") }
            lastKind == "at" && row.key == "connectors" -> { setText(head); S.push(Screen.Page("connectors")) }
            lastKind == "at" && row.key.startsWith("plugin:") -> setText(head + row.name + " mein ")
            lastKind == "at" && row.key == "project" -> { setText(head); S.home(); S.tab = 1 }
            lastKind == "at" -> setText(head + "@" + row.name + " ")
            else -> setText(head + row.name + " ")
        }
        plusOpen = false; effortOpen = false; modelOpen = false; dismissedToken = null; fr.requestFocus()
    }
    var menuH by remember { mutableIntStateOf(0) }
    val menuGapPx = with(dens) { 8.dp.roundToPx() }
    val washA by animateFloatAsState(if (maxed) 1f else 0f, tween(500), label = "wash")
    Box(modifier.padding(horizontal = 12.dp).widthIn(max = 400.dp).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()
            .graphicsLayer { shape = composerShape; clip = true }
            .then(if (haze != null && !dashed) Modifier.glass(haze, composerShape, p.composer, rim = true) else Modifier.background(p.composer, composerShape))
            .border(1.dp, p.composerLine, composerShape)
            .drawBehind {
                if (washA > 0f) drawRect(Brush.radialGradient(
                    colors = listOf(spark.copy(alpha = 0.26f * washA), Color.Transparent),
                    center = Offset(0f, size.height), radius = maxOf(size.width * 1.4f, size.height * 1.2f) * 0.62f))
                if (dashed) { val sw = 1.dp.toPx()
                    drawRoundRect(dashColor, Offset(sw / 2, sw / 2), size.copy(size.width - sw, size.height - sw), CornerRadius(cornerR.toPx()),
                        style = Stroke(1.3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))) }
            }) {
            if (maxed) PromptSparks(spark, typing, Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (atts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    atts.toList().forEach { a -> PromptAttachChip(a) { atts.remove(a) } }
                }
                val ghostFull = remember(text) { if (text.length < 3) null else GHOSTS.firstOrNull { it.startsWith(text, true) && it.length > text.length } }
                GhostAccept(ghostFull, text) { setText(it) }
                BasicTextField(tfv, { v ->
                        if (v.text != text) { typing[0] = minOf(1.6f, typing[0] + 0.22f); typing[1] = minOf(4f, typing[1] + 1f)
                            dismissedToken = null; plusOpen = false; effortOpen = false; modelOpen = false; activeRow = 0 }
                        tfv = v
                    }, Modifier.fillMaxWidth().heightIn(min = 22.dp, max = maxFieldH).verticalScroll(fieldScroll)
                    .focusRequester(fr).onPreviewKeyEvent { e -> val g = GHOSTS.firstOrNull { text.length >= 3 && it.startsWith(text, true) && it.length > text.length }; if (e.key == androidx.compose.ui.input.key.Key.Tab && g != null) { setText(g); true } else false }.onGloballyPositioned { Fly.composerText = it.boundsInRoot() }
                    .onFocusChanged { if (focused != it.isFocused) { focused = it.isFocused; onFocus(it.isFocused); if (it.isFocused) { plusOpen = false; effortOpen = false; modelOpen = false } } },
                    textStyle = TextStyle(color = p.text, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(p.text),
                    singleLine = false, minLines = 1, maxLines = Int.MAX_VALUE, onTextLayout = { fieldLayout = it },
                    decorationBox = { inner ->
                        val ghost = remember(text) { if (text.length < 3) null else GHOSTS.firstOrNull { it.startsWith(text, true) && it.length > text.length }?.substring(text.length) }
                        val partial = if (sp.active) sp.partial else ""
                        if (partial.isNotEmpty()) Text(buildAnnotatedString { withStyle(SpanStyle(color = Color.Transparent)) { append(if (text.isEmpty()) "" else text + " ") }; withStyle(SpanStyle(color = p.text.copy(alpha = 0.55f))) { append(partial) } }, fontSize = 16.sp, lineHeight = 22.sp)
                        else if (ghost != null) Text(buildAnnotatedString { withStyle(SpanStyle(color = Color.Transparent)) { append(text) }; withStyle(SpanStyle(color = p.text.copy(alpha = 0.45f))) { append(ghost) } }, fontSize = 16.sp, lineHeight = 22.sp)
                        if (text.isEmpty() && partial.isEmpty()) Text(if (sp.active) "Listening…" else placeholder,
                            color = p.text.copy(alpha = 0.45f), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    PromptIconBtn(Ic.Add, "Add files and sources", 16.dp, on = plusOpen) {
                        effortOpen = false; modelOpen = false; activeRow = 0; plusOpen = !plusOpen }
                    PromptTextBtn(on = modelOpen, maxed = false, onClick = {
                            plusOpen = false; effortOpen = false; modelOpen = !modelOpen
                            if (modelOpen) Llm.bg.launch { Llm.refreshAll(); Llm.ensureAntigravity() } }) {
                        Text(S.modelLabel(), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                        Icon(Ic.KeyboardArrowDown, "Choose model", modifier = Modifier.size(12.dp))
                    }
                    if (effortSupported) PromptTextBtn(on = effortOpen, maxed = maxed, onClick = {
                            plusOpen = false; modelOpen = false; effortOpen = !effortOpen }) {
                        Icon(Ic.AutoAwesome, "Choose effort", modifier = Modifier.size(13.dp))
                        Text(efforts[effortIdx], fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                    Spacer(Modifier.weight(1f))
                    PromptIconBtn(Ic.Phone, "Live call", 15.dp, on = false) { fm.clearFocus(); onVoice() }
                    if (sp.active) PromptEqBtn { sp.stop() }
                    else PromptIconBtn(Ic.MicNone, "Dictate", 15.dp, on = false) { fm.clearFocus(); perm.launch(Manifest.permission.RECORD_AUDIO) }
                    val canSend = text.isNotBlank() || atts.isNotEmpty()
                    SendMorph(canSend, streaming && !canSend) {
                        when { streaming && !canSend -> { h(Fx.H.MEDIUM); onStop() }; canSend -> { plusOpen = false; effortOpen = false; modelOpen = false; send() }; else -> Unit }
                    }
                }
            }
        }
        // Menu above the card: bottom calc(100% + 8px), pop 180ms, origin bottom
        // (bottom-left for the 248dp effort menu).
        AnimatedVisibility(openKind != null, Modifier.align(Alignment.TopStart)
            // Zero-size in layout (original is position:absolute): the menu overlays
            // above the card without growing the composer or moving it.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(0, 0) { placeable.placeRelative(0, -(menuH + menuGapPx)) }
            }
            .then(when (lastKind) { "effort" -> Modifier.width(248.dp); "model" -> Modifier.width(292.dp); else -> Modifier.fillMaxWidth() }),
            enter = fadeIn(tween(180, easing = PbEase)) + scaleIn(tween(180, easing = PbEase), 0.98f,
                TransformOrigin(if (lastKind == "effort" || lastKind == "model") 0f else 0.5f, 1f)) +
                slideInVertically(tween(180, easing = PbEase)) { with(dens) { 4.dp.roundToPx() } },
            exit = fadeOut(tween(120))) {
            Column(Modifier.onSizeChanged { menuH = it.height }
                .shadow(10.dp, RoundedCornerShape(12.dp), ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
                .clip(RoundedCornerShape(12.dp)).background(menuBg)
                .then(if (lastKind == "effort") Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp) else Modifier.padding(4.dp))) {
                if (lastKind == "model") PromptModelMenu { modelOpen = false }
                else if (lastKind == "effort") PromptEffort(efforts, effortIdx, maxed, spark) { i ->
                    S.choice["effort"] = efforts[i]; S.save() }
                else Box(Modifier.fillMaxWidth()) {
                    val glowY by animateDpAsState((activeRow.coerceIn(0, maxOf(0, menuRows.size - 1)) * 36).dp, tween(220, easing = PbEase), label = "glow")
                    if (menuRows.isNotEmpty()) Box(Modifier.fillMaxWidth().height(36.dp).offset(y = glowY)
                        .clip(RoundedCornerShape(8.dp)).background(p.text.copy(alpha = 0.08f)))
                    Column(Modifier.heightIn(max = 288.dp).verticalScroll(rememberScrollState())) {
                        menuRows.forEachIndexed { i, row ->
                            Row(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp))
                                .clickable { activeRow = i; pickRow(row) }.padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (row.key.startsWith("skill:")) LogoTile(row.key.removePrefix("skill:"), row.name.removePrefix("/"), 22.dp)
                                else Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                                    row.icon?.let { Icon(it, null, tint = p.text.copy(alpha = 0.7f), modifier = Modifier.size(15.dp)) } }
                                Text(row.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.text, maxLines = 1)
                                Text(row.desc, fontSize = 12.sp, color = p.text.copy(alpha = 0.55f), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                        if (menuRows.isEmpty()) Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("No matches for \"" + tokenQuery + "\"", fontSize = 12.sp, color = p.text.copy(alpha = 0.55f), maxLines = 1) }
                    }
                }
            }
        }
    }
}

/** PromptBar easing: cubic-bezier(0.23, 1, 0.32, 1) for pop, glow, press and slider. */
private val PbEase = androidx.compose.animation.core.CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

private class PromptRow(val key: String, val name: String, val desc: String, val icon: ImageVector?, val attach: Boolean = false)

/** PromptBar icon button: 28dp, rounded 8, ink 60% -> ink on an ink 8% wash (150ms), press scale 0.94 (160ms). */
@Composable
private fun PromptIconBtn(icon: ImageVector, desc: String, iconSize: Dp, on: Boolean, onClick: () -> Unit) {
    val p = pal; val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(160, easing = PbEase), label = "pbPress")
    val bg by animateColorAsState(if (on) p.text.copy(alpha = 0.08f) else Color.Transparent, tween(150), label = "pbBg")
    val tint by animateColorAsState(if (on) p.text else p.text.copy(alpha = 0.6f), tween(150), label = "pbTint")
    Box(Modifier.size(32.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(8.dp)).background(bg)
        .clickable(src, null, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** PromptBar model/effort button: 28dp, rounded 8, padding 8, gap 4, 12sp medium ink 70% -> ink, spark at max effort. */
@Composable
private fun PromptTextBtn(on: Boolean, maxed: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val p = pal
    val bg by animateColorAsState(if (on) p.text.copy(alpha = 0.08f) else Color.Transparent, tween(150), label = "pbBg")
    val tint = if (maxed) Color(0xFFB39DFF) else if (on) p.text else p.text.copy(alpha = 0.7f)
    Row(Modifier.height(32.dp).clip(RoundedCornerShape(8.dp)).background(bg).clickable(onClick = onClick)
        .padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides tint) { content() }
    }
}

/** Listening state of the mic button: 3 eq bars, 14dp tall, 2.5dp wide, 900ms ease-in-out, delays 0/150/300ms. Tap stops. */
@Composable
private fun PromptEqBtn(onClick: () -> Unit) {
    val p = pal; var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { val start = System.currentTimeMillis(); while (true) { t = System.currentTimeMillis() - start; delay(16) } }
    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(p.text.copy(alpha = 0.08f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(Modifier.height(14.dp), horizontalArrangement = Arrangement.spacedBy(2.5.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0..2) {
                val phase = ((t - i * 150L) % 900L).let { if (it < 0) it + 900L else it } / 900f
                val sy = 0.675f + 0.325f * sin(phase * 2f * Math.PI.toFloat() - Math.PI.toFloat() / 2f)
                Box(Modifier.width(2.5.dp).fillMaxHeight().graphicsLayer { scaleY = sy }.clip(RoundedCornerShape(50)).background(p.text))
            }
        }
    }
}

/** Attachment chip: 26dp, rounded 8, ink 8%, pop 200ms from opacity 0 / translateY 4 / scale 0.98. */
@Composable
private fun PromptAttachChip(name: String, onRemove: () -> Unit) {
    val p = pal; var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(200, easing = PbEase), label = "chipA")
    Row(Modifier.height(26.dp).graphicsLayer { alpha = a; scaleX = 0.98f + 0.02f * a; scaleY = 0.98f + 0.02f * a; translationY = (1f - a) * 4.dp.toPx() }
        .clip(RoundedCornerShape(8.dp)).background(p.text.copy(alpha = 0.08f)).padding(start = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(attIcon(name), null, tint = p.text, modifier = Modifier.size(12.dp))
        Text(name, fontSize = 12.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 144.dp))
        Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
            Icon(Ic.Close, "Remove " + name, tint = p.text.copy(alpha = 0.6f), modifier = Modifier.size(10.dp)) }
    }
}

/** Effort menu body: header, Faster/Smarter, and the 22dp slider (EDGE 11, fill + thumb glide 220ms, spark at max). */
@Composable
private fun PromptEffort(efforts: List<String>, idx: Int, maxed: Boolean, spark: Color, onPick: (Int) -> Unit) {
    val p = pal; val h = haptic()
    val idxNow by rememberUpdatedState(idx); val onPickNow by rememberUpdatedState(onPick)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Effort", fontSize = 13.sp, lineHeight = 18.sp, color = p.text.copy(alpha = 0.55f))
        Text(efforts[idx], fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = p.text)
        Spacer(Modifier.weight(1f))
        Icon(Ic.Info, "Higher effort thinks longer before answering", tint = p.text.copy(alpha = 0.55f), modifier = Modifier.size(14.dp))
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("Faster", fontSize = 12.sp, lineHeight = 16.sp, color = p.text.copy(alpha = 0.55f), modifier = Modifier.weight(1f))
        Text("Smarter", fontSize = 12.sp, lineHeight = 16.sp, color = p.text.copy(alpha = 0.55f))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).height(22.dp)) {
        val w = maxWidth; val edge = 11.dp
        fun stepX(i: Int) = edge + (w - edge * 2) * (i.toFloat() / maxOf(1, efforts.size - 1))
        val fillW by animateDpAsState(if (idx == efforts.lastIndex) w else stepX(idx) + 7.dp, tween(220, easing = PbEase), label = "effFill")
        val thumbX by animateDpAsState(stepX(idx) - 7.dp, tween(220, easing = PbEase), label = "effThumb")
        val fillC by animateColorAsState(if (maxed) spark.copy(alpha = 0.35f) else p.text.copy(alpha = 0.18f), tween(300), label = "effFillC")
        val thumbC by animateColorAsState(if (maxed) spark else p.text, tween(300), label = "effThumbC")
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)).background(p.text.copy(alpha = 0.08f))
            .pointerInput(efforts) {
                fun pick(x: Float) {
                    val k = (x - edge.toPx()) / maxOf(1f, size.width - 2 * edge.toPx())
                    val i = kotlin.math.round(k * (efforts.size - 1)).toInt().coerceIn(0, efforts.lastIndex)
                    if (i != idxNow) { h(Fx.H.SELECT); onPickNow(i) }
                }
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
                        pick(down.position.x)
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (ch.pressed) pick(ch.position.x) else break
                        }
                    }
                }
            }) {
            Box(Modifier.width(fillW).fillMaxHeight().clip(RoundedCornerShape(11.dp)).background(fillC))
            efforts.indices.forEach { i ->
                Box(Modifier.offset(x = stepX(i) - 2.dp, y = 9.dp).size(4.dp).clip(CircleShape).background(p.text.copy(alpha = 0.3f))) }
        }
        Box(Modifier.offset(x = thumbX, y = (-3).dp).size(14.dp, 28.dp)
            .shadow(2.dp, RoundedCornerShape(7.dp)).clip(RoundedCornerShape(7.dp)).background(thumbC))
    }
}

private class PromptSpark(var x: Float, var y: Float, val r: Float, val vy: Float, val sway: Float, val phase: Float, var life: Float, val span: Float)

/** Max-effort sparks: original canvas particles (26 burst, spawn every 140ms up to 30, rise 7-16px/s,
 *  sway, twinkle, edge fade 14, typing energy speeds them up). Glow is a faint halo (canvas shadowBlur). */
@Composable
private fun PromptSparks(color: Color, typing: FloatArray, modifier: Modifier = Modifier) {
    val parts = remember { mutableListOf<PromptSpark>() }
    var tick by remember { mutableIntStateOf(0) }
    var sizePx by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    LaunchedEffect(Unit) {
        var last = System.currentTimeMillis(); var due = 0.0; var speed = 1f; var pulse = 0f; var seeded = false
        fun spawn(burst: Boolean) {
            val w = sizePx.width; val hh = sizePx.height; if (w <= 0f || hh <= 0f) return
            parts.add(PromptSpark(Random.nextFloat() * w, if (burst) hh * (0.2f + Random.nextFloat() * 0.8f) else hh + 3f,
                0.9f + Random.nextFloat() * 1.1f, -(7f + Random.nextFloat() * 9f), (Random.nextFloat() - 0.5f) * 10f,
                Random.nextFloat() * 6.283f, if (burst) Random.nextFloat() * 1.2f else 0f, 2.4f + Random.nextFloat() * 2.4f))
        }
        while (true) {
            delay(16)
            val now = System.currentTimeMillis(); val dt = minOf(0.05f, (now - last) / 1000f); last = now
            if (!seeded && sizePx.width > 0f) { seeded = true; typing[1] = 0f; repeat(26) { spawn(true) } }
            typing[0] = (typing[0] * kotlin.math.exp(-dt / 0.8f)).toFloat()
            pulse = (pulse * kotlin.math.exp(-dt / 0.16f)).toFloat()
            if (typing[1] > 0f) { typing[1] = 0f; pulse = 1f }
            val energy = typing[0]
            speed += (1f + energy * 6f - speed) * (1f - kotlin.math.exp(-dt / 0.15f)).toFloat()
            due += dt; while (due > 0.14) { due -= 0.14; if (parts.size < 30) spawn(false) }
            val dens = 2.5f // web px -> phone px, so rise/sway read at the original scale
            val it = parts.iterator()
            while (it.hasNext()) { val s = it.next(); s.life += dt
                if (s.life > s.span) { it.remove(); continue }
                s.y += s.vy * dt * speed * dens
                if (s.y < -4f * dens) { s.y = sizePx.height + 3f * dens; s.x = Random.nextFloat() * sizePx.width } }
            tick++
        }
    }
    Canvas(modifier.onSizeChanged { sizePx = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }) {
        tick // draw-phase read
        val now = System.currentTimeMillis(); val energy = typing[0]; val dens = 2.5f
        for (s in parts) {
            val k = s.life / s.span
            val twinkle = 0.7f + 0.3f * sin((now / 160f) * (1f + energy) + s.phase)
            val edge = minOf(1f, maxOf(0f, s.y / (14f * dens)), maxOf(0f, (size.height - s.y) / (14f * dens)))
            val alpha = minOf(1f, sin(k * Math.PI.toFloat()) * (0.9f + energy * 0.25f) * twinkle) * edge
            if (alpha <= 0f) continue
            val cx = s.x + sin((now / 900f) * (1f + energy * 0.8f) + s.phase) * s.sway * dens
            val r = s.r * twinkle * (1f + energy * 0.35f) * dens
            drawCircle(color.copy(alpha = alpha * 0.22f), r * 3f, Offset(cx, s.y))
            drawCircle(color.copy(alpha = alpha), r, Offset(cx, s.y))
        }
    }
}

/**
 * Send button, PromptBar SendGlyph: the 16dp glyph morphs arrow -> square by
 * interpolating the original 24-unit polygon points over 240ms
 * cubic-bezier(0.77,0,0.175,1), with squash 0.12 and tilt 8deg at mid-morph
 * (goo = sin(v*pi)). Button 28dp rounded 8, ink 12% wash -> ink when armed
 * (200ms), press scale 0.96 (160ms), disabled while not armed.
 */
@Composable fun SendMorph(ready: Boolean, busy: Boolean, onClick: () -> Unit) {
    val p = pal
    val armed = ready || busy
    val v by animateFloatAsState(if (busy) 1f else 0f,
        tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(0.77f, 0f, 0.175f, 1f)), label = "sendMorph")
    val dir = if (busy) 1f else -1f
    val bg by animateColorAsState(if (armed) p.text else androidx.compose.ui.graphics.lerp(p.composer, p.text, 0.12f), tween(200), label = "sendBg")
    val fg by animateColorAsState(if (armed) p.composer else androidx.compose.ui.graphics.lerp(p.composer, p.text, 0.55f), tween(200), label = "sendFg")
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && armed) 0.96f else 1f, tween(160, easing = PbEase), label = "sendPress")
    Box(Modifier.size(32.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(8.dp)).background(bg)
        .clickable(src, null, enabled = armed, onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp).graphicsLayer {
            val goo = sin(v * Math.PI.toFloat()); val sx = 1f - 0.12f * goo
            rotationZ = dir * 8f * goo; scaleX = sx; scaleY = 1f / sx
        }) {
            val arrow = floatArrayOf(12f, 4.5f, 18.5f, 11f, 14.25f, 11f, 14.25f, 19.5f, 9.75f, 19.5f, 9.75f, 11f, 5.5f, 11f)
            val square = floatArrayOf(12f, 6f, 18f, 6f, 18f, 12f, 18f, 18f, 6f, 18f, 6f, 12f, 6f, 6f)
            val u = size.width / 24f
            val path = Path()
            for (i in arrow.indices step 2) {
                val x = (arrow[i] + (square[i] - arrow[i]) * v) * u
                val y = (arrow[i + 1] + (square[i + 1] - arrow[i + 1]) * v) * u
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, fg)
            drawPath(path, fg, style = Stroke(2f * u, join = StrokeJoin.Round))
        }
    }
}

@Composable fun StopButton(onClick: () -> Unit) {
    Box(Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape).background(pal.chip).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Ic.Stop, "Stop", tint = pal.text.copy(alpha = 0.8f), modifier = Modifier.size(22.dp))
    }
}

// ---------------- messages ----------------
/** Prepared (cleaned + classified) reply text, cached across LazyColumn item disposal so scrolling
 *  a long reply back into view does not re-run the regex cleaning/classification on the main thread. */
private class MsgPrep(val len: Int, val hash: Int, val cleaned: String, val fence: Boolean, val md: Boolean, val link: Boolean)
private object MsgPrepCache {
    private val map = object : LinkedHashMap<Long, MsgPrep>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, MsgPrep>) = size > 64
    }
    fun get(m: Msg): MsgPrep = synchronized(map) {
        val hit = map[m.id]
        if (hit != null && hit.len == m.text.length && hit.hash == m.text.hashCode()) hit
        else {
            val cleaned = if (m.text.isEmpty()) "" else clean26(m.text)
            MsgPrep(m.text.length, m.text.hashCode(), cleaned, cleaned.contains(FENCE25), hasMd(cleaned), Links293.has(cleaned))
                .also { map[m.id] = it }
        }
    }
}

@Composable
fun Messages(chat: Chat, state: LazyListState, top: Dp, bottom: Dp, onTool: () -> Unit) {
    // reverseLayout: item 0 is the newest message at the bottom. While at the bottom, a growing (streaming) reply and a
    // shrinking viewport (keyboard opening) both stay anchored to the bottom edge with no manual scrolling.
    // Own sends always jump to the newest message; incoming messages only while the user is near the bottom.
    LaunchedEffect(chat.msgs.size) { if (chat.msgs.isNotEmpty() && (chat.msgs.last().role == Role.USER || state.firstVisibleItemIndex <= 2)) state.animateScrollToItem(0) }
    // Perf: resolve "is last AI message" once here. The item lambda must not read chat.msgs (it used to
    // call chat.msgs.indexOf(m) per item, which subscribed every visible item to the whole list, so
    // every streaming token recomposed every visible message).
    val lastAiId = chat.msgs.lastOrNull { it.role == Role.AI }?.id
    val rev = chat.msgs.asReversed()
    val fm = LocalFocusManager.current
    // onTap only: a long press must fall through to the messages' SelectionContainers (copy),
    // never be swallowed by this tap-to-dismiss-keyboard detector.
    LazyColumn(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { fm.clearFocus() }) }, state, reverseLayout = true, contentPadding = PaddingValues(top = top, bottom = bottom)) {
        item("end", contentType = "end") { Spacer(Modifier.height(1.dp)) }
        items(rev, key = { it.id }, contentType = { it.role }) { m ->
            if (m.role == Role.USER) UserBubble(m) else AiMsgGate(chat.id, chat.botId, m, m.id == lastAiId, onTool)
        }
    }
}

/** Streaming throttle: tokens can arrive far faster than frames. The gate keeps the latest message
 *  and only hands a new one to AiMsg every 48ms, so a fast stream cannot recompose/relayout the
 *  reply (and re-parse its markdown/code fences) on every token. The finished message shows at once. */
@Composable
fun AiMsgGate(chatId: String, botId: String?, m: Msg, isLast: Boolean, onTool: () -> Unit) {
    if (!m.streaming) { AiMsg(chatId, botId, m, isLast, onTool); return }
    var shown by remember(m.id) { mutableStateOf(m) }
    val latest = remember(m.id) { arrayOf(m) }
    latest[0] = m
    LaunchedEffect(m.id) {
        while (true) {
            delay(48)
            if (shown !== latest[0]) shown = latest[0]
        }
    }
    AiMsg(chatId, botId, shown, isLast, onTool)
}

@Composable
fun UserBubble(m: Msg) {
    // Perf: peek Fly.id without subscribing this bubble to it (every send used to recompose all
    // visible bubbles); the layer lambda below still reacts to Fly.id in the draw phase.
    val a = remember { Animatable(if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { Fly.id } == m.id || System.currentTimeMillis() - m.time >= 3000) 1f else 0f) }
    LaunchedEffect(Unit) { if (a.value < 1f) a.animateTo(1f, spring(1f, 420f)) }
    val split = remember(m.text) { splitAtts(m.text) }
    val r = Tok.bubbleR + 4.dp
    Box(Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), contentAlignment = Alignment.CenterEnd) {
        Column(horizontalAlignment = Alignment.End) {
            split.second.forEach { AttCard(it) }
            // Long-press selects/copies the user's own message too (system toolbar, no app toast).
            if (split.first.isNotBlank()) SelectionContainer { Text(split.first, Modifier.onGloballyPositioned { if (Fly.id == m.id) Fly.to = it.boundsInRoot() }
                .graphicsLayer { val v = a.value; scaleX = 0.85f + 0.15f * v; scaleY = 0.85f + 0.15f * v; alpha = if (Fly.id == m.id) 0f else v.coerceIn(0f, 1f); translationY = (1f - v) * 40f; transformOrigin = TransformOrigin(1f, 1f) }
                .clip(RoundedCornerShape(r, r, 6.dp, r)).background(pal.bubble).padding(horizontal = 14.dp, vertical = 9.dp), color = if (pal.bubble.luminance() < 0.35f) Color.White else Color(0xFF111113), fontSize = Tok.msgSp.sp, lineHeight = (Tok.msgSp * 1.44f).sp) }
        }
    }
}

@Composable fun ThinkingLabel() {
    val inf = rememberInfiniteTransition(label = "tl"); val x by inf.animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "x")
    val c = pal.muted
    Text("Thinking", Modifier.padding(start = 10.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent { drawContent(); drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(size.width * x - 40f, 0f), Offset(size.width * x + 40f, 0f)), blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop) },
        color = c, fontSize = 14.sp)
}

/** Thinking: the brand mark spinning smoothly with a gentle breathe, left aligned under the user message. */
@Composable
fun ThinkingDots() {
    Box(Modifier.padding(vertical = 4.dp)) { VisiAvatar(S.choice["header.visiFigure"] ?: "visitor", S.choice["header.visiMood"] ?: "warm", S.choice["header.visiForm"] ?: "figure", "think", 34.dp, animate = false, framing = "face") }
}

@Composable
fun AiMsg(chatId: String, botId: String?, m0: Msg, isLast: Boolean, onTool: () -> Unit) {
    // Perf: all parameters are stable (ids + the Msg data class) so unchanged messages skip
    // recomposition entirely; cleaned/classified text comes from MsgPrepCache.
    val prep = remember(m0.id, m0.text) { MsgPrepCache.get(m0) }
    val m = remember(m0, prep) { val base = if (prep.cleaned === m0.text || m0.text.isEmpty()) m0 else m0.copy(text = prep.cleaned)
        base.copy(text = base.text.replace(Regex("\\[\\[OPTIONS:[^\\]]*\\]\\]"), "").replace("[[CONNECT_FREE_KEY]]", "").trimEnd()) }
    val p = pal
    val serif = S.ch("respFont", "Sans") == "Serif"
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (m.tool) Row(Modifier.padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).clickable { onTool() }
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Description, null, tint = p.muted, modifier = Modifier.size(18.dp))
            Text("  Viewing file", color = p.text, fontSize = 14.sp)
            Icon(Ic.KeyboardArrowRight, null, tint = p.muted, modifier = Modifier.size(18.dp))
        }
        val bot = remember(botId) { S.bot(botId) }
        // 2.5: the bot avatar sits ABOVE the assistant message (small row with avatar + name); the message uses the full width.
        val av = isLast && (bot != null || Tok.thinkingAvatar)
        if (av) Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // Main chat: small white AI Orb (thinking while streaming), never the old avatar.
            // Bots keep their own avatar.
            if (bot != null) BotSlot(chatId, m, bot, true)
            else VisiAvatar(S.choice["header.visiFigure"] ?: "visitor", S.choice["header.visiMood"] ?: "warm", S.choice["header.visiForm"] ?: "figure", if (m.streaming) "think" else "idle", 34.dp, animate = false, framing = "face")
            Text(bot?.name ?: Brand.NAME, color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
        }
        // 2.9.1: the activity card lives inside the assistant message, under the avatar and name, above the reply text.
        // Live steps from the first moment; the spinning mark is only a fallback for the
        // instant before the first step exists, so the reply area is never blank.
        if (m.streaming && m.text.isEmpty() && m.steps.isBlank() && ToolRun.steps[m.id].isNullOrEmpty())
            Row(verticalAlignment = Alignment.CenterVertically) { ThinkingDots(); ThinkingLabel() }
        ActivityTimeline(m)
        // The reply lives in its own bubble, mirroring the user's: raised composer surface,
        // hairline outline, soft shadow on light, small top-left corner under the avatar row.
        // Short replies wrap like a bubble; long ones (and table/code inside) take the width.
        // Selection/copy works inside it (Markdown/plain/code carry their SelectionContainers).
        if (m.text.isNotEmpty()) {
            val bubbleShape = RoundedCornerShape(8.dp, 22.dp, 22.dp, 22.dp)
            Column(Modifier.padding(end = 20.dp)
                .shadow(if (p.dark) 2.dp else 7.dp, bubbleShape, ambientColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f), spotColor = Color.Black.copy(alpha = if (p.dark) 0.35f else 0.10f))
                .clip(bubbleShape).background(p.composer).border(0.8.dp, p.composerLine, bubbleShape)
                .padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (m.streaming && prep.fence) StreamReply25(m, p.text, if (serif) SerifF else SansF)
                else if (prep.fence) ReplyBody25(m.text, p.text, if (serif) SerifF else SansF, false, m.id.toString())
                else if (m.streaming || (!prep.md && !prep.link)) StreamText(m, p.text, if (serif) SerifF else SansF)
                else Markdown(m.text, p.text, if (serif) SerifF else SansF)
            }
        }
        // Options box: agent asked a confirm/choice question — tappable
        // buttons in their own box; a tap sends that option as the message.
        if (isLast && !m.streaming && m.text.isNotEmpty()) {
            val opts = remember(m0.text) {
                val marked = Regex("\\[\\[OPTIONS:([^\\]]+)\\]\\]").find(m0.text)?.groupValues?.get(1)
                    ?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(4)
                marked ?: if (Regex("(?i)(\\(yes\\s*/\\s*no\\)|shall i|should i proceed|do you want me to|confirm\\?)").containsMatchIn(m0.text))
                    listOf("Yes", "No") else emptyList()
            }
            if (opts.isNotEmpty()) Column(Modifier.padding(top = 12.dp, end = 20.dp).clip(RoundedCornerShape(18.dp))
                .background(p.card).border(0.8.dp, p.composerLine, RoundedCornerShape(18.dp)).padding(12.dp)) {
                Text("Choose one", color = p.muted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    opts.forEachIndexed { i, o ->
                        val primary = i == 0
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .background(if (primary) p.text else p.card2)
                            .border(0.8.dp, p.composerLine, RoundedCornerShape(50))
                            .clickable { S.chat(chatId)?.let { S.send(it, o) } }
                            .padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                            Text(o, color = if (primary) p.onText else p.text, fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    }
                }
            }
        }
        if (m0.text.contains("[[CONNECT_FREE_KEY]]") && !m.streaming) Box(Modifier.padding(top = 12.dp, end = 20.dp).clip(RoundedCornerShape(50))
            .background(p.text).clickable { S.choice["providersFocus"] = "gemini,groq"; S.push(Screen.Page("providers")) }
            .padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Connect Free Key ->", color = p.onText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        }
        ProjectCard26(m)
        if (isLast && !m.streaming) ApkInstallCard()
        if (isLast && !m.streaming) GitHubConnectCard()
        if (m.art.isNotEmpty()) S.artifact(m.art)?.let { ArtifactCard(it, m.streaming) }
        AnimatedVisibility(!m.streaming, enter = fadeIn(tween(420, 220)) + expandVertically(tween(320, 120, FastOutSlowInEasing))) {
            Column {
                if (m.text.isNotEmpty()) Row(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(p.composer)
                    .border(0.8.dp, p.composerLine, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CopyBtn(m.text)
                    if (m.note.isNotBlank()) { var noteOpen by remember { mutableStateOf(false) }
                        SmallAct(Ic.Info, "Fallback details") { noteOpen = true }
                        if (noteOpen) AlertDialog({ noteOpen = false }, confirmButton = { TextButton({ noteOpen = false }) { Text("OK", color = Coral) } }, containerColor = p.card,
                            title = { Text("Switched model", color = p.text) }, text = { Text(m.note, color = p.muted) }) }
                    var shareOpen by remember { mutableStateOf(false) }
                    SmallAct(Ic.Share, "Share") { shareOpen = true }
                    if (shareOpen) ShareSheet(m.text) { shareOpen = false }
                    SmallAct(if (m.liked == 1) Ic.ThumbUpFilled else Ic.ThumbUp, "Good response", active = m.liked == 1) { S.chat(chatId)?.let { setLike(it, m0, if (m.liked == 1) 0 else 1) } }
                    SmallAct(if (m.liked == -1) Ic.ThumbDownFilled else Ic.ThumbDown, "Bad response", active = m.liked == -1) { S.chat(chatId)?.let { setLike(it, m0, if (m.liked == -1) 0 else -1) } }
                    if (isLast) SmallAct(Ic.Refresh, "Regenerate") { S.chat(chatId)?.let { S.regenerate(it) } }
                    ListenBtn(m.id, m.text)
                }
                if (isLast) Text("${Brand.NAME} is AI and can make mistakes.", color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp, start = 6.dp))
            }
        }
    }
}

private fun setLike(c: Chat, m: Msg, v: Int) { val i = c.msgs.indexOfFirst { it.id == m.id }; if (i >= 0) { c.msgs[i] = m.copy(liked = v); S.save() } }

@Composable fun SmallAct(icon: ImageVector, desc: String, active: Boolean = false, onClick: () -> Unit) = IconBtn(icon, desc, tint = if (active) Coral else pal.muted, size = 42.dp, iconSize = 18.dp, onClick = onClick)

/** Listen button in its own scope: Speaker.playing changes recompose only this button, not every message. */
@Composable
fun ListenBtn(id: Long, text: String) {
    val ctx = LocalContext.current
    SmallAct(if (Speaker.playing == id) Ic.Pause else Ic.VolumeUp, "Listen") { Speaker.toggle(ctx, id, text) }
}

/** Copy with our own tick morph only. copySilent marks the clip sensitive so Android 13+'s own
 *  clipboard popup hides the message text; the app adds no toast on top of it (no double copy). */
@Composable
fun CopyBtn(text: String) {
    val ctx = LocalContext.current; var done by remember { mutableStateOf(false) }
    LaunchedEffect(done) { if (done) { delay(1600); done = false } }
    Box(Modifier.size(42.dp).clip(CircleShape).press {
        copySilent(ctx, "message", text); done = true
    }, contentAlignment = Alignment.Center) {
        AnimatedContent(done, transitionSpec = { (scaleIn(spring(0.45f, Spring.StiffnessMedium)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "copy") { d ->
            if (d) Icon(Ic.Check, "Copied", tint = Coral, modifier = Modifier.size(18.dp))
            else Icon(Ic.ContentCopy, "Copy", tint = pal.muted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun ArtifactCard(a: Artifact, working: Boolean) {
    val p = pal
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, p.line, RoundedCornerShape(18.dp)).background(p.card)
        .press { S.push(Screen.ArtifactView(a.id)) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(p.card2), contentAlignment = Alignment.Center) { Icon(Ic.Description, null, tint = p.text) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (working) Row(verticalAlignment = Alignment.CenterVertically) {
                // Alpha read in the layer phase only, so the pulse does not recompose the card per frame.
                val inf = rememberInfiniteTransition(label = "w"); val al = inf.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
                Box(Modifier.size(7.dp).graphicsLayer { alpha = al.value }.clip(CircleShape).background(Coral)); Text("  Still working on it...", color = p.muted, fontSize = 13.sp)
            } else Text("Artifact", color = p.muted, fontSize = 13.sp)
        }
    }
}

// ---------------- sheets ----------------
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val st = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) { Fx.pop() }
    ModalBottomSheet(onDismiss, sheetState = st, shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), containerColor = glassSheetColor(pal.bg),
        scrimColor = Color.Black.copy(alpha = 0.35f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(pal.line)) }) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            PopupBlurBehind()
            content()
        }
    }
}

@Composable
fun SheetHeader(title: String, onClose: () -> Unit, back: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth()) { if (back != null) IconBtn(Ic.ArrowBack, "Back", onClick = back) else IconBtn(Ic.Close, "Close", bg = pal.card, onClick = onClose) }
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
    }
}

@Composable
fun ModelSheet(onDismiss: () -> Unit) {
    val p = pal; val h = haptic()
    var more by remember { mutableStateOf(false) }; var effort by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        SheetHeader("Model", onDismiss)
        Spacer(8.dp)
        FreeModelList(onDismiss)
        Group {
            SRow("Effort", value = S.ch("effort", "Medium")) { effort = !effort }
            AnimatedVisibility(effort) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(p.card2).padding(4.dp)) {
                    listOf("Low", "Medium", "High").forEach { e ->
                        val sel = S.ch("effort", "Medium") == e
                        Text(e, Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (sel) p.text else Color.Transparent).clickable { h(Fx.H.SELECT); S.choice["effort"] = e; S.save() }
                            .padding(vertical = 8.dp), color = if (sel) p.onText else p.text, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
            SRow(if (more) "Fewer models" else "More models") { more = !more }
        }
    }
}

@Composable
fun MoreSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    Sheet(onDismiss) {
        SheetHeader("More", onDismiss); Spacer(8.dp)
        Group {
            SRow("Record video", Ic.Videocam) { onDismiss(); runCatching { ctx.startActivity(Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE)) } }
            Hair()
            ToggleRow("websearch", "Web search", icon = Ic.Globe, def = true)
        }
    }
}

/** "Viewing file" sheet: honest — real steps live in the message timeline above. */
@Composable
fun ToolSheet(onDismiss: () -> Unit) {
    val p = pal
    Sheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            SheetHeader("File", onDismiss)
            Text("The agent's real steps for this file are in the timeline on the message above — tap it to see exactly what was read.",
                color = p.muted, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        }
    }
}

@Composable
fun TimelineRow(t: String, done: Boolean, last: Boolean, modifier: Modifier = Modifier, chevron: Boolean = false) {
    val p = pal
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (!last) Box(Modifier.padding(top = 28.dp).width(1.dp).fillMaxHeight().background(p.line))
            if (done) Icon(Ic.CheckCircle, null, tint = p.text, modifier = Modifier.size(20.dp).background(p.bg))
            else { val inf = rememberInfiniteTransition(label = "g"); val g = inf.animateFloat(0.4f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "g")
                Box(Modifier.size(22.dp).graphicsLayer { scaleX = g.value; scaleY = g.value }.clip(CircleShape).background(Coral.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) { Box(Modifier.size(9.dp).clip(CircleShape).background(Coral)) } }
        }
        Text(t, color = if (done) p.text else p.muted, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        if (chevron) Icon(Ic.KeyboardArrowRight, null, tint = p.muted)
    }
}

// ---------------- the chat pane shared by Home, bot chats and project chats ----------------
@Composable
fun ChatPane(chat: Chat?, placeholder: String, navPad: Dp, dashed: Boolean = false, topPad: Dp, newChat: () -> Chat, onFocus: (Boolean) -> Unit = {},
             empty: @Composable BoxScope.() -> Unit, header: @Composable () -> Unit) {
    val p = pal
    var plus by remember { mutableStateOf(false) }; var plusMore by remember { mutableStateOf(false) }; var modelSheet by remember { mutableStateOf(false) }
    var moreSheet by remember { mutableStateOf(false) }; var toolSheet by remember { mutableStateOf(false) }; var callOpen by remember { mutableStateOf(false) }
    val attHolder = remember { AttHolder() }; val atts = attHolder.list
    // Perf: derived booleans + remembered callbacks, so streaming tokens do not recompose the whole
    // pane (header, composer, wallpaper) through a raw chat.msgs read in this composition.
    val hasMsgs by remember(chat?.id) { derivedStateOf { chat != null && chat.msgs.isNotEmpty() } }
    val chatNow by rememberUpdatedState(chat); val newChatNow by rememberUpdatedState(newChat)
    val onTool = remember { { toolSheet = true } }
    val onSend = remember { { t: String -> val c = chatNow ?: newChatNow(); S.send(c, t); Fly.start(c.msgs.lastOrNull { it.role == Role.USER }?.id, t) } }
    val onStop: () -> Unit = remember { { chatNow?.let { S.stop(it) }; Unit } }
    val onPlus = remember { { plusMore = true } }; val onModel = remember { { modelSheet = true } }
    val ctxA = LocalContext.current
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) atts.add(Attach.add(ctxA, u)) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) atts.add(Attach.add(ctxA, u)) }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) atts.add(Attach.add(ctxA, u)) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { b -> if (b != null) atts.add(Attach.addBitmap(b)) }
    val list = rememberLazyListState()
    val imeIns = WindowInsets.ime   // read only in layout lambdas below (frame-synced, no recomposition per IME frame)
    val composerHs = remember { mutableIntStateOf(0) }
    val haze = rememberGlass()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().glassSource(haze)) {
            Wallpaper()
            if (!hasMsgs) Box(Modifier.fillMaxSize().padding(bottom = navPad + 170.dp), content = empty)
            else Box(Modifier.fillMaxSize().imeShrink(imeIns, navPad) { composerHs.intValue + (navPad + 8.dp).roundToPx() }) { Messages(chat!!, list, topPad, 12.dp, onTool) }
        }
        // Soft backdrop blur behind the header only (Muse-style): scrolled chat
        // blurs under the orb/buttons, no solid black layer. Fades out downwards.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(112.dp)
            .glass(haze, androidx.compose.ui.graphics.RectangleShape, p.bg, rim = false)
            .drawBehind { drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(Color.Transparent, p.bg.copy(alpha = 0.55f)))) })
        header()
        Composer(placeholder, dashed, chat != null && S.streaming[chat.id] == true,
            Modifier.align(Alignment.BottomCenter).imeLift(imeIns, navPad).padding(bottom = navPad + 8.dp).onSizeChanged { composerHs.intValue = it.height },
            onSend = onSend, onStop = onStop,
            onPlus = onPlus, onVoice = { callOpen = true }, onModel = onModel, attachments = attHolder, onFocus = onFocus, haze = haze)
        // Scroll-to-bottom: appears once the newest message is out of view; sits above the (lifted) composer.
        val away by remember { derivedStateOf { list.firstVisibleItemIndex > 1 } }
        val sc = rememberCoroutineScope()
        AnimatedVisibility(away && hasMsgs, Modifier.align(Alignment.BottomCenter).imeLift(imeIns, navPad).offset { androidx.compose.ui.unit.IntOffset(0, -(composerHs.intValue + (navPad + 20.dp).roundToPx())) },
            enter = fadeIn(tween(180)) + scaleIn(spring(0.6f, 500f), 0.6f), exit = fadeOut(tween(140)) + scaleOut(tween(160), 0.7f)) {
            Box(Modifier.size(40.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(p.card).border(0.6.dp, p.line, CircleShape).clickable { sc.launch { list.animateScrollToItem(0) } }, contentAlignment = Alignment.Center) {
                Icon(Ic.KeyboardArrowDown, "Scroll to latest", tint = p.text, modifier = Modifier.size(20.dp)) }
        }
        ReadAloudCard(Modifier.align(Alignment.BottomCenter).imeLift(imeIns, navPad).offset { androidx.compose.ui.unit.IntOffset(0, -(composerHs.intValue + (navPad + 12.dp).roundToPx())) })
        FlyOverlay()
        ToastHost(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp))
        if (callOpen) VoiceCall(S.bot(chat?.botId)?.instr ?: "") { callOpen = false }
    }
    if (modelSheet) ModelSheet2 { modelSheet = false }
    if (moreSheet) MoreSheet { moreSheet = false }
    if (plusMore) AttachSheet(listOf(
        AttachOpt("Camera", Ic.PhotoCamera) { camera.launch(null) },
        AttachOpt("Photos", Ic.Image) { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        AttachOpt("Files", Ic.Folder) { pickFile.launch(arrayOf("*/*")) },
        AttachOpt("PDF", Ic.Description) { pickPdf.launch(arrayOf("application/pdf")) },
        AttachOpt("Audio", Ic.GraphicEq) { pickFile.launch(arrayOf("audio/*")) },
        AttachOpt("Location", Ic.LocationOn) { if ("Location: current" !in atts) atts.add("Location: current") },
        AttachOpt("Connectors", Ic.Blocks) { S.push(Screen.Page("connectors")) },
        AttachOpt("Web", Ic.Globe) { if ("Web search" !in atts) atts.add("Web search") },
        AttachOpt("Project", Ic.FolderOpen) { S.home(); S.tab = 1 },
        AttachOpt("More", Ic.MoreHoriz) { moreSheet = true })) { plusMore = false }
    if (toolSheet) ToolSheet { toolSheet = false }
}

@Composable
fun VoiceOverlay(onClose: () -> Unit, onResult: (String) -> Unit) {
    val ctx = LocalContext.current; val p = pal; val sp = remember { Speech(ctx) }
    var paused by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { sp.start { if (it.isNotBlank()) { onResult(it); onClose() } } }
    LaunchedEffect(Unit) { perm.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) { onDispose { sp.cancel() } }
    Box(Modifier.fillMaxSize().background(p.bg).clickable(remember { MutableInteractionSource() }, null) {}.systemBarsPadding()) {
        Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LumiMark(44.dp, spin = !paused)
            Spacer(28.dp)
            Waveform(sp, Modifier.fillMaxWidth().height(56.dp), color = p.text, bars = 40, paused = paused)
            Spacer(20.dp)
            Text(when { paused -> "Paused"; sp.partial.isNotEmpty() -> sp.partial; sp.simulated -> "Microphone unavailable. Allow access to talk."; else -> "Listening..." },
                color = p.muted, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        IconBtn(Ic.Close, "Close", Modifier.align(Alignment.BottomStart).padding(28.dp), bg = p.card, size = 60.dp) { onClose() }
        IconBtn(if (paused) Ic.PlayArrow else Ic.Pause, if (paused) "Resume" else "Pause", Modifier.align(Alignment.BottomEnd).padding(28.dp), bg = p.card, size = 60.dp) {
            paused = !paused
            if (paused) sp.cancel() else sp.start { if (it.isNotBlank()) { onResult(it); onClose() } }
        }
    }
}

@Composable fun PlusCircle(onClick: () -> Unit) = IconBtn(Ic.Add, "Add", bg = pal.chip, size = 44.dp, iconSize = 22.dp, tint = pal.text, onClick = onClick)

@Composable
fun RoundAction(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape).background(pal.text).press(onClick = onClick), contentAlignment = Alignment.Center) {
        AnimatedContent(icon, transitionSpec = { (scaleIn(spring(0.6f, 500f), 0.5f) + fadeIn(tween(120))) togetherWith (scaleOut(tween(100), 0.5f) + fadeOut(tween(100))) }, label = "ra") { ic ->
            Icon(ic, desc, tint = pal.onText, modifier = Modifier.size(22.dp))
        }
    }
}


/** Streaming reply: each new word fades and sharpens in. Every word runs its own critically-near spring (omega 17, zeta 0.75)
 *  driving opacity, a small rise and blur-to-sharp (blur on API 31+). Evaluated analytically per frame
 *  in the layer phase, so no recomposition per word. No cursor. */
private fun wordSpring(tSec: Float): Float {
    if (tSec <= 0f) return 0f
    val w = 17f; val z = 0.75f; val wd = w * 0.6614f
    return 1f - kotlin.math.exp(-z * w * tSec) * (kotlin.math.cos(wd * tSec) + (z * w / wd) * kotlin.math.sin(wd * tSec))
}

@Composable
fun StreamText(m: Msg, color: Color, family: androidx.compose.ui.text.font.FontFamily) {
    val fs = Tok.msgSp.sp; val lh = (Tok.msgSp * 1.56f).sp
    val ind = LocalLeadIndent.current; val indSp = with(LocalDensity.current) { ind.toSp() }
    // Finished plain reply: long-press select/copy (system toolbar only, no app toast).
    if (!m.streaming) { SelectionContainer { Text(m.text, color = color, fontSize = fs, lineHeight = lh, fontFamily = family, style = androidx.compose.ui.text.TextStyle(textIndent = androidx.compose.ui.text.style.TextIndent(firstLine = indSp))) }; return }
    // Perf: split is remembered, birth times live in a plain list (a snapshot list invalidated every
    // word layer on each new word), only the newest words carry a graphicsLayer + blur render effect
    // (settled words are plain skippable Texts), and the frame clock idles when the stream stalls
    // instead of invalidating layers at 60fps forever. Same word spring, same look.
    val words = remember(m.text) { m.text.split(' ') }
    val born = remember(m.id) { ArrayList<Long>() }
    val latestBorn = remember(m.id) { longArrayOf(System.currentTimeMillis()) }
    val now = remember(m.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m.id) {
        while (true) {
            if (System.currentTimeMillis() - latestBorn[0] > 750) delay(120)
            else { androidx.compose.runtime.withFrameMillis { }; now.longValue = System.currentTimeMillis() }
        }
    }
    SideEffect {
        val t = System.currentTimeMillis()
        while (born.size < words.size) { born.add(t); latestBorn[0] = t }
    }
    val dens = LocalDensity.current
    val rise = with(dens) { 4.dp.toPx() }; val blurMax = with(dens) { 4.dp.toPx() }
    val animFrom = (words.size - 16).coerceAtLeast(0)
    @Composable
    fun Word(i: Int, w: String, animated: Boolean) {
        val label = if (i < words.lastIndex) "$w " else w
        if (!animated) Text(label, color = color, fontSize = fs, lineHeight = lh, fontFamily = family)
        else Text(label, Modifier.graphicsLayer {
            val x = wordSpring((now.longValue - (born.getOrNull(i) ?: now.longValue)) / 1000f)
            val v = x.coerceIn(0f, 1f)
            alpha = v; translationY = (1f - x) * rise
            if (android.os.Build.VERSION.SDK_INT >= 31) renderEffect = if (v < 0.98f) androidx.compose.ui.graphics.BlurEffect((1f - v) * blurMax + 0.01f, (1f - v) * blurMax + 0.01f) else null
        }, color = color, fontSize = fs, lineHeight = lh, fontFamily = family)
    }
    if (words.size > 300) {
        // Very long streaming reply: the settled prefix is one Text (measuring hundreds of word
        // Texts in a FlowRow on every update was the jank), only the newest 24 words animate.
        val settledCount = words.size - 24
        val settled = remember(m.text) { words.subList(0, settledCount).joinToString(" ") + " " }
        Column {
            Text(settled, color = color, fontSize = fs, lineHeight = lh, fontFamily = family,
                style = androidx.compose.ui.text.TextStyle(textIndent = androidx.compose.ui.text.style.TextIndent(firstLine = indSp)))
            FlowRow {
                for (i in settledCount until words.size) Word(i, words[i], true)
            }
        }
    } else {
        FlowRow {
            if (ind > 0.dp) Spacer(Modifier.width(ind).height(with(dens) { lh.toDp() }))
            words.forEachIndexed { i, w -> Word(i, w, i >= animFrom) }
        }
    }
}


/** Optional chat wallpaper (Customize): soft theme-tinted gradients drawn in code, with a dim slider. */
@Composable
fun Wallpaper(w: String = Tok.wallpaper, modifier: Modifier = Modifier.fillMaxSize()) {
    if (w == "Plain") return
    val p = pal; val a = Coral
    val brush = remember(w, p, a) {
        val cols = when (w) { "Dawn" -> listOf(a.copy(alpha = 0.18f), p.bg, Color(0x22A5B4FC)); "Dusk" -> listOf(Color(0x335B6CF0), p.bg, a.copy(alpha = 0.18f))
            "Paper" -> listOf(p.card2, p.bg, p.card2); else -> listOf(Color(0x2238BDF8), p.bg, Color(0x22A3E635)) }
        Brush.linearGradient(cols)
    }
    Box(modifier.background(brush).background(p.bg.copy(alpha = Tok.wallDim * 0.8f)))
}

/**
 * PromptBar original inline model menu (ReactBits PromptBar: menu above the card,
 * rounded 12, padding 4, rows 36dp, glow highlight), wired to the real models:
 * Auto (routing picks), Antigravity when installed, then every connected
 * provider's models (live list, known fallback so it is never empty).
 * Mazhar 2026-12-14 night: purana model sheet chat box se hatao, ye wala rakho.
 */
@Composable
private fun PromptModelMenu(onDone: () -> Unit) {
    val p = pal
    val models = Llm.pickerModels()
    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
        @Composable fun row(sel: String, title: String, sub: String, logo: String?) {
            val on = S.model == sel || (sel.isEmpty() && !S.model.contains(":"))
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
                .background(if (on) p.text.copy(alpha = 0.08f) else Color.Transparent)
                .clickable { S.model = sel; S.save(); onDone() }
                .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) LogoTile(logo, title, 24.dp)
                else Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                    Icon(Ic.AutoAwesome, null, tint = p.text.copy(alpha = 0.7f), modifier = Modifier.size(15.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sub.isNotBlank()) Text(sub, fontSize = 11.sp, color = p.text.copy(alpha = 0.55f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (on) Icon(Ic.Check, "Selected", tint = Coral, modifier = Modifier.size(16.dp))
            }
        }
        row("", "Auto", "Best model per task, falls back on errors", null)
        if (Llm.agySignedIn() || Antigravity.installed())
            row(Llm.AGY_SEL, "Antigravity",
                if (Llm.agySignedIn()) "Google sign-in · build work" else "Installed · sign-in checked on send",
                "antigravity")
        models.groupBy { it.provider }.forEach { (prov, l) ->
            val pname = S.providers.firstOrNull { it.id == prov }?.name ?: prov
            Text(pname.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                color = p.text.copy(alpha = 0.45f),
                modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp))
            l.take(24).forEach { m ->
                row(prov + ":" + m.id, m.name.substringAfter(": "),
                    m.id + if (m.paid) " · paid" else "", prov)
            }
        }
        if (models.isEmpty() && !Antigravity.installed()) {
            Text("No provider connected yet.", fontSize = 13.sp, color = p.text,
                modifier = Modifier.padding(8.dp))
            Text("Add an API key", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Coral,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { onDone(); S.push(Screen.Page("providers")) }
                    .padding(8.dp))
        }
    }
}
