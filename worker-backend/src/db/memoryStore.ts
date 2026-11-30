import type {
  AiJob, FeatureFlag, Identity, OneTimeCode, PairingCode, ResourceItem, ResourcePack,
  ResourceVersion, Session, Store, TelegramLink, User,
} from './store';

/**
 * Deterministic in-memory Store used by unit tests. Mirrors the Neon schema.
 * Enforces the same uniqueness/consistency rules that matter to the services.
 */
export class MemoryStore implements Store {
  users: User[] = [];
  identities: Identity[] = [];
  roles = new Map<number, Set<string>>();
  sessions: Session[] = [];
  oneTimeCodes: OneTimeCode[] = [];
  pairingCodes: PairingCode[] = [];
  telegramLinks: TelegramLink[] = [];
  telegramAdmins = new Set<number>();

  // Neon Auth users (approval console) — mirrors "neon_auth"."user".
  neonUsers = new Map<
    string,
    { id: string; email: string; name: string | null; emailVerified: boolean; banned: boolean; createdAt: string }
  >();
  featureFlags = new Map<string, FeatureFlag>();
  resourcePacks: ResourcePack[] = [];
  resources: ResourceItem[] = [];
  resourceVersions: ResourceVersion[] = [];
  resourceDownloads: Array<{ userId: number; resourceId: string; version: string; status: string }> = [];
  aiJobs: AiJob[] = [];
  updateReceipts = new Set<number>();
  auditLogs: unknown[] = [];

  private seq = 1;
  private nextId(): number {
    return this.seq++;
  }

  seedFeatureFlag(key: string, value: unknown, description?: string) {
    this.featureFlags.set(key, { key, value, description: description ?? null, updatedAt: new Date().toISOString() });
  }

  async findUserByEmail(email: string): Promise<User | null> {
    return this.users.find((u) => u.email === email) ?? null;
  }
  async findUserById(id: number): Promise<User | null> {
    return this.users.find((u) => u.id === id) ?? null;
  }
  async createUser(email: string, displayName: string | null): Promise<User> {
    if (this.users.some((u) => u.email === email)) throw new Error('UNIQUE users_email');
    const u: User = { id: this.nextId(), email, displayName, status: 'active', createdAt: new Date().toISOString(), lastLoginAt: null };
    this.users.push(u);
    return u;
  }
  async setUserStatus(id: number, status: string): Promise<void> {
    const u = await this.findUserById(id);
    if (u) u.status = status;
  }
  async addIdentity(userId: number, provider: string, providerKey: string, _metadata: unknown): Promise<void> {
    if (this.identities.some((i) => i.provider === provider && i.providerKey === providerKey)) throw new Error('UNIQUE identities');
    this.identities.push({ id: this.nextId(), userId, provider, providerKey });
  }
  async findIdentity(provider: string, providerKey: string): Promise<Identity | null> {
    return this.identities.find((i) => i.provider === provider && i.providerKey === providerKey) ?? null;
  }
  async setLastLogin(userId: number, at: string): Promise<void> {
    const u = await this.findUserById(userId);
    if (u) u.lastLoginAt = at;
  }
  async addRole(userId: number, role: string): Promise<void> {
    const set = this.roles.get(userId) ?? new Set<string>();
    set.add(role);
    this.roles.set(userId, set);
  }
  async getRoles(userId: number): Promise<string[]> {
    return [...(this.roles.get(userId) ?? new Set<string>())];
  }
  async listUsers(search: string, limit: number, offset: number): Promise<User[]> {
    const q = search.toLowerCase();
    return this.users
      .filter((u) => u.email.includes(q) || (u.displayName ?? '').toLowerCase().includes(q) || u.status.includes(q))
      .slice(offset, offset + limit);
  }
  async isAdminUser(userId: number): Promise<boolean> {
    return (await this.getRoles(userId)).includes('admin');
  }

  async createOneTimeCode(opts: { userId: number | null; purpose: string; codeHash: string; expiresAt: string }): Promise<void> {
    this.oneTimeCodes.push({ id: this.nextId(), userId: opts.userId, purpose: opts.purpose, codeHash: opts.codeHash, expiresAt: opts.expiresAt, consumedAt: null, attempts: 0, createdAt: new Date().toISOString() });
  }
  async findOneTimeCode(purpose: string, codeHash: string): Promise<OneTimeCode | null> {
    return this.oneTimeCodes.find((c) => c.purpose === purpose && c.codeHash === codeHash) ?? null;
  }
  async consumeOneTimeCode(id: number, at: string): Promise<void> {
    const c = this.oneTimeCodes.find((x) => x.id === id);
    if (c) c.consumedAt = at;
  }
  async incrementCodeAttempts(id: number): Promise<void> {
    const c = this.oneTimeCodes.find((x) => x.id === id);
    if (c) c.attempts += 1;
  }

  async createSession(opts: {
    userId: number; deviceId: string; deviceName: string | null; refreshTokenHash: string;
    refreshFamily: string; refreshExpiresAt: string; accessTokenId: string; accessExpiresAt: string;
    ip: string | null; userAgent: string | null;
  }): Promise<Session> {
    const s: Session = {
      id: crypto.randomUUID(),
      userId: opts.userId,
      deviceId: opts.deviceId,
      deviceName: opts.deviceName,
      refreshTokenHash: opts.refreshTokenHash,
      refreshFamily: opts.refreshFamily,
      refreshExpiresAt: opts.refreshExpiresAt,
      accessTokenId: opts.accessTokenId,
      accessExpiresAt: opts.accessExpiresAt,
      revokedAt: null,
      revokedBy: null,
      lastUsedAt: null,
    };
    this.sessions.push(s);
    return s;
  }
  async getSession(id: string): Promise<Session | null> {
    return this.sessions.find((s) => s.id === id) ?? null;
  }
  async findSessionByRefreshHash(hash: string): Promise<(Session & { userEmail: string; userStatus: string }) | null> {
    const s = this.sessions.find((x) => x.refreshTokenHash === hash) ?? null;
    if (!s) return null;
    const user = await this.findUserById(s.userId);
    return { ...s, userEmail: user?.email ?? '', userStatus: user?.status ?? 'deleted' };
  }
  async rotateSessionRefresh(opts: { sessionId: string; refreshTokenHash: string; refreshExpiresAt: string; accessTokenId: string; accessExpiresAt: string }): Promise<void> {
    const s = await this.getSession(opts.sessionId);
    if (s) {
      s.refreshTokenHash = opts.refreshTokenHash;
      s.refreshExpiresAt = opts.refreshExpiresAt;
      s.accessTokenId = opts.accessTokenId;
      s.accessExpiresAt = opts.accessExpiresAt;
    }
  }
  async revokeSession(id: string, by: string, at: string): Promise<void> {
    const s = await this.getSession(id);
    if (s && !s.revokedAt) { s.revokedAt = at; s.revokedBy = by; }
  }
  async revokeAllSessions(userId: number, exceptId: string | null, at: string): Promise<void> {
    for (const s of this.sessions) {
      if (s.userId === userId && s.id !== exceptId && !s.revokedAt) { s.revokedAt = at; s.revokedBy = 'user'; }
    }
  }
  async listUserSessions(userId: number): Promise<Session[]> {
    return this.sessions.filter((s) => s.userId === userId);
  }
  async touchSession(id: string, at: string): Promise<void> {
    const s = await this.getSession(id);
    if (s) s.lastUsedAt = at;
  }
  async revokeAccessByFamily(family: string, at: string): Promise<void> {
    for (const s of this.sessions) {
      if (s.refreshFamily === family && !s.revokedAt) { s.revokedAt = at; s.revokedBy = 'refresh_rotation'; }
    }
  }
  async setSessionAccessToken(id: string, accessTokenId: string, accessExpiresAt: string): Promise<void> {
    const s = await this.getSession(id);
    if (s) { s.accessTokenId = accessTokenId; s.accessExpiresAt = accessExpiresAt; }
  }

  async createPairingCode(opts: { userId: number; codeHash: string; expiresAt: string; ip: string | null }): Promise<number> {
    const id = this.nextId();
    this.pairingCodes.push({ id, userId: opts.userId, codeHash: opts.codeHash, expiresAt: opts.expiresAt, consumedAt: null, createdAt: new Date().toISOString() });
    return id;
  }
  async findPairingCodeByHash(codeHash: string): Promise<PairingCode | null> {
    return this.pairingCodes.find((c) => c.codeHash === codeHash) ?? null;
  }
  async consumePairingCode(id: number, at: string): Promise<void> {
    const c = this.pairingCodes.find((x) => x.id === id);
    if (c) c.consumedAt = at;
  }

  async linkTelegram(opts: { userId: number; telegramUserId: number; username: string | null; linkedBy: number | null }): Promise<void> {
    const existing = this.telegramLinks.find((l) => l.userId === opts.userId) ?? this.telegramLinks.find((l) => l.telegramUserId === opts.telegramUserId);
    if (existing) {
      existing.telegramUserId = opts.telegramUserId;
      existing.telegramUsername = opts.username;
      existing.unlinkedAt = null;
    } else {
      this.telegramLinks.push({ userId: opts.userId, telegramUserId: opts.telegramUserId, telegramUsername: opts.username, linkedAt: new Date().toISOString(), unlinkedAt: null });
    }
  }
  async getTelegramLinkByUserId(userId: number): Promise<TelegramLink | null> {
    return this.telegramLinks.find((l) => l.userId === userId && !l.unlinkedAt) ?? null;
  }
  async getTelegramLinkByTgId(telegramUserId: number): Promise<TelegramLink | null> {
    return this.telegramLinks.find((l) => l.telegramUserId === telegramUserId && !l.unlinkedAt) ?? null;
  }
  async unlinkTelegram(userId: number, at: string): Promise<void> {
    const l = await this.getTelegramLinkByUserId(userId);
    if (l) l.unlinkedAt = at;
  }
  async isAdminTelegram(telegramUserId: number): Promise<boolean> {
    return this.telegramAdmins.has(telegramUserId);
  }

  async listTelegramAdminIds(): Promise<number[]> {
    return Array.from(this.telegramAdmins);
  }

  async listNeonPendingUsers(): Promise<Array<{ id: string; email: string; name: string | null; createdAt: string }>> {
    return Array.from(this.neonUsers.values())
      .filter((u) => !u.emailVerified && !u.banned)
      .sort((a, b) => (a.createdAt < b.createdAt ? -1 : 1))
      .map((u) => ({ id: u.id, email: u.email, name: u.name, createdAt: u.createdAt }));
  }

  async approveNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const u = this.findNeonUser(ref);
    if (!u) return { ok: false, error: 'User not found' };
    u.emailVerified = true;
    u.banned = false;
    return { ok: true, email: u.email };
  }

  async rejectNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }> {
    const u = this.findNeonUser(ref);
    if (!u) return { ok: false, error: 'User not found' };
    u.banned = true;
    return { ok: true, email: u.email };
  }

  async listNeonUsers(search?: string): Promise<Array<{ id: string; email: string; code: string | null; emailVerified: boolean; banned: boolean }>> {
    const q = (search ?? '').trim().toLowerCase();
    return Array.from(this.neonUsers.values())
      .filter((u) => q === '' || u.email.toLowerCase().includes(q))
      .map((u) => ({ id: u.id, email: u.email, code: null, emailVerified: u.emailVerified, banned: u.banned }));
  }

  /** Test helper: create a Neon Auth user. Default: pending (unverified). */
  seedNeonUser(email: string, opts: { emailVerified?: boolean } = {}): { id: string; email: string; name: string | null; emailVerified: boolean; banned: boolean; createdAt: string } {
    const now = new Date().toISOString();
    const u = {
      id: crypto.randomUUID(),
      email,
      name: null,
      emailVerified: opts.emailVerified ?? false,
      banned: false,
      createdAt: now,
    };
    this.neonUsers.set(u.id, u);
    return u;
  }

  getNeonUser(id: string) {
    return this.neonUsers.get(id);
  }

  private findNeonUser(ref: string) {
    const id = /^[0-9a-f-]{36}$/i.test(ref.trim()) ? ref.trim() : null;
    const byId = id ? this.neonUsers.get(id) : undefined;
    if (byId) return byId;
    return Array.from(this.neonUsers.values()).find((u) => u.email.toLowerCase() === ref.trim().toLowerCase());
  }
  async insertUpdateReceipt(updateId: number): Promise<boolean> {
    if (this.updateReceipts.has(updateId)) return false;
    this.updateReceipts.add(updateId);
    return true;
  }
  async isUpdateProcessed(updateId: number): Promise<boolean> {
    return this.updateReceipts.has(updateId);
  }

  async getFeatureFlag(key: string): Promise<FeatureFlag | null> {
    return this.featureFlags.get(key) ?? null;
  }
  async setFeatureFlag(key: string, value: unknown, description: string | null, at: string): Promise<void> {
    this.featureFlags.set(key, { key, value, description, updatedAt: at });
  }
  async listFeatureFlags(): Promise<FeatureFlag[]> {
    return [...this.featureFlags.values()];
  }

  async listResourcePacks(): Promise<ResourcePack[]> {
    return this.resourcePacks;
  }
  async listActiveResources(): Promise<ResourceItem[]> {
    return this.resources.filter((r) => r.status === 'active');
  }
  async getResource(id: string): Promise<ResourceItem | null> {
    return this.resources.find((r) => r.id === id) ?? null;
  }
  async getResourceVersion(resourceId: string, version: string): Promise<ResourceVersion | null> {
    return this.resourceVersions.find((v) => v.resourceId === resourceId && v.version === version) ?? null;
  }
  async recordResourceDownload(userId: number, resourceId: string, version: string, status: string): Promise<void> {
    this.resourceDownloads.push({ userId, resourceId, version, status });
  }

  async createJob(opts: {
    userId: number; jobType: string; stage: string; inputUri: string | null;
    inputMetadata: Record<string, unknown>; modelIds: Record<string, unknown>; maxRetries: number;
  }): Promise<AiJob> {
    const now = new Date().toISOString();
    const j: AiJob = {
      id: crypto.randomUUID(),
      userId: opts.userId,
      jobType: opts.jobType,
      status: 'queued',
      stage: opts.stage,
      progress: 0,
      inputUri: opts.inputUri,
      inputMetadata: opts.inputMetadata,
      outputMetadata: {},
      modelIds: opts.modelIds,
      error: null,
      retryCount: 0,
      maxRetries: opts.maxRetries,
      createdAt: now,
      updatedAt: now,
    };
    this.aiJobs.push(j);
    return j;
  }
  async getJob(id: string): Promise<AiJob | null> {
    return this.aiJobs.find((j) => j.id === id) ?? null;
  }
  async updateJob(id: string, patch: Partial<Pick<AiJob, 'status' | 'stage' | 'progress' | 'error' | 'outputMetadata' | 'retryCount'>>): Promise<void> {
    const j = await this.getJob(id);
    if (j) Object.assign(j, patch, { updatedAt: new Date().toISOString() });
  }
  async listUserJobs(userId: number, limit: number): Promise<AiJob[]> {
    return this.aiJobs.filter((j) => j.userId === userId).slice(-limit).reverse();
  }
  async listJobsByStatus(status: string, limit: number): Promise<AiJob[]> {
    return this.aiJobs.filter((j) => j.status === status).slice(0, limit);
  }

  async insertAuditLog(ev: {
    actorUserId: number | null; event: string; actorType: string; subjectUserId: number | null;
    metadata: string; ip: string | null; now: string;
  }): Promise<void> {
    this.auditLogs.push(ev);
  }
}
