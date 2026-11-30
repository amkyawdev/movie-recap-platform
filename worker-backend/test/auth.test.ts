import { describe, expect, it } from 'vitest';
import { MemoryStore } from '../src/db/memoryStore';
import { AuthService } from '../src/auth/authService';
import { AuthMiddleware } from '../src/auth/authMiddleware';
import { AuditLogger } from '../src/security/auditLogger';
import { MemoryRateLimiter } from '../src/security/rateLimiter';
import { TokenService } from '../src/security/tokenService';
import { NullEmailProvider, type EmailProvider } from '../src/auth/emailProvider';
import type { AppConfig } from '../src/config';
import { notImplemented, unauthorized } from '../src/security/validation';
import { FakeEmailProvider, asStore } from './helpers';

const SECRET = 'a'.repeat(64);

function makeConfig(): AppConfig {
  return {
    emailProvider: 'resend',
    emailFrom: 'noreply@test.com',
    resendApiKey: 'rk_test',
    accessTokenTtl: 900,
    refreshTokenTtl: 2592000,
    pairingCodeTtlSeconds: 600,
    otpTtlSeconds: 600,
    otpMaxAttempts: 5,
  };
}

function makeAuth(store: MemoryStore, email: EmailProvider = new FakeEmailProvider(), codeGen: () => string = () => '123456') {
  // Keep the existing lifecycle tests on the classic immediate-activation path;
  // registration approval is covered separately (see the approval describe).
  store.seedFeatureFlag('registration_requires_approval', false);
  const cfg = makeConfig();
  const tokens = new TokenService(SECRET, SECRET + 'b', cfg.accessTokenTtl, cfg.refreshTokenTtl);
  const audit = new AuditLogger(asStore(store));
  const rate = new MemoryRateLimiter();
  const auth = new AuthService(asStore(store), tokens, cfg, email, audit, rate, () => new Date('2026-01-01T00:00:00Z'), codeGen);
  const middleware = new AuthMiddleware(asStore(store), tokens);
  return { auth, tokens, cfg, store, audit, rate, middleware };
}

describe('auth email-OTP lifecycle', () => {
  it('returns 501 (not faked) when no email provider is configured', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store, new NullEmailProvider());
    await expect(auth.requestOtp('someone@example.com', null)).rejects.toSatisfy((e: unknown) => {
      const err = e as { status?: number; code?: string };
      return err.status === 501 && err.code === 'not_implemented';
    });
  });

  it('registers a user via OTP verify and returns a session', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);

    const res = await auth.requestOtp('User@Example.com', '1.2.3.4');
    expect(res.ok).toBe(true);
    // generic message: does not leak account existence
    expect(res.message).toContain('If an account exists');

    const session = await auth.verifyOtp({ email: 'user@example.com', code: '123456', deviceId: 'dev-1', deviceName: 'Pixel', ip: '1.2.3.4', userAgent: 'okhttp/4' });
    expect(session.accessToken).toBeTruthy();
    expect(session.refreshToken).toBeTruthy();
    expect(session.user.email).toBe('user@example.com');
    expect(session.user.roles).toContain('user');
  });

  it('rejects an already-used OTP (replay protection)', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    await auth.requestOtp('a@b.com', null);
    await auth.verifyOtp({ email: 'a@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });
    await expect(auth.verifyOtp({ email: 'a@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null })).rejects.toThrow(/already used/i);
  });

  it('rejects an expired OTP', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    await auth.requestOtp('expired@b.com', null);
    const code = store.oneTimeCodes[0]!;
    code.expiresAt = '2020-01-01T00:00:00.000Z'; // force expiry
    await expect(auth.verifyOtp({ email: 'expired@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null })).rejects.toThrow(/expired/i);
  });

  it('rotates refresh tokens and revokes the previous one', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    await auth.requestOtp('rotate@b.com', null);
    const first = await auth.verifyOtp({ email: 'rotate@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });

    const rotated = await auth.refresh(first.refreshToken, null);
    expect(rotated.accessToken).not.toBe(first.accessToken);
    expect(rotated.refreshToken).not.toBe(first.refreshToken);
    expect(rotated.refreshFamily).toBe(first.refreshFamily);

    // replaying the old refresh token must fail after rotation
    await expect(auth.refresh(first.refreshToken, null)).rejects.toThrow(/invalid refresh token/i);
  });

  it('rejects refresh on a revoked (logged out) session', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    await auth.requestOtp('rev@b.com', null);
    const s = await auth.verifyOtp({ email: 'rev@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });
    await auth.logout(null, s.refreshToken, null);
    await expect(auth.refresh(s.refreshToken, null)).rejects.toThrow(/invalid refresh token|session revoked/i);
  });

  it('logoutAll revokes every session except the current one', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const codes = ['123456', '654321'];
    const { auth } = makeAuth(store, new FakeEmailProvider(), () => codes.shift() ?? '999999');
    await auth.requestOtp('multi@b.com', null);
    const a = await auth.verifyOtp({ email: 'multi@b.com', code: '123456', deviceId: 'dev-a', deviceName: null, ip: null, userAgent: null });
    await auth.requestOtp('multi@b.com', null);
    const b = await auth.verifyOtp({ email: 'multi@b.com', code: '654321', deviceId: 'dev-b', deviceName: null, ip: null, userAgent: null });
    expect(a.sessionId).not.toBe(b.sessionId);

    await auth.logoutAll(a.user.id, a.sessionId, null);
    const sessions = await store.listUserSessions(a.user.id);
    const revoked = sessions.filter((s) => s.revokedAt);
    expect(revoked).toHaveLength(1);
    expect(revoked[0]!.id).toBe(b.sessionId);
    // current session (a) still listed active
    const active = sessions.find((s) => s.id === a.sessionId);
    expect(active!.revokedAt).toBeNull();
  });

  it('session listing hides the refresh token hash', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    await auth.requestOtp('list@b.com', null);
    const s = await auth.verifyOtp({ email: 'list@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });
    const { sessions } = await auth.sessions(s.user.id);
    expect(sessions).toHaveLength(1);
    expect(sessions[0]!.refreshTokenHash).toBe('hidden');
  });

  it('generates a short single-use pairing code', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store);
    const user = await store.createUser('pair@b.com', null);
    store.addRole(user.id, 'user');
    const { code, expiresInSeconds } = await auth.generatePairingCode(user.id, '9.9.9.9');
    expect(code).toMatch(/^[A-Z0-9]{8}$/);
    expect(expiresInSeconds).toBeGreaterThan(0);
  });
});

describe('auth middleware / user isolation', () => {
  it('accepts a valid access token and rejects a tampered one', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth, middleware } = makeAuth(store);
    await auth.requestOtp('iso@b.com', null);
    const s = await auth.verifyOtp({ email: 'iso@b.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });

    const okReq = new Request('https://x.test/api/v1/auth/me', { headers: { authorization: `Bearer ${s.accessToken}` } });
    const ctx = await middleware.authenticate(okReq);
    expect(ctx.userId).toBe(s.user.id);
    expect(ctx.sessionId).toBe(s.sessionId);

    const tampered = s.accessToken.slice(0, -4) + 'AAAA';
    const badReq = new Request('https://x.test/api/v1/auth/me', { headers: { authorization: `Bearer ${tampered}` } });
    await expect(middleware.authenticate(badReq)).rejects.toThrow(/invalid access token signature/i);
  });

  it('rejects missing authorization header', async () => {
    const store = new MemoryStore();
    const { middleware } = makeAuth(store);
    await expect(middleware.authenticate(new Request('https://x.test/'))).rejects.toThrow(/missing bearer token/i);
  });

  it('isolation: user B cannot revoke a session belonging to user A', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    const { auth } = makeAuth(store, new FakeEmailProvider(), () => '222222');
    await auth.requestOtp('isoB@b.com', null);
    const sb = await auth.verifyOtp({ email: 'isoB@b.com', code: '222222', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });
    // user A: a different account
    const storeB = new MemoryStore();
    storeB.seedFeatureFlag('email_otp_enabled', true);
    const { auth: authB } = makeAuth(storeB);
    await authB.requestOtp('isoA@a.com', null);
    const sa = await authB.verifyOtp({ email: 'isoA@a.com', code: '123456', deviceId: 'd1', deviceName: null, ip: null, userAgent: null });
    // B tries to revoke A's session -> must be not found (not silently succeed)
    await expect(auth.revokeSession(sb.user.id, sa.sessionId, null)).rejects.toThrow(/session not found/i);
  });
});

describe('registration approval (feature flag on)', () => {
  it('new registrations are pending, admin is notified, login blocked until approved', async () => {
    const store = new MemoryStore();
    store.seedFeatureFlag('email_otp_enabled', true);
    store.seedFeatureFlag('registration_requires_approval', true);
    const cfg = makeConfig();
    const tokens = new TokenService(SECRET, SECRET + 'b', cfg.accessTokenTtl, cfg.refreshTokenTtl);
    const audit = new AuditLogger(asStore(store));
    const rate = new MemoryRateLimiter();
    const notified: { userId: number; email: string } = { userId: 0, email: '' };
    // Each requestOtp draws the next sequential code, so repeats don't collide.
    let seq = 0;
    const codeGen = () => { seq += 1; return String(seq).padStart(6, '0'); };
    const curCode = () => String(seq).padStart(6, '0');
    const auth = new AuthService(
      asStore(store), tokens, cfg, new FakeEmailProvider(), audit, rate,
      () => new Date('2026-01-01T00:00:00Z'), codeGen,
      { onNewRegistration: async (userId, email) => { notified.userId = userId; notified.email = email; } },
    );
    const email = 'new@example.com';
    const verify = (code: string) => auth.verifyOtp({ email, code, deviceId: 'd1', deviceName: null, ip: null, userAgent: null });

    // 1. First registration: pending, admin notified, no session.
    await auth.requestOtp(email, null);
    await expect(verify(curCode())).rejects.toMatchObject({ status: 202 });
    const u = (await store.findUserByEmail(email))!;
    expect(u.status).toBe('pending');
    expect(notified.email).toBe(email);

    // 2. Still blocked while pending.
    await auth.requestOtp(email, null);
    await expect(verify(curCode())).rejects.toMatchObject({ status: 202 });

    // 3. Admin approves (Telegram /approve) → login works.
    await store.setUserStatus(u.id, 'active');
    await auth.requestOtp(email, null);
    const session = await verify(curCode());
    expect(session.accessToken).toBeTruthy();
    expect(session.user.status).toBe('active');
  });
});
