/** Minimal Telegram Bot API client (HTTP). Token is read from Env secrets only. */

export interface TelegramApi {
  sendMessage(chatId: number, text: string, opts?: { replyTo?: number; parseMode?: 'HTML' | 'MarkdownV2' }): Promise<unknown>;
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

  async sendMessage(chatId: number, text: string, opts?: { replyTo?: number; parseMode?: 'HTML' | 'MarkdownV2' }): Promise<unknown> {
    return this.call('sendMessage', {
      chat_id: chatId,
      text,
      ...(opts?.replyTo ? { reply_to_message_id: opts.replyTo } : {}),
      ...(opts?.parseMode ? { parse_mode: opts.parseMode } : {}),
    });
  }

  async getMe(): Promise<{ id: number; username: string }> {
    return this.call('getMe', {});
  }
}
