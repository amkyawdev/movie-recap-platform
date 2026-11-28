import type { Store } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import type { AuthService } from '../auth/authService';
import { AccountLinkingService } from './accountLinking';
import { AdminGuard } from './adminGuard';

export interface CommandDeps {
  store: Store;
  linking: AccountLinkingService;
  auth: AuthService;
  adminGuard: AdminGuard;
  audit: AuditLogger;
  now?: () => Date;
}

/**
 * Telegram command router.
 * Identity comes from Telegram's numeric `from.id`, never from the username.
 * Admin commands are gated by AdminGuard (allowlist + server-side role).
 */
export class TelegramCommands {
  constructor(private deps: CommandDeps) {}

  async handle(telegramUserId: number, username: string | null, messageText: string): Promise<string> {
    const text = (messageText ?? '').trim();
    const [cmdWithSlash, ...args] = text.split(/\s+/);
    const cmd = (cmdWithSlash ?? '').toLowerCase();
    const arg = args.join(' ').trim();

    switch (cmd) {
      case '/start':
      case '/help':
        return this.help();
      case '/link':
        return this.link(telegramUserId, username, arg);
      case '/me':
        return this.me(telegramUserId);
      case '/sessions':
        return this.sessions(telegramUserId);
      case '/logout':
        return this.logout(telegramUserId);
      case '/unlink':
        return this.unlink(telegramUserId);
      case '/admin':
        return this.adminPanel(telegramUserId);
      case '/users':
        return this.users(telegramUserId, arg);
      case '/user':
        return this.userDetail(telegramUserId, arg);
      case '/ban':
        return this.ban(telegramUserId, arg, true);
      case '/unban':
        return this.ban(telegramUserId, arg, false);
      case '/revoke':
        return this.revoke(telegramUserId, arg);
      case '/flags':
        return this.flags(telegramUserId);
      case '/pack':
        return this.pack(telegramUserId);
      case '/stats':
        return this.stats(telegramUserId);
      default:
        return 'Unknown command. Send /help for available commands.';
    }
  }

  private help(): string {
    return [
      '🎬 Movie Recap — Telegram control',
      '',
      'User commands:',
      '/link <CODE> — link this Telegram to your app account (code shown in the app)',
      '/me — show linked account',
      '/sessions — list your active app sessions',
      '/logout — revoke all app sessions',
      '/unlink — unlink Telegram',
      '/help — this help',
      '',
      'Admin commands (allowlisted + role checked):',
      '/admin, /users, /user, /ban, /unban, /revoke, /flags, /pack, /stats',
    ].join('\n');
  }

  private async link(telegramUserId: number, username: string | null, code: string): Promise<string> {
    if (!/^[A-Z0-9]{8}$/i.test(code)) return 'Usage: /link <8-character code>\nGenerate a code in the app: Account → Link Telegram.';
    const res = await this.deps.linking.consumePairingCode(code, telegramUserId, username);
    return res.ok ? `✅ ${res.message}` : `❌ ${res.message}`;
  }

  private async me(telegramUserId: number): Promise<string> {
    const res = await this.deps.linking.viewLink(telegramUserId);
    return res.ok ? `👤 ${res.message}` : `❌ ${res.message}`;
  }

  private async requireLinked(telegramUserId: number): Promise<number> {
    return this.deps.linking.requireLinkedUser(telegramUserId);
  }

  private async sessions(telegramUserId: number): Promise<string> {
    const userId = await this.requireLinked(telegramUserId);
    const { sessions } = await this.deps.auth.sessions(userId);
    if (sessions.length === 0) return 'No active sessions.';
    const lines = sessions.map((s, i) => {
      const device = s.deviceName ?? s.deviceId;
      const status = s.revokedAt ? `revoked ${s.revokedAt}` : `active · last used ${s.lastUsedAt ?? 'never'}`;
      return `${i + 1}. ${device} — ${status}`;
    });
    return ['Your sessions:', ...lines].join('\n');
  }

  private async logout(telegramUserId: number): Promise<string> {
    const userId = await this.requireLinked(telegramUserId);
    await this.deps.auth.logoutAll(userId, '', null);
    await this.deps.audit.log({ event: 'telegram_logout', actorUserId: userId, actorType: 'telegram', subjectUserId: userId, metadata: { telegramUserId }, now: this.deps.now?.() });
    return 'Logged out of all app sessions.';
  }

  private async unlink(telegramUserId: number): Promise<string> {
    const res = await this.deps.linking.unlink(telegramUserId);
    return res.ok ? `✅ ${res.message}` : `❌ ${res.message}`;
  }

  // ---- admin ---------------------------------------------------------------
  private async requireAdmin(telegramUserId: number): Promise<void> {
    const ok = await this.deps.adminGuard.isAdmin(telegramUserId);
    if (!ok) {
      await this.deps.audit.log({ event: 'admin_denied', actorType: 'telegram', metadata: { telegramUserId }, now: this.deps.now?.() });
      throw new Error('Forbidden: admin-only command.');
    }
  }

  private async adminPanel(telegramUserId: number): Promise<string> {
    await this.requireAdmin(telegramUserId);
    await this.deps.audit.log({ event: 'admin_panel', actorType: 'telegram', metadata: { telegramUserId }, now: this.deps.now?.() });
    return ['🛡️ Admin panel', '/users — list accounts', '/user <email|id> — account detail', '/ban <email|id>', '/unban <email|id>', '/revoke <session-uuid|user-id>', '/flags', '/pack', '/stats'].join('\n');
  }

  private async users(telegramUserId: number, search: string): Promise<string> {
    await this.requireAdmin(telegramUserId);
    const rows = await this.deps.store.listUsers(search || '', 10, 0);
    if (rows.length === 0) return 'No users found.';
    return ['Users:', ...rows.map((u) => `#${u.id} ${u.email} · ${u.status}`)].join('\n');
  }

  private async findUser(ref: string) {
    const id = Number(ref);
    const user = Number.isInteger(id) ? await this.deps.store.findUserById(id) : await this.deps.store.findUserByEmail(ref.trim().toLowerCase());
    if (!user) throw new Error('User not found.');
    return user;
  }

  private async userDetail(telegramUserId: number, ref: string): Promise<string> {
    await this.requireAdmin(telegramUserId);
    if (!ref) return 'Usage: /user <email|id>';
    const u = await this.findUser(ref);
    const roles = await this.deps.store.getRoles(u.id);
    const link = await this.deps.store.getTelegramLinkByUserId(u.id);
    return [
      `User #${u.id}`,
      `Email: ${u.email}`,
      `Status: ${u.status}`,
      `Roles: ${roles.join(', ') || 'none'}`,
      `Telegram linked: ${link ? `yes (id ${link.telegramUserId})` : 'no'}`,
    ].join('\n');
  }

  private async ban(telegramUserId: number, ref: string, ban: boolean): Promise<string> {
    await this.requireAdmin(telegramUserId);
    if (!ref) return `Usage: /${ban ? 'ban' : 'unban'} <email|id>`;
    const u = await this.findUser(ref);
    await this.deps.store.setUserStatus(u.id, ban ? 'banned' : 'active');
    await this.deps.audit.log({ event: ban ? 'ban' : 'unban', actorType: 'telegram', subjectUserId: u.id, metadata: { telegramUserId }, now: this.deps.now?.() });
    return `${ban ? 'Banned' : 'Unbanned'} ${u.email}`;
  }

  private async revoke(telegramUserId: number, ref: string): Promise<string> {
    await this.requireAdmin(telegramUserId);
    if (!ref) return 'Usage: /revoke <session-uuid|user-id>';
    const uuidRe = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
    if (uuidRe.test(ref)) {
      await this.deps.store.revokeSession(ref, 'admin', this.deps.now?.()?.toISOString() ?? new Date().toISOString());
      return `Revoked session ${ref}.`;
    }
    const userId = Number(ref);
    if (Number.isInteger(userId) && userId > 0) {
      await this.deps.store.revokeAllSessions(userId, null, this.deps.now?.()?.toISOString() ?? new Date().toISOString());
      return `Revoked all sessions for user #${userId}.`;
    }
    return 'Invalid target. Use a session UUID or a numeric user id.';
  }

  private async flags(telegramUserId: number): Promise<string> {
    await this.requireAdmin(telegramUserId);
    const flags = await this.deps.store.listFeatureFlags();
    if (flags.length === 0) return 'No feature flags.';
    return ['Feature flags:', ...flags.map((f) => `${f.key} = ${JSON.stringify(f.value)}`)].join('\n');
  }

  private async pack(telegramUserId: number): Promise<string> {
    await this.requireAdmin(telegramUserId);
    const packs = await this.deps.store.listResourcePacks();
    if (packs.length === 0) return 'No resource packs.';
    return ['Resource packs:', ...packs.map((p) => `${p.id} · ${p.displayName} [${p.category}] · ${p.status}`)].join('\n');
  }

  private async stats(telegramUserId: number): Promise<string> {
    await this.requireAdmin(telegramUserId);
    const users = await this.deps.store.listUsers('', 10000, 0);
    const activeJobs = await this.deps.store.listJobsByStatus('running', 1000);
    const flags = await this.deps.store.listFeatureFlags();
    return [
      '📊 Stats',
      `Accounts: ${users.length}`,
      `Running AI jobs: ${activeJobs.length}`,
      `Feature flags: ${flags.length}`,
    ].join('\n');
  }
}

export function commandError(e: unknown, telegramUserId: number): string {
  if (e instanceof Error && (e.message === 'Forbidden: admin-only command.' || e.message === 'User not found.')) return e.message;
  const msg = e instanceof Error ? e.message : 'Something went wrong.';
  return msg.length > 300 ? `${msg.slice(0, 297)}...` : msg;
}
