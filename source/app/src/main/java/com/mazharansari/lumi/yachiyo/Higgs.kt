package com.mazharansari.lumi.yachiyo

import com.mazharansari.lumi.S
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mazharansari.lumi.Vault
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Higgs TTS 3.1 (Boson AI): POST /v1/audio/speech, WAV out. Emotion/speed tags go only into the spoken script, never the visible text. */
object Higgs {
    const val BASE = "https://api.boson.ai/v1"
    fun key(): String? = Vault.key("boson")
    fun detectLang(t: String): String = when {
        Regex("[\u0600-\u06FF]").containsMatchIn(t) -> "ur"
        Regex("[\u0900-\u097F]").containsMatchIn(t) -> "hi"
        else -> "en"
    }
    const val GET_KEY = "https://www.boson.ai/workspace/api-key"
    /** Last error to show in Settings: "credit" for 429 insufficient_quota, otherwise the API's error.message. */
    var lastError by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Set after a 429 so the rest of the session falls back without hammering the API (no retry loop). */
    @Volatile var quotaBlocked = false
    fun usable() = key() != null && !quotaBlocked

    fun script(text: String): String {
        val emo = S.ch("higgsEmotion", "Auto")
        val tag = when {
            emo == "Enthusiasm" -> "<|emotion:enthusiasm|>"
            emo == "Auto" && text.contains('!') -> "<|emotion:enthusiasm|>"
            else -> ""
        }
        val speed = when (S.ch("higgsSpeed", "Normal")) { "Fast" -> "<|prosody:speed_fast|>"; "Slow" -> "<|prosody:speed_slow|>"; else -> "" }
        return tag + speed + text.take(4900).replace("\n\n", " <|prosody:pause|> ")
    }
    /** Synthesises [text] into [out] as WAV. Language is unset unless the user picked one (ISO 639-3 only). Never sends "speed". */
    fun synth(text: String, out: File): Boolean {
        val k = key() ?: return false
        if (quotaBlocked) return false
        val lang = when (S.ch("higgsLang", "Auto")) { "English" -> "eng"; "Hindi" -> "hin"; "Urdu" -> "urd"; else -> null }
        return runCatching {
            val c = URL("$BASE/audio/speech").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 60000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $k"); c.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("model", "higgs-tts-3.1").put("input", script(text)).put("voice", S.ch("higgsVoice", "louise")).put("response_format", "wav")
            if (lang != null) body.put("language", lang)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code in 200..299) { c.inputStream.use { inp -> out.outputStream().use { inp.copyTo(it) } }; lastError = null; c.disconnect(); return@runCatching true }
            val err = runCatching { JSONObject(c.errorStream?.bufferedReader()?.readText() ?: "").optJSONObject("error")?.optString("message") }.getOrNull()
            c.disconnect()
            if (code == 429) { quotaBlocked = true; lastError = "credit" }
            else lastError = (err?.ifBlank { null } ?: "Higgs TTS error $code")
            false
        }.getOrDefault(false)
    }
}
