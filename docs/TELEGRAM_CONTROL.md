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

## Interactive inline menus

Invoking `/start` (and `/help`) renders a **navigable main menu** as an inline
keyboard instead of a plain text reply:

- Account row: `👤 Account` (`/me`), `📱 Sessions` (`/sessions`)
- Session row: `🚪 Logout` (`/logout`), `🔗 Unlink` (`/unlink`)
- Admin row (only when the sender is an allowlisted admin): `🛡️ Admin panel`
  (`/admin`), `👥 Users` (`/users`), `📊 Stats` (`/stats`)
- Footer: `ℹ️ Help` (`/help`)

`/admin` opens the admin panel keyboard (Users, Stats, Flags, Packs, back to the
main menu).

Every button posts a `callback_query` with `callback_data` of the form
`cmd:<command>`. The Worker answers the callback, runs the command, and **edits
the same message in place** with the result plus a navigation keyboard — fully
tap-through, no typing needed. Inline buttons never bypass the allowlist/role
guard; the same `requireAdmin` checks run regardless of whether a command comes
from text or a button.

## Registration approval (Telegram = review console)

New registrations go through an **approval gate** (feature flag
`registration_requires_approval`, default **on** in the Neon seed):

1. A user registers (email-OTP `verify-otp`). The worker creates the account
   with status **`pending`** and does **not** issue a session.
2. The worker notifies **every allowlisted admin** on Telegram with the user
   id + email and two inline buttons: `✅ Approve` / `❌ Reject`.
3. The operator cross-checks the registration against the Neon `users` table,
   then either accepts or removes it.

Commands (admin only):
- `/pending` — list accounts awaiting approval
- `/approve <id|email>` — set status `active` (user can then sign in)
- `/reject <id|email>` — set status `deleted` and unlink Telegram

The inline `approve:<userId>` / `reject:<userId>` buttons map to the same
actions, so a registration can be approved or removed straight from the
notification. Auth is gated end-to-end: `authMiddleware` rejects any user whose
status is not `active`, and `verify-otp` returns `202 pending_approval` until
the account is approved.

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