import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Linux24.kt').read()
def rep(a,b,n=1):
    global s
    assert a in s, a[:60]
    s=s.replace(a,b,n)
rep('''    fun refresh() { installed = marker.exists() && File(rootfs, "bin/sh").exists() }''','''    fun refresh() { installed = marker.exists() && File(rootfs, "bin/sh").exists() }

    // 2.8: real job state. A job file is written when setup starts and removed when it ends; if the app was killed
    // mid-setup, the next start finds it and removes the partial download and staging folder.
    @Volatile var cancelled = false
    private val jobFile get() = File(base, "job.json")
    fun cancel() { if (busy) { cancelled = true; step = "Cancelling…" } }
    private fun cleanPartial() { base.listFiles()?.forEach { if (it.name.endsWith(".tar.gz") || it.name == "staging") it.deleteRecursively() } }
    fun reconcile() {
        refresh()
        if (jobFile.exists() && !busy) { cleanPartial(); jobFile.delete(); step = "The last setup was interrupted. Its partial files were removed; tap Set up Linux to start again."; Diag.log("linux: reconciled interrupted setup") }
        LinuxTools.reconcile()
    }
    private fun mb(b: Long) = "%.1f".format(b / 1048576.0)''')
rep('''        busy = true; progress = 0f; log.clear()
        val ok = runCatching {''','''        busy = true; cancelled = false; progress = 0f; log.clear()
        base.mkdirs(); jobFile.writeText(org.json.JSONObject().put("job", "setup").put("started", System.currentTimeMillis()).toString())
        val ok = runCatching {''')
rep('''o.write(buf, 0, n); md.update(buf, 0, n); done += n; progress = 0.5f * done / total } } }''','''if (cancelled) error("Cancelled"); o.write(buf, 0, n); md.update(buf, 0, n); done += n; progress = 0.5f * done / total
                    step = "Downloading Alpine… " + mb(done) + " of " + mb(total) + " MB" } } }''')
rep('''extractTarGz(it, staging) { f -> progress = 0.5f + 0.45f * f } }''','''extractTarGz(it, staging) { f -> if (cancelled) error("Cancelled"); progress = 0.5f + 0.45f * f } }''')
rep('''        }.getOrElse { step = "Setup failed: " + (it.message ?: it.javaClass.simpleName); say(step); false }
        busy = false; ok''','''        }.getOrElse { cleanPartial(); step = if (cancelled) "Setup cancelled. Partial files were removed." else "Setup failed: " + (it.message ?: it.javaClass.simpleName); say(step); progress = 0f; false }
        jobFile.delete(); cancelled = false; busy = false; ok''')
rep('''    fun exec(cmd: String, timeoutSec: Long = 900, onLine: ((String) -> Unit)? = null): Pair<Int, String> {''','''    fun exec(cmd: String, timeoutSec: Long = 900, track: ((Process?) -> Unit)? = null, onLine: ((String) -> Unit)? = null): Pair<Int, String> {''')
rep('''        val p = process(cmd); val sb = StringBuilder()''','''        val p = process(cmd); val sb = StringBuilder(); track?.invoke(p)''')
rep('''        reader.join(2000)
        return p.exitValue() to sb.toString()''','''        reader.join(2000); track?.invoke(null)
        return p.exitValue() to sb.toString()''')
rep('''    private fun say(s: String) { log.add(s); if (log.size > 800) log.removeRange(0, 200) }''','''    private fun say(s: String) { log.add(s); if (log.size > 800) log.removeRange(0, 200) }
    @Volatile private var job: Process? = null
    @Volatile var cancelled = false
    private val jobFile get() = File(Linux.base, "tools-job.json")
    private fun begin(what: String) { cancelled = false; runCatching { jobFile.writeText(org.json.JSONObject().put("job", what).put("started", System.currentTimeMillis()).toString()) } }
    private fun end() { job = null; jobFile.delete(); busy = false }
    /** Stops the running apk job: kills the process tree and clears apk's lock so the next run works. */
    fun cancel() { if (!busy) return; cancelled = true; say("Cancelling…"); job?.let { runCatching { it.descendants().forEach { d -> d.destroyForcibly() } }; it.destroyForcibly() } }
    fun reconcile() { if (jobFile.exists() && !busy) { runCatching { File(Linux.rootfs, "lib/apk/db/lock").delete() }; jobFile.delete(); Diag.log("linux tools: reconciled interrupted job") } }
    private fun after() { if (cancelled) { runCatching { File(Linux.rootfs, "lib/apk/db/lock").delete() }; say("Cancelled. apk keeps packages consistent; anything half-installed is listed as Not installed.") } }''')
rep('''        if (busy) return@withContext; busy = true
        val tools = linuxTools.filter { it.id in ids }''','''        if (busy) return@withContext; busy = true; begin("install")
        val tools = linuxTools.filter { it.id in ids }''')
rep('''        Linux.exec("apk update 2>&1 && apk add " + tools.joinToString(" ") { it.pkgs } + " 2>&1", 1800) { say(it) }
        refreshAll(); busy = false''','''        val r = Linux.exec("apk update 2>&1 && apk add " + tools.joinToString(" ") { it.pkgs } + " 2>&1", 1800, { job = it }) { say(it) }
        if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        after(); refreshAll(); end()''')
rep('''        if (busy) return@withContext; busy = true; updates = "Checking…"''','''        if (busy) return@withContext; busy = true; begin("check"); updates = "Checking…"''')
rep('''        val r = Linux.exec("apk update 2>&1 && apk list -u 2>&1", 300) { say(it) }''','''        val r = Linux.exec("apk update 2>&1 && apk list -u 2>&1", 300, { job = it }) { say(it) }''')
rep('''        updates = if (r.first != 0) "Check failed" else if (ups.isEmpty()) "Everything is up to date" else ups.size.toString() + " update(s) available"
        busy = false''','''        updates = if (cancelled) "Check cancelled" else if (r.first != 0) "Check failed (exit " + r.first + ")" else if (ups.isEmpty()) "Everything is up to date" else ups.size.toString() + " update(s) available"
        after(); end()''')
rep('''        if (busy) return@withContext; busy = true
        say("$ apk update && apk upgrade")
        Linux.exec("apk update 2>&1 && apk upgrade 2>&1", 1800) { say(it) }
        refreshAll(); updates = null; busy = false''','''        if (busy) return@withContext; busy = true; begin("upgrade")
        say("$ apk update && apk upgrade")
        val r = Linux.exec("apk update 2>&1 && apk upgrade 2>&1", 1800, { job = it }) { say(it) }
        if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        after(); refreshAll(); updates = null; end()''')
open('Linux24.kt','w').write(s)
d=open('DevTools21.kt').read()
a='''                    if (Linux.busy) LinearProgressIndicator(progress = { Linux.progress }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = Coral)'''
assert a in d
d=d.replace(a,a+'''
                    if (Linux.busy) Text("Cancel", color = p.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp).clickable { Linux.cancel() }.padding(vertical = 4.dp))''',1)
a='''                PillButton("Update all", solid = false) { if (!LinuxTools.busy) scope.launch { LinuxTools.updateAll() } }'''
assert a in d
d=d.replace(a,a+'''
                if (LinuxTools.busy) PillButton("Cancel", solid = false) { LinuxTools.cancel() }''',1)
if 'import androidx.compose.foundation.clickable' not in d: d=d.replace('package com.mazharansari.lumi\n','package com.mazharansari.lumi\n\nimport androidx.compose.foundation.clickable\n',1)
open('DevTools21.kt','w').write(d)
m=open('Main.kt').read()
m=m.replace('        S.init(this)\n','        S.init(this)\n        runCatching { Linux.reconcile() }\n',1)
open('Main.kt','w').write(m)
print('ok')
