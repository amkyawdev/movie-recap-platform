# Environment setup

## Prerequisites

- Node.js >= 18 (worker tests: Node 24 recommended)
- JDK 17 + Android SDK `platforms;android-35` + `build-tools;35.0.0` (Android build)
- Optional: `psql` or Neon project for DB, Cloudflare account for deploy

## Configuration files

- `worker-backend/.env.example` — all placeholders; copy to `.dev.vars` locally.
- `worker-backend/wrangler.toml.example` — bindings example (placeholders only).
- Backend base URL for Android is passed at build time:
  `./gradlew :app:assembleDebug -PBACKEND_BASE_URL=https://<worker-domain>`.
  Never put credentials in `BuildConfig`.

## Run the worker tests

```bash
cd worker-backend
npm install
npm run typecheck   # tsc --noEmit
npm test            # vitest run (auth, telegram, resources, ai, preview-sync)
```

## Apply the database

```bash
export DATABASE_URL="postgresql://..."   # your Neon connection string
for f in neon-db/migrations/*.sql; do psql "$DATABASE_URL" -f "$f"; done
psql "$DATABASE_URL" -f neon-db/seed.sql
```

(Verified against PostgreSQL 16: schema + seed apply cleanly and are idempotent.)

## Android build & tests

```bash
cd android-app
./gradlew :app:assembleDebug -PBACKEND_BASE_URL=https://<worker-domain>
./gradlew :app:unitTest
./gradlew :app:lintDebug
```

## Known blockers (by design, not bugs)

- Email OTP requires a real delivery provider (`EMAIL_PROVIDER=resend` +
  `RESEND_API_KEY`); until then auth endpoints return 501.
- Telegram admin commands require `telegram_admin_allowlist` entries.
- Inference requires the self-hosted service; without
  `AI_INFERENCE_BASE_URL`/`AI_INFERENCE_API_KEY` jobs queue in `retry` with an
  explicit "not configured" reason (stub in tests).
- TTS uses the HuggingFace Inference API (no model artifacts shipped). If new
  non-AI R2 resources are released, they must carry real SHA-256 values.