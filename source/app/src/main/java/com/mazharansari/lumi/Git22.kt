package com.mazharansari.lumi

import android.content.Intent
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.zip.ZipInputStream

private typealias PS = Pair<String, String>

/** GitHub as an agent: real REST calls with the connected token (device flow, PAT or broker OAuth). */
object GitAgent {
    fun token(): String? = Vault.key("tok_github") ?: Vault.key("oauth_github")
    var lastApk by mutableStateOf<File?>(null)

    private fun open(method: String, url: String, t: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        if (method == "PATCH") runCatching { val f = HttpURLConnection::class.java.getDeclaredField("method"); f.isAccessible = true; f.set(c, "PATCH") }.onFailure { c.requestMethod = "POST"; c.setRequestProperty("X-HTTP-Method-Override", "PATCH") }
        else c.requestMethod = method
        c.connectTimeout = 15000; c.readTimeout = 60000; c.instanceFollowRedirects = false
        c.setRequestProperty("Authorization", "Bearer $t"); c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28"); c.setRequestProperty("User-Agent", Brand.NAME)
        return c
    }

    fun api(method: String, path: String, body: JSONObject? = null, raw: Boolean = false): String {
        val t = token() ?: error("GitHub isn't connected. Connect it in Connectors.")
        return try { apiWith(t, method, path, body, raw) } catch (e: IllegalStateException) {
            // Broker-issued user tokens expire after 8 hours. On a definite 401, ask the broker to
            // refresh (it keeps the refresh token and client secret; neither is on the phone) and
            // retry once. A pasted PAT has no broker refresh entry, so this fails cleanly there.
            val fresh = if (e.message?.startsWith("GitHub 401") == true) refreshViaBroker(t) else null
            if (fresh != null && fresh != t) apiWith(fresh, method, path, body, raw) else throw e
        }
    }

    private fun apiWith(t: String, method: String, path: String, body: JSONObject?, raw: Boolean): String {
        val c = open(method, if (path.startsWith("http")) path else "https://api.github.com$path", t)
        c.setRequestProperty("Accept", if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val code = c.responseCode
        if (code in 300..399) return "REDIRECT " + (c.getHeaderField("Location") ?: "")
        if (code !in 200..299) { val e = runCatching { c.errorStream?.bufferedReader()?.readText() ?: "" }.getOrDefault("")
            val msg = (runCatching { JSONObject(e).optString("message") }.getOrNull() ?: e).take(300)
            // Plain guidance the model can act on: with a GitHub App user token, 403/404 on a
            // repo almost always means the app is not installed on that repository (or lacks
            // Contents/Workflows/Actions permission), not that GitHub is disconnected.
            val hint = when (code) {
                401 -> " The GitHub sign-in token was rejected or expired; reconnect GitHub from the connect card."
                403, 404 -> " This usually means the Kairo GitHub App is not installed on this repository, or its permissions (Contents, Workflows, Actions, Administration) do not cover this. Call github_check_access, then tell the user to install the app on All repositories from the GitHub card and retry. Do not say GitHub is disconnected."
                422 -> " GitHub refused the request as invalid (for a workflow dispatch: the workflow file must be on the default branch and declare workflow_dispatch; for a repo: the name may already exist)."
                else -> ""
            }
            error("GitHub $code: $msg$hint") }
        return c.inputStream.bufferedReader().readText()
    }

    /** Exchanges the expired broker token for a fresh one. Synchronized: refresh tokens are
     *  single-use, so parallel tool calls must not race two refreshes. Blocking network call;
     *  api() is only called from IO/background work. Returns null when refresh is not possible. */
    @Synchronized
    fun refreshViaBroker(old: String): String? {
        token()?.takeIf { it != old }?.let { return it } // another call already refreshed
        return runCatching {
            val c = URL(Broker.URL_BASE + "/oauth/github/refresh").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
            c.outputStream.use { it.write(JSONObject().put("access_token", old).toString().toByteArray()) }
            if (c.responseCode !in 200..299) return@runCatching null
            val fresh = JSONObject(c.inputStream.bufferedReader().readText()).optString("access_token").ifBlank { return@runCatching null }
            if (Vault.key("tok_github") == old) Vault.put("tok_github", fresh)
            Vault.put("oauth_github", fresh)
            Links.state["github"] = "ok"
            fresh
        }.getOrNull()
    }
    private fun me() = JSONObject(api("GET", "/user")).getString("login")
    private fun full(repo: String) = if (repo.contains("/")) repo else me() + "/" + repo
    private fun defBranch(r: String) = JSONObject(api("GET", "/repos/$r")).optString("default_branch", "main")

    /** Commits several files in one commit (git data API); an empty repo gets its first files via the contents API. */
    fun commit(repo0: String, branch0: String?, message: String, files: JSONArray): String {
        val repo = full(repo0); val branch = branch0?.ifBlank { null } ?: defBranch(repo)
        val head = runCatching { JSONObject(api("GET", "/repos/$repo/git/ref/heads/$branch")).getJSONObject("object").getString("sha") }.getOrNull()
        if (head == null) {
            for (i in 0 until files.length()) { val f = files.getJSONObject(i)
                val encPath = f.getString("path").split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                api("PUT", "/repos/$repo/contents/" + encPath, JSONObject().put("message", message).put("branch", branch).put("content", Base64.encodeToString(f.optString("content").toByteArray(), Base64.NO_WRAP))) }
            return "Result link: https://github.com/$repo\nCommitted " + files.length() + " files to $repo ($branch)"
        }
        val baseTree = JSONObject(api("GET", "/repos/$repo/git/commits/$head")).getJSONObject("tree").getString("sha")
        val tree = JSONArray(); for (i in 0 until files.length()) { val f = files.getJSONObject(i); tree.put(JSONObject().put("path", f.getString("path")).put("mode", "100644").put("type", "blob").put("content", f.optString("content"))) }
        val ts = JSONObject(api("POST", "/repos/$repo/git/trees", JSONObject().put("base_tree", baseTree).put("tree", tree))).getString("sha")
        val cs = JSONObject(api("POST", "/repos/$repo/git/commits", JSONObject().put("message", message).put("tree", ts).put("parents", JSONArray().put(head)))).getString("sha")
        api("PATCH", "/repos/$repo/git/refs/heads/$branch", JSONObject().put("sha", cs))
        return "Result link: https://github.com/$repo/commit/$cs\nCommitted " + files.length() + " files to $repo@$branch (" + cs.take(7) + ")"
    }

    val WORKFLOW = "name: Kairo Android build\non:\n  workflow_dispatch:\n  push:\n    branches: [main]\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v4\n      - uses: actions/setup-java@v4\n        with:\n          distribution: temurin\n          java-version: '17'\n      - uses: gradle/actions/setup-gradle@v4\n      - run: if [ -f gradle/wrapper/gradle-wrapper.jar ] && [ -f ./gradlew ]; then chmod +x ./gradlew && ./gradlew assembleDebug --stacktrace; else gradle assembleDebug --stacktrace; fi\n      - uses: actions/upload-artifact@v4\n        with:\n          name: apk\n          path: '**/build/outputs/apk/**/*.apk'\n          if-no-files-found: error\n"

    private fun sc(vararg p: PS, req: List<String> = p.map { it.first }) = ToolRun.schema(*p, required = req)

    fun tools(): List<ToolDef> {
        val g = "GitHub"
        // Always offered, connected or not: this is how the agent puts the GitHub connect card in
        // the chat when the user asks for an APK build or GitHub work. Showing a card is safe, so
        // no approval; every actual GitHub write below still asks first.
        val card = ToolDef("github_connect_card", "Show the GitHub connect/status card inside this chat. Call this FIRST whenever the user wants an APK built on GitHub Actions or any GitHub work and GitHub is not connected yet, so the user can tap Connect and approve on GitHub without leaving the chat. If GitHub is already connected it shows the account, repos and build status instead. After calling it while not connected, tell the user in one short line to tap Connect on the card, then stop and wait for their next message.",
            sc("repo" to "str:Repository the card should show build status for, owner/name or name (optional)", "reason" to "str:Why GitHub is needed, shown on the card (optional)", req = emptyList()), g) { a ->
            withContext(Dispatchers.Main) { GitHubCard.show = true; GitHubCard.repo = a.optString("repo"); GitHubCard.reason = a.optString("reason") }
            if (token() == null) "The GitHub connect card is now shown in this chat. GitHub is not connected yet: tell the user to tap Connect on the card and approve on GitHub (the card may then ask them to install the app on their repositories), then wait for their next message before doing any GitHub work."
            else "GitHub is connected" + (S.choice["connName:github"]?.let { " as " + it } ?: "") + " and its status card is shown in this chat. Continue with the GitHub tools; each write step will ask the user for approval."
        }
        if (token() == null) return listOf(card)
        return listOf(card) + listOf(
            ToolDef("github_check_access", "Check what the connected GitHub sign-in can actually reach: account, token scopes, and whether the Kairo GitHub App is installed on the user's repositories. Call this FIRST when any github_* tool fails with 403/404, before telling the user anything is disconnected.", sc(), g) {
                val sb = StringBuilder()
                val me = JSONObject(api("GET", "/user")); sb.append("Connected as " + me.optString("login") + "\n")
                val installs = runCatching { JSONObject(api("GET", "/user/installations?per_page=100")).optJSONArray("installations") }.getOrNull()
                if (installs == null) sb.append("App installations could not be listed with this token type (a classic token/PAT reaches repos by its scopes: repo + workflow needed).\n")
                else if (installs.length() == 0) sb.append("The Kairo GitHub App is NOT installed on any repository yet, so repo writes, commits and Actions will fail with 403/404. Tell the user: tap Connect card / Install on my repos, choose All repositories, then retry. Show the card with github_connect_card.\n")
                else {
                    sb.append("GitHub App installations:\n")
                    for (i in 0 until installs.length()) { val ins = installs.getJSONObject(i)
                        sb.append("- " + ins.optString("app_slug") + " on " + ins.optJSONObject("account")?.optString("login") +
                            " (" + ins.optString("repository_selection") + " repositories)\n") }
                    sb.append("If a write still fails on one repo, that repo is probably outside the installation selection: tell the user to switch the installation to All repositories.\n")
                }
                sb.toString().trim()
            },
            ToolDef("github_list_repos", "List the user's GitHub repositories (most recently updated).", sc(), g) { val a = JSONArray(api("GET", "/user/repos?sort=updated&per_page=40")); (0 until a.length()).joinToString("\n") { a.getJSONObject(it).let { r -> r.getString("full_name") + (if (r.optBoolean("private")) " (private)" else "") } } },
            ToolDef("github_create_repo", "Create a new repository for the user (initialised with a README).", sc("name" to "str:Repository name", "description" to "str:Short description", "private" to "bool:Private repo", req = listOf("name")), g, "ask") { a ->
                val name = a.getString("name").trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.')
                if (name.isBlank()) error("Give a repository name.")
                val url = JSONObject(api("POST", "/user/repos", JSONObject().put("name", name).put("description", a.optString("description")).put("private", a.optBoolean("private", true)).put("auto_init", true))).getString("html_url")
                "Result link: $url\nCreated repository $name. If committing to it fails with 403/404, the GitHub App installation does not cover new repos: call github_check_access and tell the user to switch it to All repositories." },
            ToolDef("github_read_file", "Read a file from a repository.", sc("repo" to "str:owner/name or name", "path" to "str:File path", "ref" to "str:Branch or sha (optional)", req = listOf("repo", "path")), g) { a -> api("GET", "/repos/" + full(a.getString("repo")) + "/contents/" + a.getString("path") + (a.optString("ref").takeIf { it.isNotBlank() }?.let { "?ref=$it" } ?: ""), raw = true).take(30000) },
            ToolDef("github_list_files", "List all file paths in a repository branch.", sc("repo" to "str:owner/name or name", "ref" to "str:Branch (optional)", req = listOf("repo")), g) { a -> val r = full(a.getString("repo")); val br = a.optString("ref").ifBlank { defBranch(r) }
                val t = JSONObject(api("GET", "/repos/$r/git/trees/$br?recursive=1")).getJSONArray("tree"); (0 until t.length()).map { t.getJSONObject(it) }.filter { it.optString("type") == "blob" }.joinToString("\n") { it.getString("path") }.take(20000) },
            ToolDef("github_commit_files", "Create or update files in one commit and push it. Use this to write code to a repo. Text files only (no binary jars/images); for an Android build the workflow falls back to the runner's Gradle when no wrapper jar is committed.", sc("repo" to "str:owner/name or name", "branch" to "str:Branch (default branch if empty)", "message" to "str:Commit message", "files" to "files:Files with full content", req = listOf("repo", "message", "files")), g, "ask") { a -> commit(a.getString("repo"), a.optString("branch"), a.getString("message"), a.getJSONArray("files")) },
            ToolDef("github_create_branch", "Create a branch from another branch.", sc("repo" to "str:owner/name or name", "name" to "str:New branch", "from" to "str:Source branch (default branch if empty)", req = listOf("repo", "name")), g, "ask") { a -> val r = full(a.getString("repo")); val from = a.optString("from").ifBlank { defBranch(r) }
                val sha = JSONObject(api("GET", "/repos/$r/git/ref/heads/$from")).getJSONObject("object").getString("sha"); api("POST", "/repos/$r/git/refs", JSONObject().put("ref", "refs/heads/" + a.getString("name")).put("sha", sha)); "Result link: https://github.com/$r/tree/" + a.getString("name") + "\nCreated branch " + a.getString("name") },
            ToolDef("github_create_pr", "Open a pull request.", sc("repo" to "str:owner/name or name", "head" to "str:Branch with changes", "base" to "str:Target branch", "title" to "str:Title", "body" to "str:Description", req = listOf("repo", "head", "base", "title")), g, "ask") { a -> JSONObject(api("POST", "/repos/" + full(a.getString("repo")) + "/pulls", JSONObject().put("head", a.getString("head")).put("base", a.getString("base")).put("title", a.getString("title")).put("body", a.optString("body")))).getString("html_url") },
            ToolDef("github_create_issue", "Create an issue.", sc("repo" to "str:owner/name or name", "title" to "str:Title", "body" to "str:Body", req = listOf("repo", "title")), g, "ask") { a -> JSONObject(api("POST", "/repos/" + full(a.getString("repo")) + "/issues", JSONObject().put("title", a.getString("title")).put("body", a.optString("body")))).getString("html_url") },
            ToolDef("github_list_issues", "List open issues and pull requests.", sc("repo" to "str:owner/name or name"), g) { a -> val x = JSONArray(api("GET", "/repos/" + full(a.getString("repo")) + "/issues?per_page=30")); (0 until x.length()).joinToString("\n") { x.getJSONObject(it).let { i -> "#" + i.getInt("number") + " " + i.getString("title") + (if (i.has("pull_request")) " (PR)" else "") } }.ifBlank { "No open issues." } },
            ToolDef("github_setup_android_build", "Add a GitHub Actions workflow (kairo-android.yml) that builds a debug APK for the Android Gradle project in the repo.", sc("repo" to "str:owner/name or name"), g, "ask") { a -> commit(a.getString("repo"), null, "Add Kairo Android build workflow", JSONArray().put(JSONObject().put("path", ".github/workflows/kairo-android.yml").put("content", WORKFLOW))) },
            ToolDef("github_run_workflow", "Trigger a workflow_dispatch run.", sc("repo" to "str:owner/name or name", "workflow" to "str:Workflow file name, e.g. kairo-android.yml", "ref" to "str:Branch (default branch if empty)", req = listOf("repo", "workflow")), g, "ask") { a -> val r = full(a.getString("repo")); val ref = a.optString("ref").ifBlank { defBranch(r) }
                api("POST", "/repos/$r/actions/workflows/" + a.getString("workflow") + "/dispatches", JSONObject().put("ref", ref)); "Result link: https://github.com/$r/actions\nTriggered " + a.getString("workflow") + " on $ref. Use github_list_runs to get the run id, then github_wait_run." },
            ToolDef("github_list_runs", "List recent Actions runs with status and conclusion.", sc("repo" to "str:owner/name or name"), g) { a -> val x = JSONObject(api("GET", "/repos/" + full(a.getString("repo")) + "/actions/runs?per_page=8")).getJSONArray("workflow_runs"); (0 until x.length()).joinToString("\n") { x.getJSONObject(it).let { r -> "run " + r.getLong("id") + " · " + r.optString("name") + " · " + r.optString("status") + "/" + r.optString("conclusion") + " · " + r.optString("created_at") } }.ifBlank { "No runs yet." } },
            ToolDef("github_wait_run", "Wait (up to 10 minutes) for an Actions run to finish, then report the result.", sc("repo" to "str:owner/name or name", "run_id" to "str:Run id"), g) { a -> val r = full(a.getString("repo")); var o = JSONObject()
                for (i in 0 until 60) { o = JSONObject(api("GET", "/repos/$r/actions/runs/" + a.getString("run_id"))); if (o.optString("status") == "completed") break; delay(10000) }
                "Result link: https://github.com/$r/actions/runs/" + a.getString("run_id") + "\n" +
                    o.optString("status") + "/" + o.optString("conclusion") +
                    (if (o.optString("conclusion") == "success") ". Now call github_download_apk with this run id." else if (o.optString("status") == "completed") ". Call github_run_logs, fix, commit again and re-run." else ". Still running; call github_wait_run again.") },
            ToolDef("github_run_logs", "Read the failed steps and the end of the failing job logs of an Actions run.", sc("repo" to "str:owner/name or name", "run_id" to "str:Run id"), g) { a -> val r = full(a.getString("repo")); val jobs = JSONObject(api("GET", "/repos/$r/actions/runs/" + a.getString("run_id") + "/jobs")).getJSONArray("jobs"); val sb = StringBuilder()
                for (i in 0 until jobs.length()) { val j = jobs.getJSONObject(i); sb.append("Job " + j.getString("name") + ": " + j.optString("conclusion") + "\n"); val st = j.getJSONArray("steps"); for (k in 0 until st.length()) st.getJSONObject(k).let { if (it.optString("conclusion") == "failure") sb.append("  failed step: " + it.getString("name") + "\n") }
                    if (j.optString("conclusion") == "failure") { val loc = api("GET", "/repos/$r/actions/jobs/" + j.getLong("id") + "/logs"); if (loc.startsWith("REDIRECT ")) runCatching { val c = URL(loc.removePrefix("REDIRECT ")).openConnection() as HttpURLConnection; sb.append(c.inputStream.bufferedReader().readText().takeLast(6000)) } } }
                sb.toString() },
            ToolDef("github_download_apk", "Download the APK artifact of a finished Actions run into the app so the user can install it.", sc("repo" to "str:owner/name or name", "run_id" to "str:Run id"), g) { a -> val r = full(a.getString("repo"))
                val arts = JSONObject(api("GET", "/repos/$r/actions/runs/" + a.getString("run_id") + "/artifacts")).getJSONArray("artifacts")
                if (arts.length() == 0) error("This run has no artifacts. Check github_list_runs: the build may have failed or not finished.")
                val dir = File(S.app.cacheDir, "apk").apply { mkdirs() }
                var apk: File? = null
                // Check every artifact, not just the first: a run can upload logs/reports next
                // to the APK, and artifact order is not guaranteed.
                for (ai in 0 until arts.length()) {
                    if (apk != null) break
                    val loc = api("GET", "/repos/$r/actions/artifacts/" + arts.getJSONObject(ai).getLong("id") + "/zip")
                    if (!loc.startsWith("REDIRECT ")) continue
                    val zip = File(dir, "artifact-" + ai + ".zip")
                    (URL(loc.removePrefix("REDIRECT ")).openConnection() as HttpURLConnection).inputStream.use { i -> zip.outputStream().use { i.copyTo(it) } }
                    ZipInputStream(zip.inputStream()).use { z -> var e = z.nextEntry; while (e != null && apk == null) { if (e.name.endsWith(".apk")) { val f = File(dir, e.name.substringAfterLast('/')); f.outputStream().use { z.copyTo(it) }; apk = f }; e = z.nextEntry } }
                }
                val f = apk ?: error("No APK inside this run's artifacts. The workflow must upload the APK (github_setup_android_build does); check github_run_logs.")
                withContext(Dispatchers.Main) { lastApk = f; runCatching { S.registerArtifact(f.name, "apk", chatId = S.currentChat ?: "", path = f.absolutePath, size = f.length()) } }
                "Result link: https://github.com/$r/actions/runs/" + a.getString("run_id") + "\nDownloaded " + f.name + " (" + (f.length() / 1024) + " KB). An Install button is shown under this reply." },
            ToolDef("github_delete_repo", "Delete a repository permanently. Destructive: always asks the user first.", sc("repo" to "str:owner/name"), g, "always") { a -> api("DELETE", "/repos/" + full(a.getString("repo"))); "Deleted " + a.getString("repo") },
        )
    }

    fun install(ctx: android.content.Context, f: File) {
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Broker-side GitHub setup state, for the connect card. The broker is configured either by the
 *  one-time GitHub App manifest setup (owner taps through GitHub once; credentials stay on the
 *  broker, never in the app) or by OAuth App secrets set on the worker. In GitHub App mode the
 *  user token only reaches repositories the app is installed on, so the card also checks that. */
object GitHubSetup {
    class Info(val configured: Boolean, val mode: String?, val slug: String?, val installUrl: String?, val setupUrl: String?)

    suspend fun brokerInfo(): Info? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(Broker.URL_BASE + "/").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000; c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
            if (c.responseCode !in 200..299) return@runCatching null
            val providers = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("providers")
            val gh = (0 until providers.length()).map { providers.getJSONObject(it) }.firstOrNull { it.optString("id") == "github" }
                ?: return@runCatching null
            fun str(k: String) = gh.optString(k).takeIf { it.isNotBlank() && it != "null" }
            Info(gh.optBoolean("configured"), str("mode"), str("slug"), str("install_url"), str("setup_url"))
        }.getOrNull()
    }

    /** True/false when GitHub answered, null when unknown (network, or a token type that cannot
     *  list installations). A false here means repo writes will fail until the user installs. */
    suspend fun installedOnAccount(slug: String): Boolean? = withContext(Dispatchers.IO) {
        var t = GitAgent.token() ?: return@withContext null
        var result: Boolean? = null
        for (attempt in 0 until 2) {
            result = runCatching {
                val c = URL("https://api.github.com/user/installations?per_page=100").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 20000
                c.setRequestProperty("Authorization", "Bearer $t"); c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", Brand.NAME + "-Android")
                if (c.responseCode == 401) return@runCatching null
                if (c.responseCode !in 200..299) return@runCatching null
                val installs = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("installations")
                    ?: return@runCatching null
                (0 until installs.length()).any { installs.getJSONObject(it).optString("app_slug") == slug }
            }.getOrNull()
            if (result != null) break
            t = GitAgent.refreshViaBroker(t) ?: break // expired 8-hour token: refresh once, retry
        }
        result
    }
}

/** GitHub Device Flow: shows a code, the user approves on github.com/login/device. Needs only a public client ID (no secret, no callback).
 *  GitHub has no API to create an OAuth App or mint a client ID, so this stays a fallback: the main
 *  route is the broker (GitHub App manifest setup, see backend/README.md), which needs no client ID
 *  in the app at all. */
object DeviceFlow {
    /** Public Client ID of Kairo's own GitHub OAuth App (Device Flow enabled), if one is ever
     *  registered by hand. It is not a secret. Empty = device flow only with a user-supplied ID. */
    const val DEFAULT_CLIENT_ID = ""
    var code by mutableStateOf<String?>(null); var status by mutableStateOf(""); var busy by mutableStateOf(false)
    fun clientId() = S.ch("ghClientId", "").ifBlank { DEFAULT_CLIENT_ID }
    private fun form(url: String, body: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(body.toByteArray()) }
        return JSONObject((if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().readText())
    }
    suspend fun start(open: (String) -> Unit) = withContext(Dispatchers.IO) {
        if (busy) return@withContext
        val id = clientId().trim(); if (id.isEmpty()) { status = "Add your OAuth App client ID first."; return@withContext }
        busy = true; status = "Requesting a code…"
        runCatching {
            val d = form("https://github.com/login/device/code", "client_id=$id&scope=repo%20workflow%20read:user")
            if (d.has("error")) error(d.optString("error_description", d.optString("error")))
            code = d.getString("user_code"); status = "Enter this code on GitHub, then come back."
            withContext(Dispatchers.Main) { open(d.optString("verification_uri", "https://github.com/login/device")) }
            var interval = d.optInt("interval", 5).toLong(); val until = System.currentTimeMillis() + d.optInt("expires_in", 900) * 1000L
            while (System.currentTimeMillis() < until) {
                delay(interval * 1000)
                val t = form("https://github.com/login/oauth/access_token", "client_id=$id&device_code=" + d.getString("device_code") + "&grant_type=urn:ietf:params:oauth:grant-type:device_code")
                when (t.optString("error")) {
                    "" -> { Links.connect("github", t.getString("access_token")).onSuccess { status = "Connected as $it"; code = null }.onFailure { status = it.message ?: "Couldn't verify" }; break }
                    "authorization_pending" -> {}
                    "slow_down" -> interval += 5
                    else -> error(t.optString("error_description", t.optString("error")))
                }
            }
        }.onFailure { status = it.message ?: "Device flow failed"; code = null }
        busy = false
    }
}

/** Projects the agent writes on the phone, served by a tiny built-in HTTP server on 127.0.0.1 for the Preview page.
 *  A public link comes from a cloudflared quick tunnel in Termux, which posts its URL back to this server. */
object Projects {
    const val PORT = 8790
    val root: File get() = File(S.app.filesDir, "projects").apply { mkdirs() }
    var last: String? = null; var current by mutableStateOf<String?>(null); var publicUrl by mutableStateOf<String?>(null)
    @Volatile private var server: ServerSocket? = null

    private fun clean(p: String) = p.replace(Regex("[^A-Za-z0-9._-]"), "-")
    private fun safe(project: String, path: String): File {
        val base = File(root, clean(project)).canonicalFile
        val f = File(base, path.trimStart('/')).canonicalFile
        require(f.path == base.path || f.path.startsWith(base.path + File.separator)) { "Path escapes the project" }; return f
    }
    private fun mime(n: String) = when (n.substringAfterLast('.').lowercase()) { "html", "htm" -> "text/html; charset=utf-8"; "js", "mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "ico" -> "image/x-icon"; "wasm" -> "application/wasm"; else -> "application/octet-stream" }

    @Synchronized fun ensureServer() {
        if (server != null) return
        val ss = runCatching { ServerSocket(PORT, 32, java.net.InetAddress.getByName("127.0.0.1")) }.getOrNull() ?: return
        server = ss
        Thread {
            while (!ss.isClosed) { val s = runCatching { ss.accept() }.getOrNull() ?: break
                Thread { runCatching { s.use { sock -> handle(sock) } } }.start() }
        }.apply { isDaemon = true }.start()
    }
    private fun handle(sock: java.net.Socket) {
        val inp = sock.getInputStream().bufferedReader(); val line = inp.readLine() ?: return
        val parts = line.split(" "); val method = parts.getOrNull(0) ?: "GET"
        var path = java.net.URLDecoder.decode(parts.getOrNull(1)?.substringBefore('?') ?: "/", "UTF-8")
        var len = 0; while (true) { val h = inp.readLine() ?: break; if (h.isEmpty()) break; if (h.startsWith("Content-Length:", true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        val out = sock.getOutputStream()
        fun plain(code: String, msg: String) = out.write(("HTTP/1.1 $code\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\n$msg").toByteArray())
        if (method == "POST" && path == "/__tunnel") { val b = CharArray(len.coerceIn(0, 500)); var n = 0; while (n < b.size) { val k = inp.read(b, n, b.size - n); if (k < 0) break; n += k }
            val u = String(b, 0, n).trim(); if (Regex("https://[a-z0-9-]+\\.trycloudflare\\.com").matches(u)) publicUrl = u; plain("204 No Content", ""); return }
        val proj = current ?: return plain("404 Not Found", "No project is being previewed")
        if (path.endsWith("/")) path += "index.html"
        var f = runCatching { safe(proj, path) }.getOrNull()
        if ((f == null || !f.isFile) && !path.substringAfterLast('/').contains('.')) f = runCatching { safe(proj, "index.html") }.getOrNull()
        if (f == null || !f.isFile) return plain("404 Not Found", "Not found")
        val bytes = f.readBytes()
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + mime(f.name) + "\r\nContent-Length: " + bytes.size + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray()); out.write(bytes)
    }
    val localUrl get() = "http://127.0.0.1:$PORT/"

    fun tunnelCommand(): String = "pkg install -y cloudflared >/dev/null 2>&1; pkill -f 'cloudflared tunnel'; nohup cloudflared tunnel --url http://127.0.0.1:$PORT > ~/vela-tunnel.log 2>&1 & " +
        "for i in \$(seq 1 60); do u=\$(grep -o 'https://[a-z0-9-]*\\.trycloudflare\\.com' ~/vela-tunnel.log | head -1); if [ -n \"\$u\" ]; then curl -s -X POST --data \"\$u\" http://127.0.0.1:$PORT/__tunnel; echo \"Live link: \$u\"; break; fi; sleep 1; done"

    fun tools(): List<ToolDef> {
        val g = "Preview"
        return listOf(
            ToolDef("project_write_files", "Write files of a website or web app on the phone (static HTML/CSS/JS, index.html at the root). Then call project_preview.", ToolRun.schema("project" to "str:Project name", "files" to "files:Files with full content"), g) { a ->
                val fs = a.getJSONArray("files"); for (i in 0 until fs.length()) { val o = fs.getJSONObject(i); val f = safe(a.getString("project"), o.getString("path")); val old = if (f.isFile) runCatching { f.readText() }.getOrNull() else null; f.parentFile?.mkdirs(); f.writeText(o.getString("content")); ProjectMeta.record(a.getString("project"), o.getString("path"), old, o.getString("content")); last = a.getString("project") }
                runCatching { ArtifactAuto.registerProject(a.getString("project")) }; "Wrote " + fs.length() + " files to project " + a.getString("project") },
            ToolDef("project_preview", "Serve a project locally and open it in the in-app Preview.", ToolRun.schema("project" to "str:Project name"), g) { a ->
                ensureServer(); val p = clean(a.getString("project")); if (!File(root, p).isDirectory) error("No project named $p")
                val dev = withContext(Dispatchers.IO) { LinuxPreview.startDev(p) }
                val url = if (dev != null) "http://127.0.0.1:" + dev + "/" else localUrl
                withContext(Dispatchers.Main) { current = p; publicUrl = null; PreviewState.url = url + "?t=" + System.currentTimeMillis(); PreviewState.title = "Preview · $p"; S.push(Screen.Page("preview")) }; runCatching { ArtifactAuto.registerProject(p) }
                (if (dev != null) "Running the dev server inside Kairo Linux at $url" else "Serving at $url") + " and opened the in-app Preview. The user can create a public link from the Preview page." },
        )
    }
}
