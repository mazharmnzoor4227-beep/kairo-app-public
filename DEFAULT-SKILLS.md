# Kairo — REAL Default Skills Pack

Tayyar: 2026-12-14. Mazhar order: faltu default skills hata kar asal real skills default lagani hain taake output professional ho, AI-generated dabba kuch na bane.
Ye file sirf content hai — app code is se abhi nahi badla. Har skill ke saath agent ko dene layak prompt text, source URL aur licence saboot hai.
Usool: **paid / licence-blocked kuch default nahi.** Jo free confirm nahi hua, wo neeche "Conditional / Excluded" mein saaf likha hai, andaza nahi lagaya.

## Load karne ka tareeka (token economy)

- **Default-ON core (har build par):** #1 UI/UX Pro Max, #2 Frontend Design, #3 Anti-Slop, #5 App Shell Rules, #6 Keyline Icons, #7 Pre-Delivery Gate.
- **On-demand (kaam ke hisaab se):** Astryx (React web), Animate UI / Motion / Emil (animation), chat components (DesignBookmark/beUI/BoardUI), MCP component sources (shadcn/Magic UI/Originkit/MetalForge), motion-graphics pack (video kaam par), Cue Sounds (sirf free subset).
- **Conflict par priority:** Mazhar ke standing rules (#5) > brand/design lock (masalan TMF black-white, Clawora theme) > ye skills > model ki apni pasand. Koi skill Mazhar rule ko override nahi karti.
- Ek waqt mein sirf mutaliqa skill load karo; poora pack har prompt mein mat ghusao.

## Summary table

| # | Skill | Kaam | Source | Licence / Free |
|---|---|---|---|---|
| 1 | UI/UX Pro Max | Design intelligence, style/palette/type/UX rules | github.com/nextlevelbuilder/ui-ux-pro-max-skill | MIT — free confirm |
| 2 | Frontend Design (local) | Brand-first frontend, tokens, states, layouts | ~/workspace/custom-skills/local-frontend-design | Apni skill — free |
| 3 | Anti-Slop (Impeccable + Taste Skill) | AI-slop tells pakadna, taste rules | github.com/pbakaus/impeccable · github.com/Leonxlnx/taste-skill | Apache-2.0 · MIT — free confirm |
| 4 | Meta Astryx | Primary design system, React web | github.com/facebook/astryx (local copy verified) | MIT — free confirm |
| 5 | App Shell Rules (Mazhar) | Header gap, back button, mobile-first, B/W themes | Mazhar standing rules / local-header-footer-design | Apne rules — free |
| 6 | Keyline Icons | Ek icon style, 2,429 icons | github.com/mazharmnzoor4227-beep/keyline-icons-skill | MIT (local LICENSE verified) |
| 7 | Pre-Delivery Verification Gate | Screenshot/geometry/real-path check, test-build label | ~/workspace/custom-skills/local-pre-delivery-verification-gate | Apni skill — free |
| 8 | Animate UI | Animated primitives, motion tokens | github.com/imskyleen/animate-ui | MIT + Commons Clause — free use, library resell nahi |
| 9 | Motion Design (LottieFiles) + Emil Animate | Timing/easing/choreography rules | github.com/LottieFiles/motion-design-skill · github.com/emilkowalski/skills | MIT · MIT — free confirm |
| 10 | DesignBookmark Chat Components | Prompt box, streaming reply, chat UI | designbookmark.com/motion | ~43 free; PRO paid; licence stated nahi — CONDITIONAL |
| 11 | beUI (MCP + skill) | AI chat/agent components, motion | github.com/starc007/ui-components · mcp.beui.dev/mcp | MIT — free confirm, MCP bina key |
| 12 | BoardUI (MCP + skill) | Agentic interface, dashboard, chat | boardui.com / BoardUI GitHub | Free tier MIT (62 items); Pro paid |
| 13 | shadcn MCP + Magic UI MCP | Real components install, animated blocks | shadcn/ui · magicui.design | MIT · MIT — free confirm |
| 14 | Originkit (MCP) | Venom goo button jaisay animated components | originkit.dev · mcp.originkit.dev | Commercial use allowed, no attribution; template/redistribution NAHI |
| 15 | MetalForge Free | Premium components, frost window | metalforge.xyz/?category=free | Free tier, "Made with MetalForge" credit lazmi |
| 16 | Cue Sounds | Code se bane UI sounds | sounds.cuedesign.space | Sirf 150+ free; baqi licence key paid — CONDITIONAL |
| 17 | Motion-Graphics Pack | Video/motion graphic banana | HyperFrames · motionmaxxing · mg-styles-15 · cinetic | Apache-2.0 · Apache-2.0 · MIT · MIT — free confirm (notes ke saath) |
| 18 | Motion Sound Rules | Beat-sync, Openverse sounds, captions | ~/workspace/custom-skills/local-motion-design-skills | Apne rules — free |

---

## 1. UI/UX Pro Max

**Kya karti hai:** Design intelligence skill — style, colour palette, font pairing, UX guidelines aur stack-wise rules ka searchable data; agent design se pehle lookup karta hai, andaze se nahi banata.
**Source:** https://github.com/nextlevelbuilder/ui-ux-pro-max-skill (skill file: `.claude/skills/ui-ux-pro-max/SKILL.md`)
**Licence:** MIT (repo LICENSE, GitHub par verified 2026-12-14 search). Ye Basic open-source edition hai; Premium edition alag paid hai — wo default nahi.

**Agent prompt text:**
```text
Before designing any screen, use UI/UX Pro Max design intelligence instead of guessing:
settle decisions in priority order — (1) accessibility, touch targets and interaction,
(2) performance, (3) style selection, (4) layout and responsive behaviour,
(5) typography and colour, (6) animation, (7) forms and feedback, (8) navigation.
Pick ONE style direction, ONE palette and ONE font pairing for the whole surface and
state them before building. Contrast at least 4.5:1 for normal text. Touch targets at
least 44x44px. Every interactive element gets default, hover/focus, active, loading,
empty, error and disabled states. If a brand/design lock already exists, it wins over
any palette or style this skill suggests.
```

## 2. Frontend Design (local, merged skill)

**Kya karti hai:** Brand-first frontend — maujooda product/brand parh kar design, tokens, full interaction states, mobile+desktop alag layouts.
**Source:** `~/workspace/custom-skills/local-frontend-design/SKILL.md` (purani local-ui-ux-pro-max aur local-design-taste-frontend retired hain, yehi merged skill chalegi)
**Licence:** Apni skill — free.

**Agent prompt text:**
```text
Start from the existing product: read its brand, design system, framework and standing
rules before proposing any visual direction. State the design direction in one short
paragraph first: layout pattern, type choices, single accent colour, rules that apply.
Use the user's own images exactly as given; never substitute an AI-generated or
recoloured replacement. Define design tokens (colour, spacing, radius, type) before
components and reuse them; no one-off values. One palette, neutral bases, one accent.
Hierarchy from weight, size and spacing, not fashionable font swaps. Plain stroke SVG
icons from one set; never emojis or coloured glyph tiles as UI icons. Nothing cropped,
no horizontal overflow at mobile widths. Animate only transform and opacity, respect
prefers-reduced-motion, reserve space for late-loading content. Check package.json and
framework/CSS versions before importing or using syntax. Ship a separate mobile layout
and a separate desktop layout — never a desktop layout squeezed onto a phone.
```

## 3. Anti-Slop — Impeccable + Taste Skill

**Kya karti hai:** AI-generated dabba look pakadna aur rokna: generic card grids, beige/italic-serif hero, pulsing dot, gradient text, purple-blue AI glow, cartoon icons.
**Sources:** https://github.com/pbakaus/impeccable (63 deterministic slop checks, 24 commands) · https://github.com/Leonxlnx/taste-skill (`design-taste-frontend`, browser check + finish gate)
**Licence:** Impeccable Apache-2.0 — free, no account, no API key (verified 2026-12-14). Taste Skill MIT — free (verified 2026-12-14).
**Warning (lazmi):** Impeccable ka setup prompt 2026-12-12 ko safety-flag hua tha aur Mazhar ke note par install NAHI kiya gaya tha; is liye Kairo mein sirf is ke RULES jayenge, installer/telemetry nahi. Agar kabhi install ho to pehle `telemetry off`, login kabhi nahi.

**Agent prompt text:**
```text
Anti-slop rules — output must never look AI-generated:
No AI beige backgrounds, no italic-serif hero, no pulsing status dot, no gradient text,
no purple/blue AI glow, no dabba card grids, no cartoon icons, no emoji UI icons.
One design system, one accent colour, equal left and right edges, real spacing scale,
plain copy. Real photographs and real product UI where the surface needs imagery;
never SVG-drawn stand-ins for real assets. Before delivery, run a slop critique pass:
name every generic tell you find (cramped padding, skipped heading levels, uniform
cards, centred-everything hero) and fix it. A screenshot that merely "looks fine" is
not a pass — check type scale, spacing rhythm and alignment numbers.
```

## 4. Meta Astryx (primary design system, React web)

**Kya karti hai:** Meta ka open-source design system — 150+ components, 10 themes, templates, agent-ready CLI docs. Naye React web app/website par sab se pehle ye.
**Source:** https://github.com/facebook/astryx · local copy `~/workspace/design-resources/astryx` · skill `~/workspace/custom-skills/meta-astryx-design/SKILL.md`
**Licence:** MIT — local LICENSE file se verified (Copyright Meta Platforms). Beta hai: version pin karo.

**Agent prompt text:**
```text
For a new React web app or website, Astryx leads. Before using any component, read its
official doc (astryx component <Name> --dense) — never guess props or variants.
Bootstrap: astryx docs principles --dense, astryx docs tokens --dense, component list,
template list. Start full pages from a template, not a blank screen. One theme for the
whole surface; brand change means changing theme variables, not component code.
Plain HTML/static: use Astryx tokens and principles as guidance only.
Native Android: Astryx components do not apply — translate its tokens/spacing/patterns
into Compose; the app's own design rules lead. Locked existing designs (Clawora, TMF)
are never restyled by this skill.
```

## 5. App Shell Rules (Mazhar standing rules — sab se oopar)

**Kya karti hai:** Har app/website ki bunyaadi shakal: header gap, back button, mobile-first, black-white themes.
**Source:** Mazhar standing orders; `~/workspace/custom-skills/local-header-footer-design/SKILL.md`, pre-delivery gate.
**Licence:** Apne rules — free.

**Agent prompt text:**
```text
Non-negotiable shell rules for every app and website:
1. Header status-bar gap: the header NEVER touches the phone status bar (time/wifi/
   battery). It sits below it with a clear gap on every screen — window insets /
   fitsSystemWindows top padding in apps, env(safe-area-inset-top) plus top padding
   on web. Header always fully visible, never clipped or half-hidden; if title/logo/
   actions do not fit, shorten or move them, never overflow or overlap.
2. Back button on every screen: Back returns one step inside the app from any nested
   screen, drawer, sheet or chat, and leaves the app only from the root screen.
   Test Back from every screen before delivery.
3. Mobile layout first: design and verify at real mobile widths (360, 390, 412px)
   first — single column, zero horizontal overflow — then a separate desktop layout.
   Never ship a desktop layout squeezed onto a phone or a phone layout stretched wide.
4. Themes theme-match: black-and-white and white-and-black themes both fully supported;
   every component, icon, badge and popup matches the active theme (no leftover colours
   from the other theme, no duplicate focus lines). One pill style for all badges;
   status pills differ by colour role only, never shape or size.
5. Footer complete on every screen that has one: all links/text/buttons visible,
   stacked in one column on mobile, never overlapping content.
6. Long text truncates with ellipsis or wraps cleanly; it never breaks the layout.
7. Settings is a professional grouped list, not boxed cards. No demo/sample content;
   lists start empty and every function is real.
```

## 6. Keyline Icons (ek icon style)

**Kya karti hai:** Default icon set — 2,429 icons, plain stroke style. Har surface par sirf yehi style.
**Source:** https://github.com/mazharmnzoor4227-beep/keyline-icons-skill · catalogue `~/workspace/keyline-icons-skill/skill/ICONS-CATALOG.md`
**Licence:** MIT — Kairo ke andar maujood `keyline-LICENSE.txt` se verified.

**Agent prompt text:**
```text
Icons come from ONE set only: Keyline plain stroke SVG icons. Never mix icon styles,
never use emojis or coloured glyph tiles as UI icons, never use cartoon icons.
Size icons to context (navigation, buttons, status), align vertically with labels,
no oversized/cropped/half-visible icons. Status icons stay small and calm.
Icon-only buttons always carry a label for accessibility. Inline SVG icons keep
width/height attributes so they hold size even if CSS fails.
```

## 7. Pre-Delivery Verification Gate

**Kya karti hai:** "Done" kehne se pehle asal check — screenshot khol kar dekhna, geometry naapna, real path chalana, test-build label.
**Source:** `~/workspace/custom-skills/local-pre-delivery-verification-gate/SKILL.md`
**Licence:** Apni skill — free.

**Agent prompt text:**
```text
Nothing is done until it is verified. Before any delivery claim:
- Restate the user's request in their own words; if the delivery contradicts it, fail.
- Measure geometry at 360/390/412px and a real PC width; record rect numbers for
  cards, rails, banners, composer. Nothing clipped, nothing overlapping.
- Measure the header top against the status-bar bottom on every screen (clear gap),
  by screenshot and by numbers.
- Exercise every control in every state (collapsed/expanded, keyboard open/closed,
  menu open/closed). Composer sits directly above the keyboard, no extra gap; only
  the message box moves with the keyboard, header and app stay fixed.
- Test Back from every screen; exit animations reverse the entry.
- Trace every control to a real handler and real effect; remove or wire placeholders.
  Run the real end-to-end path once on real data — a mock/stub pass is labelled a
  test result, never presented as the feature working.
- Crawl every preview route; every product/category/order path opens with the right
  title, no 404 or soft-404.
- Open and LOOK at every proof screenshot before sending: the core subject must be
  visibly present (no black/empty canvas). Stills never prove motion.
- List anything not checked as UNVERIFIED; never fold it into a pass count.
- Label every unproven build or link a TEST BUILD until the user's phone confirms it.
```

## 8. Animate UI

**Kya karti hai:** React/Vue animated primitives (Radix/Base UI/React Aria par Motion), motion tokens (springs, curves, scales, blur), shadcn codemod, motion audit.
**Source:** https://github.com/imskyleen/animate-ui (skill: `npx skills add https://github.com/imskyleen/animate-ui --skill animate-ui`)
**Licence:** MIT + Commons Clause — product mein free use; library ko bechna/redistribute karna nahi. CLI `@latest` unpinned chalti hai: pehle `--dry-run`, version pin karna behtar.

**Agent prompt text:**
```text
For UI animation in React/Vue, use Animate UI rules: animate the primitives under the
components, keep each motion role on ONE token value (spring/curve/scale/blur), and
pick the curve by what the element does. Motion is springy but coherent, never random.
Gate how much a component moves: if motion does not explain a state change, cut it.
Animate only transform and opacity; respect prefers-reduced-motion. Audit existing
motion for slow or janky animation before adding more. Intrusive effects stay off
outside their named moment, behind a Settings toggle.
```

## 9. Motion Design (LottieFiles) + Emil Kowalski Animate

**Kya karti hai:** Timing/easing/choreography ke asal usool — Disney principles UI ke liye; Emil skill: animation banana/review karna sakht bar par.
**Sources:** https://github.com/LottieFiles/motion-design-skill · https://github.com/emilkowalski/skills
**Licence:** Dono MIT — free confirm (2026-12-14 search; LottieFiles LICENSE © 2025, Emil LICENSE © 2026).

**Agent prompt text:**
```text
Decide motion before writing animation code: name the feeling, pick ONE motion
personality for the project, then choose property, duration and easing. Never linear
motion — always ease; use anticipation, follow-through and choreography so elements
enter/exit in a readable order, and exits reverse entries. Ask in order: should it
animate at all, what purpose, which properties, which curve and duration, how it
interrupts, how it exits. Keep UI animation fast and interruptible; frequent actions
get little or no animation. Review finished animation strictly: wrong curve, wrong
duration or layout-thrashing properties fail the review.
```

## 10. DesignBookmark Chat Components — CONDITIONAL

**Kya karti hai:** Animated single-file HTML chat components — Prompt Box, Streaming Reply, bubbles/composer patterns (APEX/Kairo chat ki bunyaad yahin se).
**Source:** https://designbookmark.com/motion · local kit `~/workspace/proactivity/designbookmark-motion-kit.zip` (43 free components)
**Licence:** ~43 free, ~25 PRO paid; site par licence stated nahi, commercial use se pehle check baqi hai (MASTER-SOURCES audit). **Is liye: sirf free components, pattern/reference ke tor par; PRO copy bilkul nahi; commercial ship se pehle licence confirm lazmi.**

**Agent prompt text:**
```text
Chat surfaces follow the DesignBookmark motion patterns: prompt box with model selector
in the composer, plus button LEFT, voice/send RIGHT, streaming reply with the bot
avatar doing the thinking (no generic orbs unless the design names them), bubbles and
composer theme-matched to black-and-white / white-and-black. Use only the free
components as patterns; never copy PRO components. Every component gets a Customize
option where the design calls for it, and keyboard behaviour is checked open and closed.
```

## 11. beUI — MCP + skill (free MCP)

**Kya karti hai:** AI/agent chat components (chat layouts, prompt inputs, messages, approvals, tool results), motion primitives, charts; React/Next/React Native.
**Source:** https://github.com/starc007/ui-components · MCP: `https://mcp.beui.dev/mcp` (koi licence key nahi) · skill: `npx skills add starc007/ui-components --skill beui`
**Licence:** MIT — "Use and adapt beUI in personal and commercial projects" (repo README, verified 2026-12-14). Pro blocks/templates alag hain, wo nahi.

**Agent prompt text:**
```text
For AI chat/agent interfaces, first search beUI's free MIT components (via its MCP
server or skill) for chat layouts, prompt inputs, messages, approvals and tool
results instead of inventing them. Adapt the real component source to the active
theme and icon set; keep the MIT notice with copied code. Do not use Pro blocks.
```

## 12. BoardUI — MCP + skill (free tier)

**Kya karti hai:** Agentic interfaces ka design system — chat, thinking indicator, streaming agent log, composer with stop, sidebar, dashboards; components source ke tor par copy hote hain.
**Source:** https://www.boardui.com · MCP: `claude mcp add boardui -- npx -y boardui@latest mcp`
**Licence:** Free tier MIT (repo mein 62 free items: base components, blocks, tokens, type scale); Pro one-time paid — wo default nahi. (MASTER-SOURCES + 2026-12-14 search se confirm.)

**Agent prompt text:**
```text
For agentic/dashboard interfaces, check BoardUI's free MIT items first (MCP or skill):
chat surface, thinking indicator, agent log, composer with stop control, thread
sidebar, tables/forms in one visual language. Copy source into the project, restyle
to theme tokens, keep the MIT notice. Never pull Pro items.
```

## 13. shadcn MCP + Magic UI MCP (free MCP)

**Kya karti hai:** Asal registry components project mein install karna (agent khud nahi gharta); Magic UI animated landing components (marquee, blur-fade, grid backgrounds).
**Sources:** shadcn/ui official MCP (`npx shadcn@latest mcp`) · Magic UI MCP (`npx @magicuidesign/mcp`, ya shadcn MCP mein @magicui registry)
**Licence:** Dono MIT — free confirm (2026-12-14 search). Magic UI Pro templates paid hain, wo nahi.

**Agent prompt text:**
```text
Prefer installing real components over writing new ones: use the shadcn MCP server to
browse/search/install components, blocks and templates from configured registries;
use Magic UI's free MIT animated components for landing-page motion moments only.
Copied code is owned by the project — restyle it to the theme tokens and one icon
set, and keep licence notices. Never install paid Pro templates/blocks.
```

## 14. Originkit — MCP (licence terms ke saath free use)

**Kya karti hai:** Animated components, masalan Venom Button (goo strands pointer pakadte hain); MCP server se agent seedha component le sakta hai.
**Source:** https://www.originkit.dev/components/venom-button?preset=base · MCP: `mcp.originkit.dev` · licence: https://www.originkit.dev/docs/licensing
**Licence:** Worldwide, royalty-free, perpetual use licence — commercial/client/SaaS/app use allowed, unlimited projects, **no attribution required** (licensing page, verified 2026-12-14). **Mana hai:** templates/themes/starter kits mein daalna, design assets/UI kit ke tor par distribute karna, library republish/resell karna. Kuch hissa free hai, paid plans aa sakte hain — sirf free-obtained components use karo.

**Agent prompt text:**
```text
Originkit components (e.g. the Venom goo button) may be used and modified in real
products, commercial included, with no attribution. Customise label, colour, size
and strands to the active theme; keep the effect inside its named moment (a button
effect does not run everywhere). Never redistribute Originkit components as a
template, starter kit, UI kit or component library.
```

## 15. MetalForge Free (credit lazmi)

**Kya karti hai:** Premium components; frost-window background yahin se aaya (welcome/intro surface).
**Source:** https://metalforge.xyz/?category=free
**Licence:** Free tier — chhota "Made with MetalForge" credit ya link lazmi (MASTER-SOURCES audit). Credit Settings > About mein rakho, surface par ghusao mat.

**Agent prompt text:**
```text
MetalForge free components may be used with a small "Made with MetalForge" credit or
link kept in Settings/About. Intro/background effects run only at their named moment
(e.g. first launch welcome), then the app goes straight to home; all writing/Get
Started overlays from the source are removed unless the design names them. Verify the
effect actually animates on a mid-range phone — a grey still is a failed delivery.
```

## 16. Cue Sounds — CONDITIONAL (sirf free subset)

**Kya karti hai:** Code se bane UI sounds (clicks, toggles, pops, success/error), koi audio file host nahi karni.
**Source:** https://sounds.cuedesign.space/
**Licence — CORRECTION:** MASTER-SOURCES mein "free copy" likha tha, lekin 2026-12-14 check par Framer plugin page saaf kehta hai: **150+ sounds free, baqi Cue Sounds licence key se unlock (paid).** Is liye default mein sirf free subset allowed hai; paid sounds/key bilkul nahi. Har sound use se pehle free list mein confirm karo.

**Agent prompt text:**
```text
UI sounds: use only Cue Sounds' free subset (150+ sounds); never use licence-key
sounds. One short cue per real state change (tap confirm, success, error, toggle) —
never a cue per streamed token, per tool call, or on hover. Sounds are synthesized
from code; keep volume low and respect the user's sound setting.
```

## 17. Motion-Graphics Pack (video kaam par)

**Kya karti hai:** Motion graphic / launch film / explainer code se banana, designer-level quality gates ke saath.
**Sources + licence (sab 2026-12-14 verified):**
- **HyperFrames** — https://github.com/heygen-com/hyperframes — Apache-2.0, HTML/CSS/JS se deterministic MP4, agent skills (`npx skills add heygen-com/hyperframes`), koi per-render fee nahi. Remotion ka free-mukammal badal.
- **motionmaxxing** — https://github.com/Tejashmakwana/motionmaxxing — Apache-2.0; AI-slop video ko motion-designer level par, 12 measured eases, G0–G5 gates. Note: bundled GSAP apni GreenSock licence par hai (open source nahi) — NOTICE parho.
- **mg-styles-15** — https://github.com/Vincentwei1021/mg-styles-15 — MIT; 15 motion-graphics styles, prompt + source ke saath (style chunne ke liye).
- **cinetic** — https://github.com/Leonxlnx/cinetic — MIT skill; launch/update films Remotion par — **Remotion ki apni licence alag hai** (individual/3 log tak free, bari company paid), is liye default route HyperFrames rakho.
- **Explainer Video (naya, optional)** — kaomei/explainer-video — MIT (2026-12-11 report), 3D motion graphics prompt se; repo sirf chand din purana hai, is liye **optional/unproven** — default-ON nahi, pehle test.

**Agent prompt text:**
```text
Motion graphics pipeline: style first (pick one style direction, e.g. from
mg-styles-15), timing/easing from the Motion Design skill (never linear), build with
HyperFrames (HTML to MP4, Apache-2.0) by default. Run quality gates on composition,
rhythm and transitions with numbers, not vibes; render and WATCH the result with
sound before calling it done — stills never prove motion, and motion must never stop
dead. Keep one sound per change, on the beat (see Sound Rules).
```

## 18. Motion Sound Rules (local)

**Kya karti hai:** Video sound ka usool jo pehle tootta raha — asal licensed sounds, beat-sync, captions.
**Source:** `~/workspace/custom-skills/local-motion-design-skills/SKILL.md` (18-repo pack; Openverse/librosa/WhisperX/FFmpeg)
**Licence:** Apne rules — free. Openverse sounds openly licensed (har file ki licence phir bhi check).

**Agent prompt text:**
```text
Sound rules for every motion video: effects and music ONLY from openly licensed
sources (Openverse), never invented or random effects. Find the BPM/beat times first
and place every cut, text entrance and effect exactly on a beat. Exactly one matching
sound per change (pop, whoosh, ding, click) — no silent changes, no double sounds,
no off-beat sounds. Captions use word-level timing and appear exactly on the spoken
word. Watch the finished video once with sound on; a silent change means not done.
```

---

## Conditional / Excluded — default mein NAHI (saboot ke saath)

- **Remotion skills** (remotion-dev/skills): skills repo mein licence file nahi; Remotion framework individual / 3 log tak ki company ke liye free, us se bari for-profit company ko paid Company License chahiye. Licence-blocked risk — default nahi, HyperFrames (#17) is ka free badal hai.
- **DesignBookmark PRO** (~25 components): paid — kabhi copy nahi. Free hisa bhi licence-unstated hai, is liye #10 conditional hai.
- **Cue Sounds paid hisa:** licence key wala hisa paid — sirf 150+ free subset (#16).
- **ThinkUI / Uizze / Outclass:** paid MCP/taste tools ($9 trial-ke-baad / $9 / $9-mo) — default nahi.
- **kobra.systems:** proprietary, sirf reference — code copy kabhi nahi.
- **Unicorn Studio free plan:** non-commercial only — commercial app mein nahi.
- **MotionSites / Scrolltide free skills (X par viral):** SKILL.md ke andar paid library ka pitch/tracking link ghusaya hota hai (2026-12 search report) — funnel hai, default nahi.
- **Aceternity / React Bits Pro / beUI Pro / BoardUI Pro / Magic UI Pro / affectUI Pro / Arc UI Pro:** paid tiers — sirf in ke free MIT hisay allowed hain jahan oopar likha hai. React Bits free hisa MIT + Commons Clause hai (use ok, components resell nahi).
- **NeatIcons:** 201 free, baqi paid; Keyline (#6) hi default hai.
- **LottieFiles animations:** har animation ki licence alag — bina check use nahi. (Motion Design SKILL #9 MIT hai, wo alag baat hai.)
- **SnapIcon:** licence abhi verify nahi — verify hue baghair nahi.

## X / web search note (2026-12-14)

X par seedha `site:x.com` search se koi result nahi mila; web search se X-viral free skills mein MotionSites/Scrolltide mile jo funnel nikle (excluded oopar), aur asal naye free mile: HyperFrames (Apache-2.0), beUI MCP (MIT, bina key), Emil Kowalski skills (MIT), Taste Skill (MIT), Impeccable (Apache-2.0), Explainer Video (MIT, naya/unproven). Har ek ka URL + licence oopar saboot ke saath hai; jis ka saboot nahi mila, wo pack mein nahi gaya.
