# movie-recap-platform

Production-oriented platform for generating AI movie recap short videos on Android.

## Monorepo layout

| Directory | Purpose |
|---|---|
| `android-app/` | Native Android app — Kotlin + Jetpack Compose + Media3 |
| `worker-backend/` | Cloudflare Workers — consumer auth/session/API, Telegram bot control, resource coordination, AI job orchestration |
| `neon-db/` | Neon serverless PostgreSQL — schema, migrations and seed data |
| `docs/` | Architecture, API, deployment and environment documentation |

## Key decisions

- No AssemblyAI. Speech transcription is self-hosted Whisper (e.g. Whisper Large V3 Turbo);
  summarization is mT5 or a suitable model; narration is XTTS-v2.
- AI inference runs on a separate CPU/GPU inference service, never inside Cloudflare Workers.
- Large AI models are **not** bundled into the APK; they are downloaded on-demand after
  device/storage checks, coordinated through the resource manifest (Cloudflare R2 objects,
  Neon metadata).
- WebGL/Three.js is an incremental **live preview** renderer only. Final MP4 rendering stays
  native Android using Media3 (see `android-app/.../editor/engine/VideoExportPipeline.kt`).
- Cloudflare Workers host auth/session/API/orchestration; Neon stores relational metadata;
  Cloudflare R2 stores resource artifacts.

See `docs/` for details.
