/** Request validation helpers and typed error responses. */

export class HttpError extends Error {
  constructor(
    public readonly status: number,
    message: string,
    public readonly code: string,
    public readonly details?: unknown,
  ) {
    super(message);
    this.name = 'HttpError';
  }
}

export const badRequest = (msg: string, details?: unknown) => new HttpError(400, msg, 'validation_error', details);
export const unauthorized = (msg = 'Unauthorized') => new HttpError(401, msg, 'unauthorized');
export const forbidden = (msg = 'Forbidden') => new HttpError(403, msg, 'forbidden');
export const notFound = (msg = 'Not found') => new HttpError(404, msg, 'not_found');
export const conflict = (msg: string) => new HttpError(409, msg, 'conflict');
export const pendingApproval = (msg: string) => new HttpError(202, msg, 'pending_approval');
export const tooManyRequests = (msg = 'Rate limit exceeded') => new HttpError(429, msg, 'rate_limited');
export const notImplemented = (msg: string) => new HttpError(501, msg, 'not_implemented');

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function normalizeEmail(raw: unknown): string {
  if (typeof raw !== 'string') throw badRequest('email is required');
  const email = raw.trim().toLowerCase();
  if (email.length > 254 || !EMAIL_RE.test(email)) throw badRequest('email is invalid', { field: 'email' });
  return email;
}

/** 6-digit OTP code per OTP spec. */
export function parseOtp(raw: unknown): string {
  if (typeof raw !== 'string') throw badRequest('code is required');
  const code = raw.trim();
  if (!/^\d{6}$/.test(code)) throw badRequest('code must be a 6-digit number', { field: 'code' });
  return code;
}

/** Pairing codes are base32-ish alphanumeric uppercase tokens (e.g. 8 chars). */
export function parsePairingCode(raw: unknown): string {
  if (typeof raw !== 'string') throw badRequest('code is required');
  const code = raw.trim().toUpperCase();
  if (!/^[A-Z0-9]{8}$/.test(code)) throw badRequest('link code must be 8 alphanumeric characters', { field: 'code' });
  return code;
}

export function optionalString(raw: unknown, field: string, maxLen: number): string | undefined {
  if (raw === undefined || raw === null) return undefined;
  if (typeof raw !== 'string') throw badRequest(`${field} must be a string`);
  const s = raw.trim();
  if (s.length > maxLen) throw badRequest(`${field} too long`, { field, max: maxLen });
  return s || undefined;
}

export function requireString(raw: unknown, field: string, maxLen = 256): string {
  const v = optionalString(raw, field, maxLen);
  if (!v) throw badRequest(`${field} is required`);
  return v;
}

/** Read and size-limit a JSON request body. */
export async function readJson(request: Request, maxBytes = 32_768): Promise<unknown> {
  const len = Number(request.headers.get('content-length') || 0);
  if (len > maxBytes) throw badRequest('request body too large');
  const raw = await request.text();
  if (raw.length > maxBytes) throw badRequest('request body too large');
  if (!raw) throw badRequest('empty request body');
  try {
    return JSON.parse(raw);
  } catch {
    throw badRequest('invalid JSON body');
  }
}

export function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      ...headers,
    },
  });
}

export function errorJson(err: unknown): Response {
  if (err instanceof HttpError) {
    return json(
      { error: { code: err.code, message: err.message, ...(err.details ? { details: err.details } : {}) } },
      err.status,
    );
  }
  console.error('unhandled error', err);
  return json({ error: { code: 'internal', message: 'Internal server error' } }, 500);
}
