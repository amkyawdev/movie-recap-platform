# Resource downloads (post-install)

## Flow

```
install -> BootstrapManager.ensurePostInstallResources()
        -> GET /api/v1/resources/manifest   (public, or authenticated for AI)
        -> preflight (network + storage)
        -> enqueue essential downloads via WorkManager (ResourceDownloadWorker)
        -> optional / AI on demand
```

## Manifest & Auth

- `GET /api/v1/resources/manifest`:
  - anonymous -> only `essential`/`optional` public resources;
  - authenticated -> also private resources.
- Each resource ships `version`, `sizeBytes`, `sha256`, `requires`, and a
  **short-lived signed download URL** (HMAC over `resource:version:expiry`).
  The R2 key is never exposed to the client.
- `GET /api/v1/resources/:id/download` streams from R2 with **HTTP Range**
  support (resumable) and returns `X-Content-Sha256` for verification.

## Android downloads

`android-app/.../downloader/`:
- `ResourceManifestClient` — fetch manifest/version.
- `FileIntegrityVerifier` — SHA-256 (never activates unverified files).
- `ResourceVersionManager` — manifest vs installed version.
- `ResourceInstaller` — **atomic activation**: staging file is moved into the
  active dir, then the registry snapshot is updated. Crash-safe. Rollback by
  restoring a previous registry snapshot.
- `ResourceRegistry` — immutable snapshot JSON under `filesDir/resources/`.
- `ResourceDownloadManager` — Range resume (`bytes=<n>-`), progress,
  cooperative cancellation, verify -> install.
- `ResourceDownloadWorker` — WorkManager background job with network + battery
  constraints and retry/backoff (max 3 attempts), `enqueueUniqueWork`.
- `ResourceCleanupManager` — stage cleanup + free-space checks.
- `ResourceManager` — facade used by UI and bootstrap.

## Rules

- Downloads never execute downloaded files as code (parameters only, verified).
- AI models are NOT downloaded to the device; TTS runs over the HuggingFace
Inference API with free/open models. Non-AI resources are downloaded **on demand** only, after
  `preflightChecks` (storage) and explicit user action.
- Version updates replace the active version atomically; failures leave the
  previous active version intact.