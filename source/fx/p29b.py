d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
old_start = open(d+'Call28.kt').read()
i = old_start.index('    private suspend fun listenOnce(): String? {')
j = old_start.index('    private fun system(): String')
new = '''    // 2.9: speech input chain. The phone recognizer first, then the on-device recognizer, then cloud speech
    // (Groq Whisper, OpenAI, Mistral, Gemini) with our own recorder. Hard recognizer errors switch automatically.
    private var mode = ""
    private var hard = 0
    private fun pickMode(): String = when {
        S.ch("callStt", "Auto") == "Cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
        CallStt.systemOk(ctx) -> "system"
        CallStt.onDeviceOk(ctx) -> "ondevice"
        CallStt.cloud().isNotEmpty() -> "cloud"
        else -> "none"
    }
    private fun next(from: String): String = when {
        from == "system" && CallStt.onDeviceOk(ctx) -> "ondevice"
        from != "cloud" && CallStt.cloud().isNotEmpty() -> "cloud"
        else -> "none"
    }
    private fun label(m: String) = when (m) { "system" -> "Phone speech"; "ondevice" -> "On-device speech"; "cloud" -> "Cloud speech (" + (CallStt.cloud().firstOrNull() ?: "") + ")"; else -> "No speech input" }

    private suspend fun listenOnce(): String? {
        if (mode.isEmpty()) { mode = pickMode(); CallLog.add("speech input: " + mode); onEvent("stt", label(mode)) }
        val job = currentCoroutineContext()[Job]
        return when (mode) {
            "none" -> null
            "cloud" -> {
                val pcm = try { withContext(Dispatchers.IO) { CallStt.record(15000) { job?.isActive == true && !muted } } }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { onEvent("status", "Microphone problem: " + (e.message ?: "")); delay(1500); null } ?: return null
                onEvent("thinking", "")
                try { withContext(Dispatchers.IO) { CallStt.transcribe(CallStt.wav(pcm)).first } }
                catch (e: CancellationException) { throw e } catch (e: Exception) { onEvent("status", "Cloud speech failed: " + (e.message ?: "").take(90)); delay(1200); null }
            }
            else -> try {
                val t = withTimeoutOrNull(30000) { CallStt.system(ctx, mode == "ondevice") }; hard = 0; onEvent("status", ""); t
            } catch (e: CallStt.SttError) {
                hard++; CallLog.add("recognizer error " + e.code + " (" + CallStt.errName(e.code) + ") in " + mode)
                if (e.code in setOf(3, 9, 12, 13, 14) || hard >= 2) {
                    val n = next(mode); mode = n; hard = 0; onEvent("stt", label(n))
                    onEvent("status", "Phone speech failed (" + CallStt.errName(e.code) + ")" + if (n == "none") "" else ". Switched to " + label(n).lowercase())
                } else delay(400)
                null
            }
        }
    }

'''
s = old_start[:i] + new + old_start[j:]
open(d+'Call28.kt','w').write(s)
sub('Call28.kt','''            val heard = listenOnce()?.trim()
''','''            val heard = listenOnce()?.trim()
            if (mode == "none") { CallLog.add("voice route: no speech input available"); onEvent("error", "nostt"); return }
''')
# Gemini Live: mic level, setup timeout, sliding window
g='yachiyo/GeminiLive.kt'
sub(g,'''            .put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject()))''','''            .put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject())
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject())))''')
sub(g,'''        val req = Request.Builder().url(WS_URL + key).build()
        ws = http.newWebSocket(''','''        val req = Request.Builder().url(WS_URL + key).build()
        val mine = mi * 100 + ki
        Thread { Thread.sleep(12000); if (running && !ready && mi * 100 + ki == mine) { runCatching { ws?.cancel() }; fail(400, "setup timed out for model " + mdl) } }.apply { isDaemon = true; start() }
        ws = http.newWebSocket(''')
sub(g,'''                    val n = rec.read(buf, 0, buf.size); if (n <= 0) continue
                    if (muted) continue''','''                    val n = rec.read(buf, 0, buf.size); if (n <= 0) continue
                    com.mazharansari.lumi.CallLevels.mic = if (muted) 0f else com.mazharansari.lumi.CallLevels.ofBytes(buf, n)
                    if (muted) continue''')
# PcmPlayer output level
sub('yachiyo/Live23.kt','''            track.write(piece, 0, n)
            frames += n''','''            track.write(piece, 0, n)
            frames += n
            com.mazharansari.lumi.CallLevels.setOut(com.mazharansari.lumi.CallLevels.of(piece, n))''')
print('ok')
