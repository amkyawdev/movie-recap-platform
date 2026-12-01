import { describe, expect, it } from 'vitest';
import { MemoryStore } from '../src/db/memoryStore';
import { AuthService } from '../src/auth/authService';
import { AuditLogger } from '../src/security/auditLogger';
import { MemoryRateLimiter } from '../src/security/rateLimiter';
import { TokenService } from '../src/security/tokenService';
import type { AppConfig } from '../src/config';
import { asStore, FakeEmailProvider } from './helpers';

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

function makeAuth(store: MemoryStore, now: () => Date) {
  store.seedFeatureFlag('registration_requires_approval', false);
  const cfg = makeConfig();
  const tokens = new TokenService(SECRET, SECRET + 'b', cfg.accessTokenTtl, cfg.refreshTokenTtl);
  const audit = new AuditLogger(asStore(store));
  const rate = new MemoryRateLimiter();
  const auth = new AuthService(
    asStore(store),
    tokens,
    cfg,
    new FakeEmailProvider(),
    audit,
    rate,
    now,
    () => '123456',
  );
  return { auth, store };
}

const verify = (auth: AuthService, email: string, deviceId: string) =>
  auth.verifyLoginCode({ email, code: '123456', deviceId, deviceName: null, ip: null, userAgent: null });

describe('login code lifetime', () => {
  it('can be used more than once (not single-use)', async () => {
    const store = new MemoryStore();
    let clock = new Date('2026-01-01T00:00:00Z');
    const { auth } = makeAuth(store, () => clock);

    await store.createUser('a@b.com', null);
    await auth.issueLoginCode('a@b.com', null);

    const first = await verify(auth, 'a@b.com', 'device-1');
    const second = await verify(auth, 'a@b.com', 'device-2');

    expect(first.sessionId).toBeTruthy();
    expect(second.sessionId).toBeTruthy();
    expect(second.sessionId).not.toBe(first.sessionId);
  });

  it('still expires after its TTL', async () => {
    const store = new MemoryStore();
    let clock = new Date('2026-01-01T00:00:00Z');
    const { auth } = makeAuth(store, () => clock);

    await store.createUser('c@d.com', null);
    await auth.issueLoginCode('c@d.com', null);

    // 7 days + 1 minute later
    clock = new Date('2026-01-08T00:01:00Z');
    await expect(verify(auth, 'c@d.com', 'device-3')).rejects.toThrow(/invalid or expired/i);
  });
});
