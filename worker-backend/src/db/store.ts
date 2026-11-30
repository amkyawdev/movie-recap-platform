/**
 * Typed database repository (Store) used by services.
 * Two implementations: `NeonStore` (production, Neon serverless Postgres)
 * and `MemoryStore` (deterministic in-memory store for unit tests).
 * Services depend only on this interface, so they are independently testable.
 */

export interface User {
  id: number;
  email: string;
  displayName: string | null;
  status: string; // active | banned | deleted
  createdAt: string;
  lastLoginAt: string | null;
}

export interface Identity {
  id: number;
  userId: number;
  provider: string;
  providerKey: string;
}

export interface Session {
  id: string;
  userId: number;
  deviceId: string;
  deviceName: string | null;
  refreshTokenHash: string;
  refreshFamily: string;
  refreshExpiresAt: string;
  accessTokenId: string | null;
  accessExpiresAt: string | null;
  revokedAt: string | null;
  revokedBy: string | null;
  lastUsedAt: string | null;
}

export interface OneTimeCode {
  id: number;
  userId: number | null;
  purpose: string;
  codeHash: string;
  expiresAt: string;
  consumedAt: string | null;
  attempts: number;
  createdAt: string;
}

export interface PairingCode {
  id: number;
  userId: number;
  codeHash: string;
  expiresAt: string;
  consumedAt: string | null;
  createdAt: string;
}

export interface TelegramLink {
  userId: number;
  telegramUserId: number;
  telegramUsername: string | null;
  linkedAt: string;
  unlinkedAt: string | null;
}

export interface FeatureFlag {
  key: string;
  value: unknown;
  description: string | null;
  updatedAt: string;
}

export interface ResourcePack {
  id: string;
  displayName: string;
  category: string; // essential | optional | ai
  description: string | null;
  status: string;
}

export interface ResourceItem {
  id: string;
  packId: string;
  name: string;
  kind: string;
  version: string;
  r2Key: string;
  sizeBytes: number;
  sha256: string;
  requiresFeatures: unknown;
  optional: boolean;
  isPrivate: boolean;
  status: string;
}

export interface ResourceVersion {
  resourceId: string;
  version: string;
  r2Key: string;
  sizeBytes: number;
  sha256: string;
}

export interface AiJob {
  id: string;
  userId: number;
  jobType: string;
  status: string;
  stage: string;
  progress: number;
  inputUri: string | null;
  inputMetadata: Record<string, unknown>;
  outputMetadata: Record<string, unknown>;
  modelIds: Record<string, unknown>;
  error: string | null;
  retryCount: number;
  maxRetries: number;
  createdAt: string;
  updatedAt: string;
}

export type Store = {
  // users / identities / roles
  findUserByEmail(email: string): Promise<User | null>;
  findUserById(id: number): Promise<User | null>;
  createUser(email: string, displayName: string | null): Promise<User>;
  setUserStatus(id: number, status: string): Promise<void>;
  addIdentity(userId: number, provider: string, providerKey: string, metadata: unknown): Promise<void>;
  findIdentity(provider: string, providerKey: string): Promise<Identity | null>;
  setLastLogin(userId: number, at: string): Promise<void>;
  addRole(userId: number, role: string): Promise<void>;
  getRoles(userId: number): Promise<string[]>;
  listUsers(search: string, limit: number, offset: number): Promise<User[]>;
  isAdminUser(userId: number): Promise<boolean>;

  // one-time codes (OTP + pairing share this table? pairing uses pairing_codes)
  createOneTimeCode(opts: { userId: number | null; purpose: string; codeHash: string; expiresAt: string }): Promise<void>;
  findOneTimeCode(purpose: string, codeHash: string): Promise<OneTimeCode | null>;
  consumeOneTimeCode(id: number, at: string): Promise<void>;
  incrementCodeAttempts(id: number): Promise<void>;

  // sessions
  createSession(
    opts: {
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
    },
  ): Promise<Session>;
  getSession(id: string): Promise<Session | null>;
  findSessionByRefreshHash(hash: string): Promise<Session & { userEmail: string; userStatus: string } | null>;
  rotateSessionRefresh(
    opts: { sessionId: string; refreshTokenHash: string; refreshExpiresAt: string; accessTokenId: string; accessExpiresAt: string },
  ): Promise<void>;
  revokeSession(id: string, by: string, at: string): Promise<void>;
  revokeAllSessions(userId: number, exceptId: string | null, at: string): Promise<void>;
  listUserSessions(userId: number): Promise<Session[]>;
  touchSession(id: string, at: string): Promise<void>;
  revokeAccessByFamily(family: string, at: string): Promise<void>;
  setSessionAccessToken(id: string, accessTokenId: string, accessExpiresAt: string): Promise<void>;

  // pairing codes
  createPairingCode(opts: { userId: number; codeHash: string; expiresAt: string; ip: string | null }): Promise<number>;
  findPairingCodeByHash(codeHash: string): Promise<PairingCode | null>;
  consumePairingCode(id: number, at: string): Promise<void>;

  // telegram
  linkTelegram(opts: { userId: number; telegramUserId: number; username: string | null; linkedBy: number | null }): Promise<void>;
  getTelegramLinkByUserId(userId: number): Promise<TelegramLink | null>;
  getTelegramLinkByTgId(telegramUserId: number): Promise<TelegramLink | null>;
  unlinkTelegram(userId: number, at: string): Promise<void>;
  isAdminTelegram(telegramUserId: number): Promise<boolean>;
  /** Numeric Telegram ids of all allowlisted admins (chat id = user id in DM). */
  listTelegramAdminIds(): Promise<number[]>;
  insertUpdateReceipt(updateId: number): Promise<boolean>;

  // Neon Auth users (approval console). Registration happens in Neon Auth
  // (email-OTP, its own delivery — no custom email domain needed); the bot
  // accepts (emailVerified=true) or rejects (banned=true).
  listNeonPendingUsers(): Promise<Array<{ id: string; email: string; name: string | null; createdAt: string }>>;
  approveNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }>;
  rejectNeonUser(ref: string): Promise<{ ok: boolean; email?: string; error?: string }>;
  /** All Neon Auth users with their latest verification code (for the bot users table). */
  listNeonUsers(search?: string): Promise<Array<{ id: string; email: string; code: string | null; emailVerified: boolean; banned: boolean }>>;
  isUpdateProcessed(updateId: number): Promise<boolean>;

  // feature flags
  getFeatureFlag(key: string): Promise<FeatureFlag | null>;
  setFeatureFlag(key: string, value: unknown, description: string | null, at: string): Promise<void>;
  listFeatureFlags(): Promise<FeatureFlag[]>;

  // resources
  listResourcePacks(): Promise<ResourcePack[]>;
  listActiveResources(): Promise<ResourceItem[]>;
  getResource(id: string): Promise<ResourceItem | null>;
  getResourceVersion(resourceId: string, version: string): Promise<ResourceVersion | null>;
  recordResourceDownload(userId: number, resourceId: string, version: string, status: string): Promise<void>;

  // ai jobs
  createJob(opts: {
    userId: number;
    jobType: string;
    stage: string;
    inputUri: string | null;
    inputMetadata: Record<string, unknown>;
    modelIds: Record<string, unknown>;
    maxRetries: number;
  }): Promise<AiJob>;
  getJob(id: string): Promise<AiJob | null>;
  updateJob(
    id: string,
    patch: Partial<Pick<AiJob, 'status' | 'stage' | 'progress' | 'error' | 'outputMetadata' | 'retryCount'>>,
  ): Promise<void>;
  listUserJobs(userId: number, limit: number): Promise<AiJob[]>;
  listJobsByStatus(status: string, limit: number): Promise<AiJob[]>;

  // audit
  insertAuditLog(ev: {
    actorUserId: number | null;
    event: string;
    actorType: string;
    subjectUserId: number | null;
    metadata: string;
    ip: string | null;
    now: string;
  }): Promise<void>;
};
