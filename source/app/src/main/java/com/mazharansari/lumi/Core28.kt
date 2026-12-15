package com.mazharansari.lumi
import androidx.compose.foundation.clickable

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 2.8: second copy of every vault entry, encrypted with its own AES-256-GCM key in the Android Keystore under a fixed
 * alias. If EncryptedSharedPreferences ever fails to open after an update, keys are read from here instead of vanishing.
 */
object KeyMirror {
    private const val ALIAS = "kairo_vault_mirror_v1"
    private val prefs get() = S.app.getSharedPreferences("vault_mirror", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    private fun enc(v: String): String { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(v.toByteArray()), Base64.NO_WRAP) }
    private fun dec(v: String): String { val b = Base64.decode(v, Base64.NO_WRAP); val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); return String(c.doFinal(b, 12, b.size - 12)) }
    fun put(k: String, v: String?) { runCatching { if (v == null) prefs.edit().remove(k).apply() else prefs.edit().putString(k, enc(v)).apply() }.onFailure { Diag.log("mirror put: " + it) } }
    fun get(k: String): String? = runCatching { prefs.getString(k, null)?.let { dec(it) } }.getOrNull()
    fun all(): Map<String, String> = runCatching { prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { s -> runCatching { k to dec(s) }.getOrNull() } }.toMap() }.getOrDefault(emptyMap())
    fun count() = runCatching { prefs.all.size }.getOrDefault(0)
}

/** Small on-device diagnostics log (no keys are ever written). */
object Diag {
    private val file get() = File(File(S.app.filesDir, "logs").apply { mkdirs() }, "diag.txt")
    @Synchronized fun log(line: String) = runCatching {
        val f = file; if (f.length() > 200_000) f.writeText(f.readText().takeLast(100_000))
        f.appendText(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "  " + line.replace(Regex("(sk-|gsk_|AIza|xai-|sk_)[A-Za-z0-9_\\-]{8,}"), "[key]") + "\n")
    }
    fun read(): String = runCatching { file.readText() }.getOrDefault("")
    fun report(ctx: Context): String = buildString {
        val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        append(Brand.NAME + " " + (pi?.versionName ?: "?") + " (" + (if (android.os.Build.VERSION.SDK_INT >= 28) pi?.longVersionCode else pi?.versionCode?.toLong()) + ")\n")
        append("Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + "), " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n")
        append("Data schema: " + S.ch("schema", "0") + "\n")
        append("Vault: " + Vault.status() + "\n")
        append("Providers with keys: " + S.providerKeys.keys.filter { Llm.base(it) != null }.joinToString { ChatErr.name(it) }.ifBlank { "none" } + "\n")
        append(runCatching { "Call keys seen: " + CallRoute.seen() + "; call route: " + CallRoute.pick() }.getOrDefault("Call keys: ?") + "\n")
        append("Selected chat model: " + S.model.ifBlank { "Auto" } + "\n")
        append("Voice keys: " + listOfNotNull(if (Vault.key("elevenlabs") != null) "ElevenLabs" else null, if (Vault.key("boson") != null) "Boson AI" else null).joinToString().ifBlank { "none" } + "\n")
        append("Connectors: " + connectorCatalog.filter { S.flag("conn:" + it.slug) }.joinToString { it.name }.ifBlank { "none" } + "\n")
        append("MCP servers: " + Mcp.servers.joinToString { it.name + " (" + it.status.ifBlank { "not tested" } + ")" }.ifBlank { "none" } + "\n")
        append("Chats " + S.chats.size + ", bots " + S.bots.size + ", projects " + S.projects.size + "\n")
        append("Kairo Linux: " + (if (Linux.installed) "installed " + Linux.version else "not installed") + "\n")
        runCatching { File(ctx.filesDir, "crash.txt").takeIf { it.exists() }?.readText() }.getOrNull()?.let { append("\nLast crash:\n" + it.take(6000) + "\n") }
        append("\nLog:\n" + read().takeLast(30000))
        append("\nCall log:\n" + com.mazharansari.lumi.yachiyo.CallLog.read().takeLast(20000))
    }
}

/** Versioned, idempotent upgrade steps. Nothing here deletes keys, chats, bots or settings. */
object Migrate {
    const val SCHEMA = 28
    fun run() {
        val from = S.ch("schema", "0").toIntOrNull() ?: 0
        if (from >= SCHEMA) return
        Diag.log("migrate " + from + " -> " + SCHEMA)
        // 2.8: the old Antigravity API-key provider is gone; its saved key stays in the vault but is
        // never offered or used. (Antigravity chat now runs through agy Google sign-in, not a key.)
        if (S.model.startsWith("antigravity:")) S.model = ""
        S.providerKeys.remove("antigravity")
        // Old 2.7 flags are harmless leftovers.
        S.flags.remove("onboarded27"); S.flags.remove("monoFilter"); S.flags.remove("fx27")
        // Existing users who already have a provider key skip the first-run screens (they can replay them in Settings).
        if (S.flags["onboarded28"] == null && (S.providerKeys.keys.any { Llm.base(it) != null } || S.chats.isNotEmpty())) S.flags["onboarded28"] = true
        // Bots made before 2.8 get a brain from their existing instructions (no network needed).
        S.bots.forEach { b -> if (BotBrain.get(b.id) == null) BotBrain.seed(b) }
        // Connectors that never had a working API are gone; their flags are cleared (tokens for kept ones stay).
        val keep = connectorCatalog.map { it.slug }.toSet()
        S.flags.keys.filter { (it.startsWith("conn:") && it.removePrefix("conn:") !in keep) || it.startsWith("custom:") || it == "discovery" }.forEach { S.flags.remove(it) }
        // MCP servers named after their host get a readable name now; the server's own name replaces it on next connect.
        runCatching { Mcp.servers.forEach { if (it.name.contains('.')) it.name = Mcp.hostName(it.url) }; Mcp.save() }
        S.choice["schema"] = SCHEMA.toString(); S.save()
    }
}

@androidx.compose.runtime.Composable
fun DiagnosticsPage() {
    val ctx = LocalContext.current; val p = pal
    val rep = remember { Diag.report(ctx) }
    Page("Diagnostics") {
        Group {
            SRow("Share diagnostics", Ic.Share) { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, Brand.NAME + " diagnostics").putExtra(Intent.EXTRA_TEXT, Diag.report(ctx)), "Share diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            SRow("Clear last crash report", Ic.DeleteOutline) { File(ctx.filesDir, "crash.txt").delete(); Toasts.show("Cleared") }
        }
        Text("No keys or message text are included.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        SectionLabel("Live call")
        val cs = rememberCoroutineScope()
        Group { SRow(if (CallTest.running) "Testing the call pipeline..." else "Test call pipeline", Ic.MicNone, sub = "Microphone, keys, Gemini Live, speech recognition, chat model, voices and playback") { if (!CallTest.running) cs.launch { CallTest.run(ctx) } } }
        if (CallTest.log.lines.isNotEmpty()) Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card).padding(12.dp)) {
            CallTest.log.lines.forEach { (k, t) -> Text(t, color = when (k) { "ok" -> p.green; "err" -> p.danger; else -> p.muted }, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp)) }
            if (!CallTest.running) Text("Copy results", color = Coral, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp).clickable { copyText(ctx, CallTest.log.lines.joinToString("\n") { it.second }) })
        }
        SectionLabel("Report")
        Text(rep.take(12000), color = p.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card).padding(12.dp))
        Spacer(Modifier.height(24.dp))
    }
}

/** OpenRouter's official OAuth PKCE sign-in: the user approves in the browser and OpenRouter returns an API key for this app. */
object OpenRouterAuth {
    private var verifier: String? = null; private var state: String? = null
    var busy by mutableStateOf(false)
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    fun start(ctx: Context) {
        val v = b64(ByteArray(48).also { SecureRandom().nextBytes(it) }); val st = b64(ByteArray(16).also { SecureRandom().nextBytes(it) })
        verifier = v; state = st
        val ch = b64(MessageDigest.getInstance("SHA-256").digest(v.toByteArray()))
        val url = "https://openrouter.ai/auth?callback_url=" + Uri.encode("kairo://oauth/openrouter") + "&code_challenge=" + ch + "&code_challenge_method=S256&state=" + st + "&key_label=" + Uri.encode(Brand.NAME + " Android")
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Toasts.show("No browser found") }
    }
    /** Returns true when the deep link was ours. */
    fun handle(uri: Uri?): Boolean {
        if (uri == null || uri.scheme != "kairo" || uri.host != "oauth" || uri.path?.trim('/') != "openrouter") return false
        val code = uri.getQueryParameter("code"); val v = verifier
        if (code == null || v == null) { Toasts.show("OpenRouter sign-in was cancelled"); return true }
        if (state != null && uri.getQueryParameter("state") != null && uri.getQueryParameter("state") != state) { Toasts.show("OpenRouter sign-in expired. Try again."); return true }
        busy = true
        Llm.bg.launch {
            val key = withContext(Dispatchers.IO) { runCatching {
                val c = URL("https://openrouter.ai/api/v1/auth/keys").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("code", code).put("code_verifier", v).put("code_challenge_method", "S256").toString().toByteArray()) }
                if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
                JSONObject(c.inputStream.bufferedReader().readText()).getString("key")
            } }
            busy = false; verifier = null
            key.onSuccess { k -> Vault.put("openrouter", k); Llm.autoConnect("openrouter"); Diag.log("openrouter oauth ok") }
                .onFailure { Toasts.show("OpenRouter sign-in failed (" + (it.message ?: "error") + ")"); Diag.log("openrouter oauth: " + it.message) }
        }
        return true
    }
}

@Composable
fun ApprovalsPage() {
    val p = pal
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { Approvals.entries() }
    Page("Always allowed tools") {
        Text("Tools you chose Always for run without asking. Revoke one to be asked again next time.", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        if (list.isEmpty()) Text("Nothing is always allowed.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
        else Group {
            list.forEachIndexed { i, k ->
                if (i > 0) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 16.dp), 0.6.dp, p.line)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(Approvals.label(k), color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("Revoke", color = p.danger, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Approvals.revoke(k); tick++ }.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
        if (list.isNotEmpty()) Text("Revoke all", color = p.danger, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp).clickable { Approvals.revokeAll(); tick++ })
    }
}
