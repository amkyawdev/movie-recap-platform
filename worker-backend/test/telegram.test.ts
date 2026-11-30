import { describe, expect, it } from 'vitest';
import { MemoryStore } from '../src/db/memoryStore';
import { AccountLinkingService } from '../src/telegram/accountLinking';
import { AdminGuard } from '../src/telegram/adminGuard';
import { TelegramCommands } from '../src/telegram/commands';
import { TelegramWebhookHandler } from '../src/telegram/webhookHandler';
import { AuditLogger } from '../src/security/auditLogger';
import { MemoryRateLimiter } from '../src/security/rateLimiter';
import { sha256Hex } from '../src/security/crypto';
import { asStore } from './helpers';

class FakeTelegramApi {
  sent: Array<{ chatId: number; text: string }> = [];
  async sendMessage(chatId: number, text: string) {
    this.sent.push({ chatId, text });
    return {};
  }
  async getMe() {
    return { id: 1, username: 'bot' };
  }
}

function fixedNow() {
  return new Date('2026-01-01T00:00:00Z');
}

function build() {
  const store = new MemoryStore();
  const audit = new AuditLogger(asStore(store));
  const linking = new AccountLinkingService(asStore(store), audit, fixedNow);
  const adminGuard = new AdminGuard(asStore(store));
  const commands = new TelegramCommands({ store, linking, auth: undefined as never, adminGuard, audit, now: fixedNow });
  const api = new FakeTelegramApi();
  const webhook = new TelegramWebhookHandler(asStore(store), commands, api as never, audit, 'wh-secret', new MemoryRateLimiter(), fixedNow);
  return { store, audit, linking, commands, api, webhook };
}

async function seedCodes(store: MemoryStore, userId: number, code: string, expiresAt = '2099-01-01T00:00:00.000Z') {
  const hash = await sha256Hex(`pair:${code}`);
  await store.createPairingCode({ userId, codeHash: hash, expiresAt, ip: null });
}

describe('telegram linking', () => {
  it('links a Telegram account using a valid single-use pairing code', async () => {
    const { store, commands } = build();
    const user = await store.createUser('alice@example.com', null);
    store.addRole(user.id, 'user');
    await seedCodes(store, user.id, 'ABCD1234');

    const reply = await commands.handle(123456789, 'alice_tg', '/link ABCD1234');
    expect(reply).toContain('linked');
    const link = await store.getTelegramLinkByTgId(123456789);
    expect(link?.userId).toBe(user.id);
    expect(link?.telegramUserId).toBe(123456789);
  });

  it('rejects a consumed (replayed) pairing code', async () => {
    const { store, commands } = build();
    const user = await store.createUser('bob@example.com', null);
    await seedCodes(store, user.id, 'DCBA4321');
    const first = await commands.handle(111, null, '/link DCBA4321');
    expect(first).toContain('linked');
    const second = await commands.handle(111, null, '/link DCBA4321');
    expect(second).toContain('already been used');
    expect(second.toLowerCase()).toContain('used');
  });

  it('rejects an expired pairing code', async () => {
    const { store, commands } = build();
    const user = await store.createUser('carol@example.com', null);
    await seedCodes(store, user.id, 'EX12P123', '2020-01-01T00:00:00.000Z');
    const reply = await commands.handle(222, null, '/link EX12P123');
    expect(reply.toLowerCase()).toContain('expired');
  });

  it('rejects a malformed code', async () => {
    const { commands } = build();
    const reply = await commands.handle(333, null, '/link abc');
    expect(reply.toLowerCase()).toContain('usage');
  });
});

describe('telegram admin authorization', () => {
  it('denies admin commands for users outside the allowlist', async () => {
    const { commands } = build();
    await expect(commands.handle(99999, null, '/users')).rejects.toThrow(/admin-only/);
  });

  it('requires BOTH allowlist membership and server-side admin role', async () => {
    const { store, commands } = build();
    const admin = await store.createUser('admin@example.com', null);
    store.addRole(admin.id, 'user'); // NOT admin role
    store.telegramAdmins.add(777);
    // allowlisted but no admin role on the linked account
    await seedCodes(store, admin.id, 'ADMIN001');
    await commands.handle(777, null, '/link ADMIN001');
    await expect(commands.handle(777, null, '/users')).rejects.toThrow(/admin-only/);
  });

  it('allows admin commands with allowlist + role', async () => {
    const { store, commands } = build();
    const admin = await store.createUser('admin@example.com', null);
    store.addRole(admin.id, 'admin');
    store.telegramAdmins.add(777);
    await seedCodes(store, admin.id, 'ADMIN001');
    await commands.handle(777, null, '/link ADMIN001');
    await store.createUser('customer@example.com', null);
    const reply = await commands.handle(777, null, '/users');
    expect(reply).toContain('customer@example.com');
  });

  it('normal users can only manage their own account', async () => {
    const { store, commands } = build();
    const user = await store.createUser('norm@example.com', null);
    await seedCodes(store, user.id, 'NORM1234');
    const r = await commands.handle(555, null, '/link NORM1234');
    expect(r).toContain('linked');
    // /me shows their own account
    const me = await commands.handle(555, null, '/me');
    expect(me).toContain('norm@example.com');
    // unlink revokes only theirs
    const un = await commands.handle(555, null, '/unlink');
    expect(un).toContain('unlinked');
  });
});

describe('telegram webhook security and idempotency', () => {
  it('rejects requests without the correct webhook secret token', async () => {
    const { webhook } = build();
    const req = new Request('https://x.test/webhook/telegram', {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-telegram-bot-api-secret-token': 'wrong' },
      body: JSON.stringify({ update_id: 1, message: { from: { id: 1 }, chat: { id: 1 }, text: '/help' } }),
    });
    const res = await webhook.handle(req);
    expect(res.status).toBe(403);
  });

  it('processes an update exactly once (dedup by update_id)', async () => {
    const { store, commands: _commands, api, webhook } = build();
    const user = await store.createUser('dedup@example.com', null);
    const hash = await sha256Hex('pair:DEDUP011');
    await store.createPairingCode({ userId: user.id, codeHash: hash, expiresAt: '2099-01-01T00:00:00.000Z', ip: null });

    const body = JSON.stringify({ update_id: 42, message: { from: { id: 4242 }, chat: { id: 4242 }, text: '/link DEDUP011' } });
    const h = () => ({ 'content-type': 'application/json', 'x-telegram-bot-api-secret-token': 'wh-secret' });
    const first = await webhook.handle(new Request('https://x.test/webhook/telegram', { method: 'POST', headers: h(), body }));
    const second = await webhook.handle(new Request('https://x.test/webhook/telegram', { method: 'POST', headers: h(), body }));
    expect(first.status).toBe(200);
    expect(second.status).toBe(200);
    // only one Telegram reply sent
    expect(api.sent).toHaveLength(1);
    expect(api.sent[0]!.text).toContain('linked');
  });
});

describe('telegram inline menu', () => {
  it('/start returns a navigable keyboard without admin buttons for normal users', async () => {
    const { commands } = build();
    const kb = await commands.menuFor(123, '/start');
    const labels = kb!.inline_keyboard.flat().map((b) => b.text);
    expect(labels).toContain('👤 Account');
    expect(labels).toContain('ℹ️ Help');
    expect(labels).not.toContain('🛡️ Admin panel');
  });

  it('allowlisted admins see admin buttons in the main menu', async () => {
    const { store, commands } = build();
    const admin = await store.createUser('admin@example.com', null);
    store.addRole(admin.id, 'admin');
    store.telegramAdmins.add(777);
    await seedCodes(store, admin.id, 'ADMIN001');
    await commands.handle(777, null, '/link ADMIN001');
    const kb = await commands.menuFor(777, '/start');
    const labels = kb!.inline_keyboard.flat().map((b) => b.text);
    expect(labels).toContain('🛡️ Admin panel');
    expect(labels).toContain('👥 Users');
  });

  it('callback resolves to a command result and keeps a keyboard', async () => {
    const { store, commands } = build();
    const admin = await store.createUser('admin@example.com', null);
    store.addRole(admin.id, 'admin');
    store.telegramAdmins.add(777);
    await seedCodes(store, admin.id, 'ADMIN001');
    await commands.handle(777, null, '/link ADMIN001');
    const res = await commands.handleCallback(777, 'cmd:/stats');
    expect(res.text).toContain('Stats');
    expect(res.keyboard).toBeTruthy();
  });

  it('non-hub callback falls back to a navigation keyboard', async () => {
    const { commands } = build();
    const res = await commands.handleCallback(555, 'cmd:/me');
    expect(res.text.length).toBeGreaterThan(0);
    const labels = res.keyboard!.inline_keyboard.flat().map((b) => b.text);
    expect(labels).toContain('ℹ️ Help');
    expect(labels).toContain('👤 Account');
  });
});

describe('telegram registration approval (Neon Auth users)', () => {
  async function adminDeps() {
    const { store, commands } = build();
    const admin = await store.createUser('boss@example.com', null);
    store.addRole(admin.id, 'admin');
    store.telegramAdmins.add(777);
    await seedCodes(store, admin.id, 'ADMIN001');
    await commands.handle(777, null, '/link ADMIN001');
    const pending = store.seedNeonUser('fresh@example.com'); // emailVerified=false
    const active = store.seedNeonUser('already@example.com', { emailVerified: true });
    return { store, commands, pending, active };
  }

  it('lists pending Neon Auth registrations for admins', async () => {
    const { commands } = await adminDeps();
    const reply = await commands.handle(777, null, '/pending');
    expect(reply).toContain('fresh@example.com');
    expect(reply.toLowerCase()).toContain('pending');
    expect(reply).not.toContain('already@example.com'); // verified users are not pending
  });

  it('approves a pending Neon Auth user by id (sets emailVerified)', async () => {
    const { store, commands, pending } = await adminDeps();
    const reply = await commands.handle(777, null, `/approve ${pending.id}`);
    expect(reply.toLowerCase()).toContain('approved');
    expect(store.getNeonUser(pending.id)?.emailVerified).toBe(true);
  });

  it('rejects a pending Neon Auth user via inline button (sets banned)', async () => {
    const { store, commands, pending } = await adminDeps();
    const res = await commands.handleCallback(777, `reject:${pending.id}`);
    expect(res.text.toLowerCase()).toContain('removed');
    expect(store.getNeonUser(pending.id)?.banned).toBe(true);
  });

  it('reports User not found for an unknown target', async () => {
    const { commands } = await adminDeps();
    const reply = await commands.handle(777, null, '/approve missing@example.com');
    expect(reply.toLowerCase()).toContain('not found');
  });

  it('approving an already-verified user is harmless', async () => {
    const { commands, active } = await adminDeps();
    const reply = await commands.handle(777, null, `/approve ${active.id}`);
    expect(reply.toLowerCase()).toContain('approved');
  });
});
