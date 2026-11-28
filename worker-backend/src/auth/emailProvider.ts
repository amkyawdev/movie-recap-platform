import { notImplemented } from '../security/validation';
import type { AppConfig } from '../config';

export interface EmailMessage {
  to: string;
  subject: string;
  text: string;
  html?: string;
}

export interface EmailSendResult {
  delivered: boolean;
  provider: string;
  id?: string;
}

export interface EmailProvider {
  readonly name: string;
  send(message: EmailMessage): Promise<EmailSendResult>;
}

/** Provider that refuses to deliver; used when no email provider is configured. */
export class NullEmailProvider implements EmailProvider {
  readonly name = 'null';
  async send(message: EmailMessage): Promise<EmailSendResult> {
    throw notImplemented(
      'Email OTP delivery is not configured. Set EMAIL_PROVIDER=resend and RESEND_API_KEY to enable registration/login.',
    );
  }
}

/** Resend (https://resend.com) delivery via their HTTP API. */
export class ResendEmailProvider implements EmailProvider {
  readonly name = 'resend';
  constructor(private apiKey: string, private from: string) {}

  async send(message: EmailMessage): Promise<EmailSendResult> {
    const res = await fetch('https://api.resend.com/emails', {
      method: 'POST',
      headers: { Authorization: `Bearer ${this.apiKey}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        from: this.from,
        to: [message.to],
        subject: message.subject,
        text: message.text,
        html: message.html,
      }),
    });
    if (!res.ok) {
      const body = await res.text().catch(() => '');
      throw new Error(`Resend delivery failed (${res.status}): ${body.slice(0, 300)}`);
    }
    const data = (await res.json().catch(() => ({}))) as { id?: string };
    return { delivered: true, provider: 'resend', id: data.id };
  }
}

export function createEmailProvider(cfg: AppConfig): EmailProvider {
  if (cfg.emailProvider === 'resend') {
    if (!cfg.resendApiKey) {
      console.warn('EMAIL_PROVIDER=resend but RESEND_API_KEY missing; falling back to null provider (501).');
      return new NullEmailProvider();
    }
    return new ResendEmailProvider(cfg.resendApiKey, cfg.emailFrom);
  }
  return new NullEmailProvider();
}
