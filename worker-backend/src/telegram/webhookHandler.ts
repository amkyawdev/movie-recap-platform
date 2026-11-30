import type { Store } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import { constantTimeEqual } from '../security/crypto';
import type { RateLimiter } from '../security/rateLimiter';
import { json } from '../security/validation';
import { commandError, TelegramCommands } from './commands';
import type { SendOptions, TelegramApi } from './telegramApi';

const SECRET_HEADER = 'x-telegram-bot-api-secret-token';

interface UpdateFrom {
  id?: number;
  username?: string;
  first_name?: string;
}

interface MessageLike {
  text?: string;
}

interface CallbackQuery {
  id?: string;
  from?: UpdateFrom;
  data?: string;
  message?: { chat?: { id?: number }; message_id?: number };
}

interface Update {
  update_id?: number;
  message?: MessageLike & { from?: UpdateFrom; chat?: { id?: number } };
  callback_query?: CallbackQuery;
}

/**
 * Webhook entry:
 *  1. verify the Telegram webhook secret token (constant-time),
 *  2. deduplicate by update_id (idempotency receipt),
 *  3. rate-limit per telegram user,
 *  4. dispatch to commands and reply.
 */
export class TelegramWebhookHandler {
  constructor(
    private store: Store,
    private commands: TelegramCommands,
    private api: TelegramApi,
    private audit: AuditLogger,
    private webhookSecret: string,
    private rate: RateLimiter,
    private now: () => Date = () => new Date(),
  ) {}

  async handle(request: Request): Promise<Response> {
    // 1. Secret token verification (never trust the network origin alone).
    const header = request.headers.get(SECRET_HEADER);
    if (!header || !constantTimeEqual(header, this.webhookSecret)) {
      await this.audit.log({ event: 'telegram_webhook_invalid_secret', actorType: 'system', now: this.now() });
      return json({ error: { code: 'forbidden', message: 'invalid webhook secret' } }, 403);
    }

    let update: Update;
    try {
      update = (await request.json()) as Update;
    } catch {
      return json({ error: { code: 'validation_error', message: 'invalid JSON' } }, 400);
    }

    // 2. Idempotency: process each update_id exactly once.
    const updateId = update.update_id;
    if (typeof updateId !== 'number') return json({ ok: true }, 200);
    const isNew = await this.store.insertUpdateReceipt(updateId);
    if (!isNew) return json({ ok: true, deduplicated: true }, 200);

    const cq = update.callback_query;
    const message = update.message;
    const from = cq?.from ?? message?.from;
    const chatId = message?.chat?.id ?? cq?.message?.chat?.id ?? from?.id;
    const telegramUserId = from?.id;

    if (typeof telegramUserId !== 'number' || typeof chatId !== 'number') {
      return json({ ok: true }, 200);
    }

    // 3. Basic per-user rate limiting on commands/buttons.
    const rl = await this.rate.hit(`tg:${telegramUserId}`, 30, 60, this.now().getTime());
    if (!rl.allowed) {
      await this.api.sendMessage(chatId, 'Too many requests. Please slow down.').catch(() => {});
      return json({ ok: true }, 200);
    }

    // 3b. Inline menu button press.
    if (cq && typeof cq.data === 'string') {
      const res = await this.commands.handleCallback(telegramUserId, cq.data);
      if (cq.id) await this.api.answerCallbackQuery(cq.id).catch(() => {});
      const opts: SendOptions = res.keyboard ? { replyMarkup: res.keyboard } : {};
      const messageId = cq.message?.message_id;
      if (messageId != null) {
        await this.api.editMessageText(chatId, messageId, res.text, opts).catch(() => {});
      } else {
        await this.api.sendMessage(chatId, res.text, opts).catch(() => {});
      }
      return json({ ok: true }, 200);
    }

    // 4. Ordinary message command (with a menu keyboard for menu hubs).
    const text = message?.text ?? '';
    try {
      const reply = await this.commands.handle(telegramUserId, from?.username ?? null, text);
      const keyboard = await this.commands.menuFor(telegramUserId, text);
      await this.api
        .sendMessage(chatId, reply, keyboard ? { replyMarkup: keyboard } : undefined)
        .catch(() => {});
    } catch (e) {
      const reply = commandError(e, telegramUserId);
      await this.api.sendMessage(chatId, reply).catch(() => {});
      await this.audit.log({ event: 'telegram_command_error', actorType: 'telegram', metadata: { telegramUserId, text: text.slice(0, 200) }, now: this.now() });
    }

    return json({ ok: true }, 200);
  }
}
