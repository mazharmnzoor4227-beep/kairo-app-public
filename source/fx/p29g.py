d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
s=open(d+'Settings.kt').read()
a=s.index('                    "Yachiyo Live2D avatar (live call)" to'); b=s.index('                    "Welcome effect (MetalForge)"')
s=s[:a]+'''                    "voice-ring 0.2.0 (MIT, live call visual)" to ("The live-call ring is voice-ring by Jakub Antalik (libraries.dev), bundled unmodified in assets/ring with React (MIT). The native fallback ring is a Compose port.\\n\\n" + ring),
                    "Lip-sync level analysis" to "The audio level analysis used for the call visual (yachiyo/LipSync.kt) is adapted from yachiyo-claw (github.com/Wayne1145/yachiyo-claw), licensed GPL-3.0.",
'''+s[b:]
s=s.replace('val y2 = remember { runCatching { ctx.assets.open("yachiyo/NOTICE.md").bufferedReader().readText() }.getOrDefault("") }','val ring = remember { runCatching { ctx.assets.open("ring/LICENSE-voice-ring.txt").bufferedReader().readText() }.getOrDefault("") }')
open(d+'Settings.kt','w').write(s); print('ok')
