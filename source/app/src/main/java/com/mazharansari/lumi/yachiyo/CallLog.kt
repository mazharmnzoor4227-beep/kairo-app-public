package com.mazharansari.lumi.yachiyo

import com.mazharansari.lumi.S
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One log for the call screen: WebView console, avatar events and Gemini Live events. Saved in filesDir/yachiyo-log.txt so the exact error can be shared. */
object CallLog {
    private val f get() = File(S.app.filesDir, "yachiyo-log.txt")
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    @Synchronized fun add(line: String) {
        runCatching {
            val file = f; if (file.length() > 200_000) file.writeText(file.readText().takeLast(100_000))
            file.appendText(fmt.format(Date()) + " " + line.replace("\n", " ").take(600) + "\n")
        }
    }
    @Synchronized fun start(header: String) { runCatching { f.writeText("--- call " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + "\n" + header + "\n") } }
    fun read(): String = runCatching { f.readText() }.getOrDefault("(no log yet)")
}
