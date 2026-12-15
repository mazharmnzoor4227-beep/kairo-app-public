p='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/Mcp22.kt'
s=open(p).read()
a='''        for (sd in skillDirs.take(30)) {
            val p2 = if (sd.isBlank()) "" else "$sd/"'''
assert a in s
s=s.replace(a,'''        // 2.8.1: one zip download of the repository (fast, keeps binary helper files such as fonts, images and templates intact).
        val zipFiles: Map<String, ByteArray>? = runCatching {
            log.add("step", "Downloading $owner/$repo@$ref as one zip")
            val c = URL("https://codeload.github.com/$owner/$repo/zip/$ref").openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 60000; c.setRequestProperty("User-Agent", Brand.NAME)
            if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
            val out = LinkedHashMap<String, ByteArray>()
            java.util.zip.ZipInputStream(c.inputStream.buffered()).use { z -> var e = z.nextEntry
                while (e != null) { if (!e.isDirectory) out[e.name.substringAfter('/', "")] = z.readBytes(); e = z.nextEntry } }
            out
        }.onFailure { log.add("info", "Zip download failed (" + (it.message ?: "") + "), downloading files one by one") }.getOrNull()
        for (sd in skillDirs.take(30)) {
            val p2 = if (sd.isBlank()) "" else "$sd/"''',1)
a='''            val got = LinkedHashMap<String, String>()
            for ((fp, _) in files) { log.add("dl", fp); got[fp.removePrefix(p2)] = get("https://raw.githubusercontent.com/$owner/$repo/$ref/$fp") }
            val md = got["SKILL.md"] ?: continue; val (f, _) = front(md)'''
assert a in s
s=s.replace(a,'''            val got = LinkedHashMap<String, ByteArray>()
            for ((fp, _) in files) {
                val b = zipFiles?.get(fp) ?: get("https://raw.githubusercontent.com/$owner/$repo/$ref/$fp").toByteArray()
                if (zipFiles == null) log.add("dl", fp)
                got[fp.removePrefix(p2)] = b
            }
            val md = got["SKILL.md"]?.toString(Charsets.UTF_8) ?: continue; val (f, _) = front(md)''',1)
a='''            write(n, got, "https://github.com/$owner/$repo/tree/$ref/$sd"); log.add("ok", "Installed $n (" + got.size + " files)")'''
assert a in s
s=s.replace(a,'''            writeBytes(n, got, "https://github.com/$owner/$repo/tree/$ref/$sd"); log.add("ok", "Installed $n (" + got.size + " files)")
            list.firstOrNull { it.name == ((front(md).first["name"]) ?: n) }''',1)
# writeBytes helper
a='''    /** Installs from a GitHub repo'''
s=s.replace(a,'''    private fun writeBytes(name: String, files: Map<String, ByteArray>, source: String): String {
        val n = name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank { "skill" }
        val d = File(root, n); d.deleteRecursively(); d.mkdirs()
        files.forEach { (pp, c) -> val f = File(d, pp).canonicalFile; if (f.path.startsWith(d.canonicalPath)) { f.parentFile?.mkdirs(); f.writeBytes(c) } }
        File(d, ".vela.json").writeText(JSONObject().put("source", source).put("enabled", true).toString()); return n
    }

'''+a,1)
open(p,'w').write(s)
print('ok')
