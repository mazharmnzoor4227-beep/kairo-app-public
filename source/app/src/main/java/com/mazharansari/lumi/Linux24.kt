package com.mazharansari.lumi

import android.os.Build
import android.system.Os
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * 2.4: Axion's own Linux environment (Alpine Linux inside PRoot), like UserLAnd / AnLinux. No Termux needed.
 * PRoot (GPL-2.0) and its loaders ship as lib*.so in jniLibs so they are extracted to nativeLibraryDir and executable.
 */
object Linux {
    val base get() = File(S.app.filesDir, "linux")
    val rootfs get() = File(base, "alpine")
    val tmp get() = File(base, "tmp").apply { mkdirs() }
    private val marker get() = File(base, "installed")
    private val libDir get() = File(S.app.applicationInfo.nativeLibraryDir)
    val proot get() = File(libDir, "libproot.so")
    val loader get() = File(libDir, "libprootloader.so")
    val loader32 get() = File(libDir, "libprootloader32.so")

    var installed by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var step by mutableStateOf("")
    val log = mutableStateListOf<String>()

    fun refresh() {
        installed = marker.exists() && java.nio.file.Files.exists(File(rootfs, "bin/sh").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        if (installed) { ensureLatestRepos(); prepareApk() }   // migrates pre-existing installs too, whichever path touches Linux first
    }

    /**
     * Makes the rootfs directories apk (and agy) write to exist and be writable, on every install —
     * not just at setup time. Root cause of "WARNING: updating and opening …/APKINDEX: Permission
     * denied" (apk exit 2, nothing installed): installs set up before the cache handling existed had
     * no /var/cache/apk behind the /etc/apk/cache symlink, and the tar extractor created every
     * directory with the app process umask (0700) instead of the tar mode, so any apk helper that
     * is not the exact owner uid could not write the index cache or the db lock. Everything here is
     * inside the app's private filesDir (0700 parent), so 0777 inside exposes nothing to other apps.
     * Called from refresh() and before every apk command; [staleLock] only at setup/reconcile time,
     * never while an apk job could be running.
     */
    fun prepareApk(staleLock: Boolean = false) {
        runCatching {
            fun dir(rel: String): File {
                val f = File(rootfs, rel); f.mkdirs()
                f.setReadable(true, false); f.setWritable(true, false); f.setExecutable(true, false)
                return f
            }
            listOf("", "etc", "etc/apk", "etc/apk/keys", "etc/ssl", "etc/ssl/certs", "var", "var/cache",
                "var/cache/apk", "var/tmp", "lib", "lib/apk", "lib/apk/db", "tmp", "root",
                "usr", "usr/local", "usr/local/bin").forEach { dir(it) }
            // /etc/apk/cache must be the symlink to /var/cache/apk (or a real writable dir). A dangling
            // or wrong symlink, or a regular file left by a partial setup, makes apk fail to open its
            // index cache with "Permission denied" even though the network fetch itself worked.
            val cacheLink = File(rootfs, "etc/apk/cache")
            val linkTarget = runCatching { java.nio.file.Files.readSymbolicLink(cacheLink.toPath()).toString() }.getOrNull()
            when {
                linkTarget != null && linkTarget != "/var/cache/apk" -> {
                    cacheLink.delete()
                    runCatching { java.nio.file.Files.createSymbolicLink(cacheLink.toPath(), java.nio.file.Paths.get("/var/cache/apk")) }
                }
                linkTarget == null && cacheLink.exists() && !cacheLink.isDirectory -> {
                    cacheLink.delete()
                    runCatching { java.nio.file.Files.createSymbolicLink(cacheLink.toPath(), java.nio.file.Paths.get("/var/cache/apk")) }
                }
                linkTarget == null && !cacheLink.exists() ->
                    runCatching { java.nio.file.Files.createSymbolicLink(cacheLink.toPath(), java.nio.file.Paths.get("/var/cache/apk")) }
                cacheLink.isDirectory -> dir("etc/apk/cache")
            }
            if (staleLock) runCatching { File(rootfs, "lib/apk/db/lock").delete() }
            // Files the pure-Go resolver (GODEBUG=netdns=go, see env) and static-glibc binaries read.
            // Only created when missing/empty, so a user's own edit is never clobbered.
            val resolv = File(rootfs, "etc/resolv.conf")
            if (!resolv.exists() || resolv.length() == 0L) resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            val hosts = File(rootfs, "etc/hosts")
            if (!hosts.exists() || hosts.length() == 0L)
                hosts.writeText("127.0.0.1 localhost\n::1 localhost ip6-localhost\n")
            // agy's "musl" build is a static glibc binary; without nsswitch.conf its NSS lookups have
            // no config to follow on a musl-only system. musl itself ignores this file.
            val nsswitch = File(rootfs, "etc/nsswitch.conf")
            if (!nsswitch.exists())
                nsswitch.writeText("passwd: files\ngroup: files\nshadow: files\nhosts: files dns\n")
        }
    }

    // 2.8: real job state. A job file is written when setup starts and removed when it ends; if the app was killed
    // mid-setup, the next start finds it and removes the partial download and staging folder.
    @Volatile var cancelled = false
    private val jobFile get() = File(base, "job.json")
    fun cancel() { if (busy) { cancelled = true; step = "Cancelling…" } }
    // Partial downloads (.part, .segN) are kept so the next setup resumes them.
    private fun cleanPartial() { base.listFiles()?.forEach { if (it.name == "staging") it.deleteRecursively() } }
    fun reconcile() {
        refresh()
        if (jobFile.exists() && !busy) { cleanPartial(); jobFile.delete(); step = "The last setup was interrupted. Its partial files were removed; tap Set up Linux to start again."; Diag.log("linux: reconciled interrupted setup") }
        LinuxTools.reconcile()
    }
    fun mb(b: Long) = "%.1f".format(b / 1048576.0)
    val abi: String get() = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" } ?: Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
    private val alpineArch get() = if (abi == "armeabi-v7a") "armv7" else "aarch64"
    val version: String get() = runCatching { marker.readText().trim() }.getOrDefault("")
    /** Alpine release actually on disk (apk upgrade moves it past the setup-time marker). */
    val releaseVersion: String get() = runCatching { File(rootfs, "etc/alpine-release").readText().trim() }.getOrDefault("").ifBlank { version }
    /**
     * apk repositories always point at Alpine's latest-stable branch. The minirootfs pins the release
     * that was current at setup time (v3.20, say), so months later `apk add` silently installed that old
     * release's Python/Node and the tool itself then reported an update. latest-stable is Alpine's own
     * symlink to the newest stable release, so Install/Update always get today's latest stable versions.
     * Called before every apk update, which also migrates installs set up before this existed.
     */
    fun ensureLatestRepos() {
        runCatching {
            val want = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/main\nhttps://dl-cdn.alpinelinux.org/alpine/latest-stable/community\n"
            val f = File(rootfs, "etc/apk/repositories")
            if (runCatching { f.readText() }.getOrDefault("") != want) { f.parentFile?.mkdirs(); f.writeText(want) }
        }
    }
    fun prootOk() = proot.exists() && loader.exists()

    private fun say(s: String) { log.add(s); if (log.size > 600) log.removeRange(0, 100) }

    fun get(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 20000; readTimeout = 60000; instanceFollowRedirects = true }

    private val mirrors = listOf("https://dl-cdn.alpinelinux.org/alpine", "https://mirror.leaseweb.com/alpine", "https://mirrors.edge.kernel.org/alpine", "https://ftp.halifax.rwth-aachen.de/alpine", "https://alpine.ethz.ch/alpine")
    /** Mirrors ordered by response time (fastest first); unreachable ones are dropped. */
    private fun rankedMirrors(): List<String> {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(mirrors.size)
        val res = mirrors.map { m -> m to pool.submit<Long> { val t = System.nanoTime(); runCatching { val c = get("$m/latest-stable/releases/$alpineArch/"); val ok = c.responseCode in 200..299; c.inputStream.use { it.read(ByteArray(2048)) }; c.disconnect(); if (ok) (System.nanoTime() - t) / 1_000_000 else Long.MAX_VALUE }.getOrDefault(Long.MAX_VALUE) } }
            .map { it.first to runCatching { it.second.get(5, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(Long.MAX_VALUE) }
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
    fun download(urls: List<String>, dest: File, onProgress: (Long, Long) -> Unit) {
        var lastErr: Exception? = null
        for (u in urls) {
            try {
                // Probe with a 1-byte Range GET: works on servers that reject HEAD, and a 206 answer proves Range support.
                val head = get(u).apply { setRequestProperty("Range", "bytes=0-0") }
                val hc = head.responseCode
                if (hc !in 200..299) { head.disconnect(); error("HTTP " + hc) }
                val ranges = hc == 206
                val total = if (ranges) head.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L else head.contentLengthLong
                head.disconnect()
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
                        if (parts > 1 && code != 206) error("Server did not return the requested byte range")   // a 200 would write the whole file into this part
                        if (code == 200 && have > 0) { have = 0; seg.delete(); done.set(0) }   // server ignored Range: start over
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
        val html = get("$mirror/latest-stable/releases/$alpineArch/").inputStream.bufferedReader().readText()
        val re = Regex("alpine-minirootfs-(\\d+)\\.(\\d+)\\.(\\d+)-$alpineArch\\.tar\\.gz")
        return re.findAll(html).map { it.value }.distinct().maxByOrNull { n ->
            val g = re.find(n)!!.groupValues; g[1].toInt() * 1_000_000 + g[2].toInt() * 1000 + g[3].toInt() } ?: error("No Alpine minirootfs found")
    }

    suspend fun setup(): Boolean = withContext(Dispatchers.IO) {
        if (busy) return@withContext false
        busy = true; cancelled = false; progress = 0f; log.clear()
        base.mkdirs(); jobFile.writeText(org.json.JSONObject().put("job", "setup").put("started", System.currentTimeMillis()).toString())
        val ok = runCatching {
            if (!prootOk()) error("PRoot is missing for this CPU (" + abi + ").")
            step = "Finding the latest Alpine Linux…"
            step = "Finding the fastest Alpine mirror…"
            val ranked = rankedMirrors()
            val name = latestName(ranked.first())
            say("Latest: " + name)
            val want = ranked.firstNotNullOfOrNull { m -> runCatching { get("$m/latest-stable/releases/$alpineArch/$name.sha256").inputStream.bufferedReader().readText().trim().substringBefore(' ').lowercase() }.getOrNull() } ?: error("Could not get the checksum from any mirror")
            step = "Downloading " + name + " (about 4 MB)…"
            base.mkdirs()
            val tar = File(base, name)
            val dlStart = System.currentTimeMillis(); var dlBase = -1L
            if (!(tar.exists() && tar.length() > 0)) download(ranked.map { "$it/latest-stable/releases/$alpineArch/$name" }, tar) { d, t ->
                if (t > 0) { if (dlBase < 0) dlBase = d
                    val secs = (System.currentTimeMillis() - dlStart) / 1000.0
                    val speed = if (secs > 1) " · " + mb(((d - dlBase) / secs).toLong()) + " MB/s" else ""
                    progress = 0.5f * d / t; step = "Downloading Alpine… " + (100 * d / t) + "% · " + mb(d) + " of " + mb(t) + " MB" + speed } }
            val md = MessageDigest.getInstance("SHA-256")
            tar.inputStream().use { inp -> val buf = ByteArray(64 * 1024); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (got != want) base.listFiles()?.forEach { if (it.name.startsWith(name)) it.delete() }
            if (got != want) { tar.delete(); error("Checksum mismatch, the download was damaged. Try again.") }
            say("SHA-256 verified: " + got.take(16) + "…")
            step = "Extracting Alpine…"
            val staging = File(base, "staging").apply { deleteRecursively(); mkdirs() }
            // Real extraction progress: compressed bytes consumed / tarball size (the extractor's own
            // entry-count callback cannot know the total, so it used to sit at one value then jump).
            val counting = CountingInputStream(tar.inputStream()); val tarLen = tar.length().coerceAtLeast(1)
            counting.use { extractTarGz(it, staging) { if (cancelled) error("Cancelled"); val f = (counting.count.toFloat() / tarLen).coerceIn(0f, 1f); progress = 0.5f + 0.45f * f; step = "Extracting Alpine… " + (f * 100).toInt() + "%" } }
            tar.delete()
            rootfs.deleteRecursively(); if (!staging.renameTo(rootfs)) error("Could not move the Linux files")
            configure()
            marker.writeText(name.removePrefix("alpine-minirootfs-").removeSuffix("-$alpineArch.tar.gz"))
            refresh(); progress = 1f; step = "Linux is ready (Alpine " + version + ")."
            say("Installed Alpine " + version + ". Checking…")
            val r = exec("cat /etc/alpine-release; uname -m; apk --version", 60)
            r.second.lines().filter { it.isNotBlank() }.forEach { say(it) }
            say(if (r.first == 0) "Linux works." else "Linux did not start (exit " + r.first + ").")
            r.first == 0
        }.getOrElse { cleanPartial(); step = if (cancelled) "Setup cancelled. Partial files were removed." else "Setup failed: " + (it.message ?: it.javaClass.simpleName); say(step); progress = 0f; false }
        jobFile.delete(); cancelled = false; busy = false; ok
    }

    fun remove() { base.deleteRecursively(); refresh(); step = ""; log.clear() }

    private fun configure() {
        ensureLatestRepos()
        // Writable apk cache/db/tmp/root dirs, the /etc/apk/cache symlink, resolv.conf, hosts and
        // nsswitch.conf — same preparation refresh() re-applies to installs from older builds.
        prepareApk(staleLock = true)
        File(rootfs, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(rootfs, "etc/profile.d").mkdirs()
        // GEMINI_FORCE_FILE_STORAGE: there is no Secret Service keyring in this Alpine, so agy must keep its
        // sign-in in a file under ~/.gemini. AGY auto-update is off: it would pull ~100 MB in the background
        // on mobile data; updates go through the Install/Update button in Developer tools instead.
        // GODEBUG=netdns=go: see env() — agy's static-glibc DNS path segfaults on musl-only Alpine.
        File(rootfs, "etc/profile.d/kairo.sh").writeText("export PS1='kairo-linux:\\w\\$ '\nexport HOME=/root\nexport USER=root\nexport PATH=\"/root/.local/bin:\$PATH\"\nexport GODEBUG=netdns=go\nexport GEMINI_FORCE_FILE_STORAGE=true\nexport AGY_CLI_DISABLE_AUTO_UPDATE=true\n")
        // Projects live in the app's home folder, shared at /projects
        File(S.app.filesDir, "home").mkdirs()
    }

    /** Minimal tar.gz extractor: files, folders and symlinks (what Alpine minirootfs contains), with path-escape protection. */
    fun extractTarGz(input: InputStream, dest: File, onProgress: (Float) -> Unit = {}) {
        val gz = GZIPInputStream(input, 64 * 1024)
        val hdr = ByteArray(512); val root = dest.canonicalFile
        var entries = 0
        fun str(off: Int, len: Int): String { var e = off; while (e < off + len && hdr[e].toInt() != 0) e++; return String(hdr, off, e - off, Charsets.UTF_8) }
        fun oct(off: Int, len: Int): Long { val s = str(off, len).trim(); return if (s.isEmpty()) 0 else s.toLong(8) }
        var longName: String? = null
        while (true) {
            var n = 0; while (n < 512) { val k = gz.read(hdr, n, 512 - n); if (k < 0) break; n += k }
            if (n < 512 || hdr.all { it.toInt() == 0 }) break
            val size = oct(124, 12)
            val type = hdr[156].toInt().toChar()
            if (type == 'L') { val b = ByteArray(((size + 511) / 512 * 512).toInt()); readFully(gz, b); longName = String(b, 0, size.toInt(), Charsets.UTF_8).trimEnd('\u0000'); continue }
            if (type == 'x' || type == 'g') { val b = ByteArray(((size + 511) / 512 * 512).toInt()); readFully(gz, b); continue }
            var name = longName ?: str(0, 100); longName = null
            val prefix = str(345, 155); if (prefix.isNotEmpty()) name = "$prefix/$name"
            val mode = oct(100, 8).toInt()
            val link = str(157, 100)
            val rel = name.removePrefix("./").trimStart('/')
            if (rel.isNotEmpty() && !rel.split('/').contains("..")) {
                val f = File(root, rel)
                when (type) {
                    // Apply a sane mode instead of inheriting the app umask (0700): apk's cache/db
                    // dirs and /tmp must be writable inside the guest, not only by the exact owner.
                    '5' -> { f.mkdirs(); f.setReadable(true, false); f.setWritable(true, true); f.setExecutable(true, false) }
                    '2' -> { f.parentFile?.mkdirs(); f.delete(); runCatching { Os.symlink(link, f.path) } }
                    '0', '\u0000', '7' -> {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { o -> var left = size; val buf = ByteArray(64 * 1024)
                            while (left > 0) { val k = gz.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (k < 0) break; o.write(buf, 0, k); left -= k } }
                        f.setReadable(true, false); f.setWritable(true, true)
                        if (mode and 0b001_001_001 != 0) f.setExecutable(true, false)
                        val pad = (512 - size % 512) % 512; skipFully(gz, pad)
                        entries++; if (entries % 20 == 0) onProgress(0.5f)
                        continue
                    }
                    else -> {}
                }
            }
            skipFully(gz, (size + 511) / 512 * 512)
            entries++
        }
        onProgress(1f)
    }
    private fun readFully(i: InputStream, b: ByteArray) { var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k } }
    private fun skipFully(i: InputStream, n: Long) { var left = n; while (left > 0) { val k = i.skip(left); if (k <= 0) { if (i.read() < 0) break; left-- } else left -= k } }

    /**
     * Command line that runs [cmd] with /bin/sh inside Alpine through PRoot.
     * The flag/bind set mirrors proot-distro's known-good Android recipe; the previous minimal set
     * (--kill-on-exit -0, /dev /proc /sys only) is what agy 1.5.30 segfaulted under after printing
     * its sign-in URL:
     *  - --link2symlink: Android SELinux forbids hard links for app uids ("only safe to disable on
     *    permissive devices" — proot-distro). apk package installs and Go tooling create hard links;
     *    without emulation they fail or corrupt state. The shipped Termux PRoot build supports it.
     *  - --sysvipc / -L: proot-distro defaults (SysV IPC emulation, lstat symlink-size fix).
     *  - /dev/urandom:/dev/random, /dev/fd, /dev/std{in,out,err}: Android's /dev has none of the
     *    fd symlinks a normal Linux guest expects; Go's os/exec and agy's helper processes open them.
     *  - /dev/shm bound to a writable app dir: Android has no /dev/shm; POSIX shm_open (GRTE/TCMalloc
     *    in agy, Node) otherwise fails. Bound after /dev so it overlays the host /dev.
     * -0 (fake root) stays: apk and agy both expect uid 0, and PRoot fakes setuid/chown for it.
     */
    fun shellArgs(cmd: String?): List<String> {
        val shm = File(base, "shm").apply { mkdirs(); setReadable(true, false); setWritable(true, false); setExecutable(true, false) }
        val a = arrayListOf(proot.path, "--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0", "-r", rootfs.path,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "/dev/urandom:/dev/random", "-b", "/proc/self/fd:/dev/fd",
            "-b", "/proc/self/fd/0:/dev/stdin", "-b", "/proc/self/fd/1:/dev/stdout", "-b", "/proc/self/fd/2:/dev/stderr",
            "-b", shm.absolutePath + ":/dev/shm",
            "-b", File(S.app.filesDir, "projects").apply { mkdirs() }.absolutePath + ":/projects", "-b", File(S.app.filesDir, "home").apply { mkdirs() }.absolutePath + ":/root/home", "-w", "/root", "/bin/sh")
        if (cmd != null) { a.add("-c"); a.add(cmd) } else { a.add("-l") }
        return a
    }
    fun env(pb: ProcessBuilder) {
        val e = pb.environment()
        e["PROOT_LOADER"] = loader.path; e["PROOT_LOADER_32"] = loader32.path
        e["PROOT_TMP_DIR"] = tmp.absolutePath; e["PROOT_NO_SECCOMP"] = "1"
        e["HOME"] = "/root"; e["USER"] = "root"; e["LOGNAME"] = "root"
        e["TERM"] = "xterm-256color"; e["PATH"] = "/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        e["TMPDIR"] = "/tmp"; e["LANG"] = "C.UTF-8"
        // Host loader vars must never leak into the guest: a bionic LD_PRELOAD/LD_LIBRARY_PATH makes
        // musl programs (and agy's helpers) try to load Android libraries and crash in the loader.
        e.remove("LD_PRELOAD"); e.remove("LD_LIBRARY_PATH"); e.remove("LD_AUDIT")
        // THE agy segfault fix. Google's linux_arm64_musl agy is not musl-linked: it is a static
        // glibc/GRTE Go binary. Its default cgo DNS resolver calls glibc getaddrinfo, which in a
        // static binary dlopens NSS modules (libnss_dns.so.2 …) at runtime — none exist on
        // musl-only Alpine, and that path segfaults (Go runtime SIGSEGV) the first time agy resolves
        // a Google host, i.e. right after `agy login --no-browser` prints the sign-in URL and starts
        // polling. netdns=go pins Go's pure resolver, which reads /etc/resolv.conf + /etc/hosts
        // (prepareApk keeps both present) and never touches NSS. Harmless for other Go tools here
        // (cloudflared) and ignored by non-Go programs. Do not add asynctimerchan etc.: unknown or
        // removed GODEBUG settings only add warnings/fatals on new Go versions.
        val godebug = e["GODEBUG"].orEmpty()
        e["GODEBUG"] = when {
            godebug.contains("netdns=") -> godebug
            godebug.isBlank() -> "netdns=go"
            else -> "$godebug,netdns=go"
        }
        e["GEMINI_FORCE_FILE_STORAGE"] = "true"; e["AGY_CLI_DISABLE_AUTO_UPDATE"] = "true"
        if (File(rootfs, "etc/ssl/certs/ca-certificates.crt").exists()) {
            e["SSL_CERT_FILE"] = "/etc/ssl/certs/ca-certificates.crt"; e["SSL_CERT_DIR"] = "/etc/ssl/certs"
        }
    }
    fun process(cmd: String?): Process { val pb = ProcessBuilder(shellArgs(cmd)).redirectErrorStream(cmd != null); env(pb); return pb.start() }

    /**
     * One apk at a time, app-wide. Root cause of "Failed to open apk database: Resource
     * temporarily unavailable / Unable to lock database": the agent's linux_shell, the live-link
     * cloudflared install and Developer tools could all run apk at once, and apk's database
     * flock (EAGAIN) failed every run but the first. Every mutating apk command that goes
     * through exec() — agent shell included — now waits its turn here instead of failing.
     */
    private val apkMutex = java.util.concurrent.locks.ReentrantLock()
    private val apkCmdRe = Regex("""(^|[\s;&|()])apk\s+(add|update|upgrade|del|fix)\b""")
    private fun apkLockError(out: String): Boolean {
        val low = out.lowercase()
        return "unable to lock database" in low || "failed to open apk database" in low ||
            ("resource temporarily unavailable" in low && "apk" in low)
    }
    /** True while an apk process really runs in the guest (e.g. started from the Terminal, which
     *  bypasses exec). Only then is the lock file live; otherwise it is stale and safe to clear. */
    private fun apkRunning(): Boolean = execLocked("pgrep -x apk >/dev/null 2>&1", 20).first == 0

    /** Runs a command inside Linux, returns exit code and combined output. */
    fun exec(cmd: String, timeoutSec: Long = 900, track: ((Process?) -> Unit)? = null, onLine: ((String) -> Unit)? = null): Pair<Int, String> {
        if (!apkCmdRe.containsMatchIn(cmd)) return execLocked(cmd, timeoutSec, track, onLine)
        // Wait for any other apk run (agent shell / live link / Developer tools) instead of
        // colliding with its database lock. Bounded so a hung install cannot block forever.
        val waitEnd = System.currentTimeMillis() + minOf(timeoutSec, 900L) * 1000
        var announced = false
        while (!apkMutex.tryLock(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            if (cancelled) return 1 to "Cancelled while waiting for another package install to finish."
            if (!announced) { announced = true; onLine?.invoke("Waiting for another package install to finish…") }
            if (System.currentTimeMillis() > waitEnd)
                return 1 to "Another package install is still running in Axion Linux. Wait for it to finish, then try again."
        }
        try {
            for (attempt in 0..3) {
                val r = execLocked(cmd, timeoutSec, track, onLine)
                // An apk started outside exec (Terminal) can still hold the lock: wait, clear a
                // stale lock file only when no apk process is alive, and retry. Callers already
                // pass --no-cache, so no cache dir is involved in the retry either.
                if (r.first == 0 || !apkLockError(r.second) || attempt == 3 || cancelled) return r
                onLine?.invoke("Package database is busy — waiting, then retrying (" + (attempt + 1) + " of 3)…")
                val sleepEnd = System.currentTimeMillis() + 4000L * (attempt + 1)
                while (System.currentTimeMillis() < sleepEnd && !cancelled) Thread.sleep(250)
                if (!apkRunning()) prepareApk(staleLock = true)
            }
            return 1 to "Package install did not finish. Try again in a moment."
        } finally { apkMutex.unlock() }
    }

    private fun execLocked(cmd: String, timeoutSec: Long = 900, track: ((Process?) -> Unit)? = null, onLine: ((String) -> Unit)? = null): Pair<Int, String> {
        if (!installed) refresh()
        if (!installed) return -1 to "Linux is not set up yet. Open Settings, Developer tools and tap Set up Linux."
        val p = try { process(cmd) } catch (e: Throwable) { return -1 to ("Could not start PRoot (" + proot.path + "): " + (e.message ?: e.javaClass.simpleName)) }
        val sb = StringBuilder(); track?.invoke(p)
        val reader = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { l -> synchronized(sb) { sb.append(l).append('\n') }; onLine?.invoke(l) } } }.apply { isDaemon = true; start() }
        val end = System.currentTimeMillis() + timeoutSec * 1000
        while (p.isAlive && System.currentTimeMillis() < end) Thread.sleep(100)
        if (p.isAlive) { p.destroyForcibly(); reader.join(1000); return -2 to (sb.toString() + "\nTimed out after " + timeoutSec + " s") }
        reader.join(2000); track?.invoke(null)
        return p.exitValue() to sb.toString()
    }
}

/** Developer tools that live inside Axion's Linux.
 *  [slug] is the LogoTile brand slug ("" = clean icon tile), [bin] the real command(s) that must exist.
 *  Check commands never pipe into head: a pipe returns head's exit code 0 even when the tool is missing,
 *  which used to show a fake "Installed · /bin/sh: curl: not found". */
class LinuxTool(val id: String, val name: String, val pkgs: String, val check: String, val test: String?,
                val optional: Boolean = false, val slug: String = "", val bin: String = "",
                val desc: String = "", val group: String = "", val custom: Boolean = false)   // custom = not an apk package (Sculta: GitHub release binary)

/** Compares dotted versions ("22.14.0-r0" vs "24.4.1-r0", "0.4.6" vs "0.4.7", agy versions) chunk by chunk. */
fun compareVersions(a: String, b: String): Int {
    fun chunks(v: String) = Regex("\\d+|\\D+").findAll(v.trim().trimStart('v', 'V')).map { it.value }.toList()
    val x = chunks(a); val y = chunks(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val u = x.getOrElse(i) { "0" }; val w = y.getOrElse(i) { "0" }
        if (u == w) continue
        val un = u.toLongOrNull(); val wn = w.toLongOrNull()
        return if (un != null && wn != null) un.compareTo(wn) else u.compareTo(w)
    }
    return 0
}
val linuxTools = listOf(
    LinuxTool("node", "Node.js + npm", "nodejs npm", "node --version", "node -v && npm -v",
        slug = "nodedotjs", bin = "node npm", desc = "JavaScript runtime and package manager", group = "Languages & runtimes"),
    LinuxTool("python", "Python 3 + pip", "python3 py3-pip", "python3 --version", "python3 -c 'import sys, pip; print(sys.version.split()[0], \"pip ok\")'",
        slug = "python", bin = "python3 pip3", desc = "Python 3 with the pip package manager", group = "Languages & runtimes"),
    LinuxTool("java", "Java 17 (OpenJDK)", "openjdk17", "java -version", "java -version", optional = true,
        slug = "openjdk", bin = "java", desc = "Java 17 runtime and compiler", group = "Languages & runtimes"),
    LinuxTool("git", "Git", "git", "git --version", "git --version",
        slug = "git", bin = "git", desc = "Version control", group = "Source & network"),
    LinuxTool("ssh", "OpenSSH", "openssh", "ssh -V", "ssh -V",
        bin = "ssh", desc = "Secure shell client", group = "Source & network"),
    LinuxTool("curl", "curl", "curl", "curl --version", "curl --version",
        bin = "curl", desc = "Download files and call APIs", group = "Source & network"),
    LinuxTool("cloudflared", "cloudflared (live links)", "cloudflared", "cloudflared --version", "cloudflared --version",
        slug = "cloudflare", bin = "cloudflared", desc = "Public live links for previews", group = "Source & network"),
    LinuxTool("build", "Build tools (build-base)", "build-base", "gcc --version",
        "echo 'int main(){return 0;}' > /tmp/k.c && gcc /tmp/k.c -o /tmp/k && /tmp/k && gcc --version",
        slug = "cplusplus", bin = "gcc g++ make", desc = "C and C++ compiler with make", group = "Build & shell"),
    LinuxTool("bash", "Bash", "bash", "bash --version", "bash -c 'echo bash ok'",
        bin = "bash", desc = "Bash shell", group = "Build & shell"),
    // Sculta is not in Alpine's repositories: the official static musl binary (forma) comes from the
    // latest GitHub release of wrong-nebula/sculta. See object Sculta below. GPL-3.0.
    LinuxTool("sculta", "Sculta (fast 3D render)", "", "forma --version",
        "printf 'cube = box(1, 1, 1)\\n' > /tmp/kairo-sculta.forma && forma eval --strict --out /tmp/kairo-sculta.glb --render /tmp/kairo-sculta.png /tmp/kairo-sculta.forma && ls -l /tmp/kairo-sculta.glb /tmp/kairo-sculta.png",
        slug = "sculta", bin = "forma", custom = true,
        desc = "Fast 3D modelling and render for the agent (forma) · about 1.3 MB · GPL-3.0", group = "3D & render"),
)

object LinuxTools {
    val state = mutableStateMapOf<String, String>()   // id -> "Not installed" | "Installing…" | installed version, e.g. "v24.4.1"
    val available = mutableStateMapOf<String, String>() // id -> latest version found by Check for updates, e.g. "v24.4.1"
    val hasUpdate = mutableStateMapOf<String, Boolean>() // id -> installed version is older than [available]
    val test = mutableStateMapOf<String, String>()
    val progress = mutableStateMapOf<String, Float>() // id -> 0..1 while installing/updating (absent = idle)
    val step = mutableStateMapOf<String, String>()    // id -> plain-words step, e.g. "Installing curl · package 3 of 12"
    val error = mutableStateMapOf<String, String>()   // id -> plain-words failure (never raw shell output)
    var busy by mutableStateOf(false)
    val log = mutableStateListOf<String>()
    var updates by mutableStateOf<String?>(null)

    fun say(s: String) { log.add(s); if (log.size > 800) log.removeRange(0, 200) }
    @Volatile private var job: Process? = null
    @Volatile var cancelled = false
    private val jobFile get() = File(Linux.base, "tools-job.json")
    private fun begin(what: String) { cancelled = false; runCatching { jobFile.writeText(org.json.JSONObject().put("job", what).put("started", System.currentTimeMillis()).toString()) } }
    private fun end() { job = null; jobFile.delete(); busy = false }
    /** Stops the running apk job: kills the process tree and clears apk's lock so the next run works. */
    fun cancel() { if (!busy) return; cancelled = true; Linux.cancelled = true; say("Cancelling…"); step.keys.toList().forEach { step[it] = "Cancelling…" }; job?.destroyForcibly() }

    /** First output line worth showing a user, or null when it is a shell error (missing tool, bad path…). */
    private fun cleanLine(out: String): String? {
        val l = out.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val low = l.lowercase()
        if ("not found" in low || "no such file" in low || "permission denied" in low ||
            low.startsWith("/bin/sh") || low.startsWith("sh:") || low.startsWith("error")) return null
        return l.take(60)
    }
    private val verRe = Regex("""(\d+\.\d+(?:\.\d+){0,3}(?:p\d+)?)""")
    /** Just the version number from a tool's version output, so every row shows it cleanly:
     *  "v24.4.1" (node), "Python 3.13.5" -> "v3.13.5", "OpenSSH_10.0p1, ..." -> "v10.0p1",
     *  "gcc (Alpine 14.2.0) 14.2.0" -> "v14.2.0", "forma 0.4.6" -> "v0.4.6". */
    fun versionOf(out: String): String? {
        val l = cleanLine(out) ?: return null
        return verRe.find(l)?.value?.let { "v" + it } ?: l
    }
    /** apk package version as a clean display version: "24.4.1-r0" -> "v24.4.1", "10.0_p1-r0" -> "v10.0p1". */
    fun apkVersionOf(pkgVersion: String) = "v" + pkgVersion.replace(Regex("-r\\d+$"), "").replace("_p", "p")
    /** Plain-words reason for an apk failure; the raw output stays in the log. */
    private fun friendlyError(out: String): String {
        val low = out.lowercase()
        return when {
            "unable to lock database" in low || "resource temporarily unavailable" in low ->
                "Another package install was still running. Wait a moment and tap Install again."
            "permission denied" in low -> "Axion Linux could not write its package files. Tap Install again — the folders are repaired automatically before each install."
            "no space" in low -> "Not enough free space on the phone. Free some space and try again."
            "unable to select packages" in low || "no such package" in low -> "This package is not available for Axion Linux."
            "temporary error" in low || "could not resolve" in low || "connection" in low || "timed out" in low || "fetch" in low ->
                "Download failed. Check your internet connection and try again."
            else -> "Install failed. The log below has the details."
        }
    }
    private val apkStepRe = Regex("""^\((\d+)/(\d+)\)\s+(\w+)\s+(\S+)""")
    /** Logs one apk line and turns it into per-tool progress + a plain-words step.
     *  apk prints "(3/12) Installing curl (8.11.0-r0)" — that count is the real percent. */
    private fun apkLine(tools: List<LinuxTool>, line: String, fetchLabel: String) {
        say(line)
        val l = line.trim(); val m = apkStepRe.find(l)
        when {
            m != null -> {
                val n = m.groupValues[1].toInt(); val total = m.groupValues[2].toInt().coerceAtLeast(1)
                val verb = when (m.groupValues[3]) { "Installing" -> "Installing"; "Upgrading" -> "Updating"; "Purging" -> "Removing"; else -> m.groupValues[3] }
                tools.forEach { progress[it.id] = (0.05f + 0.9f * n / total).coerceIn(0f, 0.98f)
                    step[it.id] = verb + " " + m.groupValues[4] + " · package " + n + " of " + total }
            }
            l.startsWith("Waiting for another package install") || l.startsWith("Package database is busy") ->
                tools.forEach { step[it.id] = l }
            l.startsWith("fetch ") -> tools.forEach { if ((progress[it.id] ?: 0f) < 0.05f) progress[it.id] = 0.03f; step[it.id] = fetchLabel }
            l.startsWith("OK:") -> tools.forEach { progress[it.id] = 0.98f; step[it.id] = "Finishing up…" }
        }
    }
    fun reconcile() { if (jobFile.exists() && !busy) { runCatching { File(Linux.rootfs, "lib/apk/db/lock").delete() }; jobFile.delete(); Diag.log("linux tools: reconciled interrupted job") } }
    private fun after() { if (cancelled) { runCatching { File(Linux.rootfs, "lib/apk/db/lock").delete() }; say("Cancelled. apk keeps packages consistent; anything half-installed is listed as Not installed.") } }
    /** Real status per tool: every [LinuxTool.bin] command must exist, then the version command
     *  must exit 0 with a clean first line. Anything else is honestly "Not installed".
     *  [force] is for the install/update flow itself; a plain refresh never clobbers a running install. */
    suspend fun refreshAll(force: Boolean = false) = withContext(Dispatchers.IO) {
        Linux.refresh(); if (!Linux.installed) return@withContext
        for (t in linuxTools) {
            if (!force && busy && state[t.id] == "Installing…") continue
            val bins = t.bin.split(' ').filter { it.isNotBlank() }
            val present = bins.isNotEmpty() && bins.all { Linux.exec("command -v " + it + " >/dev/null 2>&1", 20).first == 0 }
            if (!present) { state[t.id] = "Not installed"; continue }
            val r = Linux.exec(t.check + " 2>&1", 30)
            val v = if (r.first == 0) versionOf(r.second) else null
            state[t.id] = v ?: "Not installed"
            if (v != null) error.remove(t.id)
        }
    }
    /** Installs or updates [ids] to the latest stable version: apk tools from Alpine latest-stable
     *  (apk add --no-cache --upgrade, so an older installed copy is really replaced and the cache
     *  dir is never on the critical path), custom tools (Sculta) from their latest GitHub release. */
    suspend fun install(ids: List<String>) = withContext(Dispatchers.IO) {
        if (busy) return@withContext; busy = true; begin("install"); Linux.cancelled = false
        val tools = linuxTools.filter { it.id in ids }
        val apkTools = tools.filter { !it.custom }
        val customTools = tools.filter { it.custom }
        tools.forEach { state[it.id] = "Installing…"; error.remove(it.id); test.remove(it.id)
            progress[it.id] = 0f; step[it.id] = "Preparing…" }
        var r = 0 to ""
        if (apkTools.isNotEmpty()) {
            Linux.ensureLatestRepos(); Linux.prepareApk()
            // --no-cache: apk fetches the index itself and never writes APKINDEX/.apk files into
            // /var/cache/apk, so a broken cache symlink or unwritable cache dir can no longer fail
            // the install with "Permission denied" (exit 2). One fetch total, same as update+add.
            say("$ apk add --no-cache --upgrade " + apkTools.joinToString(" ") { it.pkgs })
            apkTools.forEach { step[it.id] = "Downloading latest packages (latest Alpine)…"; progress[it.id] = 0.02f }
            r = Linux.exec("apk add --no-cache --upgrade " + apkTools.joinToString(" ") { it.pkgs } + " 2>&1", 1800, { job = it }) { apkLine(apkTools, it, "Downloading latest packages (latest Alpine)…") }
            if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        }
        val customError = HashMap<String, String>()
        for (t in customTools) {
            if (cancelled) break
            val (ok, err) = Sculta.install { f, what -> progress[t.id] = f; step[t.id] = what }
            if (!ok && err != null) customError[t.id] = err
        }
        after()
        if (!cancelled) tools.forEach { step[it.id] = "Checking it works…"; progress[it.id] = 0.99f }
        refreshAll(force = true)
        if (!cancelled) for (t in tools) {
            val v = Linux.exec((t.test ?: t.check) + " 2>&1", 60)
            val line = if (v.first == 0) cleanLine(v.second) else null
            val ok = line != null && state[t.id] != "Not installed"
            test[t.id] = if (ok) "Pass: " + line else "Fail: did not run after install"
            say((if (ok) "Verified " else "Not working: ") + t.name + (if (line != null) " - " + line else ""))
        }
        // Plain-words outcome on every row that did not end up installed; raw output stays in the log.
        tools.forEach { t ->
            if (state[t.id] == "Not installed") error[t.id] = when {
                cancelled -> "Cancelled — tap Install to try again."
                customError[t.id] != null -> customError[t.id]!!
                r.first != 0 -> friendlyError(r.second)
                else -> "Install did not finish. Tap Install to try again."
            } else hasUpdate.remove(t.id)   // just installed the latest; the row now shows that version
            progress.remove(t.id); step.remove(t.id)
        }
        Linux.cancelled = false; end()
    }
    /** Latest Sculta version from GitHub, recorded on its row. Network-only; safe to call on screen open. */
    suspend fun checkScultaLatest() = withContext(Dispatchers.IO) {
        val rel = runCatching { Sculta.latest() }.getOrNull() ?: return@withContext
        available["sculta"] = "v" + rel.version
        val inst = state["sculta"]?.takeIf { it != "Not installed" && it != "Installing…" }
        hasUpdate["sculta"] = inst != null && compareVersions(inst, rel.version) < 0
    }
    /**
     * Real per-tool update check: apk update against Alpine latest-stable, then for every tool the
     * installed package version vs the version in the repository, so each row can show its latest
     * version and an Update button exactly where a newer one exists. Sculta (GitHub) and
     * Antigravity (Google's manifest) are checked the same way.
     */
    suspend fun checkUpdates() = withContext(Dispatchers.IO) {
        if (busy) return@withContext; busy = true; begin("check"); Linux.cancelled = false; updates = "Checking for updates…"
        refreshAll(force = true)
        Linux.ensureLatestRepos(); Linux.prepareApk()   // apk search below reads the cached index, so this one keeps the cache — dirs/symlink fixed first
        say("$ apk update (Alpine latest-stable)")
        val r = Linux.exec("apk update 2>&1", 300, { job = it }) { say(it) }
        var apkOk = r.first == 0 && !cancelled
        if (apkOk) {
            val apkTools = linuxTools.filter { !it.custom }
            // Version package per tool: build-base is a meta package, so gcc carries the real version.
            fun verPkg(t: LinuxTool) = if (t.id == "build") "gcc" else t.pkgs.substringBefore(' ')
            // One shell pass: KAIRO_PKG <pkg> <installed name-version|-> <repository name-version|->
            val pkgs = apkTools.joinToString(" ") { verPkg(it) }
            val q = Linux.exec("for p in " + pkgs + "; do i=\$(apk info -v \$p 2>/dev/null); a=\$(apk search -e \$p 2>/dev/null | head -n 1); echo \"KAIRO_PKG \$p \${i:--} \${a:--}\"; done", 120, { job = it })
            apkOk = q.first == 0
            for (line in q.second.lines()) {
                val parts = line.trim().split(' ')
                if (parts.size < 4 || parts[0] != "KAIRO_PKG") continue
                val t = apkTools.firstOrNull { verPkg(it) == parts[1] } ?: continue
                val instVer = parts[2].removePrefix(parts[1] + "-").takeIf { parts[2] != "-" }
                val repoVer = parts[3].removePrefix(parts[1] + "-").takeIf { parts[3] != "-" }
                if (repoVer != null) available[t.id] = apkVersionOf(repoVer)
                hasUpdate[t.id] = instVer != null && repoVer != null && compareVersions(instVer, repoVer) < 0
                say(t.name + ": installed " + (instVer?.let { apkVersionOf(it) } ?: "—") + ", latest " + (repoVer?.let { apkVersionOf(it) } ?: "—") +
                    (if (hasUpdate[t.id] == true) " (update available)" else ""))
            }
        }
        if (!cancelled) checkScultaLatest()
        if (!cancelled) Antigravity.checkLatest()
        val count = hasUpdate.values.count { it } + if (Antigravity.updateAvailable) 1 else 0
        updates = when {
            cancelled -> "Check cancelled"
            !apkOk -> "Check failed. Check your internet connection and try again."
            count == 0 -> "Everything is up to date · latest version shown on each tool"
            else -> count.toString() + " update(s) available · tap Update on the tool"
        }
        after(); Linux.cancelled = false; end()
    }
    suspend fun updateAll() = withContext(Dispatchers.IO) {
        if (busy) return@withContext; busy = true; begin("upgrade"); Linux.cancelled = false
        val tools = linuxTools.filter { !it.custom && state[it.id] != null && state[it.id] != "Not installed" }
        val scultaInstalled = state["sculta"] != null && state["sculta"] != "Not installed"
        tools.forEach { error.remove(it.id); progress[it.id] = 0.02f; step[it.id] = "Updating package list (latest Alpine)…" }
        Linux.ensureLatestRepos(); Linux.prepareApk()
        // --no-cache throughout: each command fetches the index itself; nothing depends on the
        // cache dir being writable (the "Permission denied" exit-2 failure).
        say("$ apk add --no-cache --upgrade apk-tools && apk upgrade --no-cache (Alpine latest-stable)")
        // apk-tools itself first, so a release jump is handled by the newest apk.
        var r = Linux.exec("apk add --no-cache --upgrade apk-tools 2>&1", 600, { job = it }) { apkLine(tools, it, "Updating package list (latest Alpine)…") }
        if (r.first == 0 && !cancelled) {
            tools.forEach { step[it.id] = "Downloading updates…"; progress[it.id] = maxOf(progress[it.id] ?: 0f, 0.05f) }
            r = Linux.exec("apk upgrade --no-cache 2>&1", 1800, { job = it }) { apkLine(tools, it, "Downloading updates…") }
        }
        if (r.first != 0 && !cancelled) say("apk exited with code " + r.first)
        // Sculta is only about 1.3 MB, so Update all keeps it current too. Antigravity (about 100 MB)
        // is deliberately not pulled in here; its own Update button shows when Google has a newer build.
        if (scultaInstalled && !cancelled) {
            progress["sculta"] = 0.02f; step["sculta"] = "Checking GitHub for the latest Sculta…"
            Sculta.install { f, what -> progress["sculta"] = f; step["sculta"] = what }
            progress.remove("sculta"); step.remove("sculta")
        }
        after(); refreshAll(force = true)
        if (!cancelled && r.first == 0) { tools.forEach { hasUpdate.remove(it.id) }; if (scultaInstalled) hasUpdate.remove("sculta") }
        updates = when {
            cancelled -> "Update cancelled"
            r.first != 0 -> friendlyError(r.second)
            else -> "Everything is up to date"
        }
        tools.forEach { progress.remove(it.id); step.remove(it.id) }
        Linux.cancelled = false; end()
    }
    suspend fun testTool(t: LinuxTool) = withContext(Dispatchers.IO) {
        val cmd = t.test ?: return@withContext
        test[t.id] = "Testing…"
        val r = Linux.exec(cmd + " 2>&1", 60)
        val line = if (r.first == 0) cleanLine(r.second) else null
        test[t.id] = if (line != null) "Pass: " + line else "Fail: " + t.name + " did not run"
    }
}


/**
 * Sculta (fast 3D render) inside Axion Linux: the official static musl binary from the latest
 * GitHub release of wrong-nebula/sculta, installed as /usr/local/bin/forma (with a sculta symlink).
 * The binary is called forma (it prints "forma x.y.z"); newer releases may rename the archive and
 * binary to sculta, so the asset and the extracted binary are matched by either name and the
 * command the agent uses stays `forma`. GPL-3.0: free to use as a tool.
 * Agent usage: forma eval --strict --out model.glb --render model.png model.forma
 */
object Sculta {
    private const val API = "https://api.github.com/repos/wrong-nebula/sculta/releases/latest"
    class Release(val version: String, val asset: String, val url: String, val sha256: String)

    /** Latest release's linux arm64 musl tarball, from GitHub's API. Blocking; call on IO. Null when unreachable or no such asset. */
    fun latest(): Release? {
        if (Linux.abi != "arm64-v8a") return null
        val c = Linux.get(API).apply {
            setRequestProperty("User-Agent", "Axion")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        if (c.responseCode !in 200..299) { c.disconnect(); return null }
        val json = JSONObject(c.inputStream.bufferedReader().readText()); c.disconnect()
        val version = json.optString("tag_name").trim().trimStart('v', 'V')
        val assets = json.optJSONArray("assets") ?: return null
        val want = Regex("""^(forma|sculta)-linux-(aarch64|arm64)-musl\.tar\.gz$""")
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (!want.matches(name)) continue   // skips the -server and sandbox archives
            val url = a.optString("browser_download_url")
            if (url.isBlank() || version.isBlank()) return null
            return Release(version, name, url, a.optString("digest").removePrefix("sha256:").lowercase())
        }
        return null
    }

    /** Downloads and installs the latest forma. Progress is reported for the tool row. Returns ok to plain-words error. */
    suspend fun install(onProgress: (Float, String) -> Unit): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        Linux.refresh()
        if (!Linux.installed) return@withContext false to "Set up Axion Linux first, then install Sculta."
        if (Linux.abi != "arm64-v8a") return@withContext false to "Sculta is 64-bit only; this phone is " + Linux.abi + ", so it cannot run here."
        runCatching {
            onProgress(0.02f, "Asking GitHub for the latest Sculta release…")
            val rel = latest() ?: error("Could not find the latest Sculta release on GitHub. Check your internet connection and try again.")
            LinuxTools.say("Latest Sculta: v" + rel.version + " (" + rel.asset + ")")
            val tar = File(Linux.base, "sculta.tar.gz")
            onProgress(0.05f, "Downloading Sculta v" + rel.version + " (about 1.3 MB)…")
            val dlStart = System.currentTimeMillis(); var dlBase = -1L
            Linux.download(listOf(rel.url), tar) { d, t ->
                if (t > 0) { if (dlBase < 0) dlBase = d
                    val secs = (System.currentTimeMillis() - dlStart) / 1000.0
                    val speed = if (secs > 1) " · " + Linux.mb(((d - dlBase) / secs).toLong()) + " MB/s" else ""
                    onProgress(0.05f + 0.8f * d / t, "Downloading Sculta v" + rel.version + "… " + (100 * d / t) + "% · " + Linux.mb(d) + " of " + Linux.mb(t) + " MB" + speed) } }
            if (rel.sha256.isNotBlank()) {
                onProgress(0.88f, "Verifying the download (SHA-256)…")
                val md = MessageDigest.getInstance("SHA-256")
                tar.inputStream().use { inp -> val buf = ByteArray(64 * 1024); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
                val got = md.digest().joinToString("") { "%02x".format(it) }
                if (got != rel.sha256) { tar.delete(); error("Checksum mismatch, the download was damaged. Tap Install again; it will download fresh.") }
                LinuxTools.say("SHA-256 verified against GitHub's release digest.")
            }
            onProgress(0.92f, "Installing forma into Axion Linux…")
            val staging = File(Linux.base, "sculta-staging").apply { deleteRecursively(); mkdirs() }
            tar.inputStream().use { Linux.extractTarGz(it, staging) { if (Linux.cancelled) error("Cancelled") } }
            val extracted = staging.walkTopDown().firstOrNull { it.isFile && (it.name == "forma" || it.name == "sculta") }
                ?: error("The downloaded archive did not contain the forma binary.")
            val bin = File(Linux.rootfs, "usr/local/bin/forma")
            bin.parentFile?.mkdirs()
            extracted.inputStream().use { inp -> bin.outputStream().use { inp.copyTo(it, 64 * 1024) } }
            bin.setReadable(true, false); bin.setExecutable(true, false)
            val link = File(Linux.rootfs, "usr/local/bin/sculta")
            runCatching { link.delete(); Os.symlink("forma", link.path) }
            staging.deleteRecursively(); tar.delete()
            onProgress(0.97f, "Checking that forma starts…")
            val r = Linux.exec("forma --version 2>&1", 60)
            r.second.lines().filter { it.isNotBlank() }.take(2).forEach { LinuxTools.say(it) }
            if (r.first != 0) error("forma was installed but did not start (exit " + r.first + "): " + r.second.trim().take(200))
            LinuxTools.say("Sculta v" + rel.version + " installed as forma. Agent usage: forma eval --strict --out model.glb --render model.png model.forma")
            onProgress(1f, "Installed")
            true to null
        }.getOrElse {
            if (Linux.cancelled) false to "Cancelled — tap Install to try again."
            else false to ("Sculta install failed: " + (it.message ?: it.javaClass.simpleName))
        }
    }
}

/** Agent tools that run commands in Axion's Linux. */
object LinuxAgent {
    fun tools(): List<ToolDef> {
        val g = "Linux"
        return listOf(
            ToolDef("linux_shell", "Run a shell command inside Axion's own Linux (Alpine) on the phone, e.g. apk add, git, node, npm, python3, pip, curl. /projects is the app's home folder with the user's projects. Returns the output. For fast 3D models and renders use Sculta when it is installed (check: forma --version): write a .forma script, then run: forma eval --strict --out model.glb --render model.png model.forma — it exports the GLB and renders a PNG with no GPU. If forma is missing, ask the user to install Sculta in Settings, Developer tools.",
                ToolRun.schema("command" to "str:Shell command to run", required = listOf("command")), g, "ask") { a ->
                Linux.refresh()
                if (!Linux.installed) "Axion Linux is not set up yet. Ask the user to open Settings, Developer tools and tap Set up Linux."
                else { val cmd = a.getString("command"); val (c, o) = Linux.exec(cmd, 600) { ToolRun.live(it) }; ProjectMeta.cmd(Projects.last ?: Projects.current, cmd, c, o); "exit " + c + "\n" + o.takeLast(12000) } },
            ToolDef("sculta_render", "Make a REAL 3D model and render with Sculta (forma) inside Axion Linux, then show it in the chat as a rotatable 3D preview card plus a rendered PNG. Use this for EVERY 3D request: objects, products, stands, parts, logos in 3D, scenes. You write the forma script yourself. Forma language: parts are named shapes combined with pipes. Primitives: box(w,d,h), cyl(r,h), cone(r1,r2,h), sphere(r), torus(R,r); place with at=(x,y,z) inside the primitive; material: | mat(\"name\", color=(r,g,b) 0..1, metallic=0..1, roughness=0..1); combine: a | add(b) | cut(c); repeat: fin | radial(4, r=0.0, axis=z). Example rocket: body = cyl(0.5, 2.2) | mat(\"white\", color=(0.92,0.92,0.95), metallic=0.1, roughness=0.4) / nose = cone(0.5, 0.02, 0.9, at=(0,0,1.55)) | mat(\"red\", color=(0.85,0.15,0.15), metallic=0.2, roughness=0.4) / rocket = body | add(nose). The LAST named part is exported (all parts with scene=true). Z is up. If Sculta or Linux is not installed yet, this tool installs it automatically first (about 1.3 MB) — never tell the user to install it manually. After it succeeds, mention the exact /projects paths it returns, each on its own line, so the 3D card and render appear in the chat.",
                ToolRun.schema("project" to "str:Project folder name, e.g. rocket-3d", "name" to "str:Model name without extension, e.g. rocket", "forma_code" to "str:Complete forma script with named parts; last part is the model", "scene" to "bool:true to export all named parts as a scene", required = listOf("project", "name", "forma_code")), "3D", "ask") { a ->
                val proj = ProjectMeta.key(a.getString("project")); val name = a.getString("name").replace(Regex("[^A-Za-z0-9._-]"), "-").removeSuffix(".glb").ifBlank { "model" }
                withContext(Dispatchers.IO) {
                    Linux.refresh()
                    if (!Linux.installed) { ToolRun.live("Setting up Axion Linux…"); if (!Linux.setup()) return@withContext "Could not set up Axion Linux for Sculta. Check internet and try again." }
                    if (Linux.exec("command -v forma", 30).first != 0) {
                        ToolRun.live("Installing Sculta (fast 3D render)…")
                        val (ok, err) = Sculta.install { _, what -> ToolRun.live(what) }
                        if (!ok) return@withContext "Sculta install failed: " + (err ?: "unknown error") + " Try again; if it keeps failing, tell the user the exact error."
                    }
                    val dir = File(Projects.root, proj).apply { mkdirs() }
                    File(dir, name + ".forma").writeText(a.getString("forma_code"))
                    val scene = if (a.optBoolean("scene")) " --scene" else ""
                    val cmd = "cd /projects/" + proj + " && forma eval --strict" + scene + " --out " + name + ".glb --render " + name + ".png " + name + ".forma 2>&1"
                    val (code, out) = Linux.exec(cmd, 300) { ToolRun.live(it) }
                    val glb = File(dir, name + ".glb"); val png = File(dir, name + ".png")
                    if (code != 0 || !glb.isFile || glb.length() == 0L)
                        return@withContext "Sculta eval failed (exit " + code + "). Fix the forma script from this error and call sculta_render again:\n" + out.takeLast(3000)
                    ArtifactAuto.registerProject(proj)
                    ArtifactAuto.registerFile(proj, name + ".glb")
                    if (png.isFile) ArtifactAuto.registerFile(proj, name + ".png")
                    "3D model ready: /projects/" + proj + "/" + name + ".glb (" + (glb.length() / 1024) + " KB)" +
                        (if (png.isFile) ", render: /projects/" + proj + "/" + name + ".png" else "") +
                        ". In your final reply mention BOTH exact paths, each on its own line, so the rotatable 3D preview card and the render image appear in the chat. Tell the user they can drag the 3D card to rotate it and pinch to zoom."
                }
            },
            ToolDef("present_3d", "Show an existing 3D model file (.glb) in the chat as a rotatable, zoomable 3D preview card. Use after sculta_render or when a .glb already exists in a project.",
                ToolRun.schema("project" to "str:Project folder name", "file" to "str:GLB file name, e.g. rocket.glb"), "3D") { a ->
                val proj = ProjectMeta.key(a.getString("project")); val rel = a.getString("file").trimStart('/')
                val f = File(File(Projects.root, proj), rel)
                if (!f.isFile || f.length() == 0L) "No 3D model at /projects/" + proj + "/" + rel + " yet. Create it first with sculta_render."
                else { ArtifactAuto.registerFile(proj, rel)
                    "3D preview ready. In your final reply mention the exact path /projects/" + proj + "/" + rel + " on its own line so the rotatable 3D card appears in the chat." }
            },
        )
    }
}

/** Preview and live link inside Axion Linux: Node projects run their dev server there; cloudflared runs there for public links. */
object LinuxPreview {
    const val DEV_PORT = 8791
    private var dev: Process? = null
    private var tunnel: Process? = null
    var devPort: Int? = null
    var status by mutableStateOf("")

    fun qq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Starts the project's dev server in Linux when it is a Node project. Returns the port, or null to use the built-in static server. */
    fun startDev(project: String): Int? {
        stopDev(); Linux.refresh()
        val dir = File(File(S.app.filesDir, "projects"), project)
        if (!Linux.installed || !File(dir, "package.json").exists()) return null
        if (Linux.exec("command -v node", 20).first != 0) { status = "This project needs Node.js. Install it in Settings, Developer tools."; return null }
        val pkg = runCatching { JSONObject(File(dir, "package.json").readText()) }.getOrNull()
        val scripts = pkg?.optJSONObject("scripts")
        val script = if (scripts?.has("dev") == true) "dev" else if (scripts?.has("start") == true) "start" else null
        val cmd = if (script != null) "npm run " + script + " -- --host 127.0.0.1 --port " + DEV_PORT
            else "npx --yes serve -l " + DEV_PORT + " ."
        val full = "cd /projects/" + qq(project) + " && (test -d node_modules || npm install) && PORT=" + DEV_PORT + " HOST=127.0.0.1 " + cmd
        status = "Starting the dev server in Axion Linux…"
        dev = Linux.process(full)
        Thread { runCatching { dev?.inputStream?.bufferedReader()?.forEachLine { } } }.apply { isDaemon = true; start() }
        for (i in 0 until 90) {
            if (runCatching { java.net.Socket("127.0.0.1", DEV_PORT).close(); true }.getOrDefault(false)) { devPort = DEV_PORT; status = "Dev server running in Axion Linux on port " + DEV_PORT; return DEV_PORT }
            if (dev?.isAlive != true) break
            Thread.sleep(1000)
        }
        status = "The dev server did not start in Axion Linux; showing the static files instead."; stopDev(); return null
    }
    fun stopDev() { runCatching { dev?.destroyForcibly() }; dev = null; devPort = null }

    /** Public link through cloudflared inside Axion Linux, pointing at [port] on the phone. */
    fun startTunnel(port: Int): String {
        Linux.refresh()
        if (!Linux.installed) return "Set up Axion Linux first: Settings, Developer tools, Set up Linux."
        status = "Preparing cloudflared in Axion Linux…"
        if (Linux.exec("command -v cloudflared", 20).first != 0) {
            status = "Installing cloudflared in Axion Linux…"
            Linux.ensureLatestRepos(); Linux.prepareApk()
            // exec() serializes apk app-wide and retries on a busy database lock, so this no
            // longer collides with an agent/Developer-tools install running at the same time.
            val r = Linux.exec("apk add --no-cache --upgrade cloudflared 2>&1", 600)
            if (Linux.exec("command -v cloudflared", 20).first != 0) {
                // Fallback that needs no apk at all: the official static binary, downloaded by
                // the app straight into the rootfs (the old fallback needed apk again for curl,
                // so a locked database broke the fallback too).
                status = "Downloading cloudflared directly…"
                val arch = if (Linux.abi == "armeabi-v7a") "arm" else "arm64"
                val dest = File(Linux.rootfs, "usr/local/bin/cloudflared")
                val tmp = File(Linux.rootfs, "usr/local/bin/cloudflared.part")
                val dl = runCatching {
                    dest.parentFile?.mkdirs()
                    val c = Linux.get("https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-" + arch)
                    if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
                    c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it, 64 * 1024) } }
                    c.disconnect()
                    if (tmp.length() < 1_000_000) error("download too small: " + tmp.length())
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) error("could not move cloudflared into place")
                    dest.setExecutable(true, false); dest.setReadable(true, false)
                }
                if (dl.isFailure) { tmp.delete(); Diag.log("cloudflared direct download failed: " + (dl.exceptionOrNull()?.message ?: "")) }
                else if (Linux.exec("cloudflared --version", 30).first != 0) { dest.delete(); Diag.log("cloudflared binary did not run; removed") }
            }
            if (Linux.exec("command -v cloudflared", 20).first != 0) {
                Diag.log("cloudflared install failed: " + r.second.takeLast(500))
                status = "Could not install cloudflared. Check your internet connection and tap Live link again."
                return status
            }
        }
        runCatching { tunnel?.destroyForcibly() }
        val logf = File(Linux.rootfs, "root/kairo-tunnel.log").apply { delete() }
        tunnel = Linux.process("cloudflared tunnel --no-autoupdate --url http://127.0.0.1:" + port + " > /root/kairo-tunnel.log 2>&1")
        status = "Starting the live link…"
        val re = Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")
        for (i in 0 until 60) {
            val u = runCatching { re.find(logf.readText())?.value }.getOrNull()
            if (u != null) { status = "Live link ready"; return u }
            if (tunnel?.isAlive != true && i > 3) break
            Thread.sleep(1000)
        }
        Diag.log("cloudflared tunnel did not start: " + runCatching { logf.readText().takeLast(500) }.getOrDefault(""))
        status = "The live link did not start. Check your internet connection and tap Live link again."
        return status
    }
}

/** Local (stdio) MCP servers bridged to Streamable HTTP on localhost by supergateway, running inside Axion Linux. */
object LinuxMcp {
    private val procs = HashMap<Int, Process>()
    fun start(cmd: String, port: Int): String {
        Linux.refresh()
        if (!Linux.installed) return "Set up Axion Linux first: Settings, Developer tools, Set up Linux."
        if (Linux.exec("command -v node", 20).first != 0) {
            Linux.ensureLatestRepos(); Linux.prepareApk()
            val r = Linux.exec("apk add --no-cache --upgrade nodejs npm 2>&1", 900)
            if (Linux.exec("command -v node", 20).first != 0) {
                Diag.log("node install failed: " + r.second.takeLast(500))
                return "Could not install Node.js in Axion Linux. Check your internet connection and try again."
            }
        }
        runCatching { procs[port]?.destroyForcibly() }
        val log = File(Linux.rootfs, "root/kairo-mcp-" + port + ".log").apply { delete() }
        val bridge = "npx -y supergateway --stdio " + LinuxPreview.qq(cmd) + " --outputTransport streamableHttp --port " + port
        procs[port] = Linux.process(bridge + " > /root/kairo-mcp-" + port + ".log 2>&1")
        for (i in 0 until 120) {
            if (runCatching { java.net.Socket("127.0.0.1", port).close(); true }.getOrDefault(false)) return "ok"
            if (procs[port]?.isAlive != true && i > 5) break
            Thread.sleep(1000)
        }
        Diag.log("mcp bridge did not start: " + runCatching { log.readText().takeLast(500) }.getOrDefault(""))
        return "The MCP bridge did not start in Axion Linux. Try again in a moment."
    }
}

/** Counts bytes read, for real extraction progress. */
class CountingInputStream(private val inner: InputStream) : InputStream() {
    var count = 0L; private set
    override fun read(): Int { val n = inner.read(); if (n >= 0) count++; return n }
    override fun read(b: ByteArray, off: Int, len: Int): Int { val n = inner.read(b, off, len); if (n > 0) count += n; return n }
    override fun skip(n: Long): Long { val s = inner.skip(n); count += s; return s }
    override fun close() = inner.close()
}

/**
 * Google Antigravity CLI (agy) inside Axion Linux.
 *
 * Why this can work at all: Google's official installer (antigravity.google/cli/install.sh) detects musl
 * and downloads an official `linux_arm64_musl` build, so no Debian/glibc rootfs is needed. That build is
 * in fact a static glibc/GRTE binary (not musl-linked), which is why env() pins GODEBUG=netdns=go: its
 * cgo getaddrinfo dlopens glibc NSS modules that do not exist on Alpine and segfaults at first DNS lookup. The installer script itself cannot run here (it needs bash + curl, which the Alpine
 * minirootfs does not ship), so this does the same steps natively: read Google's official release manifest
 * for linux_arm64_musl, download the tarball from the URL in that manifest, verify its SHA-512 against the
 * manifest, and install the unmodified `antigravity` binary as /usr/local/bin/agy. No patched binary, no
 * Google client impersonation: sign-in is agy's own browser OAuth (`agy login --no-browser` prints a URL,
 * the user signs in in the browser and pastes the code back into the app's sign-in card, never a terminal).
 *
 * Honest limits: the tarball is about 100 MB (about 280 MB unpacked) — that is Google's binary size, it
 * cannot be made small; the download is parallel + resumable so an interruption does not restart it.
 * Antigravity needs an eligible Google account; if Google refuses the account, nothing in Axion can
 * change that, and this code never claims "connected" — sign-in state comes only from `agy login --status`.
 */
object Antigravity {
    private const val MANIFEST = "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/linux_arm64_musl.json"
    private val bin get() = File(Linux.rootfs, "usr/local/bin/agy")
    private val versionFile get() = File(Linux.base, "agy-version")
    var busy by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var step by mutableStateOf("")
    var installedVersion by mutableStateOf("")
    var latestVersion by mutableStateOf("")       // newest version in Google's official manifest, "" until checked
    var updateAvailable by mutableStateOf(false)  // installed is older than [latestVersion]
    var signedIn by mutableStateOf<Boolean?>(null)   // null = not checked / agy could not tell us
    /** True once checkSignIn() has run this process, so auto-probes (picker, first chat) don't repeat
     *  a slow `agy login --status` when agy cannot report state. Manual Check / sign-in always re-runs. */
    @Volatile var signInProbed = false; private set
    // Login session for onboarding: agy's own `agy login --no-browser` runs as a child process; the UI
    // opens [loginUrl] in the browser, the user signs in with Google and pastes the code back, and
    // [submitCode] feeds it to that same process. [loginDone] is set only after checkSignIn() confirms
    // it — a success line from agy, or the code merely being accepted, is never shown as connected.
    // [loginBusy] means an operation is running (starting, sending the code, verifying); while the
    // session simply waits for the code, loginBusy is false and loginUrl is non-blank.
    var loginUrl by mutableStateOf("")
    var loginBusy by mutableStateOf(false)
    var loginStep by mutableStateOf("")
    var loginDone by mutableStateOf(false)
    @Volatile private var loginProc: Process? = null
    @Volatile private var loginGen = 0
    @Volatile private var loginCancelled = false
    @Volatile private var loginSubmitting = false
    @Volatile private var loginFinishingGen = -1
    @Volatile private var loginUrlScore = 0
    @Volatile private var loginLastError = ""
    @Volatile private var loginPromptCount = 0
    private val loginUrlRe = Regex("""https://[^\s<>"')\]]+""")
    private val ansiRe = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007")
    private const val LOGIN_PROMPT_STEP = "Open the Google sign-in link, sign in, then paste the code Google gives you here."
    val log = mutableStateListOf<String>()
    private fun say(s: String) { log.add(s); if (log.size > 400) log.removeRange(0, 100) }
    fun cancel() { if (busy) { Linux.cancelled = true; step = "Cancelling… (the partial download is kept and will resume)" } }
    fun installed(): Boolean { Linux.refresh(); return bin.exists() }
    fun refresh() {
        installedVersion = if (bin.exists()) runCatching { versionFile.readText().trim() }.getOrDefault("") else ""
        updateAvailable = installedVersion.isNotBlank() && latestVersion.isNotBlank() && compareVersions(installedVersion, latestVersion) < 0
    }
    private fun fetchManifest(): JSONObject = JSONObject(Linux.get(MANIFEST).inputStream.bufferedReader().readText())
    /**
     * Asks Google's official manifest for the newest agy and records whether the installed copy is
     * older, so the row can say "Update available x.y" instead of the user finding out from agy
     * itself after installing. Network-only; safe to call when the screen opens.
     */
    suspend fun checkLatest(): Boolean = withContext(Dispatchers.IO) {
        refresh()
        runCatching {
            val v = fetchManifest().optString("version").trim()
            if (v.isBlank()) error("Google's release manifest did not state a version.")
            latestVersion = v; refresh()
            say("Antigravity: installed " + installedVersion.ifBlank { "—" } + ", latest " + v + (if (updateAvailable) " (update available)" else ""))
            true
        }.getOrElse { say("Could not check the latest Antigravity version: " + (it.message ?: it.javaClass.simpleName)); false }
    }

    suspend fun install(): Boolean = withContext(Dispatchers.IO) {
        if (busy || Linux.busy) return@withContext false
        Linux.refresh()
        if (!Linux.installed) { step = "Set up Axion Linux first (about 4 MB), then install Antigravity."; return@withContext false }
        if (Linux.abi != "arm64-v8a") { step = "Antigravity CLI is 64-bit only; this phone is " + Linux.abi + ", so it cannot run here."; return@withContext false }
        busy = true; Linux.cancelled = false; progress = 0f; log.clear()
        val ok = runCatching {
            step = "Asking Google for the latest Antigravity CLI (musl build for Alpine)…"
            val manifest = fetchManifest()
            val version = manifest.optString("version"); val url = manifest.optString("url"); val sha512 = manifest.optString("sha512").lowercase()
            if (url.isBlank() || sha512.isBlank()) error("Google's release manifest did not contain a download URL and checksum.")
            say("Latest Antigravity CLI: " + version.ifBlank { "(version not stated)" })
            val tar = File(Linux.base, "agy-cli.tar.gz")
            // A partial download only resumes if it is the same release; a new version starts fresh.
            val partialFor = File(Linux.base, "agy-partial-version")
            if (runCatching { partialFor.readText().trim() }.getOrDefault("") != version) {
                Linux.base.listFiles()?.forEach { if (it.name.startsWith("agy-cli.tar.gz")) it.delete() }
                partialFor.writeText(version)
            }
            if (!(tar.exists() && tar.length() > 0)) {
                step = "Downloading Antigravity CLI " + version + " from Google (about 100 MB, resumable)…"
                val dlStart = System.currentTimeMillis(); var dlBase = -1L
                Linux.download(listOf(url), tar) { d, t ->
                    if (t > 0) { if (dlBase < 0) dlBase = d
                        val secs = (System.currentTimeMillis() - dlStart) / 1000.0
                        val speed = if (secs > 1) " · " + Linux.mb(((d - dlBase) / secs).toLong()) + " MB/s" else ""
                        progress = 0.85f * d / t; step = "Downloading Antigravity CLI… " + (100 * d / t) + "% · " + Linux.mb(d) + " of " + Linux.mb(t) + " MB" + speed } }
            }
            step = "Verifying Google's SHA-512 checksum…"
            val md = MessageDigest.getInstance("SHA-512")
            tar.inputStream().use { inp -> val buf = ByteArray(64 * 1024); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (got != sha512) { tar.delete(); partialFor.delete(); error("Checksum mismatch, the download was damaged. Tap Install again; it will download fresh.") }
            say("SHA-512 verified against Google's manifest.")
            step = "Installing agy into Axion Linux…"
            val staging = File(Linux.base, "agy-staging").apply { deleteRecursively(); mkdirs() }
            val counting = CountingInputStream(tar.inputStream()); val tarLen = tar.length().coerceAtLeast(1)
            counting.use { Linux.extractTarGz(it, staging) { if (Linux.cancelled) error("Cancelled"); val f = (counting.count.toFloat() / tarLen).coerceIn(0f, 1f); progress = 0.85f + 0.1f * f; step = "Installing agy… " + (f * 100).toInt() + "%" } }
            val extracted = File(staging, "antigravity").takeIf { it.exists() }
                ?: staging.walkTopDown().firstOrNull { it.isFile && it.name == "antigravity" }
                ?: error("The downloaded archive did not contain the antigravity binary.")
            bin.parentFile?.mkdirs()
            extracted.inputStream().use { inp -> bin.outputStream().use { inp.copyTo(it, 64 * 1024) } }
            bin.setReadable(true, false); bin.setExecutable(true, false)
            staging.deleteRecursively(); tar.delete(); partialFor.delete()
            versionFile.writeText(version); latestVersion = version; refresh(); signedIn = null; signInProbed = false; loginDone = false
            step = "Checking that agy starts…"; progress = 0.97f
            val r = Linux.exec("agy --version 2>&1", 90)
            r.second.lines().filter { it.isNotBlank() }.take(3).forEach { say(it) }
            if (r.first != 0) error("agy was installed but did not start (exit " + r.first + "): " + r.second.trim().take(200))
            progress = 1f
            step = "Antigravity CLI " + version + " installed. Tap Sign in with Google: Google opens in your browser, then paste the code back here. It needs an eligible Google account."
            say(step)
            true
        }.getOrElse { step = if (Linux.cancelled) "Install cancelled. The partial download is kept; tap Install to resume it." else "Install failed: " + (it.message ?: it.javaClass.simpleName); say(step); progress = 0f; false }
        Linux.cancelled = false; busy = false; ok
    }

    /** Real sign-in state from agy itself. Never guessed: unknown stays unknown. */
    suspend fun checkSignIn() = withContext(Dispatchers.IO) {
        refresh()
        if (!bin.exists()) { signedIn = null; step = "Antigravity CLI is not installed yet."; return@withContext }
        signInProbed = true
        step = "Asking agy whether you are signed in…"
        val r = Linux.exec("agy login --status 2>&1", 25)
        val outLow = r.second.lowercase()
        signedIn = when {
            "not signed in" in outLow || "not logged in" in outLow || "sign in required" in outLow -> false
            "unknown" in outLow || "unrecognized" in outLow -> null
            r.first == 0 -> true
            else -> false
        }
        step = when (signedIn) {
            true -> "Signed in to Antigravity (agy confirmed it)."
            false -> "Not signed in yet. Tap Sign in and paste the code Google gives you. If Google says the account is not eligible, that is Google's decision and Axion cannot bypass it."
            else -> "agy could not report sign-in state on this version. Run: agy models — if it lists models, you are signed in."
        }
        say(step)
        // Signed in + no other provider + no manual pick -> Antigravity becomes the default chat model.
        if (signedIn == true) Llm.maybeDefaultAntigravity()
    }

    /** Plain-words error for a failed `agy -p` run. Never invents a reply: agy's own words are kept. */
    private fun chatError(code: Int, raw: String): String {
        val clean = ansiRe.replace(raw, "").trim()
        val lower = clean.lowercase()
        val said = clean.lines().map { it.trim() }.filter { it.isNotBlank() }.firstOrNull()?.take(160) ?: ""
        // One short line; the caller automatically tries the next model/route.
        return when {
            code == -2 -> "Antigravity took too long to answer."
            "jetski" in lower || "auto-denied" in lower || "permission" in lower ->
                "Antigravity could not run that here."
            "eligib" in lower -> "Google says this account is not eligible for Antigravity."
            "not signed in" in lower || "sign in" in lower || "login" in lower ||
                "unauthorized" in lower || "authentication" in lower ->
                "Antigravity is not signed in."
            "quota" in lower || "rate limit" in lower || "resource_exhausted" in lower ->
                "Antigravity has hit its usage limit for now."
            said.isNotBlank() -> "Antigravity could not answer: " + said
            else -> "Antigravity could not answer (exit " + code + ")."
        }
    }

    /**
     * One real chat reply through `agy -p "<prompt>"` in Axion Linux. No streaming: the caller shows
     * the whole reply when this returns. Axion's tool/agent loop does not run on this route.
     * The prompt travels through a temp file (`agy -p "$(cat …)"`) so quotes, $ and backticks in the
     * conversation can never break or inject into the shell command; stdout/stderr go to temp files
     * so progress/warning lines never pollute the reply. Temp files are always deleted.
     */
    /**
     * Headless agy auto-denies any tool that needs permission (screenshot 2026-12-14:
     * builder bot game, "command permission auto-denied", exit 0, no output). The app
     * itself writes the allow-rules agy asks for, merged into its real settings file
     * (~/.gemini/antigravity-cli/settings.json inside Axion Linux), preserving every
     * other setting. Scope is this phone's Linux sandbox and the /projects workspace;
     * the build prompt additionally forbids touching anything outside the project.
     */
    fun ensureAllowRules() {
        runCatching {
            val dir = File(Linux.rootfs, "root/.gemini/antigravity-cli").apply { mkdirs() }
            val f = File(dir, "settings.json")
            val root = if (f.isFile) runCatching { JSONObject(f.readText()) }.getOrElse {
                runCatching { f.renameTo(File(dir, "settings.json.bak-" + System.currentTimeMillis())) }
                JSONObject()
            } else JSONObject()
            val perms = root.optJSONObject("permissions") ?: JSONObject().also { root.put("permissions", it) }
            val allow = perms.optJSONArray("allow") ?: JSONArray().also { perms.put("allow", it) }
            val have = (0 until allow.length()).map { allow.optString(it) }.toHashSet()
            for (rule in listOf("command(*)", "read_file(*)", "write_file(*)",
                    "read_url(*)", "execute_url(*)", "mcp(*)"))
                if (have.add(rule)) allow.put(rule)
            val tmp = File(dir, "settings.json.tmp")
            tmp.writeText(root.toString(2)); tmp.renameTo(f)
        }.onFailure { Diag.log("agy allow-rules: " + it.message) }
    }

    /** Copies the app's installed skills into the build project (.agents/skills) so
     *  Antigravity itself can load and follow them while building. */
    private fun copySkillsToProject(buildProject: String) {
        runCatching {
            val dest = File(File(S.app.filesDir, "projects/" + buildProject), ".agents/skills")
            Skills.list.filter { it.enabled }.forEach { sk ->
                val src = File(sk.dir, "SKILL.md"); if (!src.isFile) return@forEach
                val d = File(dest, sk.name).apply { mkdirs() }
                val out = File(d, "SKILL.md")
                if (!out.isFile || out.length() != src.length()) src.copyTo(out, overwrite = true)
            }
        }.onFailure { Diag.log("agy skill copy: " + it.message) }
    }

    suspend fun chat(system: String, history: List<Pair<String, Any>>, buildProject: String? = null, onProgress: ((String) -> Unit)? = null): String {
        Linux.refresh(); refresh()
        if (!Linux.installed) error("Axion Linux is not set up yet, so Antigravity cannot run.")
        if (!bin.exists()) error("Antigravity CLI is not installed yet.")
        // No stale signedIn pre-block: the user may have signed in through the
        // Terminal since the last probe. agy itself is the judge; an auth failure
        // below records signedIn=false and the caller falls to the next model.
        val transcript = StringBuilder()
        // Plain chat: only the recent turns travel to agy (its own agent context is
        // already ~10k tokens; sending 24 turns made even "Hi" crawl).
        val histForAgy = if (buildProject == null) history.takeLast(8) else history
        for ((role, content) in histForAgy) {
            val text = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (i in 0 until content.length()) {
                        val part = content.optJSONObject(i) ?: continue
                        when (part.optString("type")) {
                            "text" -> append(part.optString("text"))
                            "image_url", "image" -> {
                                // agy is multimodal: write the image into Axion Linux
                                // and tell it to read that file (real vision route).
                                val url = part.optJSONObject("image_url")?.optString("url").orEmpty()
                                val b64 = url.substringAfter("base64,", "")
                                if (b64.isBlank()) error("can't see images")
                                val dir = File(Linux.rootfs, "tmp").apply { mkdirs() }
                                val img = File(dir, "kairo-img-" + System.nanoTime() + ".jpg")
                                img.writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                                append("\n[Image attached at /tmp/" + img.name +
                                    " — read that image file with your read_file tool and answer about what it actually shows.]\n")
                            }
                        }
                    }
                }
                else -> content.toString()
            }
            if (text.isNotBlank()) transcript.append(if (role == "user") "User: " else "Assistant: ").append(text.trim()).append("\n\n")
        }
        var prompt = buildString {
            if (system.isNotBlank()) append(system.trim()).append("\n\n")
            append("Conversation so far:\n\n").append(transcript)
            append(if (buildProject != null) "Do the build task in /projects/" + buildProject +
                " now, then reply with the summary and created file paths."
                else "Reply to the user's last message directly as a chat reply.")
        }
        // agy receives the prompt as one argument; keep it well under the OS per-argument limit,
        // keeping the system text and the newest part of the conversation.
        if (prompt.length > 55000) prompt = prompt.take(15000) + "\n\n[Earlier conversation trimmed]\n\n" + prompt.takeLast(38000)
        var proc: Process? = null
        val cancelHook = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) proc?.destroyForcibly() }
        try {
            return withContext(Dispatchers.IO) {
                val tmpDir = File(Linux.rootfs, "tmp").apply { mkdirs() }
                val tag = "kairo-agy-" + System.nanoTime()
                val promptFile = File(tmpDir, tag + ".prompt")
                val outFile = File(tmpDir, tag + ".out")
                val errFile = File(tmpDir, tag + ".err")
                try {
                    promptFile.writeText(prompt)
                    ensureAllowRules()
                    if (buildProject != null) copySkillsToProject(buildProject)
                    val cwd = if (buildProject != null)
                        "mkdir -p /projects/" + buildProject + " && cd /projects/" + buildProject + " && " else ""
                    var out = ""; var err = ""; var code = 0
                    // Attempt 1: accept-edits + allow-rules. If headless still
                    // auto-denies a tool (jetski notice / empty output), attempt 2
                    // auto-approves tools for this run only. The user never sees the
                    // technical permission error either way.
                    // One attempt only: accept-edits then a retry burned 75s+75s
                    // of silent Thinking. Build runs in the sandbox project with
                    // allow-rules, so skip-permissions goes first.
                    for (attempt in 0..0) {
                        val flags = if (buildProject != null) "--dangerously-skip-permissions "
                            else "--mode accept-edits "
                        // Watchdog (Mazhar 2026-12-15): agy build sat silent 2m+.
                        // Live progress every 10s (elapsed + real files created);
                        // hard cap 75s build / 60s chat, then the caller falls
                        // back to another provider/model by itself. Never 900s.
                        val startedAt = System.currentTimeMillis()
                        val watcher = Thread {
                            while (!Thread.currentThread().isInterrupted) {
                                try { Thread.sleep(10000) } catch (e: InterruptedException) { break }
                                val secs = (System.currentTimeMillis() - startedAt) / 1000
                                val files = if (buildProject != null) runCatching {
                                    File(appFilesProjects(), buildProject).walkTopDown().maxDepth(3)
                                        .count { it.isFile && it.length() > 0 && !it.path.contains("/.agents/") } }.getOrDefault(0) else 0
                                onProgress?.invoke("Antigravity working… " + secs + "s" +
                                    if (buildProject != null) " · " + files + " file(s) created so far" else "")
                            }
                        }.apply { isDaemon = true; start() }
                        val r = try { Linux.exec(
                            cwd + "agy " + flags + "-p \"\$(cat /tmp/" + tag + ".prompt)\" < /dev/null > /tmp/" + tag + ".out 2> /tmp/" + tag + ".err",
                            if (buildProject != null) 110 else 45, track = { proc = it }) }
                        finally { watcher.interrupt() }
                        code = r.first
                        if (code == -2) error(chatError(-2, ""))
                        out = ansiRe.replace(runCatching { outFile.readText() }.getOrDefault(""), "").trim()
                        err = runCatching { errFile.readText() }.getOrDefault("")
                        if (code != 0) {
                            val low = (err + out).lowercase()
                            if ("not signed in" in low || "unauthorized" in low || "authentication" in low)
                                signedIn = false
                            error(chatError(code, err.ifBlank { out }.ifBlank { r.second }))
                        }
                        val denied = (out + err).lowercase().let {
                            "jetski" in it || "auto-denied" in it || "no output produced" in it }
                        if (denied) error("Antigravity could not run that here.")
                        if (out.isNotBlank()) break
                    }
                    if (out.isBlank()) error(chatError(code, err.ifBlank { "agy returned an empty reply." }))
                    // A real agy reply is itself proof of sign-in (covers versions whose
                    // `agy login --status` cannot report state).
                    if (signedIn != true) { signedIn = true; signInProbed = true; Llm.maybeDefaultAntigravity() }
                    out
                } finally {
                    promptFile.delete(); outFile.delete(); errFile.delete()
                }
            }
        } finally {
            cancelHook?.dispose()
        }
    }

    private fun appFilesProjects() = File(S.app.filesDir, "projects")
    private fun cleanLoginLine(raw: String) = ansiRe.replace(raw, "").trim()

    /** Keeps the best Google sign-in URL seen so far (accounts.google.com beats a generic https link). */
    private fun noteLoginUrl(text: String, gen: Int, terminatedOnly: Boolean) {
        if (gen != loginGen) return
        for (m in loginUrlRe.findAll(text)) {
            if (terminatedOnly && m.range.last >= text.length - 1) continue   // may still grow; wait for its end
            val url = m.value.trimEnd('.', ',', ';', ':', '!', '?')
            val score = when {
                url.contains("accounts.google.com") -> 3
                url.contains("oauth", true) || url.contains("/auth", true) -> 2
                else -> 1
            }
            if (score > loginUrlScore) {
                val first = loginUrl.isBlank()
                loginUrlScore = score; loginUrl = url
                if (first && !loginSubmitting && loginLastError.isBlank()) loginStep = LOGIN_PROMPT_STEP
            }
        }
    }

    private fun handleLoginLine(raw: String, gen: Int) {
        if (gen != loginGen) return
        val line = cleanLoginLine(raw)
        if (line.isBlank()) return
        noteLoginUrl(line, gen, terminatedOnly = false)
        // The sign-in link carries a one-time session value: keep it in loginUrl only, never in the log/step.
        val shown = loginUrlRe.replace(line, "[sign-in link]").take(300)
        say(shown)
        val lower = line.lowercase()
        val isPrompt = "code" in lower && ("paste" in lower || "enter" in lower || "input" in lower || "authorization" in lower)
        val isError = listOf("not eligible", "ineligible", "eligibility", "error", "failed", "failure", "denied",
            "invalid", "expired", "unauthorized", "not authorized", "permission", "unsupported", "quota").any { it in lower }
        when {
            isError -> {
                // An eligibility refusal is the one message that must survive to the end, even if
                // agy prints more error lines after it.
                if ("eligib" in lower || "eligib" !in loginLastError.lowercase()) loginLastError = shown
                loginStep = shown
            }
            isPrompt -> {
                loginPromptCount++
                if (!loginSubmitting) loginStep = LOGIN_PROMPT_STEP
            }
            "success" in lower || "signed in" in lower || "logged in" in lower || "authenticated" in lower ->
                loginStep = "agy reported success. Verifying sign-in…"
            loginUrl.isNotBlank() -> if (!loginSubmitting && loginStep.isBlank()) loginStep = LOGIN_PROMPT_STEP
            !loginSubmitting -> loginStep = shown
        }
    }

    /** Reads agy's output for one login session, including a prompt/URL that arrives without a newline. */
    private fun readLoginOutput(proc: Process, gen: Int) {
        try {
            val buf = StringBuilder()
            val chunk = CharArray(1024)
            val reader = proc.inputStream.bufferedReader()
            while (true) {
                val n = reader.read(chunk)
                if (n < 0) break
                for (i in 0 until n) {
                    val c = chunk[i]
                    if (c == '\n' || c == '\r') { handleLoginLine(buf.toString(), gen); buf.setLength(0) }
                    else buf.append(c)
                }
                if (buf.isNotEmpty()) noteLoginUrl(cleanLoginLine(buf.toString()), gen, terminatedOnly = true)
            }
            if (buf.isNotEmpty()) handleLoginLine(buf.toString(), gen)
        } catch (e: Throwable) {
            // Stream closed by cancelLogin()/process exit; the exit handling below reports the real state.
        }
        val exit = runCatching { proc.waitFor() }.getOrDefault(-1)
        if (gen != loginGen || loginCancelled) return
        // submitCode owns the post-exit verification while it is waiting on this process.
        if (loginSubmitting) return
        S.scope.launch { finishLogin(gen, exit) }
    }

    /** Terminal step of a login session: verify with agy itself, then report exactly what it said. */
    private suspend fun finishLogin(gen: Int, exit: Int) {
        if (gen != loginGen || loginCancelled) return
        synchronized(this) { if (loginFinishingGen == gen) return; loginFinishingGen = gen }
        loginBusy = true
        loginStep = "Verifying sign-in with agy…"
        checkSignIn()
        if (gen != loginGen || loginCancelled) { if (loginProc == null && !loginSubmitting) loginBusy = false; return }
        loginDone = signedIn == true
        loginStep = when {
            signedIn == true -> "Signed in to Antigravity (agy confirmed it)."
            loginLastError.isNotBlank() -> loginLastError
            signedIn == false -> "Not signed in. Tap Sign in and paste the code Google gives you. If Google says the account is not eligible, that is Google's decision and Axion cannot bypass it." +
                (if (exit != 0) " (agy login exited with code " + exit + ".)" else "")
            else -> "agy could not report sign-in state on this version, so Axion cannot confirm you are signed in. Run: agy models — if it lists models, you are signed in."
        }
        say(loginStep)
        loginUrl = ""; loginUrlScore = 0; loginProc = null; loginBusy = false
    }

    /**
     * Starts `agy login --no-browser` and returns once the Google sign-in link is in [loginUrl]
     * (or agy ended / took too long, with the reason in [loginStep]). The session stays open in the
     * background until [submitCode] or [cancelLogin].
     */
    suspend fun startLogin() = withContext(Dispatchers.IO) {
        if (loginBusy || loginProc?.isAlive == true) return@withContext
        Linux.refresh(); refresh()
        if (!Linux.installed) { loginDone = false; loginStep = "Set up Axion Linux first (about 4 MB), then sign in to Antigravity."; return@withContext }
        if (!bin.exists()) { loginDone = false; loginStep = "Install the Antigravity CLI first, then sign in."; return@withContext }
        if (busy) { loginStep = "Wait for the Antigravity install to finish, then sign in."; return@withContext }
        val gen = ++loginGen
        loginCancelled = false; loginSubmitting = false; loginDone = false
        loginUrl = ""; loginUrlScore = 0; loginLastError = ""; loginPromptCount = 0
        loginBusy = true; loginStep = "Starting Google sign-in…"
        val proc = try { Linux.process("agy login --no-browser 2>&1") } catch (e: Throwable) {
            if (gen == loginGen) { loginBusy = false; loginStep = "Could not start agy login: " + (e.message ?: e.javaClass.simpleName) }
            return@withContext
        }
        loginProc = proc
        val reader = Thread { readLoginOutput(proc, gen) }.apply { isDaemon = true; start() }
        val deadline = System.currentTimeMillis() + 90_000
        while (gen == loginGen && !loginCancelled && loginUrl.isBlank() && proc.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(100)
        if (gen != loginGen || loginCancelled) return@withContext
        when {
            !proc.isAlive -> reader.join(2000)   // reader/finishLogin settles loginStep, loginDone and loginBusy
            loginUrl.isNotBlank() -> {
                loginBusy = false
                if (loginLastError.isBlank()) loginStep = LOGIN_PROMPT_STEP
            }
            else -> {
                loginBusy = false
                loginStep = "agy has not given a sign-in link yet. Wait a moment — it will appear here — or cancel and try again."
            }
        }
    }

    /**
     * Sends the code Google gave the user to the waiting agy process, waits for it to finish, then
     * verifies with checkSignIn(). [loginDone] becomes true only if agy confirms the sign-in.
     */
    suspend fun submitCode(code: String) = withContext(Dispatchers.IO) {
        val trimmed = code.trim()
        if (trimmed.isBlank()) { loginStep = "Paste the code Google gave you, then continue."; return@withContext }
        val proc = loginProc
        val gen = loginGen
        if (proc == null) { loginStep = "This sign-in session has ended. Tap Sign in to start again."; return@withContext }
        if (loginSubmitting) return@withContext
        loginSubmitting = true
        try {
            if (!proc.isAlive) { finishLogin(gen, runCatching { proc.exitValue() }.getOrDefault(-1)); return@withContext }
            loginBusy = true; loginDone = false; loginStep = "Sending the code to agy…"
            val promptsAtSubmit = loginPromptCount
            val sentAt = System.currentTimeMillis()
            try {
                proc.outputStream.write((trimmed + "\n").toByteArray(Charsets.UTF_8))
                proc.outputStream.flush()
            } catch (e: Throwable) {
                if (gen == loginGen && !loginCancelled) {
                    loginBusy = false
                    loginStep = "Could not send the code to agy (" + (e.message ?: e.javaClass.simpleName) + "). The session may have ended; tap Sign in to start again."
                }
                return@withContext
            }
            val deadline = System.currentTimeMillis() + 180_000
            while (proc.isAlive && gen == loginGen && !loginCancelled && System.currentTimeMillis() < deadline) {
                // agy asking for a code again means this one was refused; hand the session back
                // instead of waiting out the full timeout.
                if (loginPromptCount > promptsAtSubmit && System.currentTimeMillis() - sentAt > 1500) {
                    loginBusy = false
                    loginStep = if (loginLastError.isNotBlank()) loginLastError
                        else "agy asked for the code again — that code may be wrong or expired. Sign in again from the link and paste a fresh code."
                    return@withContext
                }
                Thread.sleep(100)
            }
            if (gen != loginGen || loginCancelled) return@withContext
            if (proc.isAlive) {
                loginBusy = false
                loginStep = if (loginLastError.isNotBlank()) loginLastError
                    else "agy is still working after 3 minutes. If it asks for a code again, paste a fresh one; otherwise cancel and try again."
                return@withContext
            }
            finishLogin(gen, runCatching { proc.exitValue() }.getOrDefault(-1))
        } finally {
            if (gen == loginGen) loginSubmitting = false
        }
    }

    /** Stops the waiting agy login process. A completed sign-in is left untouched. */
    fun cancelLogin() {
        val proc = loginProc
        if (proc == null && !loginBusy) return
        loginGen++
        loginCancelled = true; loginSubmitting = false
        runCatching { proc?.outputStream?.close() }
        runCatching { proc?.destroyForcibly() }
        loginProc = null; loginUrl = ""; loginUrlScore = 0
        loginBusy = false; loginDone = false
        loginStep = "Sign-in cancelled. Tap Sign in to start again."
    }
}
