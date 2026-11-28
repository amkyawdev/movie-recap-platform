import { describe, expect, it } from 'vitest';
import { MemoryStore } from '../src/db/memoryStore';
import { AiJobHandler } from '../src/ai/aiJobHandler';
import { JobStatusService } from '../src/ai/jobStatusService';
import { StubInferenceClient } from '../src/ai/aiProviderClient';
import { AuditLogger } from '../src/security/auditLogger';
import { asStore } from './helpers';
import { forbidden, notFound } from '../src/security/validation';

const CB_SECRET = 'cb-secret';

function build(opts?: { accept?: boolean; hook?: (jobId: string) => Promise<{ accepted: boolean; reason?: string }> }) {
  const store = new MemoryStore();
  const audit = new AuditLogger(asStore(store));
  const inference = new StubInferenceClient(async () => ({ accepted: opts?.accept ?? true }));
  const handler = new AiJobHandler(asStore(store), inference, audit, CB_SECRET, () => new Date('2026-01-01T00:00:00Z'));
  const status = new JobStatusService(asStore(store));
  return { store, audit, handler, status };
}

async function seedAdmin(store: MemoryStore) {
  const user = await store.createUser('creator@example.com', null);
  store.addRole(user.id, 'user');
  return user;
}

describe('ai job lifecycle', () => {
  it('creates and dispatches a recap job', async () => {
    const { store, handler } = build();
    const user = await seedAdmin(store);
    const job = await handler.create({
      userId: user.id,
      jobType: 'recap',
      inputUri: 'content://movie/1',
      inputMetadata: { durationMs: 600_000 },
      modelIds: { whisper: 'openai/whisper-large-v3-turbo', summarization: 'google/mt5-base', tts: 'coqui/xtts-v2', vision: 'openai/clip-vit-large-patch14' },
    });
    expect(job.id).toBeTruthy();
    expect(job.status).toBe('running');
    const stored = await store.getJob(job.id);
    expect(stored?.status).toBe('running');
    expect(stored?.stage).toBe('import');
  });

  it('transitions to retry when dispatch is rejected', async () => {
    const store = new MemoryStore();
    const audit = new AuditLogger(asStore(store));
    const inference = new StubInferenceClient(async () => ({ accepted: false, reason: 'inference down' }));
    const handler = new AiJobHandler(asStore(store), inference, audit, CB_SECRET, () => new Date('2026-01-01T00:00:00Z'));
    const user = await store.createUser('x@example.com', null);
    const job = await handler.create({ userId: user.id, jobType: 'transcribe', inputUri: null, inputMetadata: {}, modelIds: {} });
    const stored = await store.getJob(job.id);
    expect(stored?.status).toBe('retry');
    expect(stored?.error).toContain('inference down');
  });

  it('handles a completed inference callback and stores output', async () => {
    const { store, handler } = build();
    const user = await seedAdmin(store);
    const job = await handler.create({ userId: user.id, jobType: 'recap', inputUri: 'u', inputMetadata: {}, modelIds: {} });
    const done = await handler.onEvent(job.id, CB_SECRET, {
      status: 'completed',
      stage: 'export',
      progress: 100,
      output: { subtitleFile: 'srt://out.srt', scenes: 12 },
    });
    expect(done.status).toBe('completed');
    const stored = await store.getJob(job.id);
    expect(stored?.outputMetadata).toMatchObject({ subtitleFile: 'srt://out.srt', scenes: 12 });
  });

  it('retries a failure up to maxRetries then marks failed', async () => {
    const { store, handler } = build();
    const user = await seedAdmin(store);
    const job = await handler.create({ userId: user.id, jobType: 'recap', inputUri: 'u', inputMetadata: {}, modelIds: {} });
    for (let i = 0; i < 3; i++) {
      const after = await handler.onEvent(job.id, CB_SECRET, { status: 'failed', stage: 'transcribe', error: 'audio read error' });
      expect(after.status).toBe('retry');
    }
    const final = await handler.onEvent(job.id, CB_SECRET, { status: 'failed', stage: 'transcribe', error: 'audio read error' });
    expect(final.status).toBe('failed');
    expect(final.error).toBe('audio read error');
  });

  it('rejects callbacks with the wrong shared secret', async () => {
    const { store, handler } = build();
    const user = await seedAdmin(store);
    const job = await handler.create({ userId: user.id, jobType: 'recap', inputUri: 'u', inputMetadata: {}, modelIds: {} });
    await expect(handler.onEvent(job.id, 'wrong-secret', { status: 'completed' })).rejects.toThrow();
  });

  it('cancels a running job and ignores a later callback', async () => {
    const { store, handler } = build();
    const user = await seedAdmin(store);
    const job = await handler.create({ userId: user.id, jobType: 'recap', inputUri: 'u', inputMetadata: {}, modelIds: {} });
    await handler.cancel(job.id);
    const after = await handler.onEvent(job.id, CB_SECRET, { status: 'completed' });
    expect(after.status).toBe('cancelled');
  });

  it('enforces job ownership (user isolation)', async () => {
    const { store, handler, status } = build();
    const a = await store.createUser('a@example.com', null);
    const b = await store.createUser('b@example.com', null);
    const job = await handler.create({ userId: a.id, jobType: 'recap', inputUri: 'u', inputMetadata: {}, modelIds: {} });
    await expect(status.getOwnedJob(job.id, b.id)).rejects.toMatchObject({ status: 404 });
    const owned = await status.getOwnedJob(job.id, a.id);
    expect(owned.id).toBe(job.id);
  });
});
