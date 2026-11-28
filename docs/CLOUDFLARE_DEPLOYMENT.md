# Cloudflare deployment

## 1. Neon

Apply schema + seed (idempotent; validated against PostgreSQL 16):

```bash
export DATABASE_URL="postgresql://..."
for f in neon-db/migrations/*.sql; do psql "$DATABASE_URL" -f "$f"; done
psql "$DATABASE_URL" -f neon-db/seed.sql
```

## 2. R2

Create `movie-recap-resources` bucket and upload artifacts at the `r2_key` paths
listed in `resources` (seed). SHA-256s must match `resources.sha256` — replace
the `PLACEHOLDER_SHA256_*` seed values with real digests.

## 3. Worker

```bash
cd worker-backend
cp wrangler.toml.example wrangler.toml        # fill account_id, KV, R2 (or use dashboard bindings)
cp .env.example .dev.vars                     # local dev only
wrangler secret put AUTH_TOKEN_SIGNING_SECRET
wrangler secret put AUTH_REFRESH_SIGNING_SECRET
wrangler secret put DATABASE_URL
wrangler secret put TELEGRAM_BOT_TOKEN
wrangler secret put TELEGRAM_WEBHOOK_SECRET
wrangler secret put EMAIL_PROVIDER            # resend or null
wrangler secret put RESEND_API_KEY            # if resend
wrangler secret put AI_INFERENCE_BASE_URL
wrangler secret put AI_INFERENCE_API_KEY
wrangler secret put AI_JOB_CALLBACK_SECRET
wrangler deploy
```

Bindings: `RESOURCES` -> R2 bucket, `RATE_LIMIT` -> KV namespace (fallback is
in-memory). `wrangler.toml.example` contains placeholders only — never commit
real credentials.

## 4. Telegram

After deploy, register the webhook:

```bash
curl -s "https://api.telegram.org/bot<TOKEN>/setWebhook" \
  -d "url=https://<worker>/webhook/telegram&secret_token=<TELEGRAM_WEBHOOK_SECRET>"
```

Add admin numeric Telegram ids to `telegram_admin_allowlist` (seed is empty by
design). Enable **Cloudflare Rate Limiting** in front of `/api/v1` and
`/webhook/telegram`.

## 5. Inference service

Deploy a self-hosted CPU/GPU service exposing:
- `POST /v1/jobs` (submit; auth `Bearer <AI_INFERENCE_API_KEY>`)
- `DELETE /v1/jobs/:id`
- callbacks to `/api/v1/ai/jobs/:id/events` with `X-Job-Callback-Secret`.