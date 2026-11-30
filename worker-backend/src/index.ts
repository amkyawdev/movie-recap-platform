import type { Env } from './env';
import { loadConfig } from './config';
import { createRateLimiter } from './security/rateLimiter';
import { AuditLogger } from './security/auditLogger';
import { TokenService } from './security/tokenService';
import { createEmailProvider } from './auth/emailProvider';
import { AuthService } from './auth/authService';
import { AuthMiddleware } from './auth/authMiddleware';
import { AccountLinkingService } from './telegram/accountLinking';
import { AdminGuard } from './telegram/adminGuard';
import { TelegramHttpApi } from './telegram/telegramApi';
import { TelegramCommands } from './telegram/commands';
import { TelegramWebhookHandler } from './telegram/webhookHandler';
import { ManifestService } from './resources/manifestService';
import { DownloadService } from './resources/downloadService';
import { AiJobHandler } from './ai/aiJobHandler';
import { HttpInferenceClient, StubInferenceClient } from './ai/aiProviderClient';
import { JobStatusService } from './ai/jobStatusService';
import { Router } from './router';
import { NeonStore } from './db/neonStore';
import type { Store } from './db/store';
import { createNeonExecutor, type SqlExecutor } from './db/client';

// Module-level executor cache (per isolate). Safe because DATABASE_URL is a
// binding; in local dev it is read once. Never do this for tokens/secrets.
let executorPromise: Promise<SqlExecutor> | null = null;

function getExecutor(env: Env): Promise<SqlExecutor> {
  if (!executorPromise) {
    executorPromise = createNeonExecutor(env.DATABASE_URL).catch((e: unknown) => {
      executorPromise = null;
      throw e;
    });
  }
  return executorPromise!;
}

function getInference(env: Env) {
  if (env.AI_INFERENCE_BASE_URL && env.AI_INFERENCE_API_KEY) {
    return new HttpInferenceClient({ baseUrl: env.AI_INFERENCE_BASE_URL, apiKey: env.AI_INFERENCE_API_KEY });
  }
  return new StubInferenceClient(async () => ({
    accepted: false,
    reason: 'AI_INFERENCE_BASE_URL / AI_INFERENCE_API_KEY not configured; job queued but not dispatched.',
  }));
}

/** Build services for an Env. `storeOverride` lets tests inject MemoryStore. */
export async function buildRouter(
  env: Env,
  storeOverride?: Store,
  ctx?: { waitUntil(promise: Promise<unknown>): void },
): Promise<Router> {
  const cfg = loadConfig(env);
  const executor = await getExecutor(env);
  const store: Store = storeOverride ?? new NeonStore(executor);
  const audit = new AuditLogger(store);
  const tokens = new TokenService(env.AUTH_TOKEN_SIGNING_SECRET, env.AUTH_REFRESH_SIGNING_SECRET, cfg.accessTokenTtl, cfg.refreshTokenTtl);
  const email = createEmailProvider(cfg);
  const rate = createRateLimiter(env.RATE_LIMIT);
  const api = new TelegramHttpApi(env.TELEGRAM_BOT_TOKEN);

  // New registrations land in `pending` status; notify every allowlisted admin
  // on Telegram with Approve / Reject buttons so an operator can review them
  // against the Neon database before the account becomes usable.
  const auth = new AuthService(store, tokens, cfg, email, audit, rate, undefined, undefined, {
    onNewRegistration: async (userId, userEmail) => {
      const admins = await store.listTelegramAdminIds();
      const text = [
        '🆕 NEW REGISTRATION — AWAITING APPROVAL',
        '',
        `User #${userId}`,
        `Email: ${userEmail}`,
        '',
        'Verify against the database, then Approve or Reject.',
      ].join('\n');
      const keyboard = {
        inline_keyboard: [
          [
            { text: '✅ Approve', callback_data: `approve:${userId}` },
            { text: '❌ Reject', callback_data: `reject:${userId}` },
          ],
        ],
      };
      // Deliver without blocking the HTTP response; ctx.waitUntil keeps the
      // isolate alive so the send completes after the response is returned.
      const send = Promise.all(
        admins.map(async (tgId) => {
          try {
            await api.sendMessage(tgId, text, { replyMarkup: keyboard });
            console.log('registration notice delivered to telegram', tgId);
          } catch (e) {
            console.error('registration notice delivery failed', tgId, e instanceof Error ? e.message : String(e));
          }
        }),
      );
      if (ctx) ctx.waitUntil(send);
    },
    // Login code goes ONLY to the admin bot; users must come ask the admin for it.
    onLoginCode: async (_userId, userEmail, code) => {
      const admins = await store.listTelegramAdminIds();
      const text = [
        '🔑 LOGIN CODE REQUEST',
        '',
        `Email: ${userEmail}`,
        `Code: ${code}`,
        '',
        'Single-use. Give this to the user only when you approve; do not auto-send it.',
      ].join('\n');
      // Deliver via ctx.waitUntil so login responds instantly yet the code
      // actually reaches the operator's bot. Log success/failure for diagnosis.
      const send = Promise.all(
        admins.map(async (tgId) => {
          try {
            await api.sendMessage(tgId, text);
            console.log('login-code delivered to telegram', tgId);
          } catch (e) {
            console.error('login-code delivery failed', tgId, e instanceof Error ? e.message : String(e));
          }
        }),
      );
      if (ctx) ctx.waitUntil(send);
    },
  });

  const middleware = new AuthMiddleware(store, tokens);
  const linking = new AccountLinkingService(store, audit);
  const adminGuard = new AdminGuard(store);
  const commands = new TelegramCommands({ store, linking, auth, adminGuard, audit });
  const webhook = new TelegramWebhookHandler(store, commands, api, audit, env.TELEGRAM_WEBHOOK_SECRET, rate);
  const downloads = new DownloadService(store, env.RESOURCES, env.AUTH_TOKEN_SIGNING_SECRET);
  const inference = getInference(env);
  const aiJobs = new AiJobHandler(store, inference, audit, env.AI_JOB_CALLBACK_SECRET ?? '', () => new Date());
  const jobStatus = new JobStatusService(store);

  return new Router({
    store, cfg, auth, middleware, webhook,
    manifest: (origin) => ManifestService.forEnv(store, env, origin),
    downloads, aiJobs, jobStatus, audit, rate,
  });
}

export default {
  async fetch(
    request: Request,
    env: Env,
    ctx: { waitUntil(promise: Promise<unknown>): void },
  ): Promise<Response> {
    try {
      const router = await buildRouter(env, undefined, ctx);
      return await router.handle(request, env);
    } catch (e) {
      console.error('worker boot error', e);
      return new Response(JSON.stringify({ error: { code: 'internal', message: 'worker initialization failed' } }), {
        status: 500,
        headers: { 'content-type': 'application/json' },
      });
    }
  },
};
