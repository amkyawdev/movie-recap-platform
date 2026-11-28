# API reference (Worker, `/api/v1`)

JSON request/response; `Authorization: Bearer <access>` where noted.
Errors: `{"error":{"code","message"}}`.

## Health

`GET /health` -> `{ok, service, time}`

## Auth

- `POST /auth/register {email}` -> `201 {ok,message}` (501 if no mail provider)
- `POST /auth/login {email}` -> `{ok,message}`
- `POST /auth/verify-otp {email,code,deviceId,deviceName}` ->
  `{accessToken,refreshToken,refreshFamily,sessionId,user}`
- `POST /auth/refresh {refreshToken}` -> new token pair + user
- `POST /auth/logout {accessToken?|refreshToken?}` -> `{ok}`
- `POST /auth/logout-all` (auth) -> `{ok}`
- `GET /auth/me` (auth) -> `{user, sessionId}`
- `GET /auth/account-status` (auth) -> `{user, sessionId, status}`
- `GET /auth/sessions` (auth) -> `{sessions:[{id,deviceId,deviceName,revokedAt,lastUsedAt}]}`
- `DELETE /auth/sessions/:sessionId` (auth, owner) -> `{ok}`

## Pairing

- `POST /pairing` (auth) -> `201 {code, expiresInSeconds}`

## Resources

- `GET /resources/manifest` (optional auth) ->
  `{manifestVersion,generatedAt,authenticated,packs:[{id,displayName,category,description,resources:[{id,kind,name,version,sizeBytes,sha256,optional,requires,downloadUrl}]}]}`
- `GET /resources/version` -> `{manifestVersion,generatedAt,packVersions}`
- `GET /resources/:id` (optional auth) -> resource metadata
- `GET /resources/:id/download?token=` -> 200/206 stream (Range supported),
  headers `X-Content-Sha256`

## AI jobs

- `POST /ai/jobs` (auth, `ai:create_jobs`) `{jobType,inputUri?,inputMetadata?,modelIds?}`
  -> `201 {job}`
- `GET /ai/jobs` (auth) -> `{jobs}`
- `GET /ai/jobs/:id` (auth, owner) -> `{job}`
- `POST /ai/jobs/:id/cancel` (auth, owner) -> `{job}`
- `POST /ai/jobs/:id/events` (inference service; header `X-Job-Callback-Secret`)
  `{status,stage?,progress?,error?,output?}` -> `{job}`

## Admin (auth + admin role)

- `GET /admin/users?search=` -> `{users}`
- `POST /admin/users/:id/status {status}` (active|banned|deleted)
- `GET /admin/flags` -> `{flags}`
- `PUT /admin/flags/:key {value}`

## Telegram webhook (external)

- `POST /webhook/telegram` header `X-Telegram-Bot-Api-Secret-Token`