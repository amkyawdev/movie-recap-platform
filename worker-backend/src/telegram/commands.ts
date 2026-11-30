import type { Store } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import type { AuthService } from '../auth/authService';
import { AccountLinkingService } from './accountLinking';
import { AdminGuard } from './adminGuard';
import type { InlineKeyboardMarkup } from './telegramApi';

export interface CommandDeps {
  store: Store;
  linking: AccountLinkingService;
  auth: AuthService;
  adminGuard: AdminGuard;
  audit: AuditLogger;
  now?: () => Date;
}

/** Result of resolving an inline button: text to (re)show, plus an optional keyboard. */
export interface CallbackReply {
  text: string;
  keyboard?: InlineKeyboardMarkup | null;
}

const btn = (text: string, cmd: string) => ({ text, callback_data: `cmd:${cmd}` });
const row = (...b: ReturnType<typeof btn>[]) => b;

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
        return this.menuText(username);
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
      case '/pending':
        return this.pending(telegramUserId);
      case '/approve':
        return this.approveUser(telegramUserId, arg);
      case '/reject':
        return this.rejectUser(telegramUserId, arg);
      default:
        return 'Unknown command. Send /help for available commands.';
    }
  }

  /** Polished, professional main menu text (shown for /start and /help). */
  private menuText(username: string | null): string {
    const who = username ? `@${username}` : 'this Telegram';
    return [
      '🎬 Movie Recap — Studio Control',
      '',
      `Welcome, ${who}. Manage your account and the server from one place,`,
      'or tap a button below.',
      '',
      '📌 YOUR ACCOUNT',
      '• /me — linked account',
      '• /sessions — active app sessions',
      '• /logout — sign out every device',
      '• /unlink — disconnect Telegram',
      '',
      '🔗 LINK A DEVICE',
      'Open the app → Account → Link Telegram, then: /link <CODE>',
      '',
      '🛡️ ADMIN (allowlist + role required)',
      '• /admin — panel',
      '• /users, /user, /ban, /unban, /revoke',
      '• /pending · /approve · /reject — review registrations',
      '• /flags, /pack, /stats',
    ].join('\n');
  }

  /**
   * Interactive inline-keyboard menus. Returns the keyboard to attach to a
   * message, or `null` when the message is not a menu hub. Buttons navigate
   * via `cmd:<command>` callback data handled by [handleCallback].
   */
  async menuFor(telegramUserId: number, messageText: string): Promise<InlineKeyboardMarkup | null> {
    const cmd = (messageText ?? '').trim().toLowerCase().split(/\s+/)[0] ?? '';
    if (cmd === '/start' || cmd === '/help') return this.mainMenu(await this.deps.adminGuard.isAdmin(telegramUserId));
    if (cmd === '/admin') return this.adminPanelMenu();
    return null;
  }

  /** Handles an inline button press; re-renders the message with the result. */
  async handleCallback(telegramUserId: number, data: string): Promise<CallbackReply> {
    // Registration-review buttons (Neon Auth user id is a UUID or email).
    const approveMatch = /^approve:(.+)$/.exec(data);
    const rejectMatch = /^reject:(.+)$/.exec(data);
    if (approveMatch || rejectMatch) {
      const ref = approveMatch ? approveMatch[1]! : rejectMatch![1]!;
      try {
        const text = approveMatch
          ? await this.approveUser(telegramUserId, ref)
          : await this.rejectUser(telegramUserId, ref);
        const keyboard = (await this.deps.adminGuard.isAdmin(telegramUserId)) ? this.adminPanelMenu() : null;
        return { text, keyboard };
      } catch (e) {
        return { text: commandError(e, telegramUserId) };
      }
    }

    if (!data.startsWith('cmd:')) return { text: 'Unknown action.' };
    const cmd = data.slice(4);
    try {
      const text = await this.handle(telegramUserId, null, cmd);
      // Keep the message navigable: a specific hub keyboard if the command is a
      // menu hub, otherwise the user-friendly nav keyboard for the next tap.
      const hub = await this.menuFor(telegramUserId, cmd);
      const keyboard =
        hub ??
        (await this.deps.adminGuard.isAdmin(telegramUserId)
          ? this.adminPanelMenu()
          : this.mainMenu(false));
      return { text, keyboard };
    } catch (e) {
      return { text: commandError(e, telegramUserId) };
    }
  }

  private mainMenu(isAdmin: boolean): InlineKeyboardMarkup {
    const base: Array<ReturnType<typeof row>> = [
      row(btn('👤 Account', '/me'), btn('📱 Sessions', '/sessions')),
      row(btn('🚪 Logout', '/logout'), btn('🔗 Unlink', '/unlink')),
    ];
    if (isAdmin) {
      base.push(row(btn('🛡️ Admin panel', '/admin'), btn('👥 Users', '/users'), btn('📊 Stats', '/stats')));
    }
    base.push(row(btn('ℹ️ Help', '/help')));
    return { inline_keyboard: base };
  }

  private adminPanelMenu(): InlineKeyboardMarkup {
    return {
      inline_keyboard: [
        row(btn('👥 Users', '/users'), btn('📊 Stats', '/stats')),
        row(btn('⏳ Pending', '/pending'), btn('🚦 Flags', '/flags'), btn('📦 Packs', '/pack')),
        row(btn('⬅️ Main menu', '/help')),
      ],
    };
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
    const rows = await this.deps.store.listNeonUsers(search);
    if (rows.length === 0) return 'No users found.';
    const sep = '─'.repeat(52);
    const lines = rows.map((u) => {
      const status = u.banned ? '❌ banned' : u.emailVerified ? '✅ active' : '⏳ pending';
      return `${u.id.slice(0, 8)} | ${u.email} | ${u.code ?? '—'} | ${status}`;
    });
    return ['👥 Users', '', 'User ID | Email | Code | Status', sep, ...lines].join('\n');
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
      `Pending approvals: ${users.filter((u) => u.status === 'pending').length}`,
      `Running AI jobs: ${activeJobs.length}`,
      `Feature flags: ${flags.length}`,
    ].join('\n');
  }

  // ---- registration approval (Neon Auth users; falls back to worker users) ----
  private async pending(telegramUserId: number): Promise<string> {
    await this.requireAdmin(telegramUserId);
    const neon = await this.deps.store.listNeonPendingUsers();
    const publicPending = (await this.deps.store.listUsers('', 2000, 0)).filter((u) => u.status === 'pending');
    const lines: string[] = [];
    for (const u of neon) lines.push(`🆔 ${u.id.slice(0, 8)} · ${u.email} (Neon)`);
    for (const u of publicPending) lines.push(`🆔 #${u.id} · ${u.email} (Pending)`);
    if (lines.length === 0) return '✅ No registrations awaiting approval.';
    return ['⏳ Pending approvals:', '', ...lines, '', 'Approve: /approve <id|email>   Reject: /reject <id|email>'].join('\n');
  }

  private async approveUser(telegramUserId: number, ref: string): Promise<string> {
    await this.requireAdmin(telegramUserId);
    if (!ref) return 'Usage: /approve <id|email>';
    const res = await this.approveByRef(ref);
    if (!res.ok) return `❌ ${res.error ?? 'approval failed'}`;
    await this.deps.audit.log({ event: 'approve', actorType: 'telegram', metadata: { telegramUserId, email: res.email }, now: this.deps.now?.() });
    return `✅ Approved ${res.email}. They can now sign in.`;
  }

  private async rejectUser(telegramUserId: number, ref: string): Promise<string> {
    await this.requireAdmin(telegramUserId);
    if (!ref) return 'Usage: /reject <id|email>';
    const res = await this.rejectByRef(ref);
    if (!res.ok) return `❌ ${res.error ?? 'rejection failed'}`;
    await this.deps.audit.log({ event: 'reject', actorType: 'telegram', metadata: { telegramUserId, email: res.email }, now: this.deps.now?.() });
    return `❌ Rejected & removed ${res.email}.`;
  }

  private async approveByRef(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const neon = await this.deps.store.approveNeonUser(ref);
    if (neon.ok || neon.error !== 'User not found') return neon;
    const u = await this.tryFindPublicUser(ref);
    if (!u) return { ok: false, error: 'User not found' };
    await this.deps.store.setUserStatus(u.id, 'active');
    return { ok: true, email: u.email };
  }

  private async rejectByRef(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const neon = await this.deps.store.rejectNeonUser(ref);
    if (neon.ok || neon.error !== 'User not found') return neon;
    const u = await this.tryFindPublicUser(ref);
    if (!u) return { ok: false, error: 'User not found' };
    await this.deps.store.setUserStatus(u.id, 'deleted');
    const link = await this.deps.store.getTelegramLinkByUserId(u.id);
    if (link) await this.deps.store.unlinkTelegram(u.id, this.deps.now?.()?.toISOString() ?? new Date().toISOString());
    return { ok: true, email: u.email };
  }

  private async tryFindPublicUser(ref: string) {
    try {
      return await this.findUser(ref);
    } catch {
      return null;
    }
  }
}

export function commandError(e: unknown, telegramUserId: number): string {
  if (e instanceof Error && (e.message === 'Forbidden: admin-only command.' || e.message === 'User not found.')) return e.message;
  const msg = e instanceof Error ? e.message : 'Something went wrong.';
  return msg.length > 300 ? `${msg.slice(0, 297)}...` : msg;
}
