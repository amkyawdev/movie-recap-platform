import type { Store } from '../db/store';

/**
 * Two-factor admin gate:
 *  1. numeric Telegram id must be present in telegram_admin_allowlist, AND
 *  2. the linked app account must have the `admin` role server-side.
 * A username alone is never sufficient.
 */
export class AdminGuard {
  constructor(private store: Store) {}

  async isAdmin(telegramUserId: number): Promise<boolean> {
    const allowlisted = await this.store.isAdminTelegram(telegramUserId);
    if (!allowlisted) return false;
    const link = await this.store.getTelegramLinkByTgId(telegramUserId);
    if (!link) return false;
    return this.store.isAdminUser(link.userId);
  }
}
