import type { Env } from './env';
import type { AppConfig } from './config';
import type { Store } from './db/store';
import { AuthService } from './auth/authService';
import { AuthMiddleware } from './auth/authMiddleware';
import { TelegramWebhookHandler } from './telegram/webhookHandler';
import { ManifestService } from './resources/manifestService';
import { DownloadService } from './resources/downloadService';
import { AiJobHandler } from './ai/aiJobHandler';
import { JobStatusService } from './ai/jobStatusService';
import type { AuditLogger } from './security/auditLogger';
import type { RateLimiter } from './security/rateLimiter';
import { badRequest, conflict, errorJson, forbidden, json, notFound, pendingApproval, readJson, unauthorized } from './security/validation';
import type { AuthContext } from './auth/authMiddleware';

export interface RouterDeps {
  store: Store;
  cfg: AppConfig;
  auth: AuthService;
  middleware: AuthMiddleware;
  webhook: TelegramWebhookHandler;
  manifest: (origin: string) => ManifestService;
  downloads: DownloadService;
  aiJobs: AiJobHandler;
  jobStatus: JobStatusService;
  audit: AuditLogger;
  rate: RateLimiter;
}

const CORS_HEADERS = {
  'access-control-allow-origin': '*',
  'access-control-allow-methods': 'GET, POST, DELETE, OPTIONS',
  'access-control-allow-headers': 'content-type, authorization, x-telegram-bot-api-secret-token',
  'access-control-max-age': '86400',
};

export class Router {
  constructor(private deps: RouterDeps) {}

  async handle(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: CORS_HEADERS });

    if (path === '/health') {
      return json({ ok: true, service: 'movie-recap-platform-worker', time: new Date().toISOString() });
    }

    if (path === '/webhook/telegram') {
      const res = await this.deps.webhook.handle(request);
      return res;
    }

    if (!path.startsWith('/api/v1')) return json({ error: { code: 'not_found', message: 'Not found' } }, 404);

    try {
      return await this.handleApi(request, env, path);
    } catch (e) {
      return errorJson(e);
    }
  }

  private async requireAuth(request: Request): Promise<AuthContext> {
    return this.deps.middleware.authenticate(request);
  }

  private async optionalAuth(request: Request): Promise<AuthContext | null> {
    try {
      return await this.requireAuth(request);
    } catch {
      return null;
    }
  }

  private async handleApi(request: Request, env: Env, path: string): Promise<Response> {
    const url = new URL(request.url);
    const origin = url.origin;
    const method = request.method;

    // ---- auth --------------------------------------------------------------
    if (path === '/api/v1/auth/register' && method === 'POST') {
      const body = (await readJson(request)) as { email?: string };
      const email = (body?.email ?? '').trim().toLowerCase();
      // One Gmail = one person: refuse to create a second account for an email
      // that already has an active account. Such users must Login instead.
      const existing = email ? await this.deps.store.findUserByEmail(email) : null;
      if (existing && existing.status !== 'pending' && existing.status !== 'deleted') {
        return errorJson(conflict('This Gmail is already registered. Please Login instead.'));
      }
      const res = await this.deps.auth.requestOtp(email, requestIp(request));
      return json(res, 201);
    }
    if (path === '/api/v1/auth/login' && method === 'POST') {
      const body = (await readJson(request)) as { email?: string };
      const email = (body?.email ?? '').trim().toLowerCase();
      const existing = email ? await this.deps.store.findUserByEmail(email) : null;
      // One Gmail = one person: login is only allowed for a real, active account.
      if (!existing) return errorJson(notFound('No account found for this Gmail. Please Register first.'));
      if (existing.status === 'pending') return errorJson(pendingApproval('Your account is still pending admin approval.'));
      if (existing.status !== 'active') return errorJson(forbidden('This account is not active.'));
      const res = await this.deps.auth.requestOtp(email, requestIp(request));
      return json(res);
    }
    if (path === '/api/v1/auth/verify-otp' && method === 'POST') {
      const body = (await readJson(request)) as { email?: string; code?: string; deviceId?: string; deviceName?: string; displayName?: string };
      const res = await this.deps.auth.verifyOtp({
        email: body?.email ?? '',
        code: body?.code ?? '',
        deviceId: body?.deviceId ?? '',
        deviceName: body?.deviceName ?? null,
        displayName: body?.displayName ?? null,
        ip: requestIp(request),
        userAgent: request.headers.get('user-agent'),
      });
      return json(res);
    }
    if (path === '/api/v1/auth/refresh' && method === 'POST') {
      const body = (await readJson(request)) as { refreshToken?: string };
      const res = await this.deps.auth.refresh(body?.refreshToken ?? '', requestIp(request));
      return json(res);
    }
    if (path === '/api/v1/auth/logout' && method === 'POST') {
      const body = (await readJson(request)) as { accessToken?: string; refreshToken?: string };
      await this.deps.auth.logout(body?.accessToken ?? null, body?.refreshToken ?? null, requestIp(request));
      return json({ ok: true });
    }
    if (path === '/api/v1/auth/logout-all' && method === 'POST') {
      const ctx = await this.requireAuth(request);
      await this.deps.auth.logoutAll(ctx.userId, ctx.sessionId, requestIp(request));
      return json({ ok: true });
    }
    if (path === '/api/v1/auth/me' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      const { user } = await this.deps.auth.me(ctx.userId);
      return json({ user, sessionId: ctx.sessionId });
    }
    if (path === '/api/v1/auth/account-status' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      const { user } = await this.deps.auth.me(ctx.userId);
      return json({ user, sessionId: ctx.sessionId, status: 'ok' });
    }
    if (path === '/api/v1/auth/sessions' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      const { sessions } = await this.deps.auth.sessions(ctx.userId);
      return json({ sessions });
    }
    if (path.startsWith('/api/v1/auth/sessions/') && method === 'DELETE') {
      const ctx = await this.requireAuth(request);
      const sessionId = path.slice('/api/v1/auth/sessions/'.length);
      await this.deps.auth.revokeSession(ctx.userId, sessionId, requestIp(request));
      return json({ ok: true });
    }

    // ---- pairing (Telegram linking, requested from the authenticated app) ----
    if (path === '/api/v1/pairing' && method === 'POST') {
      const ctx = await this.requireAuth(request);
      const res = await this.deps.auth.generatePairingCode(ctx.userId, requestIp(request));
      return json({ code: res.code, expiresInSeconds: res.expiresInSeconds }, 201);
    }

    // ---- resources -----------------------------------------------------------
    if (path === '/api/v1/resources/manifest' && method === 'GET') {
      const ctx = await this.optionalAuth(request);
      const manifest = await this.deps.manifest(origin).buildManifest(!!ctx);
      return json(manifest);
    }
    if (path === '/api/v1/resources/version' && method === 'GET') {
      const manifest = await this.deps.manifest(origin).buildManifest(false);
      return json({ manifestVersion: manifest.manifestVersion, generatedAt: manifest.generatedAt, packVersions: manifest.packs.map((p) => ({ id: p.id, resourceCount: p.resources.length })) });
    }
    const resourceMatch = path.match(/^\/api\/v1\/resources\/([^/]+)\/download$/);
    if (resourceMatch && method === 'GET') {
      const ctx = await this.optionalAuth(request);
      const res = await this.deps.downloads.stream(request, decodeURIComponent(resourceMatch[1]!), ctx ? { userId: ctx.userId } : undefined);
      return res;
    }
    const resourceMeta = path.match(/^\/api\/v1\/resources\/([^/]+)$/);
    if (resourceMeta && method === 'GET') {
      const ctx = await this.optionalAuth(request);
      const resource = await this.deps.store.getResource(decodeURIComponent(resourceMeta[1]!));
      if (!resource) throw notFound('resource not found');
      if (resource.isPrivate && !ctx) throw unauthorized('resource requires authentication');
      return json(resource);
    }

    // ---- AI jobs -------------------------------------------------------------
    if (path === '/api/v1/ai/jobs' && method === 'POST') {
      const ctx = await this.requireAuth(request);
      await this.deps.middleware.requirePermission(ctx, 'ai:create_jobs');
      const body = (await readJson(request)) as { jobType?: string; inputUri?: string; inputMetadata?: Record<string, unknown>; modelIds?: Record<string, unknown> };
      if (!body.jobType) throw unauthorized('jobType required');
      const job = await this.deps.aiJobs.create({
        userId: ctx.userId,
        jobType: body.jobType as never,
        inputUri: body.inputUri ?? null,
        inputMetadata: body.inputMetadata ?? {},
        modelIds: body.modelIds ?? {},
      });
      return json({ job }, 201);
    }
    if (path === '/api/v1/ai/jobs' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      const jobs = await this.deps.jobStatus.listForUser(ctx.userId, 50);
      return json({ jobs });
    }
    const aiCancel = path.match(/^\/api\/v1\/ai\/jobs\/([^/]+)\/cancel$/);
    if (aiCancel && method === 'POST') {
      const ctx = await this.requireAuth(request);
      const job = await this.deps.jobStatus.cancel(aiCancel[1]!, ctx.userId);
      return json({ job });
    }
    const aiEvent = path.match(/^\/api\/v1\/ai\/jobs\/([^/]+)\/events$/);
    if (aiEvent && method === 'POST') {
      const secret = request.headers.get('x-job-callback-secret') ?? '';
      const body = (await readJson(request)) as { status: string; stage?: string; progress?: number; error?: string | null; output?: Record<string, unknown> };
      const job = await this.deps.aiJobs.onEvent(aiEvent[1]!, secret, body);
      return json({ job });
    }
    const aiJob = path.match(/^\/api\/v1\/ai\/jobs\/([^/]+)$/);
    if (aiJob && method === 'GET') {
      const ctx = await this.requireAuth(request);
      const job = await this.deps.jobStatus.getOwnedJob(aiJob[1]!, ctx.userId);
      return json({ job });
    }

    // ---- admin ---------------------------------------------------------------
    if (path === '/api/v1/admin/users' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      await this.deps.middleware.requirePermission(ctx, 'user:list');
      const search = url.searchParams.get('search') ?? '';
      const rows = await this.deps.store.listUsers(search, 50, 0);
      return json({ users: rows });
    }
    const adminStatus = path.match(/^\/api\/v1\/admin\/users\/(\d+)\/status$/);
    if (adminStatus && method === 'POST') {
      const ctx = await this.requireAuth(request);
      await this.deps.middleware.requirePermission(ctx, 'user:ban');
      const body = (await readJson(request)) as { status?: string };
      const status = body?.status;
      if (status !== 'active' && status !== 'banned' && status !== 'deleted') throw badRequest('invalid status');
      const id = Number(adminStatus[1]!);
      await this.deps.store.setUserStatus(id, status as string);
      await this.deps.audit.log({ event: 'admin_status_change', actorUserId: ctx.userId, subjectUserId: id, metadata: { status } });
      return json({ ok: true });
    }
    if (path === '/api/v1/admin/flags' && method === 'GET') {
      const ctx = await this.requireAuth(request);
      await this.deps.middleware.requirePermission(ctx, 'feature_flag:update');
      const flags = await this.deps.store.listFeatureFlags();
      return json({ flags });
    }
    const flagSet = path.match(/^\/api\/v1\/admin\/flags\/([^/]+)$/);
    if (flagSet && method === 'PUT') {
      const ctx = await this.requireAuth(request);
      await this.deps.middleware.requirePermission(ctx, 'feature_flag:update');
      const body = (await readJson(request)) as { value?: unknown };
      await this.deps.store.setFeatureFlag(decodeURIComponent(flagSet[1]!), body?.value ?? true, null, new Date().toISOString());
      return json({ ok: true });
    }

    throw notFound();
  }
}

function requestIp(request: Request): string | null {
  const cf = request.headers.get('cf-connecting-ip');
  if (cf) return cf;
  const xff = request.headers.get('x-forwarded-for');
  return xff ? xff.split(',')[0]!.trim() : null;
}
