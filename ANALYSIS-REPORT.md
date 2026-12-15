# Kairo App — Code Analysis Report

**Source:** `~/workspace/kairo-app/source/` · Package `com.mazharansari.lumi` · Version 2.9.3 (versionCode 24)
**Scope:** 66 Kotlin files (~12,900 lines app code) + `backend/` Cloudflare Worker + `assets/bg/intro/` frost background. Sirf parh kar analysis — koi build/script nahi chalaya, koi fix nahi kiya. Secrets ki values is report mein nahi hain.

**Khulasa pehle:** Ye demo app nahi hai — ye asal, wired agentic app hai. Chat asal API se streaming hoti hai, tools asal chalte hain, keys encrypted save hoti hain. Mock/demo code maujood hai lekin **band (unreachable) hai** — user ko nazar nahi aata. Asal masle chhote lekin ahem hain: kuch settings dikhawa hain, onboarding mein key paste karne ka field hi gayab hai, paid providers ke models select ho sakte hain lekin free-list mein nahi aate, aur frost background apni pale-grey design + aadhi screen par opaque sheet ki wajah se grey/static lagta hai.

Ginti (is report ki classification):
- **Sahi wired features: ~28** (section 1)
- **Settings: kul ~52** — asal asar wali ~46, dikhawa/band ~6 (section 2 table)
- **Toota/adhoora/dead: ~18 items** (section 4)
- **Demo/mock: 7 jagah, lekin sab unreachable** — user-facing demo **0** (section 5)

---

## 1. Kya sahi kaam karta hai (asal wired features)

| # | Feature | Saboot (file) |
|---|---------|---------------|
| 1 | Asal streaming chat — OpenAI-compatible `/chat/completions` + Anthropic `/messages`, SSE parsing, reasoning alag | `Engine.kt` (Llm.stream), `Stream29.kt` (Sse.turn, Think29), `Data.kt` respond() |
| 2 | Auto model router — candidates list, fail par agla model/provider, khaali reply par switch, note mein wajah | `Engine.kt` candidates(), `Data.kt` respond loop, `Err24.kt` |
| 3 | Free model discovery — provider ke `/models` se live list, non-chat models filter | `Engine.kt` freeModels() |
| 4 | Multi-key rotation — ek provider ki 12 tak keys, 429/401 par agli key | `Data.kt` Vault.keys/addExtra, `Stream29.kt`, `Agent22.kt` post() |
| 5 | Tool-calling loop — 10 rounds, approval gate (Allow/Always/Deny), Anthropic tool_use bhi | `Agent22.kt` ToolRun |
| 6 | Web search/fetch tools (DuckDuckGo HTML, page text) | `Agent26.kt` AgentTools26 |
| 7 | GitHub agent tools — repos, read/commit files, branch, PR, issue, Actions workflow chalana, APK download | `Git22.kt` GitAgent (14 tools) |
| 8 | Project banana + preview — phone par files, local HTTP server, Preview page | `Git22.kt` Projects, `Files26.kt`, `Web.kt` PreviewPage |
| 9 | Kairo Linux — Alpine PRoot rootfs download (checksum verify, resume), shell, apk/node/python | `Linux24.kt`, `jniLibs/libproot*.so`, `Terminal.kt` RealShell |
| 10 | Terminal — asal `/system/bin/sh` ya Linux shell, tabs, Termux bridge | `Terminal.kt` |
| 11 | Bots — create/edit, avatar, apna model, per-bot chat | `Tabs.kt`, `Data.kt` Bot |
| 12 | Bot brain — persona/style/role/kit, model se provision, template fallback, `update_self` + `memory` tools | `Brain28.kt` |
| 13 | Memory — regex se facts seekhna ("my name is…", "remember…"), per-user/per-bot, edit/delete page | `Engine.kt` Memory, MemoryPage, drawer se khulta hai (`Main.kt`) |
| 14 | Skills — install/import/write/document-se-generate, load_skill tool | `Mcp22.kt` Skills, `Skills24.kt`, `Pages22.kt` SkillsPage (section 7) |
| 15 | MCP client — Streamable HTTP + legacy SSE, OAuth (DCR+PKCE), one-click catalog | `Mcp22.kt`, `McpOAuth23.kt` (section 7) |
| 16 | Connectors — 20 token connectors, token verify karke save, har ek ke read/write agent tools | `Extras.kt`, `Ui21.kt` Links, `Brain28.kt` ConnectorAgent |
| 17 | Voice call — Gemini Live (WebSocket) route; warna Classic: STT → chat model stream → TTS, barge-in | `Call28.kt`, `yachiyo/GeminiLive.kt`, `Voice.kt`, `Call29.kt` |
| 18 | TTS engines — Higgs (Boson), ElevenLabs, Kokoro offline (sherpa-onnx), phone TTS fallback chain | `yachiyo/Higgs.kt`, `Eleven.kt`, `Kokoro.kt`, `Live23.kt`, `YachiyoVoice.kt` |
| 19 | Dictation — phone recognizer, on-device, cloud Whisper (Groq/OpenAI/Mistral/Gemini) | `Chat.kt` Speech, `Call29.kt` CallStt |
| 20 | Attachments — image/video frames vision model ko, PDF pages+text, docs text; vision na ho to saaf error | `Attach.kt`, `Data.kt` respond |
| 21 | Artifacts — code blocks artifact cards, web preview, live link (cloudflared), files/zip save | `Artifacts25.kt`, `Files26.kt`, `Tabs.kt` ArtifactsTab |
| 22 | Onboarding — naam, OpenRouter sign-in, Gemini key clipboard se, permissions, Linux install | `Onboarding28.kt` (ek kami section 4 mein) |
| 23 | Customize/theme — presets, colours, wallpaper, fonts, glass blur (Haze) | `Customize.kt`, `Theme.kt`, `Glass.kt` (section 2) |
| 24 | Persistence — Room DB + JSON fallback, crash report, diagnostics log (keys redact) | `Store23.kt`, `Data.kt` save/init, `Core28.kt` Diag |
| 25 | Incognito chat — save nahi hoti, memory nahi seekhti | `Data.kt`, `Main.kt` drawer |
| 26 | Browser tab + preview WebView, desktop mode toggle | `Web.kt` |
| 27 | OpenRouter OAuth PKCE — browser sign-in se key app mein | `Core28.kt` OpenRouterAuth, manifest `kairo://oauth` |
| 28 | Header avatar — animated bot/photo, size pinch/slider | `HeaderAvatar.kt`, `BotAvatar.kt`, `Fluffy.kt` |

Tabs: Chat / Projects / Bots / Artifacts (`Main.kt` MainTabs) + drawer (search, all chats, memory, settings).

---

## 2. Har setting — asal ya dikhawa

### Settings.kt (main list + pages)

| Setting | Asal asar? | Saboot / note |
|---------|-----------|---------------|
| Profile: photo, Name, Nickname | ✅ Asal | `Settings.kt` account, `Polish.kt` Profile; nickname greeting + system prompt mein (`Data.kt`) |
| Appearance: Light/Dark/System | ✅ | `Main.kt` AppRoot, reveal animation ke saath |
| Header avatar (Appearance ke andar) | ✅ | `HeaderAvatar.kt` — choice/size save, home par dikhta hai |
| Font style (Default/Serif/System) | ✅ | `Theme.kt` typography |
| Response font (Sans/Serif) | ✅ | `Chat.kt` AiMsg |
| Liquid glass toggle | ✅ | `Glass.kt` glassOn() — Haze blur API 31+, warna translucent |
| Your Kairo: nickname | ✅ | upar wala |
| Your work (Business/Engineering…) | ✅ | system prompt mein jata hai (`Data.kt` choice["work"]) |
| Personal preferences text | ✅ | system prompt mein, 2000 chars tak (`Data.kt`) |
| Memory toggle | ✅ | seekhna + context dono band karta hai (`Data.kt` flag("memory")) |
| Web search toggle | ❌ **Dikhawa** | `web_search` tool hamesha offer hota hai (`Agent26.kt` tools() mein flag check nahi); flag sirf `Web24.kt` WebSearch.context() mein hai jo **kahin call hi nahi hota** (2.9.1 mein auto-search hataya, toggle reh gaya) |
| Tool access (Auto/Off) | ✅ | Off = tools list khaali (`Data.kt`) |
| Always allowed tools (view/revoke) | ✅ | `Core28.kt` ApprovalsPage, `Agent22.kt` Approvals |
| Notifications | ⚠️ Sirf link | System settings kholta hai; app ke andar koi notification setting nahi (aur app notifications bhejta bhi nazar nahi aata — permission hai, istemal code mein nahi mila) |
| Privacy: Export data | ✅ | chats text share (`Settings.kt`) |
| Privacy: Delete all chats | ✅ | sirf main chats, bots/projects rehte hain |
| Providers page | ✅ | section 3 |
| Connectors page | ✅ | `Extras.kt` ConnectorsPage2 (purani wali dead hai, section 4) |
| Skills / MCP servers pages | ✅ | section 7 |
| How things connect | ℹ️ Sirf maloomat | `Pages22.kt` — text page, koi setting nahi |
| Developer tools | ✅ | `DevTools21.kt` — Linux tools install/status |
| App: Haptic feedback | ✅ | `Data.kt` Fx.hap flag check karta hai |
| App: Version / Diagnostics / Replay welcome / Licenses / App info | ✅ | sab wired; Replay onboarding dobara dikhata hai |
| Sound toggle (main list) | ✅ | `Data.kt` Fx.play flag check; default off |
| Voice and dictation page | ✅ | asal page `Ui21.kt` VoicePage2 hai (neeche) |
| Wellbeing page | ❌ **Band/khaali** | `Settings.kt` mein `"wellbeing" -> Page { Group {} }` — khaali, aur main list se is ka koi link hi nahi (unreachable) |

### Voice page (Ui21.kt VoicePage2 — yahi asal hai)

| Setting | Asal? | Note |
|---------|-------|------|
| Voice engine (Auto/Higgs/ElevenLabs/Kokoro/Phone) | ✅ | `yachiyo/YachiyoVoice.kt`, `Live23.kt` engine check karte hain |
| Boson/Higgs key, voice (11), language | ✅ | `yachiyo/Higgs.kt` |
| ElevenLabs key, voice list (API se live) | ✅ | `yachiyo/Eleven.kt` |
| Kokoro download, voice, speed | ✅ | `Player23.kt` KokoroSection, `yachiyo/Kokoro.kt` (speed choice UI mein kam nazar aata hai, code parhta hai) |
| Test voice | ✅ | asal TTS chalata hai |
| Dictation language (Auto/English/Urdu/Hindi) | ✅ | `Chat.kt`, `Call29.kt` recognizer locale |
| Higgs emotion/speed, ElevenLabs model, Gemini Live model, call route/STT/visual | ⚠️ Code parhta hai, UI nahi | `higgsEmotion`, `higgsSpeed`, `elevenModel`, `geminiLiveModel`, `callRoute` choice keys code mein hain lekin in ko badalne ki koi setting screen nahi (call visual/STT call screen ke menu mein hai, `Voice.kt`) |

### Customize.kt (Tok tokens — sab `S.choice` "c." keys mein save)

| Setting | Asal? | Saboot |
|---------|-------|---------------|
| Presets (Kairo/Ocean/Forest/Grape/Rose/Mono…) | ✅ | applyPreset accent+bg+card badalta hai |
| Accent colour (swatches + custom picker + recent) | ✅ | `Theme.kt` Coral = Tok.accent, har jagah |
| Dark/Light background, Dark/Light cards, Bubble colour | ✅ | `Theme.kt` LumiTheme copy; contrast warning bhi hai |
| Theme System/Light/Dark | ✅ | upar wala hi |
| Chat background (Plain/Dawn/Dusk/Paper/Mist) + Dim slider | ✅ | `Chat.kt` Wallpaper() |
| Message text size slider | ✅ | `Chat.kt` Tok.msgSp |
| Bubble corners slider | ✅ | `Chat.kt` Tok.bubbleR |
| Response font | ✅ | upar wala |
| Thinking orb On/Off | ✅ | `Chat.kt` Tok.thinkingAvatar |
| App font | ✅ | `Theme.kt` |
| Corner radius (Soft/Medium/Sharp) | ⚠️ Aadha | `Tok.r()` jahan istemal hua wahan asar; boht si jagah hardcoded radius hai, wahan nahi badlega |
| Density (Comfortable/Compact) | ⚠️ Kamzor | sirf `Ui.kt` Group ki padding (4dp→1dp) badalti hai — naam ke muqable asar na ke barabar |
| Icon size (Small/Regular/Large) | ⚠️ Aadha | sirf `Ui.kt` IconBtn ke icons scale hote hain; baqi icons fixed size |
| Liquid glass / Haptics / Sounds toggles | ✅ | upar wale hi flags |
| Animation speed (Normal/Reduced/Off) | ✅ | `Fly.kt` FixedMotion duration scale 1 / 0.6 / 0 |
| Reset to default | ✅ | "c." keys saaf, defaults wapas |

**Dikhawa settings kul: Web search toggle, Wellbeing (band), purani VoicePage ke Buttery/Airy/Mellow/Glassy/Rounded voices (dead code, section 4), purani ConnectorsPage ka "Connector discovery" toggle (dead code).** Density/Icon size/Corner radius asal hain lekin asar mehdood hai.

---

## 3. API / provider / key connection

**Providers (14, `Data.kt` S.providers):** Groq, Gemini, OpenRouter, Mistral, Cerebras, Cohere, Ollama (local) — free label; OpenAI, Anthropic, Grok (xAI), DeepSeek, Together, Perplexity, Custom — paid label. Har ek ke saath Get Key link aur hardcoded model list hai.

**Auto-detect: hai** (`Data.kt` detect()): `xai-`→xAI, `pplx-`→Perplexity, `csk-`→Cerebras, `gsk_`→Groq, `AIza`→Gemini, `sk-or-`→OpenRouter, `sk-ant-`→Anthropic, `sk-`→OpenAI, URL→Ollama/Custom.
- **Kami:** Mistral, Cohere, Together, DeepSeek ki keys ka koi prefix nahi — ye `custom` (ya `sk-` ho to galat `openai`) detect hongi. In ke liye provider tile tap karke key deni padegi; universal box se galat jagah save ho sakti hai.

**Key kahan save hoti hai:** `Vault` (`Data.kt`) — EncryptedSharedPreferences (AES256, MasterKey) **plus** doosri encrypted mirror copy (`Core28.kt` KeyMirror, apni Keystore AES-GCM key) taake update par keystore toote to keys na udain. UI ko sirf masked key milti hai. Connector tokens (`tok_*`), OAuth tokens, MCP headers bhi yahin. Ye mazboot setup hai.

**Asal API call hoti hai, mock nahi:** `Engine.kt` Llm.stream → provider base URL par POST, SSE stream. Anthropic ka alag format (x-api-key, /messages, image conversion) bhi hai. Effort/reasoning parameter supported models par jata hai.

**Connection toota kahan hai / kamzoriyan:**
1. **Paid providers ke models kabhi list nahi hote** — `Engine.kt` PAID_ONLY (OpenAI, Anthropic, xAI, DeepSeek, Together, Perplexity) ke liye freeModels() khaali list deta hai. Model picker (FreeModelList) mein ye nazar nahi aate; sirf Providers page par hardcoded list se select ho sakte hain, ya Auto fallback DEFAULTS se (gpt-4o-mini, claude-3-5-haiku-latest waghera). Matlab paid key lagao to bhi model chunna mushkil/posheeda hai.
2. **ProviderSheet (`Extras.kt`) mein Connect dabane par 1.2s ka nakli delay** hai aur key verify nahi hoti — galat key bhi "Connected" ho jati hai; asal pata pehli chat/model-list par chalta hai. (Universal box wala rasta `Settings.kt` ProvidersPage autoConnect se model list la kar batata hai, wo behtar hai.)
3. **Ollama:** key ki jagah URL save hota hai ("local" placeholder + base). Phone se localhost tabhi chalega jab Ollama phone/PC par reachable ho — code sahi hai, lekin user ko ye samajhna padega.
4. **Custom provider:** base URL lazmi, warna error — sahi.
5. Onboarding mein key paste field gayab hai (section 4) — pehla connection sirf OpenRouter sign-in ya Gemini clipboard se hota hai.

**Backend worker (`backend/src/index.js`, 69 lines):** "lumi-broker" — GitHub/Google OAuth token broker. App session id banata hai, browser mein `/oauth/:provider/start` khulta hai, worker code exchange karke token KV mein 5 minute rakhta hai, app `/oauth/session/:s` poll karke token le leta hai (phir delete). Secrets worker secrets mein (repo mein nahi). App taraf `Engine.kt` Broker isay istemal karta hai — **lekin** `Ui21.kt` ConnectSheet mein `val fam: String? = null` hardcoded hai, yani one-tap broker UI se **band** hai; GitHub ke liye Device Flow + token, Google connectors ke liye koi rasta nahi (catalog mein Gmail/Drive/Calendar hain hi nahi — purani dead list mein thay). Worker zinda ho bhi to app usay istemal nahi karta. Ye "connection toota" ki sab se wazeh misaal hai.

---

## 4. Bugs / toota / adhoora / dead code

1. **Onboarding key field gayab (sab se bada user-facing bug):** `Onboarding28.kt` step 1 mein `key`/`prov` state aur `next()` mein poora connect logic hai, lekin UI mein key paste karne ka field **hai hi nahi** — sirf "Continue with OpenRouter", "Get free Gemini key" (clipboard), "Maybe later". Groq waghera ki key pehle din lag hi nahi sakti; Settings mein jana padega.
2. **Web search toggle dikhawa** (section 2) — off karne par bhi model web_search tool istemal kar sakta hai.
3. **Broker band** (section 3) — backend bana hai, app UI se kata hua hai.
4. **Versioned duplicate files — konsi asal, konsi dead:**
   - `Agent.kt` — **dead/demo** (Scenario, codeSteps, searchSteps); `Chat.kt` mein `sc = Scenario.NONE` hardcoded, is liye kabhi nahi chalta.
   - `Agent22.kt` — **asal** (ToolRun, Approvals). Is ki `ToolSteps` UI purani hai, asal timeline `Activity292.kt` hai.
   - `Agent26.kt` — **asal** (Style26 prompt, web tools, project card).
   - `Settings.kt` ke andar `VoicePage` (Buttery voices) aur `ConnectorsPage` (9 purane connectors, sirf flag on/off + website kholna) — **dead**, asal `Ui21.kt` VoicePage2 aur `Extras.kt` ConnectorsPage2 hain. Purani ConnectorsPage mein "Connect" dabane se baghair token ke "Connected" ho jata tha — khushi ki baat ye hai ke ye screen ab khulti hi nahi.
   - `Calm19.kt` LumiHero, `Polish.kt` HeroSphere/ThinkingOrbLegacy, `Extras.kt` HeroOrbit — **dead** hero/orb purane version.
   - `Web24.kt` WebSearch — **dead** (koi call nahi).
   - `Mock.kt` Mock.reply — **dead** (sirf greeting istemal hoti hai).
   - `Data.kt` S.models/moreModels (Kairo Max/5.5/Lite/5.0/Max 4) — bot edit screen (`Tabs.kt`) mein ab bhi dikhte hain; ye asal models nahi, chunne par model id `lumi-55` type ki rehti hai jo Auto ki tarah treat hoti hai (colon nahi = Auto). Naam dekh kar user samjhega ye Kairo ke apne models hain — gumrah kun hai.
   - `Terminal.kt` Term.fs/files — nakli filesystem data, asal shell ke saath para hai, istemal nahi hota (autocomplete `commands` list shayad istemal hoti hai).
5. **Crash risk / nazuk jagah:**
   - `Data.kt` init(): state JSON/Room parhne mein ek bhi lazmi field (`getJSONArray("chats")` waghera) miss ho to poora state saaf (`chats.clear()`…) — purani/corrupt file par saari chats ud sakti hain. Backup nahi hai.
   - `S.save()` debounced hai; `saveNow()` background par hai — theek, lekin Room fail ho to JSON fallback, dono fail hon to khamoshi.
   - `Polish.kt` Profile: `openInputStream(uri)!!` type force-unwrap — photo parhna fail ho to crash mumkin (runCatching har jagah nahi).
   - Tool gate: approval ka `CompletableDeferred` — user jawab na de aur chat band kar de to coroutine latka reh sakta hai (cancel par theek hona chahiye, lekin UI par "approve" step reh jata hai).
   - `Mcp22.kt` Skills.write path check `startsWith(d.canonicalPath)` hai (slash ke baghair) — SkillImport wala version slash ke saath sahi hai; ye wala kamzor hai (sibling folder prefix match ho sakta hai).
6. **TODO/FIXME:** code mein koi TODO/FIXME comment nahi mila — adhoora kaam comments mein nahi, dead code ki surat mein hai.
7. **Notifications permission hai, istemal nahi** — onboarding mein manga jata hai "long tasks finish" ke liye, lekin notification bhejne ka code nahi mila.
8. **MCP page par purana text:** "OAuth sign-in for MCP servers isn't supported yet" (`Pages22.kt`) — jabke `McpOAuth23.kt` mein OAuth asal mein hai aur one-click connectors usi se chalte hain. Text galat/misleading hai.
9. **ProviderSheet nakli delay + baghair verify Connected** (section 3).
10. **Detect gaps** — Mistral/Cohere/Together/DeepSeek keys universal box se galat provider (section 3).

---

## 5. DEMO / mock — poori list

| Jagah | Kya hai | User ko dikhta hai? |
|-------|---------|---------------------|
| `Mock.kt` Mock.reply | Keyword par tayyar-shuda fake replies, fake artifact | ❌ Nahi — kahin call nahi hoti. Sirf `Mock.greeting()` (Good morning, naam) asal istemal hai |
| `Agent.kt` Scenario/codeSteps/searchSteps | Nakli agent timeline: fake file read/edit, fake "BUILD SUCCESSFUL", fake search results | ❌ Nahi — `Chat.kt` sc=NONE hardcoded |
| `Cards.kt` VideoCard | "SUMMER SALE 50% OFF" nakli video, share/save/render sirf toast | ❌ Nahi — sirf dead Scenario.VIDEO branch mein |
| `Cards.kt` MediaCards | Nakli video/audio/PDF/DOC/XLS/ZIP cards, sab toast | ❌ Nahi — dead branch |
| `Cards.kt` BarChart/DataTable/LinkPreview + Chat.kt DATA branch | Tayyar sales data (Snail Essence, Rs 1,49,800…) | ❌ Nahi — dead branch |
| `Cards.kt` SAMPLE_CODE/SAMPLE_DIFF, ImageGenCard, JobProgress, ErrorCard | Sample code, nakli image-gen/progress | ❌ Nahi — dead branches |
| `Customize.kt` MiniChat | Theme tile/preview ke liye chhota nakli chat | ✅ Dikhata hai, lekin ye preview hai — jaiz hai |
| `Web.kt` preview bundled sample site (`assets/preview/index.html`) | Preview page ka sample | ⚠️ Preview khaali ho to sample site dikh sakti hai |
| `Data.kt` lumi-max/5.5/Lite model naam | Nakli model naam bot edit mein | ✅ Dikhata hai — gumrah kun (section 4) |
| `Extras.kt` ProviderSheet 1.2s delay | Nakli "Connecting..." | ✅ Dikhata hai, verify nahi hota |

**Natija: chat replies 100% asal API se aati hain. Demo code sirf dead wazan hai (~600+ lines), user ko dhoka nahi deta.**

---

## 6. Frost horror background

**Files:** `assets/bg/intro/frost-background.html` (1.5 MB, self-contained, Three.js WebGL, GLB walker base64 andar), `frost-fallback.html` (4.4 KB canvas 2D stand-in), README (MetalForge credit lazmi — Settings > Licenses mein credit maujood hai ✅).

**Code mein kahan load hota hai:** `Onboarding28.kt` FrostBackground() — sirf onboarding (pehli baar / Replay welcome) ke peeche, full-screen WebView. `https://appassets.androidplatform.net/assets/bg/intro/…` se intercept karke assets se serve hota hai (file:// nahi), JavaScript on, file access off, bahar ke host block. Band hone par WebView destroy — sahi tareeka.

**Animation chalti hai ya grey/static? Code se jawab: chalni chahiye, lekin teen wajah se grey/static lagti hai:**
1. **Design hi pale grey hai:** page background `#edece8`, frost safed/grey — walker frost ke peeche dhundla hai. Ye "grey screen" nahi, effect ka apna rang hai.
2. **Aadhi screen dhaki hui hai:** onboarding ki neeche wali sheet `pal.bg` 94% opaque hai aur screen ka bara hissa leti hai; frost sirf upar ki patti mein dikhta hai. Drag/wipe bhi sirf usi patti par mumkin hai — sheet ke neeche touch WebView tak jata hi nahi.
3. **Health-check fallback:** page load ke 2.5s aur 6s par JS check hota hai (WebGL2 hai? `frost-window` engine chal raha hai? canvas hai?). Fail ho to 2D fallback (`frost-fallback.html`) aa jata hai — wo bhi pale grey hai, figure 34s loop mein ahista qareeb aata hai, pehle seconds mein taqreeban static lagta hai. `window.__frostErr` page kabhi set hi nahi karta, to error wali branch dead hai; asal faisla engine/canvas par hota hai.
4. WebGL2 na ho (purana WebView/GPU) to lazmi fallback — code isay Diagnostics mein log karta hai ("welcome background: falling back…"), wahan se asal wajah parhi ja sakti hai.

**Natija: wiring sahi hai, animation WebView mein chalti hai (WebGL2 ho to), lekin sheet + pale rang ki wajah se user ko grey/static mehsoos hota hai. Ye bug kam, presentation ka masla zyada hai.**

---

## 7. Skills system + MCP

**Skills kahan define hain:** `Mcp22.kt` object Skills (naam purana hai, skills yahin hain) + `Skills24.kt` SkillImport/PdfText. Skills phone par `filesDir/skills/<name>/SKILL.md` (+ helper files, `.vela.json` metadata) mein rehti hain. Frontmatter `name` + `description` lazmi tarz hai.

**Default skills: koi nahi.** App khaali list ke saath aata hai — "No skills yet. Try https://github.com/anthropics/skills" (`Pages22.kt`). Koi bundled/built-in skill nahi hai.

**Install kaise hoti hai (sab asal):**
1. **GitHub URL** — repo, folder (tree), blob/raw SKILL.md, ya koi bhi raw SKILL.md URL. Repo ka zip ek dafa download (codeload), 30 skills tak, har skill 60 files/400KB tak, live log ke saath (`Mcp22.kt` install()).
2. **File import** — SKILL.md/.md/.txt/.zip (andar kai skills)/JSON (`Skills24.kt`).
3. **Document se** — PDF/DOCX/TXT parh kar model se skill likhwana, preview mein edit/keep/discard (`Skills24.kt` generate()).
4. **Haath se likhna** — name/description/instructions form (`Pages22.kt`).
5. Chat mein model khud `install_skill` tool se bhi laga sakta hai (`Artifacts25.kt`).
6. Test button (parsing/description/files check), Update (source URL se dobara), Delete, per-skill on/off, per-bot skill chunna (`Pages22.kt` BotToolsSheet).

**Chat mein istemal:** tools hon to system prompt mein skills ki list + `load_skill`/`read_skill_file` tools; tools na hon to naam match par skill ka body seedha prompt mein (2 tak, 8000 chars) — `Mcp22.kt` prompt()/inline().

**MCP (`Mcp22.kt` + `McpOAuth23.kt`):** asal remote MCP client hai — Streamable HTTP (2025-06-18) + legacy HTTP+SSE fallback, JSON-RPC initialize/tools/list/tools/call, session id, bearer/headers (Vault mein), OAuth DCR+PKCE (loopback redirect walay servers bhi), stdio servers Kairo Linux mein supergateway se HTTP bana kar. Tools chat mein approval gate ke saath aate hain, per-server auto-approve toggle hai.

**Default MCP servers: koi pre-installed nahi.** Lekin one-click catalog mein **26 services** hain (Notion, Linear, Atlassian, GitLab, Sentry, Vercel, Cloudflare, Supabase, Netlify, Neon, Prisma, Hugging Face, PostHog, Canva, Webflow, Wix, Cloudinary, Airtable, monday.com, ClickUp, Todoist, Miro, Intercom, Zapier, Granola, Jam — `McpOAuth23.kt` OneClick), aur MCP page par 3 public servers ke shortcut chips hain (DeepWiki, Context7, Hugging Face). Connect karne par server entry banti hai; pehle se koi server on nahi hota. Payment/finance hosts (Stripe/PayPal/Square/Plaid) purge kar diye jate hain.

---

## 8. Build setup

- **Gradle:** wrapper 8.13 (`gradle/wrapper/` maujood), AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2026.02.01, KSP 2.3.15 (Room). `settings.gradle.kts` mein google()+mavenCentral().
- **SDK:** compileSdk **36**, targetSdk **36**, minSdk 26, Java/Kotlin 17. Build machine par Android SDK platform 36 lazmi hai — na ho to build rukega.
- **versionCode 24, versionName 2.9.3** — `app/build.gradle.kts` mein.
- **sherpa-onnx:** `app/libs/sherpa-onnx-2.0.4.aar` (41 MB) **maujood hai**, dependency lagi hai, ProGuard keep rules bhi hain. Kokoro model APK mein nahi — app ke andar download hota hai.
- **jniLibs:** `libproot.so` + loaders arm64-v8a aur armeabi-v7a dono ke liye maujood; abiFilters bhi yahi do hain (x86 emulator par nahi chalega). `useLegacyPackaging = true` PRoot ke liye sahi hai.
- **Signing:** release keystore `keystore.properties` se parha jata hai jo source mein **nahi hai** (jaiz hai) — baghair is ke release APK unsigned bane ga / install nahi hoga; debug build chalega. Update ke liye wahi purani key lazmi hai warna install-over nahi hoga.
- **Missing:** `local.properties` (SDK path — machine par banana padega), keystore (upar), koi CI workflow source mein nahi. `fx/` mein purane patch/build scripts ka dher hai (50+ .py) — build ke liye zaroori nahi, saaf karne layak hai. `harness/` aur `tests/sse-harness/` alag test code hai.
- **Dependencies sab asal istemal mein hain:** Compose, Haze (glass), OkHttp (WebSocket — Gemini Live/Higgs), Room, security-crypto, commons-compress (Kokoro model unpack).

---

## Sab se badi 5 baatein

1. **App asal hai, demo nahi.** Chat, tools, bots, skills, MCP, Linux, voice call — sab wired hain. Mock code band para hai, user ko fake reply kabhi nahi milta.
2. **Onboarding mein key paste ka field gayab hai** — pehla din sirf OpenRouter/Gemini; Groq ki free key lagane ke liye Settings tak jana padega. Ye sab se bada pehla-tajurba masla hai.
3. **Web search toggle dikhawa hai** — off karne par bhi model search kar sakta hai. Privacy ke lihaz se ye theek karna lazmi hai.
4. **Backend broker bana hai lekin app se kata hua hai** (`fam = null`) — GitHub/Google one-tap sign-in ka poora system dead para hai, jabke worker aur app dono taraf code tayyar hai.
5. **Frost background wired sahi hai, dikhai grey deta hai** — pale rang + 94% opaque sheet aadhi screen dhak leti hai; WebGL2 fail ho to 2D fallback bhi grey hai. Animation hai, nazar kam aati hai.

*Report sirf analysis hai — koi file change nahi ki gayi, koi build nahi chalaya gaya.*
