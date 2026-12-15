// Kairo 2.4 chat-path harness (JVM). Mirrors the app's request code exactly:
//  - Llm.conn(url, key, p, post, accept): headers + POST body written before returning the connection
//  - ToolRun.post: Llm.conn(..., "application/json") for tool-calling requests (2.4 fix; 2.3 set Accept after connect -> IllegalStateException "Already connected")
//  - Llm.stream: Llm.conn(..., "text/event-stream")
// Sends a dummy key to the real provider endpoints and checks the provider answers with an auth rejection (401; Gemini answers 400 "Please pass a valid API key").
import java.io.*; import java.net.*; import java.nio.charset.StandardCharsets;
public class ChatPathHarness {
    static HttpURLConnection conn(String url, String key, String p, String post, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(120000);
        if (p.equals("anthropic")) { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01"); }
        else if (!p.equals("ollama") && !key.isBlank()) c.setRequestProperty("Authorization", "Bearer " + key);
        if (p.equals("openrouter")) { c.setRequestProperty("HTTP-Referer", "https://github.com/mazharmnzoor4227-beep"); c.setRequestProperty("X-Title", "Kairo"); }
        if (post != null) { c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", accept); try (OutputStream o = c.getOutputStream()) { o.write(post.getBytes(StandardCharsets.UTF_8)); } }
        return c;
    }
    static String read(InputStream i) throws Exception { if (i == null) return ""; return new String(i.readAllBytes(), StandardCharsets.UTF_8); }
    static final String TOOLS = "\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"project_preview\",\"description\":\"Serve a project locally\",\"parameters\":{\"type\":\"object\",\"properties\":{\"project\":{\"type\":\"string\",\"description\":\"Project name\"}},\"required\":[\"project\"]}}}]";
    static String[][] P = {
        {"groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"},
        {"openrouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free"},
        {"gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"},
        {"cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b"},
        {"mistral", "https://api.mistral.ai/v1", "mistral-small-latest"},
        {"openai", "https://api.openai.com/v1", "gpt-4o-mini"},
    };
    static boolean run(String p, String base, String model, String path, boolean tools, String accept) {
        String body = "{\"model\":\"" + model + "\"," + (path.equals("stream") ? "\"stream\":true," : "") + "\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]" + (tools ? "," + TOOLS : "") + "}";
        try {
            HttpURLConnection c = conn(base + "/chat/completions", "dummy-invalid-key", p, body, accept);
            int code = c.getResponseCode();
            String resp = code < 400 ? read(c.getInputStream()) : read(c.getErrorStream());
            boolean auth = code == 401 || (p.equals("gemini") && code == 400 && resp.toLowerCase().contains("api key"));
            String msg = resp.replaceAll("\\s+", " "); if (msg.length() > 110) msg = msg.substring(0, 110);
            System.out.printf("%-11s %-7s %-6s HTTP %d  %s  %s%n", p, path, tools ? "tools" : "plain", code, auth ? "AUTH-REJECTED (request formed and sent)" : "UNEXPECTED", msg);
            return auth;
        } catch (Exception e) { System.out.printf("%-11s %-7s %-6s EXCEPTION %s%n", p, path, tools ? "tools" : "plain", e); return false; }
    }
    public static void main(String[] a) {
        // Regression check: the 2.3 ToolRun code set Accept after the body was written.
        try { HttpURLConnection c = conn("https://api.groq.com/openai/v1/chat/completions", "dummy-invalid-key", "groq", "{}", "text/event-stream");
              c.setRequestProperty("Accept", "application/json"); System.out.println("2.3 style (set Accept after write): no exception"); }
        catch (Exception e) { System.out.println("2.3 style (set Accept after write): " + e); }
        int ok = 0, n = 0;
        for (String[] x : P) {
            n += 2; if (run(x[0], x[1], x[2], "tools", true, "application/json")) ok++;   // ToolRun.post path
            if (run(x[0], x[1], x[2], "stream", false, "text/event-stream")) ok++;        // Llm.stream path
        }
        System.out.println("RESULT " + ok + "/" + n + " requests reached the provider and were rejected for the dummy key");
        System.exit(ok == n ? 0 : 1);
    }
}
