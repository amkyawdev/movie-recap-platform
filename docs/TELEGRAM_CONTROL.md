# Telegram control

Telegram is the **account-control / admin interface**, not primary app auth
(the app uses email-OTP from `docs/AUTHENTICATION.md`).

## Linking (secure)

1. Authenticated Android app requests `POST /api/v1/pairing` → 8-char random
   code (no ambiguous chars), 10-min single-use, stored hashed in `pairing_codes`.
2. User sends `/link CODE` to the bot.
3. Worker validates hash/expiry/single-use, links the **numeric Telegram user id**
   to the app account and writes `telegram_links` + audit event.

- **Username is never an identity source** — only `from.id` (numeric) is used.
- Replay/expiry are rejected and logged.

## Commands

User:
- `/start`, `/help`, `/link <CODE>`, `/me`, `/sessions`, `/logout`, `/unlink`

Admin (require **allowlisted numeric Telegram id** AND linked account has
`admin` role server-side):
- `/admin`, `/users`, `/user`, `/ban`, `/unban`, `/revoke`, `/flags`, `/pack`, `/stats`

## Webhook security

- All updates sent to `POST /webhook/telegram` must carry
  `X-Telegram-Bot-Api-Secret-Token` equal to `TELEGRAM_WEBHOOK_SECRET`
  (constant-time compare). Mismatch → `403` + audit event.
- **Update deduplication/idempotency**: each `update_id` is recorded in
  `telegram_update_receipts`; duplicates are acknowledged and skipped.
- Per-user command rate limit; errors are caught and logged, never exposed.

## Never exposed via bot

Passwords, access tokens, refresh tokens, Worker secrets or API keys are never
returned by any command.