package com.mazharansari.lumi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Workflow page (Mazhar 2026-12-15): how the app works, how signals flow,
 *  and what it integrates with — a scrollable mobile connection diagram. */
@Composable
private fun FlowNode(slug: String, title: String, desc: String, last: Boolean = false) {
    val p = pal
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LogoTile(slug, title, 46.dp)
            if (!last) Box(Modifier.width(2.dp).height(34.dp).background(p.line))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, bottom = if (last) 0.dp else 18.dp)
            .clip(RoundedCornerShape(18.dp)).background(p.card)
            .border(0.8.dp, p.line, RoundedCornerShape(18.dp)).padding(14.dp)) {
            Text(title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = p.muted, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
fun WorkflowPage() {
    val p = pal
    Page("Workflow") {
        Text("How " + Brand.NAME + " works, step by step. Scroll to see every connection.",
            color = p.muted, fontSize = 14.sp, lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))

        SectionLabel("How a message flows")
        FlowNode("kairo", "You send a message",
            "Text, voice, photo, file or a /skill pick in the chat box. Attachments are read on the phone first (documents, images, PDF) so the agent gets the real content.")
        FlowNode("kairo", "Router picks the brain",
            "Plain chat goes to a fast small model. Build work goes to your chosen agent (Antigravity, OpenCode, Codex…). Connector work (Notion, GitHub…) goes to a heavy tool model. A short yes/no continues the same task.")
        FlowNode("openrouter", "Provider answers",
            "Your saved API keys in Providers are used directly from this phone. If one key or model fails or hits a limit, the next key/model is tried automatically — no long silence.")
        FlowNode("kairo", "Agent uses tools",
            "The agent calls real tools: Linux shell, files, browser, web search, skills, MCP servers and your connected connectors. Writes ask your approval first; you see live steps as they happen.")
        FlowNode("github", "Work is delivered",
            "Websites/apps get a live preview, APKs are built on GitHub Actions and presented for install, files/PDFs/videos appear as cards. Everything made is saved in Artifacts.", last = true)

        SectionLabel("Agents (Providers section)")
        FlowNode("antigravity", "Antigravity",
            "Google sign-in once, then the agy CLI builds inside Kairo Linux. No API key needed.")
        FlowNode("opencode", "OpenCode · Claude · Codex · Gemini CLI",
            "Coding agents install inside Kairo Linux and sign in with their own account or your provider keys. Pick one with Use for builds in Providers, Agents.")
        FlowNode("kairo", "DSH (built-in)",
            Brand.NAME + "'s own agent brain with all tools, connectors and skills, using your provider keys.", last = true)

        SectionLabel("Integrations")
        FlowNode("notion", "Connectors",
            "Notion, GitHub, Netlify, Supabase, Cloudflare and more connect once by authorize. After that the agent does real work in them from chat — pages, repos, deploys.")
        FlowNode("github", "GitHub",
            "Repos, commits, Actions APK builds and downloads, through the connected GitHub App. Approval is asked before writes.")
        FlowNode("kairo", "Skills and MCP",
            "Installed skills load by name with the / shortcut in chat. MCP servers add their tools to every chat and bot.")
        FlowNode("kairo", "Bots",
            "Each bot has its own brain, memory, skills and sessions. Bots route by work too: building goes to the agent, chat stays fast.", last = true)

        SectionLabel("On this phone")
        Group {
            SRow("Providers", Ic.Key, sub = "API keys and Agents") { S.push(Screen.Page("providers")) }
            SRow("Connectors", Ic.Hub, sub = "Connected apps") { S.push(Screen.Page("connectors")) }
            SRow("Skills", Ic.AutoAwesome, sub = "Use with / in chat") { S.push(Screen.Page("skills")) }
            SRow("Developer tools", Ic.Code, sub = "Linux, terminal, tools") { S.push(Screen.Page("devtools")) }
        }
        Text("Keys and chats stay on this device. Requests go only to the provider, agent or connector doing your work.",
            color = p.muted, fontSize = 12.5.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
    }
}
