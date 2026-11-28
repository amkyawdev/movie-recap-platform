# Authentication (Cloudflare consumer auth)

## Design choice and why not Cloudflare Access

**Cloudflare Access** is a workforce / zero-trust product (identity behind your
own origin, SAML/OIDC SSO, per-route policies). It is not a consumer app auth
system: it does not give your Android end-users self-service registration,
personal refresh sessions, or a session-revocation API.

We therefore implement **consumer authentication inside the Worker**:

- Passwordless **email OTP** (delivery provider must be configured; otherwise the
  API returns `501` and never fakes success).
- **Short-lived, signed access tokens** (default 15 min) — HMAC-signed with a
  Worker secret; carries `sub/sid/jti/exp`.
- **Rotating, revocable refresh sessions** (default 30 days). Only the SHA-256
  of the refresh token is stored in Neon. Each `/refresh` rotates the token and
  persists a new hash; reusing an old token after rotation is rejected.
- Session **listing / single-revoke / logout-all**, device identity, audit log.

## Endpoints

| Endpoint | Auth | Purpose |
|---|---|---|
| `POST /api/v1/auth/register` | — | send OTP (nothing created until verified) |
| `POST /api/v1/auth/login` | — | send OTP (generic response; no account-existence leak) |
| `POST /api/v1/auth/verify-otp` | — | verify OTP, create/activate account, mint session |
| `POST /api/v1/auth/refresh` | refresh token | rotate refresh + mint access |
| `POST /api/v1/auth/logout` | access or refresh | revoke this session |
| `POST /api/v1/auth/logout-all` | access | revoke every session except current |
| `GET  /api/v1/auth/me` | access | current user + roles |
| `GET  /api/v1/auth/account-status` | access | account status + session |
| `GET  /api/v1/auth/sessions` | access | list this user's sessions |
| `DELETE /api/v1/auth/sessions/:id` | access | revoke a session (owner only) |

## OTP behaviour

- Code: cryptographically random 6 digits, hashed (`SHA-256(otp:<code>)`),
  stored in `one_time_codes`, 10-minute expiry, max 5 attempts, single-use.
- **Never fakes delivery.** `EMAIL_PROVIDER=null` → OTP endpoints return HTTP 501
  with an explicit "not configured" message. Configure Resend (`EMAIL_PROVIDER=resend`
  + `RESEND_API_KEY`) or implement `EmailProvider` for another provider.
- Registration/login respond identically for known and unknown emails to avoid
  leaking whether an account exists.

## Token model

- Access token: `<base64url(payload)>.<hmac-sha256(secret, payload)>`.
  Payload: `{sub, sid, jti, iat, exp, typ:"access"}`.
- Refresh token: 256-bit random opaque string; only its hash is stored.
- Session row stores `refresh_family` (UUID). Revoking a family revokes all
  rotated descendants (admin / user logout-all).
- The Worker only ever stores hashes/one-time codes in Neon, and signs with
  `AUTH_TOKEN_SIGNING_SECRET` / `AUTH_REFRESH_SIGNING_SECRET` Worker secrets.

## Security controls

- Rate limiting per email+IP and per verify endpoint (fixed window + Cloudflare
  Rate Limiting in front for production).
- Expiry + replay protection on OTP and pairing codes.
- RBAC via `user_roles` + `role_permissions` (neon seed) and `AuthMiddleware`.
- Every login/refresh/logout/revoke/pairing event writes `auth_audit_logs`.