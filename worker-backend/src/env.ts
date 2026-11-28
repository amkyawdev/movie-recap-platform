/**
 * Typed Cloudflare Worker environment (bindings + secrets).
 * Only names are declared here; values are provided via wrangler bindings,
 * `wrangler secret put`, and .dev.vars — never committed.
 */

export interface Env {
  // Neon serverless Postgres connection string (secret).
  DATABASE_URL: string;
  // HMAC signing keys for access tokens (secret).
  AUTH_TOKEN_SIGNING_SECRET: string;
  AUTH_REFRESH_SIGNING_SECRET: string;
  // Lifetimes in seconds.
  ACCESS_TOKEN_TTL_SECONDS?: string;
  REFRESH_TOKEN_TTL_SECONDS?: string;
  // Email OTP delivery: 'null' | 'resend' | 'smtp'
  EMAIL_PROVIDER?: string;
  EMAIL_FROM?: string;
  RESEND_API_KEY?: string;
  SMTP_HOST?: string;
  SMTP_PORT?: string;
  SMTP_USER?: string;
  SMTP_PASS?: string;
  SMTP_SECURE?: string;
  // Telegram
  TELEGRAM_BOT_TOKEN: string;
  TELEGRAM_BOT_USERNAME?: string;
  TELEGRAM_WEBHOOK_SECRET: string;
  // Feature flag defaults (JSON string).
  DEFAULT_FEATURE_FLAGS?: string;
  // AI inference (separate service)
  AI_INFERENCE_BASE_URL?: string;
  AI_INFERENCE_API_KEY?: string;
  AI_JOB_CALLBACK_SECRET?: string;
  // R2 resource bucket + KV rate-limit store.
  RESOURCES: R2Bucket;
  RATE_LIMIT: KVNamespace;
}

export function seconds(env: Env, key: 'ACCESS_TOKEN_TTL_SECONDS' | 'REFRESH_TOKEN_TTL_SECONDS', fallback: number): number {
  const v = Number(env[key]);
  return Number.isFinite(v) && v > 0 ? v : fallback;
}
