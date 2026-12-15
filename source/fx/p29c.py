d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
def sub(f,a,b,cnt=1):
    s=open(d+f).read()
    assert s.count(a)>=1, (f,a[:70])
    s=s.replace(a,b,cnt); open(d+f,'w').write(s)
g='yachiyo/GeminiLive.kt'
sub(g,'''        val mine = mi * 100 + ki
        Thread { Thread.sleep(12000); if (running && !ready && mi * 100 + ki == mine) { runCatching { ws?.cancel() }; fail(400, "setup timed out for model " + mdl) } }.apply { isDaemon = true; start() }''','''        val myGen = ++gen
        Thread { Thread.sleep(12000); if (running && !ready && gen == myGen) { val old = ws; gen++; fail(400, "setup timed out for model " + mdl); runCatching { old?.cancel() } } }.apply { isDaemon = true; start() }''')
sub(g,'''            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); fail(''','''            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); if (gen != myGen) return; fail(''')
sub(g,'''            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
''','''            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != myGen) return
''')
sub(g,'''    private var lastFail = ""''','''    private var lastFail = ""
    @Volatile private var gen = 0''')
print('ok')
