package com.mazharansari.lumi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Agents page (Mazhar 2026-12-15, DSH Go style): clean categories, every coding
 * agent in one place. Each CLI agent really installs into Kairo Linux (npm),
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
            "Sign in: open Terminal and run: claude  (then /login). Or save an Anthropic key in Providers.", "anthropic"),
        CliAgent("codex", "Codex", "OpenAI Codex CLI", "codex",
            "@openai/codex", "codex exec --dangerously-bypass-approvals-and-sandbox \"\$(cat {prompt})\"",
            "Sign in: open Terminal and run: codex login. Or save an OpenAI key in Providers.", "openai"),
        CliAgent("opencode", "OpenCode", "OpenCode — any provider, free models too", "opencode",
            "opencode-ai", "opencode run \"\$(cat {prompt})\"",
            "Connect: open Terminal and run: opencode auth login — pick your provider. Your saved provider keys are also passed to it.", "opencode"),
        CliAgent("gemini-cli", "Gemini CLI", "Google Gemini CLI", "gemini",
            "@google/gemini-cli", "gemini -y -p \"\$(cat {prompt})\"",
            "Sign in: open Terminal and run: gemini  (Google login). Or save a Gemini key in Providers.", "gemini"),
        CliAgent("qwen", "Qwen Code", "Qwen Code CLI", "qwen",
            "@qwen-code/qwen-code", "qwen -y -p \"\$(cat {prompt})\"",
            "Sign in: open Terminal and run: qwen  (Qwen login). Or save an OpenRouter key in Providers.", "qwen"),
        CliAgent("pi", "Pi", "Pi coding agent — small and fast", "pi",
            "@mariozechner/pi-coding-agent", "pi -p \"\$(cat {prompt})\"",
            "Keys: Pi reads your saved provider keys (Anthropic/OpenAI/Gemini) from Providers.", "pi"),
    )
    val state = mutableStateMapOf<String, String>()   // id -> version / Not installed / Installing…
    var busy by mutableStateOf("")
    var step by mutableStateOf("")

    fun selected(): String = S.choice["buildAgent"] ?: "antigravity"
    fun select(id: String) { S.choice["buildAgent"] = id; S.save() }
    fun byId(id: String) = list.firstOrNull { it.id == id }

    /** Installed on disk (no shell needed): npm -g puts bins in /usr/local/bin. */
    fun installedOnDisk(a: CliAgent): Boolean = Linux.installed &&
        listOf("usr/local/bin/", "usr/bin/", "root/.npm-global/bin/").any { File(Linux.rootfs, it + a.bin).exists() }

    /** The selected CLI build agent, when it is ready to run. */
    fun readySelected(): CliAgent? = byId(selected())?.takeIf { installedOnDisk(it) }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        Linux.refresh(); if (!Linux.installed) { list.forEach { state[it.id] = "Linux not set up" }; return@withContext }
        for (a in list) {
            if (busy == a.id) continue
            if (!installedOnDisk(a)) { state[a.id] = "Not installed"; continue }
            val r = Linux.exec(a.bin + " --version 2>&1 | head -1", 30)
            state[a.id] = if (r.first == 0 && r.second.isNotBlank()) r.second.trim().take(40) else "Installed"
        }
    }

    suspend fun install(a: CliAgent) = withContext(Dispatchers.IO) {
        if (busy.isNotBlank()) return@withContext
        busy = a.id; state[a.id] = "Installing…"
        try {
            Linux.refresh()
            if (!Linux.installed) { step = "Setting up Kairo Linux…"; if (!Linux.setup()) error("Linux setup failed") }
            if (Linux.exec("command -v npm", 20).first != 0) {
                step = "Installing Node.js + npm…"
                Linux.ensureLatestRepos(); Linux.prepareApk()
                val r = Linux.exec("apk add --no-cache nodejs npm 2>&1", 900) { step = it.take(80) }
                if (r.first != 0) error("Node install failed")
            }
            step = "Installing " + a.name + " (npm)…"
            val r = Linux.exec("npm install -g " + a.npm + " 2>&1", 1200) { line ->
                if (line.isNotBlank()) step = line.trim().take(80) }
            if (r.first != 0 || !installedOnDisk(a)) error("Install failed: " + r.second.takeLast(200))
            step = a.name + " installed. " + a.auth
        } catch (e: Throwable) { step = e.message ?: "Install failed" }
        busy = ""; refresh()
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
            val promptFile = File(Linux.rootfs, "tmp/kairo-agent-prompt.txt")
            promptFile.parentFile?.mkdirs(); promptFile.writeText(transcript)
            val cmd = "mkdir -p " + dir + " && cd " + dir + " && " + keyEnv() + " " +
                a.run.replace("{prompt}", "/tmp/kairo-agent-prompt.txt") + " 2>&1"
            val started = System.currentTimeMillis()
            val (code, out) = Linux.exec(cmd, if (buildProject != null) 900 else 300) { line ->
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
    LaunchedEffect(Unit) { CliAgents.refresh() }
    run {
        Text("Pick the agent that does your build work. Provider keys live in Providers; each agent signs in with its own account or uses those keys.",
            color = p.muted, fontSize = 14.sp, lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        SectionLabel("Built-in agent")
        Group {
            AgentRow("dsh", "DSH", "Kairo's own agent brain — tools, connectors, skills, Linux. Uses your provider keys.",
                "Ready", "kairo")
            AgentRow("antigravity", "Antigravity", "Google Antigravity CLI (agy) — Google sign-in, no key.",
                if (Antigravity.signedIn == true) "Signed in" else "Set up in Developer tools", "antigravity")
        }
        SectionLabel("Coding agents")
        Group {
            CliAgents.list.forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp), 0.6.dp, p.line)
                AgentRow(a.id, a.name, a.desc + "\n" + a.auth,
                    CliAgents.state[a.id] ?: "Checking…", a.logo,
                    install = if (CliAgents.state[a.id] == "Not installed" || CliAgents.state[a.id] == "Linux not set up")
                        ({ scope.launch { CliAgents.install(a) } }) else null,
                    installing = CliAgents.busy == a.id)
            }
        }
        if (CliAgents.step.isNotBlank())
            Text(CliAgents.step, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
        SectionLabel("Custom Agent (ACP)")
        Group {
            Column(Modifier.padding(16.dp)) {
                Text("Any ACP / CLI agent command. It runs in Kairo Linux with the prompt in /tmp/kairo-agent-prompt.txt.",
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
                     install: (() -> Unit)? = null, installing: Boolean = false) {
    val p = pal; val sel = CliAgents.selected() == id
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(logo, name, 42.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(status, color = if (status == "Ready" || status == "Signed in" || status.startsWith("v") || status == "Installed") p.green else p.muted, fontSize = 13.sp)
            }
            when {
                installing -> CircularProgressIndicator(Modifier.size(22.dp), color = p.text, strokeWidth = 2.dp)
                install != null -> PillButton("Install") { install() }
                sel -> PillButton("Build agent ✓", solid = false) {}
                else -> PillButton("Use for builds", solid = false) {
                    CliAgents.select(id); Toasts.show(name + " is your build agent") }
            }
        }
        Text(desc, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(start = 54.dp, top = 6.dp))
    }
}
