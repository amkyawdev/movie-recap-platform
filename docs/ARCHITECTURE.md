# Architecture

## System overview

```
+---------------------+      HTTPS      +--------------------------------------+
|  android-app         | ------------>  |  worker-backend (Cloudflare Workers) |
|  Kotlin/Compose      |                |  auth · sessions · RBAC · audit      |
|  Media3              | <------------  |  telegram bot control                |
+----------+-----------+                |  resource manifest + R2 downloads    |
           | WebGL preview (WebView)    |  AI job orchestration                |
           +----------------------------+--------------------+----------------+
                                                              |
                                                     Neon (serverless PG)  R2 (objects)
                                                              |
                                              self-hosted AI inference
                                              (Whisper · mT5 · XTTS-v2 · vision)
                                              NEVER inside Cloudflare Workers
```

## Service responsibilities

| Component | Responsibility |
|---|---|
| Android app | UI, post-install resource downloads (WorkManager), timeline state, WebGL incremental preview, **native Media3 MP4 export** |
| Cloudflare Worker | Consumer auth/session/API, Telegram control RBAC, resource manifest + signed download URLs, AI job orchestration, audit |
| Neon | Relational metadata: users, sessions, roles, pairing codes, telegram links, resources, AI jobs, audit, feature flags |
| Cloudflare R2 | Resource artifacts (LUTs, transitions, SFX, fonts, templates) |
| Inference service | Whisper transcription, mT5 summarization, XTTS-v2 narration, vision frame analysis |

## Key non-negotiables honored

- **No AssemblyAI** anywhere.
- **Models are configurable** (`resource_packs` + `model_ids` on jobs); choices are
  validated against reviewed specs (`ModelLicenseValidator`, `docs/AI_RECAP_PIPELINE.md`).
- **No on-device model downloads at all.** AI (including TTS) runs via the
  backend / HuggingFace Inference API (free open models, e.g. `facebook/mms-tts-mya`).
  The app never stores model artifacts, so R2 carries only non-AI resources.
- **Inference never runs in Workers.** The Worker only creates jobs and receives
  authenticated callbacks from the inference service.
- **WebGL preview is not the export.** Preview is an approximation; final MP4 is
  rendered by `android-app/.../editor/engine/VideoExportPipeline.kt` (Media3 Transformer).
- **No secrets in client bundles.** Worker signing keys, the bot token, DB
  credentials and R2 credentials exist only in Worker secrets / `.dev.vars`.

## Repository map

- `android-app/` — Kotlin + Compose + Media3 (see `android-app/docs/INTEGRATION.md`)
- `worker-backend/` — TypeScript Worker (`src/`), vitest suite, wrangler example
- `neon-db/` — schema.sql, migration 001, seed.sql (idempotent)
- `docs/` — this documentation set