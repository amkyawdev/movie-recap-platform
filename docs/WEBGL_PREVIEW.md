# WebGL incremental live preview

The WebGL/Three.js (WebGL 2) preview inside a WebView is **an incremental live
preview only** — it never produces the final video.

## Asset set (`android-app/app/src/main/assets/webgl-preview/`)

- `index.html`, `vendor/` (Three.js must be vendored; no CDN at runtime)
- `timeline.js` — pure, shared timeline model (UMD): incremental updates,
  cue/scene/clip lookup, segment table.
- `renderer.js`, `scene-manager.js`, `effects.js`, `subtitle-renderer.js`,
  `audio-sync.js`, `shaders/`.

## Incremental updates

Progress of the AI pipeline is mirrored into the preview as it happens:
1. after transcription -> subtitle cues;
2. after scene analysis -> scenes + transitions;
3. after narration -> audio tracks;
4. after effects -> motion/effects;
5. Kotlin timeline changes -> push state to WebGL (arrays replaced wholesale).

## Bridge (narrow & secure)

- Kotlin -> JS: `evaluateJavascript` only calls `PreviewBridge.applyUpdate / play /
  pause / seek / setPlaybackRate / resize / destroy`.
- JS -> Kotlin: exactly one `@JavascriptInterface` method `onPreviewEvent(type, payload)`
  with a strict event allowlist. No auth tokens or unrestricted native methods
  are exposed; navigation is locked to `file:///android_asset/webgl-preview/`.
- Payloads are size-limited and JSON-validated.

## Preview/export parity

Both sides consume the same `PreviewTimeline` (shared config: scenes, cues,
audio, effects, transitions) so values stay reviewable. Known parity limits:
WebGL renders low-res placeholder cards and approximate motion; the native
Media3 export uses full-res source frames and real transitions. Visual parity is
approximate by design (see `docs/ARCHITECTURE.md` and
`editor/TimelineModels.kt`).

## Tests

The pure timeline model is unit-tested (transcription->scenes->narration->ready,
seek/sync) in `worker-backend/test/webgl-preview-sync.test.ts`.