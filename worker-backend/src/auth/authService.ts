import type { AppConfig } from '../config';
import type { Store, Session } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import { randomNumericCode, randomToken, randomUuid, sha256Hex } from '../security/crypto';
import type { RateLimiter } from '../security/rateLimiter';
import { TokenService } from '../security/tokenService';
import {
  badRequest, conflict, forbidden, notFound, notImplemented, pendingApproval, tooManyRequests, unauthorized,
} from '../security/validation';
import type { EmailProvider } from './emailProvider';

export interface AuthResult {
  accessToken: string;
  refreshToken: string;
  refreshFamily: string;
  sessionId: string;
  user: { id: number; email: string; displayName: string | null; status: string; roles: string[] };
}

/** Hooks the worker wires to Telegram so no email/domain is needed. */
export interface AuthHooks {
  onNewRegistration?: (userId: number, email: string) => Promise<void>;
  /** A single-use login code was issued; deliver it ONLY to the admin bot. */
  onLoginCode?: (userId: number, email: string, code: string) => Promise<void>;
}

export class AuthService {
  constructor(
    private store: Store,
    private tokens: TokenService,
    private cfg: AppConfig,
    private email: EmailProvider,
    private audit: AuditLogger,
    private rate: RateLimiter,
    private now: () => Date = () => new Date(),
    private codeGen: () => string = () => randomNumericCode(6),
    private hooks: AuthHooks = {},
  ) {}

  private iso(d: Date): string {
    return d.toISOString();
  }

  private async userView(userId: number) {
    const user = await this.store.findUserById(userId);
    if (!user) throw unauthorized('account not found');
    const roles = await this.store.getRoles(userId);
    return { id: user.id, email: user.email, displayName: user.displayName, status: user.status, roles };
  }

  private async requireFeature(key: string): Promise<void> {
    const flag = await this.store.getFeatureFlag(key);
    if (flag && flag.value === false) throw forbidden('feature disabled');
  }

  /**
   * Start email-OTP registration.
   * Returns the same generic body whether or not the account pre-exists so the
   * endpoint does not reveal account existence.
   */
  async requestOtp(emailRaw: string, ip: string | null): Promise<{ ok: true; message: string }> {
    await this.requireFeature('email_otp_enabled');
    const email = this.normalize(emailRaw);
    const rl = await this.rate.hit(`otp:${email}:${ip ?? 'na'}`, 5, 300, this.now().getTime());
    if (!rl.allowed) throw tooManyRequests();
    if (this.email.name === 'null') {
      throw notImplemented('Email OTP delivery is not configured (EMAIL_PROVIDER=null). Configure a provider; registration is intentionally not faked.');
    }
    const user = await this.store.findUserByEmail(email);
    const code = this.codeGen();
    const hash = await sha256Hex(`otp:${code}`);
    const expires = this.iso(new Date(this.now().getTime() + this.cfg.otpTtlSeconds * 1000));
    await this.store.createOneTimeCode({ userId: user?.id ?? null, purpose: 'auth', codeHash: hash, expiresAt: expires });

    // Deliver the code to both existing and brand-new emails so first-time
    // registration works. The generic response still does not reveal whether
    // the account exists.
    let delivered = false;
    let deliveryErr: unknown = null;
    try {
      const res = await this.email.send({
        to: this.normalize(emailRaw),
        subject: 'Your Movie Recap verification code',
        text: `Your one-time code is ${code}. It expires in ${Math.floor(this.cfg.otpTtlSeconds / 60)} minutes.`,
        html: `<p>Your one-time code is <strong>${code}</strong>.</p>`,
      });
      delivered = res.delivered;
    } catch (e) {
      deliveryErr = e;
    }
    await this.audit.log(
      user
        ? {
            event: 'otp_requested',
            actorUserId: user.id,
            subjectUserId: user.id,
            metadata: { delivered, emailProvider: this.email.name, error: deliveryErr instanceof Error ? deliveryErr.message : undefined },
            ip,
            now: this.now(),
          }
        : {
            event: 'otp_requested_new_email',
            actorType: 'system',
            metadata: { emailDomain: this.normalize(emailRaw).split('@')[1], delivered, error: deliveryErr instanceof Error ? deliveryErr.message : undefined },
            ip,
            now: this.now(),
          },
    );

    return { ok: true, message: 'If an account exists for this email, a verification code has been sent.' };
  }

  /**
   * Registration WITHOUT email-OTP: creates a PENDING account that an admin
   * approves via the Telegram bot. The bot is notified (onNewRegistration).
   */
  async registerPending(emailRaw: string, displayName: string | null, ip: string | null): Promise<{ userId: number; email: string; pending: boolean }> {
    const email = this.normalize(emailRaw);
    const existing = await this.store.findUserByEmail(email);
    if (!existing) {
      const created = await this.store.createUser(email, displayName?.trim() ? displayName.trim() : null);
      await this.store.addIdentity(created.id, 'email_otp', `email:${email}`, {});
      await this.store.addRole(created.id, 'user');
      await this.store.setUserStatus(created.id, 'pending');
      await this.audit.log({ event: 'registration_pending', actorUserId: created.id, subjectUserId: created.id, metadata: { email }, ip, now: this.now() });
      await this.hooks.onNewRegistration?.(created.id, email);
      return { userId: created.id, email, pending: true };
    }
    if (existing.status === 'pending') {
      await this.audit.log({ event: 'registration_pending_resent', actorUserId: existing.id, subjectUserId: existing.id, metadata: { email }, ip, now: this.now() });
      await this.hooks.onNewRegistration?.(existing.id, email);
      return { userId: existing.id, email, pending: true };
    }
    throw conflict('This Gmail is already registered. Please Login instead.');
  }

  /**
   * Login WITHOUT email-OTP: generates a single-use code delivered ONLY to the
   * Telegram bot (admin). The user must ask the admin for the code — there is
   * no auto code sent to the user, and no email.
   */
  async issueLoginCode(emailRaw: string, ip: string | null): Promise<{ userId: number; email: string }> {
    const email = this.normalize(emailRaw);
    const user = await this.store.findUserByEmail(email);
    if (!user) throw notFound('No account found for this Gmail. Please Register first.');
    if (user.status === 'pending') throw pendingApproval('Your account is still pending admin approval.');
    if (user.status !== 'active') throw forbidden('This account is not active.');
    const code = this.codeGen();
    const hash = await sha256Hex(`otp:${code}`);
    // Login codes are valid for 168 hours (7 days), per operator request.
    const LOGIN_CODE_TTL_SECONDS = 168 * 3600;
    const expires = this.iso(new Date(this.now().getTime() + LOGIN_CODE_TTL_SECONDS * 1000));
    await this.store.createOneTimeCode({ userId: user.id, purpose: 'login', codeHash: hash, expiresAt: expires });
    await this.audit.log({ event: 'login_code_issued', actorUserId: user.id, subjectUserId: user.id, metadata: { email }, ip, now: this.now() });
    await this.hooks.onLoginCode?.(user.id, email, code);
    return { userId: user.id, email };
  }

  /** Verifies a single-use login code (delivered via the bot) and opens a session. */
  async verifyLoginCode(opts: {
    email: string; code: string; deviceId: string; deviceName: string | null;
    ip: string | null; userAgent: string | null;
  }): Promise<AuthResult> {
    const email = this.normalize(opts.email);
    const codeHash = await sha256Hex(`otp:${opts.code}`);
    const record = await this.store.findOneTimeCode('login', codeHash);
    if (!record) throw badRequest('Invalid or expired code');
    if (record.consumedAt) throw badRequest('Code already used. Ask the admin for a new one.');
    if (new Date(record.expiresAt).getTime() < this.now().getTime()) throw badRequest('Invalid or expired code');
    const user = record.userId ? await this.store.findUserById(record.userId) : null;
    if (!user || user.status !== 'active') throw forbidden('Account is not active.');
    await this.store.consumeOneTimeCode(record.id, this.iso(this.now()));
    await this.store.setLastLogin(user.id, this.iso(this.now()));
    const session = await this.createSession(user.id, { deviceId: opts.deviceId, deviceName: opts.deviceName, ip: opts.ip, userAgent: opts.userAgent });
    await this.audit.log({ event: 'login', actorUserId: user.id, subjectUserId: user.id, metadata: { device: opts.deviceName, sessionId: session.sessionId }, ip: opts.ip, now: this.now() });
    return { ...session, user: await this.userView(user.id) };
  }

  /** Exchange a verified OTP for a new session (used by both register & login). */
  async verifyOtp(opts: {
    email: string; code: string; deviceId: string; deviceName: string | null;
    displayName?: string | null;
    ip: string | null; userAgent: string | null;
  }): Promise<AuthResult> {
    const email = this.normalize(opts.email);
    const rl = await this.rate.hit(`verify:${opts.ip ?? 'na'}:${email}`, 10, 300, this.now().getTime());
    if (!rl.allowed) throw tooManyRequests();

    const codeHash = await sha256Hex(`otp:${opts.code}`);
    const record = await this.store.findOneTimeCode('auth', codeHash);
    if (!record) {
      await this.audit.log({ event: 'otp_invalid', actorType: 'system', metadata: { email, reason: 'unknown_code' }, ip: opts.ip, now: this.now() });
      throw badRequest('Invalid or expired code');
    }
    if (record.attempts >= this.cfg.otpMaxAttempts) {
      throw tooManyRequests('Too many attempts; request a new code');
    }
    if (record.consumedAt) {
      await this.store.incrementCodeAttempts(record.id);
      await this.audit.log({ event: 'otp_replay_attempt', actorType: 'system', subjectUserId: record.userId, metadata: { email }, ip: opts.ip, now: this.now() });
      throw badRequest('Code already used');
    }
    if (new Date(record.expiresAt).getTime() < this.now().getTime()) {
      await this.store.incrementCodeAttempts(record.id);
      throw badRequest('Invalid or expired code');
    }

    let user = await this.store.findUserByEmail(email);
    let isNew = false;
    if (!user) {
      user = await this.store.createUser(email, opts.displayName?.trim() ? opts.displayName.trim() : null);
      isNew = true;
      await this.store.addIdentity(user.id, 'email_otp', `email:${email}`, {});
      await this.store.addRole(user.id, 'user');
    }

    if (user.status === 'banned') {
      throw forbidden('Account is banned');
    }

    // New registrations can start as `pending` and only become usable after an
    // admin approves them via the Telegram control interface (worker notifies
    // every allowlisted admin with Approve/Reject buttons). Controlled by the
    // `registration_requires_approval` feature flag, which defaults to ON.
    const approvalRequired = (await this.store.getFeatureFlag('registration_requires_approval'))?.value !== false;
    if (isNew && approvalRequired) {
      await this.store.setUserStatus(user.id, 'pending');
      await this.store.consumeOneTimeCode(record.id, this.iso(this.now()));
      await this.audit.log({
        event: 'registration_pending', actorUserId: user.id, subjectUserId: user.id,
        metadata: { email }, ip: opts.ip, now: this.now(),
      });
      await this.hooks.onNewRegistration?.(user.id, user.email);
      throw pendingApproval('Account created. An admin must approve it before you can sign in.');
    }

    if (user.status === 'pending') {
      await this.store.consumeOneTimeCode(record.id, this.iso(this.now()));
      await this.audit.log({
        event: 'login_pending', actorUserId: user.id, subjectUserId: user.id,
        metadata: { email }, ip: opts.ip, now: this.now(),
      });
      throw pendingApproval('Account is still pending admin approval.');
    }

    await this.store.consumeOneTimeCode(record.id, this.iso(this.now()));
    await this.store.setLastLogin(user.id, this.iso(this.now()));

    const session = await this.createSession(user.id, {
      deviceId: opts.deviceId, deviceName: opts.deviceName, ip: opts.ip, userAgent: opts.userAgent,
    });
    await this.audit.log({
      event: 'login',
      actorUserId: user.id, subjectUserId: user.id,
      metadata: { device: opts.deviceName, sessionId: session.sessionId },
      ip: opts.ip, now: this.now(),
    });
    return { ...session, user: await this.userView(user.id) };
  }

  private async createSession(
    userId: number,
    meta: { deviceId: string; deviceName: string | null; ip: string | null; userAgent: string | null },
  ): Promise<{ accessToken: string; refreshToken: string; refreshFamily: string; sessionId: string }> {
    const refreshRaw = randomToken(32);
    const session = await this.store.createSession({
      userId,
      deviceId: meta.deviceId || 'unknown',
      deviceName: meta.deviceName,
      refreshTokenHash: await this.tokens.hashRefreshToken(refreshRaw),
      refreshFamily: randomUuid(),
      refreshExpiresAt: this.iso(new Date(this.now().getTime() + this.cfg.refreshTokenTtl * 1000)),
      accessTokenId: randomUuidForSession(),
      accessExpiresAt: this.iso(new Date(this.now().getTime() + this.cfg.accessTokenTtl * 1000)),
      ip: meta.ip,
      userAgent: meta.userAgent,
    });
    // Issue the access token AFTER the session exists so its `sid` matches the row.
    const issued = await this.tokens.issue(session.id, userId);
    await this.store.setSessionAccessToken(session.id, issued.accessTokenId, this.iso(new Date(this.now().getTime() + this.cfg.accessTokenTtl * 1000)));
    return { accessToken: issued.accessToken, refreshToken: refreshRaw, refreshFamily: session.refreshFamily, sessionId: session.id };
  }

  /** Rotate refresh: issue new pair, store new hash, keep the same family. */
  async refresh(rawRefresh: string, ip: string | null): Promise<AuthResult> {
    if (!rawRefresh || rawRefresh.length < 32) throw unauthorized('invalid refresh token');
    const hash = await this.tokens.hashRefreshToken(rawRefresh);
    const record = await this.store.findSessionByRefreshHash(hash);
    if (!record) throw unauthorized('invalid refresh token');
    if (record.revokedAt) throw unauthorized('session revoked');
    if (new Date(record.refreshExpiresAt).getTime() < this.now().getTime()) {
      await this.store.revokeAccessByFamily(record.refreshFamily, this.iso(this.now()));
      throw unauthorized('refresh token expired');
    }
    const user = await this.store.findUserById(record.userId);
    if (!user || user.status !== 'active') throw forbidden('account unavailable');

    const issued = await this.tokens.issue(record.id, record.userId);
    await this.store.rotateSessionRefresh({
      sessionId: record.id,
      refreshTokenHash: await this.tokens.hashRefreshToken(issued.refreshToken),
      refreshExpiresAt: this.iso(new Date(this.now().getTime() + this.cfg.refreshTokenTtl * 1000)),
      accessTokenId: issued.accessTokenId,
      accessExpiresAt: this.iso(new Date(this.now().getTime() + this.cfg.accessTokenTtl * 1000)),
    });
    await this.store.touchSession(record.id, this.iso(this.now()));
    await this.audit.log({ event: 'refresh', actorUserId: user.id, subjectUserId: user.id, metadata: { sessionId: record.id }, ip, now: this.now() });

    return {
      accessToken: issued.accessToken,
      refreshToken: issued.refreshToken,
      refreshFamily: record.refreshFamily,
      sessionId: record.id,
      user: await this.userView(user.id),
    };
  }

  async logout(rawAccess: string | null, rawRefresh: string | null, ip: string | null): Promise<{ ok: true }> {
    if (rawAccess) {
      const claims = await this.tokens.verifyAccessToken(rawAccess);
      await this.store.revokeSession(claims.sid, 'user', this.iso(this.now()));
      await this.audit.log({ event: 'logout', actorUserId: claims.sub, metadata: { sessionId: claims.sid }, ip, now: this.now() });
      return { ok: true };
    }
    if (rawRefresh) {
      const hash = await this.tokens.hashRefreshToken(rawRefresh);
      const rec = await this.store.findSessionByRefreshHash(hash);
      if (rec) {
        await this.store.revokeSession(rec.id, 'user', this.iso(this.now()));
        await this.audit.log({ event: 'logout', actorUserId: rec.userId, metadata: { sessionId: rec.id }, ip, now: this.now() });
      }
      return { ok: true };
    }
    throw badRequest('provide access or refresh token');
  }

  async logoutAll(userId: number, exceptSessionId: string, ip: string | null): Promise<{ ok: true }> {
    await this.store.revokeAllSessions(userId, exceptSessionId, this.iso(this.now()));
    await this.audit.log({ event: 'logout_all', actorUserId: userId, subjectUserId: userId, metadata: { exceptSessionId }, ip, now: this.now() });
    return { ok: true };
  }

  async me(userId: number): Promise<{ user: AuthResult['user'] }> {
    return { user: await this.userView(userId) };
  }

  async sessions(userId: number): Promise<{ sessions: Session[] }> {
    const sessions = await this.store.listUserSessions(userId);
    return { sessions: sessions.map((s) => ({ ...s, refreshTokenHash: 'hidden' })) };
  }

  async revokeSession(userId: number, sessionId: string, ip: string | null): Promise<{ ok: true }> {
    const session = await this.store.getSession(sessionId);
    if (!session || session.userId !== userId) throw notFound('session not found');
    await this.store.revokeSession(sessionId, 'user', this.iso(this.now()));
    await this.audit.log({ event: 'revoke_session', actorUserId: userId, subjectUserId: userId, metadata: { sessionId }, ip, now: this.now() });
    return { ok: true };
  }

  /** Generate a short-lived, single-use Telegram pairing code for the app account. */
  async generatePairingCode(userId: number, ip: string | null): Promise<{ code: string; expiresInSeconds: number }> {
    const code = this.pairingCode();
    const hash = await sha256Hex(`pair:${code}`);
    await this.store.createPairingCode({
      userId,
      codeHash: hash,
      expiresAt: this.iso(new Date(this.now().getTime() + this.cfg.pairingCodeTtlSeconds * 1000)),
      ip,
    });
    await this.audit.log({ event: 'pair_generated', actorUserId: userId, subjectUserId: userId, metadata: { ip }, ip, now: this.now() });
    return { code, expiresInSeconds: this.cfg.pairingCodeTtlSeconds };
  }

  private pairingCode(): string {
    const allowed = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no ambiguous chars
    let out = '';
    const bytes = new Uint8Array(8);
    crypto.getRandomValues(bytes);
    for (const b of bytes) out += allowed[b % allowed.length];
    return out;
  }

  private normalize(email: string): string {
    if (!email || !email.includes('@')) throw badRequest('email is invalid');
    return email.trim().toLowerCase();
  }
}

/** Deterministic-ish helper: exposes a fresh uuid for access token id. */
function randomUuidForSession(): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  bytes[6] = ((bytes[6] ?? 0) & 0x0f) | 0x40;
  bytes[8] = ((bytes[8] ?? 0) & 0x3f) | 0x80;
  const h = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}
