package com.mazharansari.lumi.yachiyo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mazharansari.lumi.S
import com.mazharansari.lumi.Vault
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ElevenLabs TTS: streaming endpoint with raw 24 kHz PCM, wrapped as WAV for playback and lip-sync. */
object Eleven {
    const val GET_KEY = "https://elevenlabs.io/app/settings/api-keys"
    var lastError by mutableStateOf<String?>(null)
    @Volatile var blocked = false
    fun key(): String? = Vault.key("elevenlabs")
    fun usable() = key() != null && !blocked

    /** (voice_id, name) pairs from GET /v1/voices. */
    fun voices(): Result<List<Pair<String, String>>> = runCatching {
        val c = URL("https://api.elevenlabs.io/v1/voices").openConnection() as HttpURLConnection
        c.setRequestProperty("xi-api-key", key() ?: error("No key")); c.connectTimeout = 15000; c.readTimeout = 20000
        if (c.responseCode !in 200..299) error(msg(c))
        val a = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("voices")
        List(a.length()) { val o = a.getJSONObject(it); o.getString("voice_id") to o.optString("name", "Voice") }
    }

    private fun msg(c: HttpURLConnection): String {
        val b = runCatching { c.errorStream?.bufferedReader()?.readText() ?: "" }.getOrDefault("")
        val d = runCatching { JSONObject(b).opt("detail") }.getOrNull()
        val m = when (d) { is JSONObject -> d.optString("message"); is String -> d; else -> "" }
        return "ElevenLabs " + c.responseCode + (if (m.isNotBlank()) ": " + m.take(200) else "")
    }

    fun synth(text: String, out: File): Boolean {
        val k = key() ?: return false
        if (blocked) return false
        return runCatching {
            val vid = S.ch("elevenVoice", "21m00Tcm4TlvDq8ikWAM")
            val c = URL("https://api.elevenlabs.io/v1/text-to-speech/" + vid + "/stream?output_format=pcm_24000").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 60000
            c.setRequestProperty("xi-api-key", k); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(JSONObject().put("text", text.take(4800)).put("model_id", S.ch("elevenModel", "eleven_multilingual_v2")).toString().toByteArray()) }
            if (c.responseCode !in 200..299) { val m = msg(c); lastError = m; if (c.responseCode == 401 || c.responseCode == 429 || m.contains("quota", true)) blocked = true; return@runCatching false }
            val pcm = ByteArrayOutputStream(); c.inputStream.use { it.copyTo(pcm) }; c.disconnect()
            val data = pcm.toByteArray(); if (data.size < 200) return@runCatching false
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(24000).putInt(48000).putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size)
            out.outputStream().use { it.write(h.array()); it.write(data) }
            lastError = null; true
        }.getOrDefault(false)
    }
}
