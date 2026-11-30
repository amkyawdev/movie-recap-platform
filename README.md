# movie-recap-platform

Production-oriented platform for generating AI movie recap / short videos on
Android, now also a local **Movie Render Studio**: edit a project on-device,
narrate it with TTS, and export MP4 natively with Media3.

## Monorepo layout

| Directory | Purpose |
|---|---|
| `android-app/` | Native Android app — Kotlin + Jetpack Compose + Media3 |
| `worker-backend/` | Cloudflare Workers — consumer auth/session/API, Telegram bot control, resource coordination, AI job orchestration |
| `neon-db/` | Neon serverless PostgreSQL — schema, migrations and seed data |
| `docs/` | Architecture, API, deployment and environment documentation |

## Key decisions

- **No on-device AI model downloads.** AI models are never pulled onto the
  device. TTS runs through the **HuggingFace Inference API** with free/open
  models (e.g. `facebook/mms-tts-mya` for Burmese); other AI (Whisper, mT5,
  XTTS) runs on a separate server inference service, never inside the app.
- Speech transcription is self-hosted Whisper (e.g. Whisper Large V3 Turbo);
  summarization is mT5; server-side narration is XTTS-v2.
- WebGL/Three.js is an incremental **live preview** renderer only. Final MP4
  rendering stays native Android using Media3 Transformer
  (`editor/engine/VideoExportPipeline.kt`).
- Cloudflare Workers host auth/session/API/orchestration; Neon stores metadata;
  R2 stores non-AI resources (fonts, LUTs, transitions, SFX).
- Provider credentials (HuggingFace token, ElevenLabs key) are never baked into
  the app or build config. They are stored with Android-Keystore-backed
  AES-GCM when supplied on-device, and should prefer a server-side vault.

## Android features (vertical slice)

- Onboarding/Get Started with fast startup and a separable resource download
  system (progress / retry / SHA-256 checksums; the app shell works first).
- Email-OTP auth (login/register), session management, Telegram pairing.
- **Movie Editor**: SAF media import (video/audio/image), SRT import/edit/export
  with style controls, clip start/trim/volume/opacity/scale, undo/redo, JSON
  project persistence.
- **TTS Generator**: provider abstraction (HuggingFace free, on-device system
  TTS, ElevenLabs). Myanmar speakers are shown only when the selected provider
  reports them.
- **Render page**: native Media3 export with real Transformer progress,
  cancellation, error handling, and local render history.
- **Settings**: English/Myanmar, light/dark theme, encrypted provider config,
  read-only active user.

## Build & test (Android)

```bash
cd android-app
./gradlew :app:assembleDebug -PBACKEND_BASE_URL=https://<worker-domain>
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

Requires JDK 17+ and Android SDK `platforms;android-35` + `build-tools;35.0.0`
(set `sdk.dir` in `android-app/local.properties` or `ANDROID_HOME`).

## TTS provider limitations (be truthful, no fabricated voices)

- **HuggingFace (free)** — uses `facebook/mms-tts-mya` (public, serverless).
  Needs a Hugging Face token in Settings; reports zero Myanmar voices if none
  configured. Speed/pitch not supported by the inference API.
- **On-device (system TTS)** — uses Android `TextToSpeech`; speed/pitch work.
  Myanmar voices exist only if the OS has a `my` voice installed.
- **ElevenLabs** — optional; Myanmar voices are whatever the connected account
  has labeled Burmese; speed/pitch are not claimed (not supported by its
  classic TTS endpoint).

## Cloudflare Worker / Neon deployment prerequisites

See `docs/CLOUDFLARE_DEPLOYMENT.md` and `docs/ENVIRONMENT_SETUP.md`. Secrets are
set with `wrangler secret put` (never committed). Add the following credentials
as GitHub Actions secrets for CI deployment:

| Secret | Value |
|---|---|
| `BACKEND_BASE_URL` | `https://<worker-domain>` |
| `CLOUDFLARE_API_TOKEN` | Cloudflare API token (Workers edit) |
| `CLOUDFLARE_ACCOUNT_ID` | 32-hex Cloudflare account id |
| `NEON_*` | Neon REST/auth URLs, project & branch ids if REST-backed |

The Worker connects to Neon via a Postgres `DATABASE_URL`; a Neon REST/JWKS URL
alone is not a full connection string.
