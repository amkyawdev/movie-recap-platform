/** Minimal Telegram Bot API client (HTTP). Token is read from Env secrets only. */

export type InlineKeyboardButton = { text: string; callback_data?: string; url?: string };
export type InlineKeyboardMarkup = { inline_keyboard: InlineKeyboardButton[][] };

export interface SendOptions {
  replyTo?: number;
  parseMode?: 'HTML' | 'MarkdownV2';
  replyMarkup?: InlineKeyboardMarkup;
}

export interface TelegramApi {
  sendMessage(chatId: number, text: string, opts?: SendOptions): Promise<unknown>;
  editMessageText(chatId: number, messageId: number, text: string, opts?: SendOptions): Promise<unknown>;
  answerCallbackQuery(queryId: string, text?: string): Promise<unknown>;
  getMe(): Promise<{ id: number; username: string }>;
}

export class TelegramHttpApi implements TelegramApi {
  private base: string;
  constructor(private botToken: string) {
    this.base = `https://api.telegram.org/bot${botToken}`;
  }

  private async call<T>(method: string, body: Record<string, unknown>): Promise<T> {
    const res = await fetch(`${this.base}/${method}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    if (!res.ok) throw new Error(`Telegram API ${method} failed: ${res.status}`);
    const data = (await res.json()) as { ok: boolean; result?: T; description?: string };
    if (!data.ok) throw new Error(`Telegram API ${method} error: ${data.description}`);
    return data.result as T;
  }

  private markup(opts?: SendOptions) {
    return opts?.replyMarkup ? { reply_markup: opts.replyMarkup } : {};
  }

  async sendMessage(chatId: number, text: string, opts?: SendOptions): Promise<unknown> {
    return this.call('sendMessage', {
      chat_id: chatId,
      text,
      ...(opts?.replyTo ? { reply_to_message_id: opts.replyTo } : {}),
      ...(opts?.parseMode ? { parse_mode: opts.parseMode } : {}),
      ...this.markup(opts),
    });
  }

  async editMessageText(chatId: number, messageId: number, text: string, opts?: SendOptions): Promise<unknown> {
    return this.call('editMessageText', {
      chat_id: chatId,
      message_id: messageId,
      text,
      ...(opts?.parseMode ? { parse_mode: opts.parseMode } : {}),
      ...this.markup(opts),
    });
  }

  async answerCallbackQuery(queryId: string, text?: string): Promise<unknown> {
    return this.call('answerCallbackQuery', {
      callback_query_id: queryId,
      ...(text ? { text, show_alert: false } : {}),
    });
  }

  async getMe(): Promise<{ id: number; username: string }> {
    return this.call('getMe', {});
  }
}
