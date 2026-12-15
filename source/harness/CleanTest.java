import java.util.regex.*;
public class CleanTest {
  static final Pattern emoji = Pattern.compile("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{2190}-\\x{21FF}\\x{2300}-\\x{23FF}\\x{25A0}-\\x{25FF}\\x{FE0F}\\x{200D}\\x{3030}\\x{303D}\\x{3297}\\x{3299}]+ ?");
  static final Pattern keycap = Pattern.compile("([0-9])\\x{FE0F}?\\x{20E3}");
  static final Pattern rule = Pattern.compile("^ {0,3}([-*_])( ?\\1){2,}\\s*$");
  static String clean(String t) { boolean fence=false; StringBuilder sb=new StringBuilder();
    for (String line : t.split("\n", -1)) { if (line.trim().startsWith("```")) { fence=!fence; sb.append(line).append('\n'); continue; }
      if (fence) { sb.append(line).append('\n'); continue; }
      if (rule.matcher(line).matches()) continue;
      sb.append(emoji.matcher(keycap.matcher(line).replaceAll("$1.")).replaceAll("")).append('\n'); }
    return sb.toString().replaceAll("\n$","").replaceAll("\n{3,}","\n\n"); }
  public static void main(String[] a) {
    String in = "Below you'll find the full source \uD83C\uDFAE\n\n1\uFE0F\u20E3 index.html\n\n```html\n<p>--- keep \uD83D\uDE00</p>\n---\n```\n\n---\n\n2\uFE0F\u20E3 style.css \u2705 done\n- list item\n| a | b |\n|---|---|\n***\n";
    System.out.println(clean(in));
  }
}
