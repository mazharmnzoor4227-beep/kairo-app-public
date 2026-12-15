# Axion — full source code (v2.9.56)

Android agentic AI app. Kotlin + Jetpack Compose, package `com.mazharansari.lumi`.
Backend (Cloudflare Worker broker) is in `source/backend/`.

## Layout
- `source/app/` — Android app (Kotlin/Compose)
- `source/backend/` — Cloudflare Worker (`lumi-broker`)
- `source/tests/`, `source/harness/` — test harnesses
- `ANALYSIS-REPORT.md`, `DEFAULT-SKILLS.md` — project notes

## Build
```
cd source
./gradlew assembleDebug
```
Release signing key is intentionally NOT included. Debug builds work without it.
For a release build, provide your own `source/keystore.properties`
(storeFile, storePassword, keyAlias, keyPassword).

## Notes for the next agent
- App name: Axion. Bots use visi avatars (`source/app/src/main/assets/visi/`, MIT).
- Providers: Gemini/Groq/OpenRouter/xAI keys + Antigravity CLI (PRoot Alpine Linux in-app).
- Connectors are MCP/OAuth via the broker worker.
- Public repo: https://github.com/mazharmnzoor4227-beep/kairo-app-public
