package com.mazharansari.lumi

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 2.6: what the agent changed in a project: written files with line diffs, and commands it ran. Saved next to the app's projects. */
object ProjectMeta {
    class Change(val path: String, val isNew: Boolean, val added: Int, val removed: Int, val diff: String, val ts: Long)
    class Cmd(val cmd: String, val exit: Int, val out: String, val ts: Long)
    fun key(p: String) = p.replace(Regex("[^A-Za-z0-9._-]"), "-")
    private fun file(p: String) = File(S.app.filesDir, "project-meta/" + key(p) + ".json")

    @Synchronized fun load(p: String): Pair<List<Change>, List<Cmd>> = runCatching {
        val o = JSONObject(file(p).readText())
        val ch = o.optJSONArray("changes") ?: JSONArray(); val cm = o.optJSONArray("cmds") ?: JSONArray()
        (0 until ch.length()).map { ch.getJSONObject(it).let { c -> Change(c.optString("p"), c.optBoolean("n"), c.optInt("a"), c.optInt("r"), c.optString("d"), c.optLong("t")) } } to
            (0 until cm.length()).map { cm.getJSONObject(it).let { c -> Cmd(c.optString("c"), c.optInt("x"), c.optString("o"), c.optLong("t")) } }
    }.getOrDefault(emptyList<Change>() to emptyList())

    @Synchronized private fun save(p: String, ch: List<Change>, cm: List<Cmd>) = runCatching {
        val f = file(p); f.parentFile?.mkdirs()
        f.writeText(JSONObject().put("changes", JSONArray().also { a -> ch.takeLast(300).forEach { a.put(JSONObject().put("p", it.path).put("n", it.isNew).put("a", it.added).put("r", it.removed).put("d", it.diff).put("t", it.ts)) } })
            .put("cmds", JSONArray().also { a -> cm.takeLast(100).forEach { a.put(JSONObject().put("c", it.cmd).put("x", it.exit).put("o", it.out.take(4000)).put("t", it.ts)) } }).toString())
    }

    fun record(project: String, path: String, old: String?, new: String) {
        val (add, rem, d) = diff(old, new); val (ch, cm) = load(project)
        save(project, ch + Change(path, old == null, add, rem, d, System.currentTimeMillis()), cm)
    }
    fun cmd(project: String?, cmd: String, exit: Int, out: String) {
        if (project.isNullOrBlank()) return
        val (ch, cm) = load(project); save(project, ch, cm + Cmd(cmd, exit, out, System.currentTimeMillis()))
    }
    fun diffOf(project: String, path: String): String = load(project).first.lastOrNull { it.path == path }?.diff ?: ""

    /** Line diff (added, removed, text with + and - lines). */
    fun diff(old: String?, new: String): Triple<Int, Int, String> {
        val b = new.lines(); val a = if (old == null) emptyList() else old.lines()
        if (a.size > 1200 || b.size > 1200) return Triple(b.size, a.size, b.take(200).joinToString("\n") { "+ " + it })
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        var i = 0; var j = 0; var add = 0; var rem = 0; val sb = StringBuilder()
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> { i++; j++ }
                j < b.size && (i == a.size || dp[i][j + 1] >= dp[i + 1][j]) -> { add++; if (add + rem <= 300) sb.append("+ ").append(b[j]).append('\n'); j++ }
                else -> { rem++; if (add + rem <= 300) sb.append("- ").append(a[i]).append('\n'); i++ }
            }
        }
        return Triple(add, rem, sb.toString().trimEnd())
    }
}

object ProjectFiles {
    var project by mutableStateOf(""); var tab by mutableIntStateOf(0); var view by mutableStateOf<String?>(null)
    fun open(p: String, path: String?) { project = p; tab = 0; view = path; if (S.stack.lastOrNull().let { it !is Screen.Page || it.key != "projectfiles" }) S.push(Screen.Page("projectfiles")) }
}

fun saveToDownloads26(ctx: Context, name: String, mime: String, bytes: ByteArray): Boolean = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Axion") }
        val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no uri")
        ctx.contentResolver.openOutputStream(u)!!.use { it.write(bytes) }
    } else {
        val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Axion").apply { mkdirs() }; File(d, name).writeBytes(bytes)
    }
    true
}.getOrDefault(false)

fun mime26(n: String) = when (n.substringAfterLast('.').lowercase()) { "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs" -> "text/javascript"; "json" -> "application/json"; "md" -> "text/markdown"
    "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"; "svg" -> "image/svg+xml"; "zip" -> "application/zip"
    "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mov" -> "video/quicktime"; "mkv" -> "video/x-matroska"; "3gp" -> "video/3gpp"; "avi" -> "video/x-msvideo"
    "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "m4a" -> "audio/mp4"; "ogg" -> "audio/ogg"; "pdf" -> "application/pdf"; "apk" -> "application/vnd.android.package-archive"
    "txt", "log" -> "text/plain"; "csv" -> "text/csv"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"; "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "epub" -> "application/epub+zip"; else -> "application/octet-stream" }

fun isVideo26(name: String) = name.substringAfterLast('.').lowercase() in listOf("mp4", "m4v", "webm", "mov", "mkv", "3gp", "avi")

fun shareBytes26(ctx: Context, name: String, bytes: ByteArray) = runCatching {
    val f = File(ctx.cacheDir, "share/" + name).apply { parentFile?.mkdirs() }; f.writeBytes(bytes)
    shareUri26(ctx, f)
}

/** Real Android share sheet for an on-disk file (video included): stream-copied into cache/share, FileProvider URI, correct MIME type. Call off the main thread for big files. */
fun shareFile26(ctx: Context, src: File): Boolean = runCatching {
    if (!src.isFile) return false
    val f = File(ctx.cacheDir, "share/" + src.name).apply { parentFile?.mkdirs() }
    src.inputStream().use { input -> f.outputStream().use { input.copyTo(it) } }
    shareUri26(ctx, f); true
}.getOrDefault(false)

private fun shareUri26(ctx: Context, f: File) {
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val i = Intent(Intent.ACTION_SEND).setType(mime26(f.name)).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    i.clipData = android.content.ClipData.newUri(ctx.contentResolver, f.name, uri)
    ctx.startActivity(Intent.createChooser(i, "Share " + f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** Streaming save of an on-disk file into Downloads/Axion (never loads the whole file into memory). Call off the main thread. */
fun saveFileToDownloads26(ctx: Context, src: File): Boolean = runCatching {
    if (!src.isFile) return false
    if (Build.VERSION.SDK_INT >= 29) {
        val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, src.name); put(MediaStore.Downloads.MIME_TYPE, mime26(src.name)); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Axion") }
        val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no uri")
        ctx.contentResolver.openOutputStream(u)!!.use { out -> src.inputStream().use { it.copyTo(out) } }
    } else {
        val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Axion").apply { mkdirs() }
        src.inputStream().use { input -> File(d, src.name).outputStream().use { input.copyTo(it) } }
    }
    true
}.getOrDefault(false)

/** Saves a video into the phone gallery (Movies/Axion) so it shows in Gallery/Photos and can be sent from there. Call off the main thread. */
fun saveVideoToGallery26(ctx: Context, src: File): Boolean = runCatching {
    if (!src.isFile) return false
    if (Build.VERSION.SDK_INT >= 29) {
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, src.name); put(MediaStore.Video.Media.MIME_TYPE, mime26(src.name))
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Axion"); put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val u = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: error("no uri")
        try {
            ctx.contentResolver.openOutputStream(u)!!.use { out -> src.inputStream().use { it.copyTo(out) } }
            ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { runCatching { ctx.contentResolver.delete(u, null, null) }; throw e }
    } else {
        val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Axion").apply { mkdirs() }
        val out = File(d, src.name)
        src.inputStream().use { input -> out.outputStream().use { input.copyTo(it) } }
        MediaScannerConnection.scanFile(ctx, arrayOf(out.path), arrayOf(mime26(src.name)), null)
    }
    true
}.getOrDefault(false)

/** (durationMs, width, height) of a video file; zeros when unreadable. */
fun videoMeta26(f: File): Triple<Long, Int, Int> = runCatching {
    val r = MediaMetadataRetriever(); r.setDataSource(f.path)
    val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
    var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
    val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
    r.release(); Triple(dur, w, h)
}.getOrDefault(Triple(0L, 0, 0))

fun fmtDur26(ms: Long): String { val s = (ms / 1000).toInt(); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
fun sizeLabel26(n: Long) = size26(n)

fun zipProject26(ctx: Context, root: File, name: String) {
    val bo = ByteArrayOutputStream()
    ZipOutputStream(bo).use { z -> root.walkTopDown().filter { it.isFile && !it.path.contains("/node_modules/") && !it.path.contains("/.git/") }.forEach { f -> z.putNextEntry(ZipEntry(name + "/" + f.relativeTo(root).path)); z.write(f.readBytes()); z.closeEntry() } }
    val bytes = bo.toByteArray(); val fn = key26(name) + ".zip"
    Toasts.show(if (saveToDownloads26(ctx, fn, "application/zip", bytes)) "Saved to Downloads/Axion/" + fn else "Could not save the ZIP")
    shareBytes26(ctx, fn, bytes)
}
private fun key26(n: String) = ProjectMeta.key(n)
fun size26(n: Long) = if (n < 1024) "$n B" else if (n < 1024 * 1024) "%.1f KB".format(n / 1024.0) else "%.1f MB".format(n / 1048576.0)

/** Real in-app video player (VideoView + system controls) for an on-disk video file. */
@Composable
fun VideoPlayer26(f: File, modifier: Modifier = Modifier, autoPlay: Boolean = false) {
    val meta = remember(f.path, f.lastModified()) { videoMeta26(f) }
    val ratio = if (meta.second > 0 && meta.third > 0) (meta.second.toFloat() / meta.third).coerceIn(0.35f, 2.6f) else 16f / 9f
    var view by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(f.path) { onDispose { runCatching { view?.stopPlayback() } } }
    AndroidView(factory = { c ->
        VideoView(c).also { v ->
            view = v
            val mc = MediaController(c); mc.setAnchorView(v); v.setMediaController(mc)
            v.setVideoPath(f.path)
            v.setOnPreparedListener { mp -> if (autoPlay) v.start() else runCatching { v.seekTo(120) }; mc.show(2500) }
            v.setOnErrorListener { _, _, _ -> Toasts.show("This video format can't play in the app. Use Share or Save."); true }
        }
    }, modifier = modifier.fillMaxWidth().aspectRatio(ratio).background(Color.Black))
}

/** Poster frame of a video file, decoded off the main thread. */
@Composable
private fun VideoPoster26(f: File, modifier: Modifier = Modifier) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.path, f.lastModified()) {
        value = withContext(Dispatchers.IO) { runCatching {
            val r = MediaMetadataRetriever(); r.setDataSource(f.path)
            val b = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
                else r.getFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            r.release(); b?.asImageBitmap()
        }.getOrNull() }
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(Color(0xFF141419)))
}

/** Real video card for a rendered file (e.g. a motion graphic): poster, tap to play in-app, Share opens the Android share sheet, Save puts it in the gallery. */
@Composable
fun VideoFileCard26(f: File) {
    if (!f.isFile) return
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var playing by remember(f.path) { mutableStateOf(false) }
    var busy by remember(f.path) { mutableStateOf("") }
    val meta = remember(f.path, f.lastModified()) { videoMeta26(f) }
    val ratio = if (meta.second > 0 && meta.third > 0) (meta.second.toFloat() / meta.third).coerceIn(0.5f, 1.9f) else 16f / 9f
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).border(0.8.dp, p.line, RoundedCornerShape(20.dp))) {
        if (playing) VideoPlayer26(f, autoPlay = true)
        else Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.Black).clickable { playing = true }, contentAlignment = Alignment.Center) {
            VideoPoster26(f, Modifier.fillMaxSize())
            Box(Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.94f)), contentAlignment = Alignment.Center) {
                Icon(Ic.PlayArrow, "Play video", tint = Color.Black, modifier = Modifier.size(26.dp)) }
            if (meta.first > 0) Text(fmtDur26(meta.first), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 9.dp, vertical = 3.dp))
        }
        Column(Modifier.padding(14.dp)) {
            Text(f.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(size26(f.length()), if (meta.first > 0) fmtDur26(meta.first) else null,
                if (meta.second > 0) meta.second.toString() + "x" + meta.third else null, f.extension.uppercase() + " video").joinToString(" · "),
                color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                PillButton(if (busy == "share") "Preparing…" else "Share", icon = Ic.Share, modifier = Modifier.weight(1f)) {
                    if (busy.isEmpty()) { busy = "share"; scope.launch { val ok = withContext(Dispatchers.IO) { shareFile26(ctx, f) }; busy = ""; if (!ok) Toasts.show("Could not share this video") } } }
                PillButton(if (busy == "save") "Saving…" else "Save", icon = Ic.Download, solid = false, modifier = Modifier.weight(1f)) {
                    if (busy.isEmpty()) { busy = "save"; scope.launch { val ok = withContext(Dispatchers.IO) { saveVideoToGallery26(ctx, f) }; busy = ""
                        Toasts.show(if (ok) "Saved to gallery (Movies/Axion)" else "Could not save. Try Downloads from Files.") } } }
            }
        }
    }
}

/** Opens a made file in the in-app viewer (PDF pages / image / video / text). Files outside a project folder go to the system viewer. */
fun openFile26(ctx: Context, f: File) {
    val root = runCatching { Projects.root.canonicalFile }.getOrNull()
    val cf = runCatching { f.canonicalFile }.getOrNull()
    if (root != null && cf != null && cf.path.startsWith(root.path + File.separator)) {
        val rel = cf.relativeTo(root).path
        if (rel.contains(File.separator)) { ProjectFiles.open(rel.substringBefore(File.separator), rel.substringAfter(File.separator)); return }
    }
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime26(f.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { Toasts.show("No app can open this file. Use Share or Save.") }
}

/** Real page count of a PDF on disk (0 when unreadable). Call off the main thread. */
fun pdfPages26(f: File): Int = runCatching {
    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { it.pageCount } }
}.getOrDefault(0)

/** Renders one PDF page to a bitmap at [width] px. Call off the main thread. */
fun pdfPageBitmap26(f: File, page: Int, width: Int): Bitmap? = runCatching {
    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            if (page < 0 || page >= r.pageCount) return@use null
            r.openPage(page).use { pg ->
                val h = (width.toFloat() * pg.height / pg.width.coerceAtLeast(1)).toInt().coerceIn(1, 2400)
                Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also { bm ->
                    bm.eraseColor(android.graphics.Color.WHITE)
                    pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}.getOrNull()

@Composable
fun ShareSaveRow26(f: File, openLabel: String = "Open") {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var busy by remember(f.path) { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        PillButton(openLabel, icon = Ic.OpenInNew, modifier = Modifier.weight(1f)) { openFile26(ctx, f) }
        PillButton(if (busy == "share") "Preparing…" else "Share", icon = Ic.Share, solid = false, modifier = Modifier.weight(1f)) {
            if (busy.isEmpty()) { busy = "share"; scope.launch { val ok = withContext(Dispatchers.IO) { shareFile26(ctx, f) }; busy = ""; if (!ok) Toasts.show("Could not share this file") } } }
        PillButton(if (busy == "save") "Saving…" else "Save", icon = Ic.Download, solid = false, modifier = Modifier.weight(1f)) {
            if (busy.isEmpty()) { busy = "save"; scope.launch { val ok = withContext(Dispatchers.IO) { saveFileToDownloads26(ctx, f) }; busy = ""
                Toasts.show(if (ok) "Saved to Downloads/Axion/" + f.name else "Could not save the file") } } }
    }
}

/** Real PDF card in chat: first-page preview rendered from the actual file, tap opens the in-app PDF viewer, Share/Save are real. */
@Composable
fun PdfFileCard26(f: File) {
    if (!f.isFile) return
    val p = pal; val ctx = LocalContext.current
    val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.path, f.lastModified()) {
        value = withContext(Dispatchers.IO) { pdfPageBitmap26(f, 0, 760)?.asImageBitmap() } }
    val pages by produceState(0, f.path, f.lastModified()) { value = withContext(Dispatchers.IO) { pdfPages26(f) } }
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).border(0.8.dp, p.line, RoundedCornerShape(20.dp))) {
        Box(Modifier.fillMaxWidth().height(230.dp).background(Color(0xFFE8E8EC)).clickable { openFile26(ctx, f) }, contentAlignment = Alignment.TopCenter) {
            val t = thumb
            if (t != null) Image(t, "First page of " + f.name, Modifier.fillMaxHeight().aspectRatio(0.72f).padding(top = 14.dp).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)),
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            else Box(Modifier.padding(top = 14.dp).fillMaxHeight().aspectRatio(0.72f).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                Text("PDF", color = p.danger, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            Text("PDF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(6.dp)).background(p.danger).padding(horizontal = 8.dp, vertical = 3.dp))
            if (pages > 0) Text(if (pages == 1) "1 page" else pages.toString() + " pages", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 9.dp, vertical = 3.dp))
        }
        Column(Modifier.padding(14.dp)) {
            Text(f.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("PDF document · " + size26(f.length()) + (if (pages > 0) " · " + pages + (if (pages == 1) " page" else " pages") else ""),
                color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
            ShareSaveRow26(f, "Read")
        }
    }
}

fun isImage26(name: String) = name.substringAfterLast('.').lowercase() in listOf("png", "jpg", "jpeg", "webp", "gif")
fun isDeliverable26(name: String) = name.substringAfterLast('.').lowercase() in
    listOf("pdf", "docx", "xlsx", "pptx", "csv", "zip", "apk", "epub", "mp3", "wav", "m4a", "ogg", "glb", "gltf", "obj", "stl")

/** Any made file in chat (document, sheet, zip, audio, image): real preview for images, Open/Share/Save for everything. */
@Composable
fun MadeFileCard26(f: File) {
    if (!f.isFile) return
    if (f.extension.equals("pdf", true)) { PdfFileCard26(f); return }
    if (isVideo26(f.name)) { VideoFileCard26(f); return }
    if (is3d26(f.name)) { Model3DCard26(f); return }
    val p = pal; val ctx = LocalContext.current
    val ext = f.extension.uppercase().ifBlank { "FILE" }
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).border(0.8.dp, p.line, RoundedCornerShape(20.dp))) {
        if (isImage26(f.name)) {
            val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.path, f.lastModified()) {
                value = withContext(Dispatchers.IO) { runCatching {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
                    var sample = 1; while (o.outWidth / sample > 1080) sample *= 2
                    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                }.getOrNull() } }
            val b = bmp
            Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).background(Color(0xFF141419)).clickable { openFile26(ctx, f) }, contentAlignment = Alignment.Center) {
                if (b != null) Image(b, f.name, Modifier.fillMaxWidth().heightIn(max = 320.dp), contentScale = ContentScale.Fit)
                else Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Icon(Ic.Image, null, tint = p.muted, modifier = Modifier.size(32.dp)) }
            }
        }
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Coral.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    if (ext.length <= 4) Text(ext, color = Coral, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    else Icon(Ic.Description, null, tint = Coral, modifier = Modifier.size(22.dp)) }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(f.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ext + " file · " + size26(f.length()), color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            ShareSaveRow26(f)
        }
    }
}

/** In-app PDF viewer: pages rendered lazily from the real file (one bitmap per visible page, no OOM on long PDFs). */
@Composable
fun PdfViewer26(f: File, modifier: Modifier = Modifier) {
    val pages by produceState(0, f.path, f.lastModified()) { value = withContext(Dispatchers.IO) { pdfPages26(f) } }
    if (pages == 0) Box(modifier.fillMaxSize().background(Color(0xFF2A2A2E)), contentAlignment = Alignment.Center) {
        Text("Opening PDF…", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp) }
    else LazyColumn(modifier.fillMaxSize().background(Color(0xFF2A2A2E)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items((0 until pages).toList()) { i ->
            val bm by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.path, i) {
                value = withContext(Dispatchers.IO) { pdfPageBitmap26(f, i, 1080)?.asImageBitmap() } }
            Column {
                val b = bm
                if (b != null) Image(b, "Page " + (i + 1), Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.FillWidth)
                else Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(4.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    Text("Page " + (i + 1), color = Color.Gray, fontSize = 13.sp) }
                Text((i + 1).toString() + " / " + pages, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 5.dp))
            }
        }
    }
}

@Composable
fun ProjectFilesPage() {
    val p = pal; val ctx = LocalContext.current
    val proj = ProjectFiles.project
    val root = remember(proj) { File(Projects.root, ProjectMeta.key(proj)) }
    val view = ProjectFiles.view
    BackHandler(view != null) { ProjectFiles.view = null }
    if (view != null) { FileViewer26(root, view); return }
    val meta = remember(proj, ProjectFiles.tab) { ProjectMeta.load(proj) }
    val written = remember(meta) { meta.first.groupBy { it.path }.mapValues { (_, l) -> if (l.first().isNew) "new" else "edited" } }
    val collapsed = remember { mutableStateListOf<String>() }
    Column(Modifier.fillMaxSize()) {
        TopBar(proj, actions = { IconBtn(Ic.Download, "Download project as ZIP") { zipProject26(ctx, root, proj) } })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Files", "Changes " + meta.first.size, "Commands " + meta.second.size).forEachIndexed { i, t ->
                PillButton(t, solid = ProjectFiles.tab == i) { ProjectFiles.tab = i } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            when (ProjectFiles.tab) {
                0 -> {
                    val nodes = remember(proj, ProjectFiles.tab, meta) { val out = ArrayList<Triple<File, Int, String>>()
                        fun walk(d: File, depth: Int) { d.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))?.forEach { f -> if (f.name == "node_modules" || f.name == ".git") return@forEach
                            out.add(Triple(f, depth, f.relativeTo(root).path)); if (f.isDirectory) walk(f, depth + 1) } }
                        walk(root, 0); out }
                    if (nodes.isEmpty()) Text("No files yet.", color = p.muted, fontSize = 14.sp)
                    // SmoothUI File Tree (MIT, original spec): indent 16/level,
                    // chevron 14 rotating 0->90 spring 250ms, icon 16, gap 6,
                    // row px6 py4 rounded6, guide lines, badge right, selected lift.
                    var selected by remember(proj) { mutableStateOf<String?>(null) }
                    nodes.filter { n -> collapsed.none { n.third.startsWith("$it/") } }.forEach { (f, depth, rel) ->
                        val isOpen = f.isDirectory && rel !in collapsed
                        val isSel = selected == rel
                        val chev by androidx.compose.animation.core.animateFloatAsState(
                            if (isOpen) 90f else 0f,
                            androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 380f), label = "chev")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) p.text.copy(alpha = 0.07f) else Color.Transparent)
                            .then(if (isSel) Modifier.border(0.6.dp, p.line, RoundedCornerShape(6.dp)) else Modifier)
                            .clickable { selected = rel; if (f.isDirectory) { if (rel in collapsed) collapsed.remove(rel) else collapsed.add(rel) } else ProjectFiles.view = rel }
                            .padding(start = (depth * 16 + 6).dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                if (f.isDirectory) Icon(Ic.KeyboardArrowRight, null, tint = p.muted,
                                    modifier = Modifier.size(14.dp).rotate(chev)) }
                            Spacer(Modifier.width(6.dp))
                            Icon(if (f.isDirectory) (if (isOpen) Ic.FolderOpen else Ic.Folder) else if (isVideo26(f.name)) Ic.Videocam else Ic.Description, null,
                                tint = if (f.isDirectory) Coral else if (isVideo26(f.name)) Coral else if (isSel) p.text else p.muted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(f.name, color = p.text, fontSize = 14.sp,
                                fontWeight = if (isSel) FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            written[rel]?.let { Text(it, color = if (it == "new") p.green else Coral, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp)) }
                            if (f.isFile) Text(size26(f.length()), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                        } }
                }
                1 -> {
                    if (meta.first.isEmpty()) Text("The agent has not written any files in this project yet.", color = p.muted, fontSize = 14.sp)
                    meta.first.reversed().forEach { c -> var open by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).border(0.6.dp, p.line, RoundedCornerShape(10.dp))) {
                            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(c.path, color = p.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((if (c.isNew) "new  " else "edited  "), color = if (c.isNew) p.green else Coral, fontSize = 11.sp)
                                Text("+" + c.added + " -" + c.removed, color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            if (open) Box(Modifier.fillMaxWidth().background(Color(0xFF0D1117)).padding(8.dp)) { Column(Modifier.horizontalScroll(rememberScrollState())) {
                                c.diff.lines().forEach { l -> Text(l, color = if (l.startsWith("+")) Color(0xFF7EE787) else if (l.startsWith("-")) Color(0xFFFF9492) else Color(0xFFC9D1D9), fontSize = 11.sp, fontFamily = FontFamily.Monospace, softWrap = false) } } }
                            if (open) Row(Modifier.padding(8.dp)) { PillButton("Open file", solid = false) { ProjectFiles.view = c.path; ProjectFiles.tab = 0 } }
                        } }
                }
                else -> {
                    if (meta.second.isEmpty()) Text("The agent has not run commands for this project yet.", color = p.muted, fontSize = 14.sp)
                    meta.second.reversed().forEach { c -> var open by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).border(0.6.dp, p.line, RoundedCornerShape(10.dp))) {
                            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("$ " + c.cmd, color = p.text, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis)
                                Text("exit " + c.exit, color = if (c.exit == 0) p.green else p.danger, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
                            }
                            if (open) Box(Modifier.fillMaxWidth().background(Color(0xFF0D1117)).padding(8.dp)) { Text(c.out.ifBlank { "(no output)" }, color = Color(0xFFC9D1D9), fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.horizontalScroll(rememberScrollState())) }
                        } }
                }
            }
        }
    }
}

@Composable
private fun FileViewer26(root: File, rel: String) {
    val p = pal; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val f = remember(rel) { File(root, rel) }
    val ext = f.extension.lowercase()
    val isImg = ext in listOf("png", "jpg", "jpeg", "webp", "gif")
    val isVid = isVideo26(f.name)
    val isPdf = ext == "pdf"
    val isBinary = ext in listOf("zip", "docx", "xlsx", "pptx", "apk", "epub", "mp3", "wav", "m4a", "ogg", "bin", "so", "dex", "class", "jar")
    val meta = remember(rel) { if (isVid && f.isFile) videoMeta26(f) else Triple(0L, 0, 0) }
    val text = remember(rel) { if (isImg || isVid || isPdf || isBinary || !f.isFile) "" else if (f.length() > 2_000_000) "(this file is too big to show as text)" else runCatching { f.readText() }.getOrDefault("(this file can't be shown as text)") }
    var busy by remember(rel) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.ArrowBack, "Back") { ProjectFiles.view = null }
            Column(Modifier.weight(1f)) { Text(rel, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(size26(f.length()) + (if (isVid && meta.first > 0) " · " + fmtDur26(meta.first) else "") +
                    (if (isVid && meta.second > 0) " · " + meta.second + "x" + meta.third else "") +
                    (if (!isImg && !isVid && !isPdf && !isBinary) " · " + text.lines().size + " lines" else ""), color = p.muted, fontSize = 12.sp) }
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isImg && !isVid && !isPdf && !isBinary) PillButton("Copy", solid = false) { copyText(ctx, text, "Copied") }
            PillButton(if (busy == "share") "Preparing…" else "Share", solid = false) {
                if (busy.isEmpty()) { busy = "share"; scope.launch { val ok = withContext(Dispatchers.IO) { shareFile26(ctx, f) }; busy = ""; if (!ok) Toasts.show("Could not share this file") } } }
            if (isVid) PillButton(if (busy == "gallery") "Saving…" else "Save to gallery", solid = false) {
                if (busy.isEmpty()) { busy = "gallery"; scope.launch { val ok = withContext(Dispatchers.IO) { saveVideoToGallery26(ctx, f) }; busy = ""
                    Toasts.show(if (ok) "Saved to gallery (Movies/Axion)" else "Could not save to gallery") } } }
            PillButton(if (busy == "dl") "Saving…" else "Downloads", solid = false) {
                if (busy.isEmpty()) { busy = "dl"; scope.launch { val ok = withContext(Dispatchers.IO) { saveFileToDownloads26(ctx, f) }; busy = ""
                    Toasts.show(if (ok) "Saved to Downloads/Axion/" + f.name else "Could not save the file") } } }
        }
        when {
            isPdf -> if (f.isFile) PdfViewer26(f, Modifier.weight(1f))
                else Text("This PDF file is missing.", color = p.muted, modifier = Modifier.padding(16.dp))
            isBinary -> Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Coral.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Text(ext.uppercase().take(4), color = Coral, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Text(f.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(size26(f.length()) + " · Use Share to send it, or Downloads to save it on the phone.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
            isVid -> if (f.isFile) Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) { VideoPlayer26(f) }
                else Text("This video file is missing.", color = p.muted, modifier = Modifier.padding(16.dp))
            isImg -> { val bmp = remember(rel) { runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() }
                if (bmp != null) Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111114)), contentAlignment = Alignment.Center) { Image(bmp, null, Modifier.fillMaxSize().padding(12.dp), contentScale = ContentScale.Fit) }
                else Text("Could not decode this image.", color = p.muted, modifier = Modifier.padding(16.dp)) }
            ext == "md" || ext == "markdown" -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) { Markdown(text, p.text, SansF) }
            else -> { val lines = remember(text) { text.split("\n") }
                val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp, color = Color(0xFFE6EDF3))
                Row(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0D1117)).verticalScroll(rememberScrollState())) {
                    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp), horizontalAlignment = Alignment.End) { lines.indices.forEach { Text((it + 1).toString(), style = mono.copy(color = Color(0xFF484F58))) } }
                    Column(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp, end = 16.dp)) { lines.forEach { Text(highlight(it), style = mono, softWrap = false) } }
                } }
        }
    }
}
