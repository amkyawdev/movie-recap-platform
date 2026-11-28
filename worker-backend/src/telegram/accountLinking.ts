import type { Store } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import { sha256Hex } from '../security/crypto';
import { badRequest, forbidden } from '../security/validation';

export interface LinkResult {
  ok: boolean;
  accountEmail?: string;
  message: string;
}

/**
 * Telegram linking is driven by a short-lived, single-use pairing code that was
 * generated INSIDE the authenticated app. The Telegram numeric user id is the
 * identity source; the username is informational only.
 */
export class AccountLinkingService {
  constructor(private store: Store, private audit: AuditLogger, private now: () => Date = () => new Date()) {}

  async consumePairingCode(
    codeRaw: string,
    telegramUserId: number,
    telegramUsername: string | null,
  ): Promise<LinkResult> {
    const code = codeRaw.trim().toUpperCase();
    const hash = await sha256Hex(`pair:${code}`);
    const record = await this.store.findPairingCodeByHash(hash);
    if (!record) return { ok: false, message: 'Unknown or expired link code. Generate a new one in the app.' };
    if (record.consumedAt) {
      await this.audit.log({ event: 'pairing_replay', actorType: 'telegram', metadata: { telegramUserId, reason: 'consumed' }, now: this.now() });
      return { ok: false, message: 'That code has already been used.' };
    }
    if (new Date(record.expiresAt).getTime() < this.now().getTime()) {
      await this.audit.log({ event: 'pairing_expired', actorType: 'telegram', metadata: { telegramUserId }, now: this.now() });
      return { ok: false, message: 'That code has expired. Generate a new one in the app.' };
    }
    const user = await this.store.findUserById(record.userId);
    if (!user || user.status !== 'active') return { ok: false, message: 'The linked account is unavailable.' };

    await this.store.consumePairingCode(record.id, this.now().toISOString());
    await this.store.linkTelegram({ userId: user.id, telegramUserId, username: telegramUsername, linkedBy: user.id });
    await this.audit.log({
      event: 'telegram_linked',
      actorUserId: user.id,
      actorType: 'telegram',
      subjectUserId: user.id,
      metadata: { telegramUserId, telegramUsername },
      now: this.now(),
    });
    return { ok: true, accountEmail: user.email, message: 'Account linked!' };
  }

  async viewLink(telegramUserId: number): Promise<LinkResult> {
    const link = await this.store.getTelegramLinkByTgId(telegramUserId);
    if (!link) return { ok: false, message: 'This Telegram account is not linked to any Movie Recap account.' };
    const user = await this.store.findUserById(link.userId);
    return { ok: true, accountEmail: user?.email ?? undefined, message: `Linked to ${user?.email ?? 'unknown account'}` };
  }

  async unlink(telegramUserId: number): Promise<LinkResult> {
    const link = await this.store.getTelegramLinkByTgId(telegramUserId);
    if (!link) return { ok: false, message: 'No linked account.' };
    await this.store.unlinkTelegram(link.userId, this.now().toISOString());
    await this.audit.log({ event: 'telegram_unlinked', actorUserId: link.userId, actorType: 'telegram', subjectUserId: link.userId, metadata: { telegramUserId }, now: this.now() });
    return { ok: true, message: 'Telegram unlinked from your account.' };
  }

  /** Admin helper: transfer a Telegram link between app accounts. */
  async assertAdmin(telegramUserId: number): Promise<void> {
    const isAdmin = await this.store.isAdminTelegram(telegramUserId);
    if (!isAdmin) throw forbidden('Admin-only command.');
  }

  async requireLinkedUser(telegramUserId: number): Promise<number> {
    const link = await this.store.getTelegramLinkByTgId(telegramUserId);
    if (!link) throw badRequest('Your Telegram is not linked. Send /link <code> first.');
    return link.userId;
  }
}
