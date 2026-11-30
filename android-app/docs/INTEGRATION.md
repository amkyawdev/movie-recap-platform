# Android integration notes

This module is the native Android app (Kotlin + Compose + Media3). It is the
**only** place that renders the final MP4; the WebGL preview never exports.

## Post-install resource bootstrap

`BootstrapManager.ensurePostInstallResources()` runs after first launch: it fetches
the manifest, preflights network+storage and enqueues essential downloads via
WorkManager. **AI models are never downloaded to the device** — the downloader
rejects `kind == "model"` resources; TTS runs through the HuggingFace Inference
API (`tts/HuggingFaceTtsProvider.kt`, model `facebook/mms-tts-mya`).

## Security

- Credentials never appear in source/build config; the backend base URL comes
  from `-PBACKEND_BASE_URL`. Access/refresh tokens live in a gitignored
  DataStore and are used only with the backend `/api/v1` endpoints.
- WebView: `assets/webgl-preview/` only, navigation locked, one allowlisted
  `@JavascriptInterface` callback, size-limited JSON messages.

## Build (exact commands)

```bash
cd android-app
./gradlew :app:assembleDebug -PBACKEND_BASE_URL=https://<worker-domain>
./gradlew :app:unitTest
./gradlew :app:lintDebug
```

## Where things live (mirrors the required module layout)

- `bootstrap/` BootstrapManager
- `downloader/` Resource*.kt (manifest, download, worker, installer, registry, version, cleanup, integrity)
- `flags/` FeatureFlags
- `editor/manual/` ManualEditScreen
- `editor/autorecap/` AutoRecapController + Screen
- `editor/engine/` VideoExportPipeline (Media3)
- `editor/livepreview/` LivePreviewScreen, WebGLBridge, PreviewSyncManager, PreviewState, PreviewTimelineRepository
- `editor/srt/` SrtParser, SrtTime (tolerant SRT parse/format)
- `editor/project/` MediaProject, ProjectClip, EditSession (undo/redo), ProjectRepository
- `render/` RenderStateMachine, RenderHistory, RenderHistoryStore, RenderController
- `tts/` TtsProvider abstraction, HuggingFaceTtsProvider, DeviceTtsProvider, ElevenLabsTtsProvider
- `media/import/` MediaImporter (SAF persist-read helpers)
- `core/security/` KeystorePrefs (Android-Keystore AES-GCM for tokens)
- `ui/` theme, navigation, onboarding, auth, account, resource, home, editor, tts, render, settings screens
- `core/network/` BackendClient, TokenStore, DeviceInfo
- `core/settings/` AppSettings (DataStore locale/theme/onboarding)