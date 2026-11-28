import type { Env } from './env';
import { seconds } from './env';

/**
 * Runtime configuration derived from Worker bindings + secrets.
 * Only structure, never secret material — secrets remain in Env.
 */
export interface AppConfig {
  emailProvider: 'resend' | 'null';
  emailFrom: string;
  resendApiKey?: string;
  accessTokenTtl: number;
  refreshTokenTtl: number;
  pairingCodeTtlSeconds: number;
  otpTtlSeconds: number;
  otpMaxAttempts: number;
}

export function loadConfig(env: Env): AppConfig {
  const provider = (env.EMAIL_PROVIDER ?? 'null').toLowerCase();
  if (provider !== 'resend' && provider !== 'null') {
    console.warn(`Unsupported EMAIL_PROVIDER "${provider}"; treating as null.`);
  }
  return {
    emailProvider: provider === 'resend' ? 'resend' : 'null',
    emailFrom: env.EMAIL_FROM ?? 'Movie Recap <noreply@example.com>',
    resendApiKey: env.RESEND_API_KEY,
    accessTokenTtl: seconds(env, 'ACCESS_TOKEN_TTL_SECONDS', 15 * 60),
    refreshTokenTtl: seconds(env, 'REFRESH_TOKEN_TTL_SECONDS', 30 * 24 * 3600),
    pairingCodeTtlSeconds: 10 * 60,
    otpTtlSeconds: 10 * 60,
    otpMaxAttempts: 5,
  };
}
