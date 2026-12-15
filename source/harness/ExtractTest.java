// JVM port of Linux.extractTarGz (Linux24.kt), identical logic; android.system.Os.symlink -> java.nio Files.createSymbolicLink.
import java.io.*; import java.nio.file.*; import java.util.zip.GZIPInputStream;
public class ExtractTest {
    static String str(byte[] hdr, int off, int len) { int e = off; while (e < off + len && hdr[e] != 0) e++; return new String(hdr, off, e - off, java.nio.charset.StandardCharsets.UTF_8); }
    static long oct(byte[] hdr, int off, int len) { String s = str(hdr, off, len).trim(); return s.isEmpty() ? 0 : Long.parseLong(s, 8); }
    static void extractTarGz(InputStream input, File dest) throws Exception {
        GZIPInputStream gz = new GZIPInputStream(input, 64 * 1024);
        byte[] hdr = new byte[512]; File root = dest.getCanonicalFile();
        String longName = null;
        while (true) {
            int n = 0; while (n < 512) { int k = gz.read(hdr, n, 512 - n); if (k < 0) break; n += k; }
            boolean zero = true; for (byte b : hdr) if (b != 0) zero = false;
            if (n < 512 || zero) break;
            long size = oct(hdr, 124, 12);
            char type = (char) (hdr[156] & 0xff);
            if (type == 'L') { byte[] b = new byte[(int) ((size + 511) / 512 * 512)]; readFully(gz, b); String s = new String(b, 0, (int) size, java.nio.charset.StandardCharsets.UTF_8); while (s.endsWith("\u0000")) s = s.substring(0, s.length() - 1); longName = s; continue; }
            if (type == 'x' || type == 'g') { byte[] b = new byte[(int) ((size + 511) / 512 * 512)]; readFully(gz, b); continue; }
            String name = longName != null ? longName : str(hdr, 0, 100); longName = null;
            String prefix = str(hdr, 345, 155); if (!prefix.isEmpty()) name = prefix + "/" + name;
            int mode = (int) oct(hdr, 100, 8);
            String link = str(hdr, 157, 100);
            String rel = name.startsWith("./") ? name.substring(2) : name; while (rel.startsWith("/")) rel = rel.substring(1);
            boolean dotdot = false; for (String s : rel.split("/")) if (s.equals("..")) dotdot = true;
            if (!rel.isEmpty() && !dotdot) {
                File f = new File(root, rel);
                if (type == '5') { f.mkdirs(); }
                else if (type == '2') { f.getParentFile().mkdirs(); f.delete(); try { Files.createSymbolicLink(f.toPath(), Paths.get(link)); } catch (Exception e) {} }
                else if (type == '0' || type == '\u0000' || type == '7') {
                    f.getParentFile().mkdirs();
                    try (OutputStream o = new FileOutputStream(f)) { long left = size; byte[] buf = new byte[64 * 1024];
                        while (left > 0) { int k = gz.read(buf, 0, (int) Math.min((long) buf.length, left)); if (k < 0) break; o.write(buf, 0, k); left -= k; } }
                    f.setReadable(true, false); f.setWritable(true, true);
                    if ((mode & 0b001_001_001) != 0) f.setExecutable(true, false);
                    long pad = (512 - size % 512) % 512; skipFully(gz, pad);
                    continue;
                }
            }
            skipFully(gz, (size + 511) / 512 * 512);
        }
    }
    static void readFully(InputStream i, byte[] b) throws Exception { int n = 0; while (n < b.length) { int k = i.read(b, n, b.length - n); if (k < 0) break; n += k; } }
    static void skipFully(InputStream i, long n) throws Exception { long left = n; while (left > 0) { long k = i.skip(left); if (k <= 0) { if (i.read() < 0) break; left--; } else left -= k; } }
    public static void main(String[] a) throws Exception {
        File d = new File(a[1]); extractTarGz(new FileInputStream(a[0]), d);
    }
}
