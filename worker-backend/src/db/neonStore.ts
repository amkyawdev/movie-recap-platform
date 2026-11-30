import type { SqlExecutor } from './client';
import type {
  AiJob, FeatureFlag, Identity, OneTimeCode, PairingCode, ResourceItem, ResourcePack,
  ResourceVersion, Session, Store, TelegramLink, User,
} from './store';

const NEON_UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Production Store implementation against Neon serverless Postgres.
 * All mutable statements are parameterized; credentials come from DATABASE_URL.
 */
export class NeonStore implements Store {
  constructor(private sql: SqlExecutor) {}

  private async rowToUser(row: Record<string, unknown>): Promise<User> {
    return {
      id: Number(row.id),
      email: String(row.email),
      displayName: row.display_name == null ? null : String(row.display_name),
      status: String(row.status),
      createdAt: String(row.created_at),
      lastLoginAt: row.last_login_at == null ? null : String(row.last_login_at),
    };
  }

  async findUserByEmail(email: string): Promise<User | null> {
    const rows = await this.sql.queryRows('SELECT * FROM users WHERE email = $1 LIMIT 1', [email]);
    return rows[0] ? this.rowToUser(rows[0]) : null;
  }

  async findUserById(id: number): Promise<User | null> {
    const rows = await this.sql.queryRows('SELECT * FROM users WHERE id = $1 LIMIT 1', [id]);
    return rows[0] ? this.rowToUser(rows[0]) : null;
  }

  async createUser(email: string, displayName: string | null): Promise<User> {
    const rows = await this.sql.queryRows(
      'INSERT INTO users (email, display_name) VALUES ($1, $2) ON CONFLICT (email) DO NOTHING RETURNING *',
      [email, displayName],
    );
    const row = rows[0];
    if (!row) throw new Error('UNIQUE users_email');
    return this.rowToUser(row);
  }

  async setUserStatus(id: number, status: string): Promise<void> {
    await this.sql.execute('UPDATE users SET status = $2, updated_at = now() WHERE id = $1', [id, status]);
  }

  async addIdentity(userId: number, provider: string, providerKey: string, metadata: unknown): Promise<void> {
    await this.sql.execute(
      `INSERT INTO user_identities (user_id, provider, provider_key, metadata)
       VALUES ($1, $2, $3, $4::jsonb)
       ON CONFLICT (provider, provider_key) DO NOTHING`,
      [userId, provider, providerKey, JSON.stringify(metadata ?? {})],
    );
  }

  async findIdentity(provider: string, providerKey: string): Promise<Identity | null> {
    const rows = await this.sql.queryRows(
      'SELECT id, user_id, provider, provider_key FROM user_identities WHERE provider = $1 AND provider_key = $2 LIMIT 1',
      [provider, providerKey],
    );
    const r = rows[0];
    return r
      ? { id: Number(r.id), userId: Number(r.user_id), provider: String(r.provider), providerKey: String(r.provider_key) }
      : null;
  }

  async setLastLogin(userId: number, at: string): Promise<void> {
    await this.sql.execute('UPDATE users SET last_login_at = $2 WHERE id = $1', [userId, at]);
  }

  async addRole(userId: number, role: string): Promise<void> {
    await this.sql.execute('INSERT INTO user_roles (user_id, role) VALUES ($1, $2) ON CONFLICT DO NOTHING', [userId, role]);
  }

  async getRoles(userId: number): Promise<string[]> {
    const rows = await this.sql.queryRows<{ role: string }>('SELECT role FROM user_roles WHERE user_id = $1', [userId]);
    return rows.map((r) => r.role);
  }

  async listUsers(search: string, limit: number, offset: number): Promise<User[]> {
    const rows = await this.sql.queryRows(
      `SELECT * FROM users
       WHERE email ILIKE '%' || $1 || '%' OR COALESCE(display_name,'') ILIKE '%' || $1 || '%' OR status ILIKE '%' || $1 || '%'
       ORDER BY id LIMIT $2 OFFSET $3`,
      [search, limit, offset],
    );
    return Promise.all(rows.map((r) => this.rowToUser(r)));
  }

  async isAdminUser(userId: number): Promise<boolean> {
    const rows = await this.sql.queryRows<{ role: string }>(
      "SELECT role FROM user_roles WHERE user_id = $1 AND role = 'admin' LIMIT 1",
      [userId],
    );
    return rows.length > 0;
  }

  async createOneTimeCode(opts: { userId: number | null; purpose: string; codeHash: string; expiresAt: string }): Promise<void> {
    await this.sql.execute(
      'INSERT INTO one_time_codes (user_id, purpose, code_hash, expires_at) VALUES ($1, $2, $3, $4)',
      [opts.userId, opts.purpose, opts.codeHash, opts.expiresAt],
    );
  }

  async findOneTimeCode(purpose: string, codeHash: string): Promise<OneTimeCode | null> {
    const rows = await this.sql.queryRows(
      'SELECT * FROM one_time_codes WHERE purpose = $1 AND code_hash = $2 ORDER BY id DESC LIMIT 1',
      [purpose, codeHash],
    );
    const r = rows[0];
    return r
      ? {
          id: Number(r.id),
          userId: r.user_id == null ? null : Number(r.user_id),
          purpose: String(r.purpose),
          codeHash: String(r.code_hash),
          expiresAt: String(r.expires_at),
          consumedAt: r.consumed_at == null ? null : String(r.consumed_at),
          attempts: Number(r.attempts),
          createdAt: String(r.created_at),
        }
      : null;
  }

  async consumeOneTimeCode(id: number, at: string): Promise<void> {
    await this.sql.execute('UPDATE one_time_codes SET consumed_at = $2 WHERE id = $1', [id, at]);
  }

  async incrementCodeAttempts(id: number): Promise<void> {
    await this.sql.execute('UPDATE one_time_codes SET attempts = attempts + 1 WHERE id = $1', [id]);
  }

  async createSession(opts: {
    userId: number;
    deviceId: string;
    deviceName: string | null;
    refreshTokenHash: string;
    refreshFamily: string;
    refreshExpiresAt: string;
    accessTokenId: string;
    accessExpiresAt: string;
    ip: string | null;
    userAgent: string | null;
  }): Promise<Session> {
    const rows = await this.sql.queryRows(
      `INSERT INTO user_sessions
         (user_id, device_id, device_name, refresh_token_hash, refresh_family, refresh_expires_at,
          access_token_id, access_expires_at, ip, user_agent)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10) RETURNING *`,
      [opts.userId, opts.deviceId, opts.deviceName, opts.refreshTokenHash, opts.refreshFamily, opts.refreshExpiresAt,
       opts.accessTokenId, opts.accessExpiresAt, opts.ip, opts.userAgent],
    );
    return this.rowToSession(rows[0]!);
  }

  private rowToSession(r: Record<string, unknown>): Session {
    return {
      id: String(r.id),
      userId: Number(r.user_id),
      deviceId: String(r.device_id),
      deviceName: r.device_name == null ? null : String(r.device_name),
      refreshTokenHash: String(r.refresh_token_hash),
      refreshFamily: String(r.refresh_family),
      refreshExpiresAt: String(r.refresh_expires_at),
      accessTokenId: r.access_token_id == null ? null : String(r.access_token_id),
      accessExpiresAt: r.access_expires_at == null ? null : String(r.access_expires_at),
      revokedAt: r.revoked_at == null ? null : String(r.revoked_at),
      revokedBy: r.revoked_by == null ? null : String(r.revoked_by),
      lastUsedAt: r.last_used_at == null ? null : String(r.last_used_at),
    };
  }

  async getSession(id: string): Promise<Session | null> {
    const rows = await this.sql.queryRows('SELECT * FROM user_sessions WHERE id = $1 LIMIT 1', [id]);
    return rows[0] ? this.rowToSession(rows[0]) : null;
  }

  async findSessionByRefreshHash(hash: string): Promise<(Session & { userEmail: string; userStatus: string }) | null> {
    const rows = await this.sql.queryRows(
      `SELECT s.*, u.email AS user_email, u.status AS user_status
       FROM user_sessions s JOIN users u ON u.id = s.user_id
       WHERE s.refresh_token_hash = $1 LIMIT 1`,
      [hash],
    );
    const r = rows[0];
    return r ? { ...this.rowToSession(r), userEmail: String(r.user_email), userStatus: String(r.user_status) } : null;
  }

  async rotateSessionRefresh(opts: {
    sessionId: string;
    refreshTokenHash: string;
    refreshExpiresAt: string;
    accessTokenId: string;
    accessExpiresAt: string;
  }): Promise<void> {
    await this.sql.execute(
      `UPDATE user_sessions SET refresh_token_hash = $2, refresh_expires_at = $3,
        access_token_id = $4, access_expires_at = $5, refresh_issued_at = now(), last_used_at = now()
       WHERE id = $1`,
      [opts.sessionId, opts.refreshTokenHash, opts.refreshExpiresAt, opts.accessTokenId, opts.accessExpiresAt],
    );
  }

  async revokeSession(id: string, by: string, at: string): Promise<void> {
    await this.sql.execute(
      'UPDATE user_sessions SET revoked_at = $3, revoked_by = $2 WHERE id = $1 AND revoked_at IS NULL',
      [id, by, at],
    );
  }

  async revokeAllSessions(userId: number, exceptId: string | null, at: string): Promise<void> {
    await this.sql.execute(
      `UPDATE user_sessions SET revoked_at = $3, revoked_by = 'user' WHERE user_id = $1 AND ($2::uuid IS NULL OR id <> $2::uuid) AND revoked_at IS NULL`,
      [userId, exceptId, at],
    );
  }

  async listUserSessions(userId: number): Promise<Session[]> {
    const rows = await this.sql.queryRows('SELECT * FROM user_sessions WHERE user_id = $1 ORDER BY created_at DESC', [userId]);
    return rows.map((r) => this.rowToSession(r));
  }

  async touchSession(id: string, at: string): Promise<void> {
    await this.sql.execute('UPDATE user_sessions SET last_used_at = $2 WHERE id = $1', [id, at]);
  }

  async revokeAccessByFamily(family: string, at: string): Promise<void> {
    await this.sql.execute(
      `UPDATE user_sessions SET revoked_at = $3, revoked_by = 'refresh_rotation' WHERE refresh_family = $1 AND revoked_at IS NULL`,
      [family, at],
    );
  }
  async setSessionAccessToken(id: string, accessTokenId: string, accessExpiresAt: string): Promise<void> {
    await this.sql.execute(
      'UPDATE user_sessions SET access_token_id = $2, access_expires_at = $3 WHERE id = $1',
      [id, accessTokenId, accessExpiresAt],
    );
  }

  async createPairingCode(opts: { userId: number; codeHash: string; expiresAt: string; ip: string | null }): Promise<number> {
    const rows = await this.sql.queryRows<{ id: number }>(
      'INSERT INTO pairing_codes (user_id, code_hash, expires_at, created_by_ip) VALUES ($1,$2,$3,$4) RETURNING id',
      [opts.userId, opts.codeHash, opts.expiresAt, opts.ip],
    );
    return Number(rows[0]!.id);
  }

  async findPairingCodeByHash(codeHash: string): Promise<PairingCode | null> {
    const rows = await this.sql.queryRows('SELECT * FROM pairing_codes WHERE code_hash = $1 ORDER BY id DESC LIMIT 1', [codeHash]);
    const r = rows[0];
    return r
      ? { id: Number(r.id), userId: Number(r.user_id), codeHash: String(r.code_hash), expiresAt: String(r.expires_at), consumedAt: r.consumed_at == null ? null : String(r.consumed_at), createdAt: String(r.created_at) }
      : null;
  }

  async consumePairingCode(id: number, at: string): Promise<void> {
    await this.sql.execute('UPDATE pairing_codes SET consumed_at = $2 WHERE id = $1', [id, at]);
  }

  async linkTelegram(opts: { userId: number; telegramUserId: number; username: string | null; linkedBy: number | null }): Promise<void> {
    await this.sql.execute(
      `INSERT INTO telegram_links (user_id, telegram_user_id, telegram_username, linked_by_user_id)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (user_id) DO UPDATE SET telegram_user_id = EXCLUDED.telegram_user_id,
         telegram_username = EXCLUDED.telegram_username, unlinked_at = NULL`,
      [opts.userId, opts.telegramUserId, opts.username, opts.linkedBy],
    );
  }

  private rowToTelegramLink(r: Record<string, unknown>): TelegramLink {
    return {
      userId: Number(r.user_id),
      telegramUserId: Number(r.telegram_user_id),
      telegramUsername: r.telegram_username == null ? null : String(r.telegram_username),
      linkedAt: String(r.linked_at),
      unlinkedAt: r.unlinked_at == null ? null : String(r.unlinked_at),
    };
  }

  async getTelegramLinkByUserId(userId: number): Promise<TelegramLink | null> {
    const rows = await this.sql.queryRows('SELECT * FROM telegram_links WHERE user_id = $1 AND unlinked_at IS NULL LIMIT 1', [userId]);
    return rows[0] ? this.rowToTelegramLink(rows[0]) : null;
  }

  async getTelegramLinkByTgId(telegramUserId: number): Promise<TelegramLink | null> {
    const rows = await this.sql.queryRows('SELECT * FROM telegram_links WHERE telegram_user_id = $1 AND unlinked_at IS NULL LIMIT 1', [telegramUserId]);
    return rows[0] ? this.rowToTelegramLink(rows[0]) : null;
  }

  async unlinkTelegram(userId: number, at: string): Promise<void> {
    await this.sql.execute(
      'UPDATE telegram_links SET unlinked_at = $2, telegram_user_id = NULL WHERE user_id = $1 AND unlinked_at IS NULL',
      [userId, at],
    );
  }

  async listTelegramAdminIds(): Promise<number[]> {
    const rows = await this.sql.queryRows('SELECT telegram_user_id FROM telegram_admin_allowlist');
    return rows.map((r) => Number(r.telegram_user_id));
  }

  async listNeonPendingUsers(): Promise<Array<{ id: string; email: string; name: string | null; createdAt: string }>> {
    const rows = await this.sql.queryRows(
      "SELECT id::text AS id, email, name, to_char(\"createdAt\", 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS created_at " +
        'FROM "neon_auth"."user" WHERE "emailVerified" = false AND banned = false ORDER BY "createdAt" ASC',
    );
    return rows.map((r) => ({
      id: String(r.id),
      email: String(r.email),
      name: r.name == null ? null : String(r.name),
      createdAt: String(r.created_at),
    }));
  }

  async approveNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const id = NEON_UUID_RE.test(ref.trim()) ? ref.trim() : null;
    const rows = id
      ? await this.sql.queryRows(
          'UPDATE "neon_auth"."user" SET \"emailVerified\" = true, banned = false, \"banReason\" = NULL, \"banExpires\" = NULL WHERE id = $1::uuid RETURNING email',
          [id],
        )
      : await this.sql.queryRows(
          'UPDATE "neon_auth"."user" SET \"emailVerified\" = true, banned = false, \"banReason\" = NULL, \"banExpires\" = NULL WHERE lower(email) = lower($1) RETURNING email',
          [ref.trim()],
        );
    if (rows.length === 0) return { ok: false, error: 'User not found' };
    return { ok: true, email: String(rows[0]!.email) };
  }

  async rejectNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const id = NEON_UUID_RE.test(ref.trim()) ? ref.trim() : null;
    const rows = id
      ? await this.sql.queryRows(
          'UPDATE "neon_auth"."user" SET banned = true, \"banReason\" = \'rejected by admin\', \"banExpires\" = NULL WHERE id = $1::uuid RETURNING email',
          [id],
        )
      : await this.sql.queryRows(
          'UPDATE "neon_auth"."user" SET banned = true, \"banReason\" = \'rejected by admin\', \"banExpires\" = NULL WHERE lower(email) = lower($1) RETURNING email',
          [ref.trim()],
        );
    if (rows.length === 0) return { ok: false, error: 'User not found' };
    return { ok: true, email: String(rows[0]!.email) };
  }

  async listNeonUsers(search?: string): Promise<Array<{ id: string; email: string; code: string | null; emailVerified: boolean; banned: boolean }>> {
    const q = (search ?? '').trim();
    const rows = await this.sql.queryRows(
      'SELECT DISTINCT ON (u.id) u.id::text AS id, u.email AS email, v.value AS code, u.\"emailVerified\" AS email_verified, u.banned AS banned ' +
        'FROM "neon_auth"."user" u ' +
        'LEFT JOIN "neon_auth".verification v ON lower(v.identifier) = lower(u.email) ' +
        "WHERE ($1 = '' OR lower(u.email) LIKE lower('%' || $1 || '%')) " +
        'ORDER BY u.id, v.\"createdAt\" DESC',
      [q],
    );
    return rows.map((r) => ({
      id: String(r.id),
      email: String(r.email),
      code: r.code == null ? null : String(r.code),
      emailVerified: Boolean(r.email_verified),
      banned: Boolean(r.banned),
    }));
  }

  async isAdminTelegram(telegramUserId: number): Promise<boolean> {
    const rows = await this.sql.queryRows('SELECT role FROM telegram_admin_allowlist WHERE telegram_user_id = $1', [telegramUserId]);
    return rows.length > 0;
  }

  async insertUpdateReceipt(updateId: number): Promise<boolean> {
    const rows = await this.sql.queryRows<{ produced: number }>(
      'INSERT INTO telegram_update_receipts (update_id) VALUES ($1) ON CONFLICT (update_id) DO NOTHING RETURNING update_id',
      [updateId],
    );
    return rows.length > 0;
  }

  async isUpdateProcessed(updateId: number): Promise<boolean> {
    const rows = await this.sql.queryRows('SELECT 1 FROM telegram_update_receipts WHERE update_id = $1', [updateId]);
    return rows.length > 0;
  }

  async getFeatureFlag(key: string): Promise<FeatureFlag | null> {
    const rows = await this.sql.queryRows('SELECT * FROM feature_flags WHERE key = $1', [key]);
    const r = rows[0];
    return r ? { key: String(r.key), value: r.value, description: r.description == null ? null : String(r.description), updatedAt: String(r.updated_at) } : null;
  }

  async setFeatureFlag(key: string, value: unknown, description: string | null, at: string): Promise<void> {
    await this.sql.execute(
      `INSERT INTO feature_flags (key, value, description, updated_at) VALUES ($1, $2::jsonb, $3, $4)
       ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, description = EXCLUDED.description, updated_at = EXCLUDED.updated_at`,
      [key, JSON.stringify(value), description, at],
    );
  }

  async listFeatureFlags(): Promise<FeatureFlag[]> {
    const rows = await this.sql.queryRows('SELECT * FROM feature_flags ORDER BY key');
    return rows.map((r) => ({ key: String(r.key), value: r.value, description: r.description == null ? null : String(r.description), updatedAt: String(r.updated_at) }));
  }

  async listResourcePacks(): Promise<ResourcePack[]> {
    const rows = await this.sql.queryRows("SELECT * FROM resource_packs WHERE status = 'active' ORDER BY id");
    return rows.map((r) => ({
      id: String(r.id),
      displayName: String(r.display_name),
      category: String(r.category),
      description: r.description == null ? null : String(r.description),
      status: String(r.status),
    }));
  }

  async listActiveResources(): Promise<ResourceItem[]> {
    const rows = await this.sql.queryRows("SELECT * FROM resources WHERE status = 'active' ORDER BY id");
    return rows.map((r) => ({
      id: String(r.id),
      packId: String(r.pack_id),
      name: String(r.name),
      kind: String(r.kind),
      version: String(r.version),
      r2Key: String(r.r2_key),
      sizeBytes: Number(r.size_bytes),
      sha256: String(r.sha256),
      requiresFeatures: r.requires_features,
      optional: Boolean(r.optional),
      isPrivate: Boolean(r.is_private),
      status: String(r.status),
    }));
  }

  async getResource(id: string): Promise<ResourceItem | null> {
    const rows = await this.sql.queryRows('SELECT * FROM resources WHERE id = $1 LIMIT 1', [id]);
    const r = rows[0];
    return r
      ? {
          id: String(r.id),
          packId: String(r.pack_id),
          name: String(r.name),
          kind: String(r.kind),
          version: String(r.version),
          r2Key: String(r.r2_key),
          sizeBytes: Number(r.size_bytes),
          sha256: String(r.sha256),
          requiresFeatures: r.requires_features,
          optional: Boolean(r.optional),
          isPrivate: Boolean(r.is_private),
          status: String(r.status),
        }
      : null;
  }

  async getResourceVersion(resourceId: string, version: string): Promise<ResourceVersion | null> {
    const rows = await this.sql.queryRows(
      'SELECT resource_id, version, r2_key, size_bytes, sha256 FROM resource_versions WHERE resource_id = $1 AND version = $2 LIMIT 1',
      [resourceId, version],
    );
    const r = rows[0];
    return r
      ? { resourceId: String(r.resource_id), version: String(r.version), r2Key: String(r.r2_key), sizeBytes: Number(r.size_bytes), sha256: String(r.sha256) }
      : null;
  }

  async recordResourceDownload(userId: number, resourceId: string, version: string, status: string): Promise<void> {
    await this.sql.execute(
      'INSERT INTO resource_downloads (user_id, resource_id, version, status) VALUES ($1, $2, $3, $4)',
      [userId, resourceId, version, status],
    );
  }

  async createJob(opts: {
    userId: number;
    jobType: string;
    stage: string;
    inputUri: string | null;
    inputMetadata: Record<string, unknown>;
    modelIds: Record<string, unknown>;
    maxRetries: number;
  }): Promise<AiJob> {
    const rows = await this.sql.queryRows(
      `INSERT INTO ai_jobs (user_id, job_type, stage, input_uri, input_metadata, model_ids, max_retries)
       VALUES ($1,$2,$3,$4,$5::jsonb,$6::jsonb,$7) RETURNING *`,
      [opts.userId, opts.jobType, opts.stage, opts.inputUri, JSON.stringify(opts.inputMetadata), JSON.stringify(opts.modelIds), opts.maxRetries],
    );
    return this.rowToJob(rows[0]!);
  }

  private rowToJob(r: Record<string, unknown>): AiJob {
    return {
      id: String(r.id),
      userId: Number(r.user_id),
      jobType: String(r.job_type),
      status: String(r.status),
      stage: String(r.stage),
      progress: Number(r.progress),
      inputUri: r.input_uri == null ? null : String(r.input_uri),
      inputMetadata: (r.input_metadata as Record<string, unknown>) ?? {},
      outputMetadata: (r.output_metadata as Record<string, unknown>) ?? {},
      modelIds: (r.model_ids as Record<string, unknown>) ?? {},
      error: r.error == null ? null : String(r.error),
      retryCount: Number(r.retry_count),
      maxRetries: Number(r.max_retries),
      createdAt: String(r.created_at),
      updatedAt: String(r.updated_at),
    };
  }

  async getJob(id: string): Promise<AiJob | null> {
    const rows = await this.sql.queryRows('SELECT * FROM ai_jobs WHERE id = $1 LIMIT 1', [id]);
    return rows[0] ? this.rowToJob(rows[0]) : null;
  }

  async updateJob(id: string, patch: Partial<Pick<AiJob, 'status' | 'stage' | 'progress' | 'error' | 'outputMetadata' | 'retryCount'>>): Promise<void> {
    const sets: string[] = [];
    const params: unknown[] = [id];
    const add = (col: string, val: unknown, cast?: string) => {
      params.push(val);
      sets.push(`${col} = $${params.length}${cast ?? ''}`);
    };
    if (patch.status !== undefined) add('status', patch.status);
    if (patch.stage !== undefined) add('stage', patch.stage);
    if (patch.progress !== undefined) add('progress', patch.progress);
    if (patch.error !== undefined) add('error', patch.error);
    if (patch.outputMetadata !== undefined) add('output_metadata', JSON.stringify(patch.outputMetadata), '::jsonb');
    if (patch.retryCount !== undefined) add('retry_count', patch.retryCount);
    if (sets.length === 0) return;
    sets.push('updated_at = now()');
    await this.sql.execute(`UPDATE ai_jobs SET ${sets.join(', ')} WHERE id = $1`, params);
  }

  async listUserJobs(userId: number, limit: number): Promise<AiJob[]> {
    const rows = await this.sql.queryRows('SELECT * FROM ai_jobs WHERE user_id = $1 ORDER BY created_at DESC LIMIT $2', [userId, limit]);
    return rows.map((r) => this.rowToJob(r));
  }

  async listJobsByStatus(status: string, limit: number): Promise<AiJob[]> {
    const rows = await this.sql.queryRows('SELECT * FROM ai_jobs WHERE status = $1 ORDER BY created_at LIMIT $2', [status, limit]);
    return rows.map((r) => this.rowToJob(r));
  }

  async insertAuditLog(ev: {
    actorUserId: number | null;
    event: string;
    actorType: string;
    subjectUserId: number | null;
    metadata: string;
    ip: string | null;
    now: string;
  }): Promise<void> {
    await this.sql.execute(
      `INSERT INTO auth_audit_logs (actor_user_id, event, actor_type, subject_user_id, metadata, ip, created_at)
       VALUES ($1,$2,$3,$4,$5::jsonb,$6,$7)`,
      [ev.actorUserId, ev.event, ev.actorType, ev.subjectUserId, ev.metadata, ev.ip, ev.now],
    );
  }
}