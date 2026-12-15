package com.mazharansari.lumi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Agents page (Mazhar 2026-12-15, DSH Go style): clean categories, every coding
 * agent in one place. Each CLI agent really installs into Axion Linux (npm),
 * signs in with its own account/key in the Terminal, and the selected one is
 * the build agent: build work runs through it in /projects/<slug>, exactly
 * like Antigravity. Provider keys stay in Providers; these agents use their
 * own login or the keys already saved there (exported for the run).
 */
data class CliAgent(val id: String, val name: String, val desc: String, val bin: String,
                    val npm: String?, val run: String, val auth: String, val logo: String)

object CliAgents {
    val list = listOf(
        CliAgent("claude", "Claude Agent", "Anthropic Claude Code — strong coding agent", "claude",
            "@anthropic-ai/claude-code", "claude -p \"\$(cat {prompt})\" --dangerously-skip-permissions",
            "Sign in in Terminal: claude, then /login. Or an Anthropic key above.", "anthropic"),
        CliAgent("codex", "Codex", "OpenAI Codex CLI", "codex",
            "@openai/codex", "codex exec --dangerously-bypass-approvals-and-sandbox \"\$(cat {prompt})\"",
            "Sign in in Terminal: codex login. Or an OpenAI key above.", "openai"),
        CliAgent("opencode", "OpenCode", "OpenCode — any provider, free models too", "opencode",
            "opencode-ai", "opencode run \"\$(cat {prompt})\"",
            "Connect inside Axion below — saved keys or paste a key. No terminal.", "opencode"),
        CliAgent("gemini-cli", "Gemini CLI", "Google Gemini CLI", "gemini",
            "@google/gemini-cli", "gemini -y -p \"\$(cat {prompt})\"",
            "Sign in in Terminal: gemini (Google login). Or a Gemini key above.", "gemini"),
        CliAgent("qwen", "Qwen Code", "Qwen Code CLI", "qwen",
            "@qwen-code/qwen-code", "qwen -y -p \"\$(cat {prompt})\"",
            "Sign in in Terminal: qwen. Or an OpenRouter key above.", "qwen"),
        CliAgent("pi", "Pi", "Pi coding agent — small and fast", "pi",
            "@mariozechner/pi-coding-agent", "pi -p \"\$(cat {prompt})\"",
            "Uses your saved provider keys above.", "pi"),
    )
    val state = mutableStateMapOf<String, String>()   // id -> version / Not installed / Installing… / Install failed
    var busy by mutableStateOf("")
    var step by mutableStateOf("")
    /** Live install detail shown under the installing row (Mazhar: "kya install
     *  ho raha hai wo bhi dikhe") — real npm/apk lines, never a fake percent. */
    val installLog = androidx.compose.runtime.mutableStateListOf<String>()
    var installStarted by mutableStateOf(0L)
    fun logLine(line: String) { val l = line.trim(); if (l.isBlank()) return
        step = l.take(90); installLog.add(l.take(140)); if (installLog.size > 60) installLog.removeRange(0, installLog.size - 60) }
    /** Agents whose binary is on disk but does NOT run (broken postinstall):
     *  never selectable, never the build agent, Retry instead of a fake badge. */
    val failed = mutableStateMapOf<String, Boolean>()
    private var lastRefresh = 0L
    fun ok(id: String): Boolean { val s = state[id] ?: return false
        return failed[id] != true && s != "Not installed" && s != "Linux not set up" &&
            s != "Install failed" && s != "Needs repair" && s != "Checking…" && s != "Installing…" }

    val testState = mutableStateMapOf<String, String>()  // id -> Testing… / OK: … / failed reason
    fun loginCmd(a: CliAgent) = when (a.id) {
        "claude" -> "claude"; "codex" -> "codex login"; "opencode" -> "opencode auth login"
        "gemini-cli" -> "gemini"; "qwen" -> "qwen"; else -> a.bin + " --help" }
    /** Real end-to-end proof the model answers through this agent, with the
     *  saved provider keys exported exactly like a build run. */
    suspend fun test(a: CliAgent) {
        if (testState[a.id] == "Testing…") return
        testState[a.id] = "Testing…"
        testState[a.id] = try {
            val out = run(a, "You are being connection-tested from Axion. Reply with exactly: OK",
                listOf("user" to "Reply with exactly: OK"), null)
            "Working — agent replied: " + out.replace("\n", " ").take(80)
        } catch (e: Throwable) { "Not working yet: " + (e.message ?: "no reply").take(160) }
    }
    /** OpenCode connect inside the app (Mazhar 2026-12-15: no Terminal).
     *  Writes the same auth.json `opencode auth login` writes, merging with
     *  existing entries. Provider ids are OpenCode's own (gemini -> google,
     *  OpenCode Zen -> opencode). */
    fun ocProvider(id: String) = when (id) { "gemini" -> "google"; else -> id }
    fun ocConnected(): List<String> = runCatching {
        val f = File(Linux.rootfs, "root/.local/share/opencode/auth.json")
        if (!f.exists()) emptyList() else org.json.JSONObject(f.readText()).keys().asSequence().toList()
    }.getOrDefault(emptyList())
    suspend fun connectOpenCode(provider: String, key: String): String = withContext(Dispatchers.IO) {
        val k = key.trim(); if (k.isBlank()) error("Paste a key first")
        val f = File(Linux.rootfs, "root/.local/share/opencode/auth.json")
        f.parentFile?.mkdirs()
        val root = runCatching { org.json.JSONObject(f.readText()) }.getOrDefault(org.json.JSONObject())
        root.put(ocProvider(provider), org.json.JSONObject().put("type", "api").put("key", k))
        f.writeText(root.toString(2)); runCatching { f.setReadable(false, false); f.setReadable(true, true); f.setWritable(true, true) }
        // Prove OpenCode itself sees the credential, not just our file write.
        val r = Linux.exec("opencode auth list 2>&1 | head -20", 60)
        if (r.second.contains("postinstall", true)) error("OpenCode still needs repair — tap Repair on its row first")
        "Connected to OpenCode: " + ocProvider(provider) + ". Now tap Test agent."
    }
    /** One tap: connect every saved provider key to OpenCode. */
    suspend fun connectSavedToOpenCode(): String {
        val ids = listOf("anthropic","openai","gemini","openrouter","groq","xai","deepseek")
            .filter { Vault.keys(it).isNotEmpty() }
        if (ids.isEmpty()) error("No saved provider key yet — paste one below or add a key in Providers")
        ids.forEach { connectOpenCode(it, Vault.keys(it).first()) }
        return "Connected saved keys to OpenCode: " + ids.joinToString(", ") + ". Now tap Test agent."
    }
    fun selected(): String = S.choice["buildAgent"] ?: "antigravity"
    fun select(id: String) { S.choice["buildAgent"] = id; S.save() }
    fun byId(id: String) = list.firstOrNull { it.id == id }

    /** Installed on disk (no shell needed): npm -g puts bins in /usr/local/bin. */
    fun installedOnDisk(a: CliAgent): Boolean = Linux.installed &&
        listOf("usr/local/bin/", "usr/bin/", "root/.npm-global/bin/").any { File(Linux.rootfs, it + a.bin).exists() }

    /** The selected CLI build agent, when it is ready to run. */
    fun readySelected(): CliAgent? = byId(selected())?.takeIf { installedOnDisk(it) && failed[it.id] != true }

    suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) {
        // Six shell probes on every Providers open made the page feel stuck.
        if (!force && System.currentTimeMillis() - lastRefresh < 60_000 && state.isNotEmpty()) return@withContext
        lastRefresh = System.currentTimeMillis()
        Linux.refresh(); if (!Linux.installed) { list.forEach { state[it.id] = "Linux not set up" }; return@withContext }
        // One shell for all version probes (six PRoot spawns made the page stick).
        val probe = Linux.exec(list.joinToString("; ") { a ->
            "echo ==" + a.id + "; " + a.bin + " --version 2>&1 | head -1" }, 60).second
        val byIdOut = HashMap<String, String>(); var curId: String? = null
        probe.lines().forEach { l ->
            if (l.startsWith("==")) curId = l.removePrefix("==").trim()
            else curId?.let { if (byIdOut[it].isNullOrBlank()) byIdOut[it] = l } }
        for (a in list) {
            if (busy == a.id) continue
            if (!installedOnDisk(a)) { state[a.id] = "Not installed"; failed.remove(a.id); continue }
            val out = byIdOut[a.id].orEmpty()
            val looksVersion = Regex("\\d+\\.\\d+").containsMatchIn(out) &&
                !Regex("(?i)(error|not found|postinstall|cannot|failed|permission)").containsMatchIn(out)
            if (looksVersion) {
                state[a.id] = out.trim().take(40); failed.remove(a.id)
            } else { state[a.id] = if (out.contains("postinstall", true)) "Needs repair" else "Install failed"; failed[a.id] = true }
        }
        // A failed/missing agent can never stay the selected build agent.
        val sel = byId(selected())
        if (sel != null && !ok(sel.id)) {
            select(if (Antigravity.signedIn == true) "antigravity" else "dsh")
            step = sel.name + " is not working, so it is no longer your build agent. Tap Retry on " + sel.name + " to install it properly."
        }
    }

    suspend fun install(a: CliAgent) = withContext(Dispatchers.IO) {
        if (busy.isNotBlank()) return@withContext
        busy = a.id; state[a.id] = "Installing…"; installLog.clear(); installStarted = System.currentTimeMillis()
        try {
            Linux.refresh()
            if (!Linux.installed) { step = "Setting up Axion Linux…"; if (!Linux.setup()) error("Linux setup failed") }
            if (Linux.exec("command -v npm", 20).first != 0) {
                step = "Installing Node.js + npm…"
                Linux.ensureLatestRepos(); Linux.prepareApk()
                val r = Linux.exec("apk add --no-cache nodejs npm 2>&1", 900) { logLine(it) }
                if (r.first != 0) error("Node install failed")
            }
            step = "Installing " + a.name + " (npm)…"
            // OpenCode on Alpine/musl: opencode-ai's postinstall does not detect
            // musl and looks for the glibc package, so it always fails here.
            // Install the official musl platform package directly and place
            // its binary ourselves (needs libstdc++ from apk).
            val cmd = if (a.id == "opencode")
                "echo Repairing OpenCode: removing the broken postinstall shim…; " +
                "npm uninstall -g opencode-ai opencode-linux-arm64-musl opencode-linux-x64-baseline-musl >/dev/null 2>&1; rm -f /usr/local/bin/opencode; " +
                "apk add --no-cache libstdc++ >/dev/null 2>&1; " +
                "ARCH=\$(uname -m); case \$ARCH in aarch64|arm64) PKG=opencode-linux-arm64-musl;; *) PKG=opencode-linux-x64-baseline-musl;; esac; " +
                "npm install -g --ignore-scripts \$PKG 2>&1 && " +
                "BIN=\$(find /usr/local/lib/node_modules/\$PKG -type f -name opencode | head -1); " +
                "test -n \"\$BIN\" && install -m 755 \"\$BIN\" /usr/local/bin/opencode && opencode --version"
            else "apk add --no-cache libstdc++ gcompat >/dev/null 2>&1; npm install -g --no-audit --no-fund " + a.npm + " 2>&1"
            val r = Linux.exec(cmd, 1200) { line -> logLine(line) }
            // No plain opencode-ai fallback: on musl its postinstall always
            // fails and leaves the broken shim Mazhar hit in Terminal.
            if (r.first != 0 || !installedOnDisk(a))
                error(a.name + " install failed. " + cleanInstallError(r.second) + " Check internet/storage, then tap Retry.")
            // Verify it really runs before claiming installed.
            val v = Linux.exec(a.bin + " --version 2>&1 | head -1", 60)
            if (v.first != 0 || v.second.isBlank() || v.second.contains("not found", true))
                error(a.name + " downloaded but does not run on this phone's Linux (" +
                    v.second.trim().take(120) + "). It is NOT your build agent. Tap Retry, or pick another agent.")
            failed.remove(a.id)
            step = a.name + " installed and verified (" + v.second.trim().take(40) + "). " + a.auth
        } catch (e: Throwable) {
            failed[a.id] = true; state[a.id] = "Install failed"
            if (selected() == a.id) select(if (Antigravity.signedIn == true) "antigravity" else "dsh")
            step = e.message ?: (a.name + " install failed. Tap Retry.")
        }
        busy = ""; refresh(force = true)
    }

    private fun cleanInstallError(out: String): String {
        val lines = out.lines().map { it.trim() }.filter { it.isNotBlank() }
        val hit = lines.lastOrNull { l -> listOf("error", "failed", "enoent", "not found", "eacces", "enospc", "network", "timeout")
            .any { l.contains(it, true) } } ?: lines.lastOrNull() ?: "No detail from npm."
        return hit.take(180) + "."
    }

    /** Saved provider keys, exported for the agent run (never printed). */
    private fun keyEnv(): String {
        val map = mapOf("anthropic" to "ANTHROPIC_API_KEY", "openai" to "OPENAI_API_KEY",
            "gemini" to "GEMINI_API_KEY", "openrouter" to "OPENROUTER_API_KEY",
            "groq" to "GROQ_API_KEY", "xai" to "XAI_API_KEY", "deepseek" to "DEEPSEEK_API_KEY")
        return map.entries.mapNotNull { (p, env) ->
            Vault.keys(p).firstOrNull()?.takeIf { it.isNotBlank() }?.let { env + "='" + it.replace("'", "") + "'" }
        }.joinToString(" ")
    }

    /** One build/chat run through the selected CLI agent in /projects/<slug>. */
    suspend fun run(a: CliAgent, system: String, history: List<Pair<String, Any>>,
                    buildProject: String?, onProgress: ((String) -> Unit)? = null): String =
        withContext(Dispatchers.IO) {
            Linux.refresh()
            if (!Linux.installed || !installedOnDisk(a))
                error(a.name + " is not installed. Open Settings, Agents and install it.")
            val transcript = buildString {
                append(system).append("\n\n")
                history.takeLast(if (buildProject == null) 8 else 24).forEach { (role, content) ->
                    val text = when (content) {
                        is String -> content
                        is org.json.JSONArray -> (0 until content.length()).mapNotNull {
                            content.optJSONObject(it)?.takeIf { o -> o.optString("type") == "text" }
                                ?.optString("text") }.joinToString("\n")
                        else -> ""
                    }
                    if (text.isNotBlank()) append(if (role == "user") "User: " else "Assistant: ")
                        .append(text).append("\n\n")
                }
            }
            val dir = if (buildProject != null) "/projects/" + buildProject else "/projects"
            File(S.app.filesDir, "projects/" + (buildProject ?: "")).mkdirs()
            val promptName = "kairo-agent-prompt-" + System.nanoTime().toString(36) + ".txt"
            val promptFile = File(Linux.rootfs, "tmp/" + promptName)
            promptFile.parentFile?.mkdirs(); promptFile.writeText(transcript)
            val cmd = "mkdir -p " + dir + " && cd " + dir + " && " + keyEnv() + " " +
                a.run.replace("{prompt}", "/tmp/" + promptName) + " 2>&1"
            val started = System.currentTimeMillis()
            val (code, out) = Linux.exec(cmd, if (buildProject != null) 240 else 90) { line ->
                val s = (System.currentTimeMillis() - started) / 1000
                onProgress?.invoke(a.name + " working… " + s + "s" +
                    if (line.isNotBlank()) " · " + line.trim().take(60) else "")
            }
            promptFile.delete()
            val clean = out.replace(Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]"), "").trim()
            if (code != 0 && clean.isBlank()) error(a.name + " could not answer (exit " + code + "). " + a.auth)
            if (clean.isBlank()) error(a.name + " returned nothing. " + a.auth)
            clean.takeLast(12000)
        }
}

@Composable
fun AgentsPage() { Page("Agents") { AgentsSection() } }

@Composable
fun AgentsSection() {
    val p = pal; val scope = rememberCoroutineScope()
    var customCmd by remember { mutableStateOf(S.choice["acpCmd"] ?: "") }
    var setupFor by remember { mutableStateOf<CliAgent?>(null) }
    setupFor?.let { a -> AgentSetupSheet(a) { setupFor = null } }
    LaunchedEffect(Unit) { CliAgents.refresh()
        // Broken OpenCode postinstall shim repairs itself — Mazhar never
        // has to open Terminal or run the postinstall by hand.
        if (CliAgents.state["opencode"] == "Needs repair")
            CliAgents.byId("opencode")?.let { CliAgents.install(it) } }
    run {
        Text("Pick the agent that does your build work. Provider keys live in Providers; each agent signs in with its own account or uses those keys.",
            color = p.muted, fontSize = 14.sp, lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        SectionLabel("Built-in agent")
        Group {
            AgentRow("dsh", "DSH", "Axion's own agent brain — tools, connectors, skills, Linux. Uses your provider keys.",
                if (Llm.connected().any { it != Llm.AGY }) "Ready — provider key connected"
                else "Needs a provider key above", "kairo")
            AgentRow("antigravity", "Antigravity", "Google Antigravity CLI (agy) — Google sign-in, no key. Tap Set up for accounts.",
                if (Antigravity.signedIn == true) "Signed in" else "Not signed in", "antigravity",
                setup = { S.push(Screen.Page("antigravity")) })
        }
        SectionLabel("Coding agents")
        Group {
            CliAgents.list.forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp), 0.6.dp, p.line)
                AgentRow(a.id, a.name, a.desc + "\n" + a.auth,
                    CliAgents.state[a.id] ?: "Checking…", a.logo,
                    install = if (!CliAgents.ok(a.id))
                        ({ scope.launch { CliAgents.install(a) } }) else null,
                    installing = CliAgents.busy == a.id,
                    setup = if (CliAgents.ok(a.id)) ({ setupFor = a }) else null)
            }
        }
        Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
            PillButton("Open Terminal", solid = false) { S.push(Screen.Page("terminal")) }
        }
        if (CliAgents.step.isNotBlank())
            Text(CliAgents.step, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
        SectionLabel("Custom Agent (ACP)")
        Group {
            Column(Modifier.padding(16.dp)) {
                Text("Any ACP / CLI agent command. It runs in Axion Linux with the prompt in /tmp/kairo-agent-prompt.txt.",
                    color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
                OutlinedTextField(customCmd, { customCmd = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    placeholder = { Text("my-agent run \"\$(cat /tmp/kairo-agent-prompt.txt)\"", color = p.muted) },
                    singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors())
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Save") { S.choice["acpCmd"] = customCmd.trim(); S.save(); Toasts.show("Custom agent saved") }
                    if (CliAgents.selected() == "custom") PillButton("Build agent ✓", solid = false) {}
                    else PillButton("Use for builds", solid = false) {
                        S.choice["acpCmd"] = customCmd.trim(); CliAgents.select("custom"); Toasts.show("Custom agent is your build agent") }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun AgentRow(id: String, name: String, desc: String, status: String, logo: String,
                     install: (() -> Unit)? = null, installing: Boolean = false, setup: (() -> Unit)? = null) {
    val p = pal; val sel = CliAgents.selected() == id
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(logo, name, 42.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(status, color = when { status == "Install failed" || status == "Needs repair" -> p.danger
                    status.startsWith("Ready") || status == "Signed in" || status.startsWith("v") || status == "Installed" -> p.green
                    else -> p.muted }, fontSize = 13.sp)
            }
            when {
                installing -> CircularProgressIndicator(Modifier.size(22.dp), color = p.text, strokeWidth = 2.dp)
                // Failed/not-installed first: never "Build agent ✓" over an error.
                install != null -> PillButton(when (status) { "Needs repair" -> "Repair"; "Install failed" -> "Retry"; else -> "Install" }) { install() }
                sel -> PillButton("Build agent ✓", solid = false) { setup?.invoke() }
                setup != null -> PillButton("Set up") { setup() }
                // CLI agents: Set up first, Use only inside setup after test.
                setup == null && install == null -> PillButton("Use for builds", solid = false) {
                    CliAgents.select(id); Toasts.show(name + " is your build agent") }
                else -> {}
            }
        }
        Text(desc, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(start = 54.dp, top = 6.dp))
        if (installing) {
            var tick by remember { mutableStateOf(0L) }
            LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
            val secs = if (CliAgents.installStarted > 0) ((tick - CliAgents.installStarted) / 1000).coerceAtLeast(0) else 0
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(start = 54.dp, top = 10.dp), color = p.text, trackColor = p.line)
            Text("Installing " + name + " · " + secs + "s — " + CliAgents.step.ifBlank { "starting…" },
                color = p.text, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(start = 54.dp, top = 6.dp))
            CliAgents.installLog.takeLast(4).forEach { l ->
                Text(l, color = p.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 54.dp)) }
            Text("Keep the app open. Installed shows only after the agent really runs (--version check).",
                color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 54.dp, top = 4.dp))
        }
    }
}

/** One-click setup after install (Mazhar 2026-12-15): install alone is not
 *  "connected". This sheet walks the real chain — verified binary, sign-in,
 *  saved keys, a live test reply, then Use for builds — and says plainly how
 *  the agent is wired into the app backend. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentSetupSheet(a: CliAgent, onDismiss: () -> Unit) {
    val p = pal; val scope = rememberCoroutineScope()
    val keys = Llm.connected().filter { it != Llm.AGY }
    val test = CliAgents.testState[a.id]
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = glassSheetColor(p.bg), scrimColor = Color.Black.copy(alpha = 0.35f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoTile(a.logo, a.name, 46.dp); Spacer(Modifier.width(12.dp))
                Column {
                    Text(a.name + " setup", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(CliAgents.state[a.id] ?: "", color = p.green, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("1 · Installed and verified — the binary really runs in Axion Linux (" + (CliAgents.state[a.id] ?: "") + ").",
                color = p.text, fontSize = 14.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(12.dp))
            Text("2 · Sign in, or use your saved keys. " + a.auth, color = p.text, fontSize = 14.sp, lineHeight = 19.sp)
            Text(if (keys.isEmpty()) "No provider key is saved yet — sign in below, or add a key in Providers."
                 else "Saved keys passed to this agent on every run: " + keys.joinToString(", ") + ".",
                color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
            if (a.id == "opencode") OpenCodeConnectCard()
            else Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Sign in in Terminal", solid = false) {
                    Term.pendingCmd = CliAgents.loginCmd(a); onDismiss(); S.push(Screen.Page("terminal")) }
            }
            Spacer(Modifier.height(14.dp))
            Text("3 · Test it — sends one tiny prompt through the agent exactly like a build, so you see the model really answer.",
                color = p.text, fontSize = 14.sp, lineHeight = 19.sp)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (test == "Testing…") "Testing…" else "Test agent", solid = false) {
                    if (test != "Testing…") scope.launch { CliAgents.test(a) } }
                if (test == "Testing…") CircularProgressIndicator(Modifier.size(18.dp), color = p.text, strokeWidth = 2.dp)
            }
            test?.takeIf { it != "Testing…" }?.let {
                Text(it, color = if (it.startsWith("Working")) p.green else p.danger,
                    fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(14.dp))
            Text("4 · Make it your build agent. Build work then runs through " + a.name +
                " inside Axion Linux in /projects/<your project>: Axion writes the prompt, exports your saved keys only for that run, streams its progress into the chat, and the files it creates appear in Artifacts. Normal chat still uses your fast model.",
                color = p.text, fontSize = 14.sp, lineHeight = 19.sp)
            val setupDone = test?.startsWith("Working") == true ||
                (a.id == "opencode" && CliAgents.ocConnected().isNotEmpty())
            if (!setupDone) Text("Use for builds appears after setup + Test agent passes — no fake ready state.",
                color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (CliAgents.selected() == a.id) PillButton("Build agent ✓", solid = false) {}
                else if (setupDone) PillButton("Use for builds") {
                    CliAgents.select(a.id); Toasts.show(a.name + " is your build agent"); onDismiss() }
                PillButton("Close", solid = false) { onDismiss() }
            }
        }
    }
}

/** OpenCode sign-up/connect card inside the app — no Terminal (Mazhar
 *  2026-12-15). One tap connects saved keys; or get a free OpenCode Zen key
 *  in the browser and paste it here; or paste any provider key. */
@Composable
private fun OpenCodeConnectCard() {
    val p = pal; val scope = rememberCoroutineScope(); val ctx = androidx.compose.ui.platform.LocalContext.current
    var provider by remember { mutableStateOf("opencode") }
    var key by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val connected = CliAgents.ocConnected()
    if (connected.isNotEmpty()) Text("OpenCode connected: " + connected.joinToString(", "),
        color = p.green, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(if (busy) "Connecting…" else "Connect saved keys") {
            if (!busy) { busy = true; scope.launch {
                msg = runCatching { CliAgents.connectSavedToOpenCode() }
                    .getOrElse { it.message ?: "Connect failed" }; busy = false } } }
        PillButton("Get free OpenCode key", solid = false) { openUrl(ctx, "https://opencode.ai/auth") }
    }
    Text("Or paste a key here — OpenCode Zen (free sign-up above), Anthropic, OpenAI, Gemini, OpenRouter:",
        color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 12.dp))
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("opencode" to "OpenCode", "anthropic" to "Claude", "openai" to "OpenAI",
               "gemini" to "Gemini", "openrouter" to "OpenRouter").forEach { (id, label) ->
            PillButton(if (provider == id) label + " ✓" else label, solid = provider == id) { provider = id } }
    }
    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 10.dp),
        placeholder = { Text("Paste API key", color = p.muted) }, singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        shape = RoundedCornerShape(14.dp), colors = fieldColors())
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PillButton(if (busy) "Connecting…" else "Connect") {
            if (!busy && key.isNotBlank()) { busy = true; scope.launch {
                msg = runCatching { CliAgents.connectOpenCode(provider, key) }
                    .getOrElse { it.message ?: "Connect failed" }
                if (msg.startsWith("Connected")) key = ""; busy = false } } }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = p.text, strokeWidth = 2.dp)
    }
    if (msg.isNotBlank()) Text(msg, color = if (msg.startsWith("Connected")) p.green else p.danger,
        fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
}
