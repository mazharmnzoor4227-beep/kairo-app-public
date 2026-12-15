// Kairo 2.6 Gemini Live harness (JVM). Same URL and setup message as GeminiLive.kt. With a dummy key the server must reject auth.
import java.net.*; import java.net.http.*; import java.util.concurrent.*;
public class GeminiLiveHarness {
    static final String WS = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=";
    public static void main(String[] a) throws Exception {
        String setup = "{\"setup\":{\"model\":\"models/gemini-4-live\",\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"Kore\"}}}},\"systemInstruction\":{\"parts\":[{\"text\":\"You are Kairo.\"}]},\"inputAudioTranscription\":{},\"outputAudioTranscription\":{}}}";
        CompletableFuture<String> res = new CompletableFuture<>();
        try {
            HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(WS + "dummy-invalid-key"), new WebSocket.Listener() {
                public void onOpen(WebSocket w) { System.out.println("socket opened; sending setup"); w.sendText(setup, true); w.request(1); }
                public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean l) { res.complete("message: " + d); return null; }
                public CompletionStage<?> onClose(WebSocket w, int c, String r) { res.complete("closed code=" + c + " reason=" + r); return null; }
                public void onError(WebSocket w, Throwable t) { res.complete("error: " + t); }
            }).get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) { res.complete("handshake rejected: " + e.getCause()); }
        System.out.println(res.get(20, TimeUnit.SECONDS));
        HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=dummy-invalid-key")).build(), HttpResponse.BodyHandlers.ofString());
        System.out.println("models list with dummy key: HTTP " + r.statusCode() + " " + r.body().replaceAll("\\s+", " ").substring(0, Math.min(140, r.body().length())));
    }
}
