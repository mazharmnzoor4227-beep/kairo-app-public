f='app/src/main/java/com/mazharansari/lumi/Linux24.kt'
s=open(f).read()
a='fun refresh() { installed = marker.exists() && File(rootfs, "bin/sh").exists() }'
assert a in s
# bin/sh is an absolute symlink (/bin/busybox) that does not resolve on the host, so check the link itself
s=s.replace(a,'fun refresh() { installed = marker.exists() && java.nio.file.Files.exists(File(rootfs, "bin/sh").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) }')
b='        val p = process(cmd); val sb = StringBuilder(); track?.invoke(p)'
assert b in s
s=s.replace(b,'        val p = try { process(cmd) } catch (e: Throwable) { return -1 to ("Could not start PRoot (" + proot.path + "): " + (e.message ?: e.javaClass.simpleName)) }\n        val sb = StringBuilder(); track?.invoke(p)')
open(f,'w').write(s); print('ok')
