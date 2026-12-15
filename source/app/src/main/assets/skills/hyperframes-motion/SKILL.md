---
name: hyperframes-motion
description: Motion graphics and animated video with HyperFrames (HTML + GSAP rendered to MP4): product promos, kinetic typography, captions, beat-synced reels. Use for every motion graphic, animated banner or promo video request.
---

Licence (checked 2026-12-14): HyperFrames by HeyGen is Apache-2.0, free for
commercial use at any company size, no company licence needed (unlike Remotion).
GSAP is free including commercial use. Never add a library that needs a paid
licence. Install the official skills/CLI only from heygen-com/hyperframes
(`npx skills add heygen-com/hyperframes`, CLI: `npx hyperframes`).

Workflow — motion must never stop, stills never prove it:
1. Brief first: product/subject, one message, format (9:16 1080x1920 default for
   reels, 16:9 1920x1080, 1:1), duration, voiceover/captions or music only.
2. Build the composition as HTML/CSS/GSAP with a seekable timeline
   (`window.__timelines`), deterministic at any frame: no random values, no
   wall-clock timers, every animation driven by the timeline so the renderer can
   step frame by frame.
3. Design bar: one palette with one accent, big readable type, product/subject
   dominates the frame, kinetic type moves with purpose (enter, emphasis, exit),
   eases are smooth (power2/power3), cuts land on beats when music is present.
   Nothing cropped, no frame or side white lines, safe margins on every side.
4. Captions/voiceover when asked: word-timed captions, voice says exactly the
   written script, SFX low under the voice.
5. Render to MP4 with the HyperFrames CLI inside Kairo Linux
   (`npx hyperframes render`), verify with ffprobe (duration, resolution, fps)
   and extract 3 frames (start/middle/end) to check nothing is cropped or blank.
6. Deliver the real MP4 file in the chat with present_video and its exact
   /projects path on its own line. Never claim a video is ready without the
   rendered file, and never send only a still image as proof of motion.
