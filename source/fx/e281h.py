import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Linux24.kt').read()
def rep(a,b):
    global s
    assert a in s, a[:90]
    s=s.replace(a,b,1)

rep('''    private fun cleanPartial() { base.listFiles()?.forEach { if (it.name.endsWith(".tar.gz") || it.name == "staging") it.deleteRecursively() } }''',
'''    // Partial downloads (.part, .segN) are kept so the next setup resumes them.
    private fun cleanPartial() { base.listFiles()?.forEach { if (it.name == "staging") it.deleteRecursively() } }''')

rep('''    /** Finds the newest stable Alpine minirootfs for this CPU from the official releases folder. */
    private fun latestName(): String {
        val html = get("https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/$alpineArch/").inputStream.bufferedReader().readText()''',
'''    private val mirrors = listOf("https://dl-cdn.alpinelinux.org/alpine", "https://mirror.leaseweb.com/alpine", "https://mirrors.edge.kernel.org/alpine", "https://ftp.halifax.rwth-aachen.de/alpine", "https://alpine.ethz.ch/alpine")
    /** Mirrors ordered by response time (fastest first); unreachable ones are dropped. */
    private fun rankedMirrors(): List<String> {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(mirrors.size)
        val res = mirrors.map { m -> m to pool.submit<Long> { val t = System.nanoTime(); runCatching { val c = get("$m/latest-stable/releases/$alpineArch/"); val ok = c.responseCode in 200..299; c.inputStream.use { it.read(ByteArray(2048)) }; c.disconnect(); if (ok) (System.nanoTime() - t) / 1_000_000 else Long.MAX_VALUE }.getOrDefault(Long.MAX_VALUE) } }
            .map { it.first to runCatching { it.second.get(12, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(Long.MAX_VALUE) }
        pool.shutdownNow()
        val ok = res.filter { it.second != Long.MAX_VALUE }.sortedBy { it.second }
        ok.forEach { say("Mirror " + it.first.substringAfter("//").substringBefore("/") + ": " + it.second + " ms") }
        return ok.map { it.first }.ifEmpty { mirrors }
    }

    /**
     * Parallel, resumable download: up to 4 segments with HTTP Range, each segment saved as name.segN and resumed
     * from its current size. Falls back to a single resumable stream when the server has no Range support.
     * Returns the mirror that served the file.
     */
    private fun download(urls: List<String>, dest: File, onProgress: (Long, Long) -> Unit) {
        var lastErr: Exception? = null
        for (u in urls) {
            try {
                val head = (URL(u).openConnection() as HttpURLConnection).apply { requestMethod = "HEAD"; connectTimeout = 15000; readTimeout = 20000 }
                val total = head.contentLengthLong; val ranges = head.getHeaderField("Accept-Ranges")?.contains("bytes") == true; head.disconnect()
                val parts = if (ranges && total > 1_000_000) 4 else 1
                val segSize = if (parts == 1) total else (total + parts - 1) / parts
                val done = java.util.concurrent.atomic.AtomicLong(0)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(parts)
                val jobs = (0 until parts).map { k ->
                    val start = if (parts == 1) 0L else k * segSize; val end = if (parts == 1) total - 1 else minOf(total - 1, (k + 1) * segSize - 1)
                    val seg = if (parts == 1) File(dest.path + ".part") else File(dest.path + ".seg$k")
                    pool.submit {
                        var have = if (seg.exists()) seg.length() else 0L
                        val want = if (total > 0) end - start + 1 else -1L
                        if (want > 0 && have > want) { seg.delete(); have = 0 }
                        if (want > 0 && have == want) { done.addAndGet(have); onProgress(done.get(), total); return@submit }
                        done.addAndGet(have)
                        val c = get(u)
                        if (parts > 1 || have > 0) c.setRequestProperty("Range", "bytes=" + (start + have) + "-" + (if (end >= 0) end.toString() else ""))
                        val code = c.responseCode
                        if (code == 200 && have > 0) { have = 0; seg.delete(); done.set(0) }   // server ignored Range
                        else if (code !in 200..299) error("HTTP " + code)
                        c.inputStream.use { inp -> java.io.FileOutputStream(seg, have > 0).use { o -> val buf = ByteArray(64 * 1024)
                            while (true) { if (cancelled) error("Cancelled"); val n = inp.read(buf); if (n < 0) break
                                val room = if (want > 0) (want - (seg.length())).toInt() else n
                                if (room <= 0) break
                                o.write(buf, 0, minOf(n, room)); val d = done.addAndGet(minOf(n, room).toLong()); onProgress(d, total) } } }
                        c.disconnect()
                        if (want > 0 && seg.length() != want) error("Incomplete segment " + k)
                    }
                }
                try { jobs.forEach { it.get() } } finally { pool.shutdownNow() }
                java.io.FileOutputStream(dest).use { o -> for (k in 0 until parts) { val seg = if (parts == 1) File(dest.path + ".part") else File(dest.path + ".seg$k"); seg.inputStream().use { it.copyTo(o, 64 * 1024) } } }
                for (k in 0 until parts) (if (parts == 1) File(dest.path + ".part") else File(dest.path + ".seg$k")).delete()
                say("Downloaded from " + u.substringAfter("//").substringBefore("/") + (if (parts > 1) " in " + parts + " parallel parts" else ""))
                return
            } catch (e: Exception) {
                if (cancelled) throw e
                lastErr = e; say("Download from " + u.substringAfter("//").substringBefore("/") + " failed: " + (e.message ?: e.javaClass.simpleName) + "; trying the next mirror")
            }
        }
        throw lastErr ?: Exception("Download failed")
    }

    /** Finds the newest stable Alpine minirootfs for this CPU from the official releases folder. */
    private fun latestName(mirror: String): String {
        val html = get("$mirror/latest-stable/releases/$alpineArch/").inputStream.bufferedReader().readText()''')

rep('''            val name = latestName()
            val dir = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/$alpineArch/"
            say("Latest: " + name)
            val want = get(dir + name + ".sha256").inputStream.bufferedReader().readText().trim().substringBefore(' ').lowercase()
            step = "Downloading " + name + "…"
            base.mkdirs()
            val tar = File(base, name)
            val c = get(dir + name); if (c.responseCode !in 200..299) error("Download failed: HTTP " + c.responseCode)
            val total = c.contentLengthLong.coerceAtLeast(1); var done = 0L
            val md = MessageDigest.getInstance("SHA-256")
            c.inputStream.use { inp -> tar.outputStream().use { o -> val buf = ByteArray(64 * 1024)
                while (true) { val n = inp.read(buf); if (n < 0) break; if (cancelled) error("Cancelled"); o.write(buf, 0, n); md.update(buf, 0, n); done += n; progress = 0.5f * done / total
                    step = "Downloading Alpine… " + mb(done) + " of " + mb(total) + " MB" } } }
            val got = md.digest().joinToString("") { "%02x".format(it) }''',
'''            step = "Finding the fastest Alpine mirror…"
            val ranked = rankedMirrors()
            val name = latestName(ranked.first())
            say("Latest: " + name)
            val want = ranked.firstNotNullOfOrNull { m -> runCatching { get("$m/latest-stable/releases/$alpineArch/$name.sha256").inputStream.bufferedReader().readText().trim().substringBefore(' ').lowercase() }.getOrNull() } ?: error("Could not get the checksum from any mirror")
            step = "Downloading " + name + "…"
            base.mkdirs()
            val tar = File(base, name)
            if (!(tar.exists() && tar.length() > 0)) download(ranked.map { "$it/latest-stable/releases/$alpineArch/$name" }, tar) { d, t ->
                if (t > 0) { progress = 0.5f * d / t; step = "Downloading Alpine… " + mb(d) + " of " + mb(t) + " MB" } }
            val md = MessageDigest.getInstance("SHA-256")
            tar.inputStream().use { inp -> val buf = ByteArray(64 * 1024); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (got != want) base.listFiles()?.forEach { if (it.name.startsWith(name)) it.delete() }''')

rep('''        File(rootfs, "etc/profile.d").mkdirs()''','''        File(rootfs, "etc/profile.d").mkdirs()
        // apk keeps downloaded packages here, so reinstalls and updates reuse them.
        File(rootfs, "etc/apk/cache").mkdirs()
        File(rootfs, "var/cache/apk").mkdirs()
        runCatching { java.nio.file.Files.createSymbolicLink(File(rootfs, "etc/apk/cache").toPath(), java.nio.file.Paths.get("/var/cache/apk")) }''')

# verify after install
rep('''        if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        after(); refreshAll(); end()''','''        if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        after(); refreshAll()
        if (!cancelled) for (t in tools) {
            val v = Linux.exec((t.test ?: t.check) + " 2>&1", 60)
            val ok = v.first == 0 && state[t.id] != "Not installed"
            test[t.id] = (if (ok) "Pass: " else "Fail: ") + v.second.trim().lines().firstOrNull().orEmpty().take(80)
            say((if (ok) "Verified " else "Not working: ") + t.name + " - " + v.second.trim().lines().firstOrNull().orEmpty().take(80))
        }
        end()''')
open('Linux24.kt','w').write(s)
print('ok')
