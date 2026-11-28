# Android integration notes

This module is the native Android app (Kotlin + Compose + Media3). It is the
**only** place that renders the final MP4; the WebGL preview never exports.

## Post-install resource bootstrap

`BootstrapManager.ensurePostInstallResources()` runs after first launch: it fetches
the manifest, preflights network+storage and enqueues essential downloads via
WorkManager. AI model artifacts are downloaded **only on demand** from the
resource screen after explicit user action and storage checks.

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
- `ui/` theme, navigation, auth, account, resource, home screens
- `core/network/` BackendClient, TokenStore, DeviceInfo