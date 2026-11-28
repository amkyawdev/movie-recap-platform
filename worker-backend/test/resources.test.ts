import { describe, expect, it } from 'vitest';
import { MemoryStore } from '../src/db/memoryStore';
import { ManifestService, envResourceDownloadUrl } from '../src/resources/manifestService';
import { DownloadService } from '../src/resources/downloadService';
import { seedResources, asStore } from './helpers';
import { unauthorized } from '../src/security/validation';
import type { Env } from '../src/env';

const SECRET = 's'.repeat(64);

function makeEnv(): Env {
  return {
    DATABASE_URL: 'postgresql://x',
    AUTH_TOKEN_SIGNING_SECRET: SECRET,
    AUTH_REFRESH_SIGNING_SECRET: SECRET + 'r',
    ACCESS_TOKEN_TTL_SECONDS: '900',
    REFRESH_TOKEN_TTL_SECONDS: '2592000',
    TELEGRAM_BOT_TOKEN: '1:test',
    TELEGRAM_WEBHOOK_SECRET: 'wh',
    RESOURCES: {} as never,
    RATE_LIMIT: {} as never,
  };
}

describe('resource manifest & versioning', () => {
  it('excludes private AI resources from an anonymous manifest', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const svc = new ManifestService(asStore(store), async () => 'https://d.test/dl', 900);
    const manifest = await svc.buildManifest(false);
    const allIds = manifest.packs.flatMap((p) => p.resources.map((r) => r.id));
    expect(allIds).toContain('lut-cinematic-v1');
    expect(allIds).not.toContain('model-whisper-l8t');
  });

  it('includes private AI resources for authenticated clients', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const svc = new ManifestService(asStore(store), async () => 'https://d.test/dl', 900);
    const manifest = await svc.buildManifest(true);
    const allIds = manifest.packs.flatMap((p) => p.resources.map((r) => r.id));
    expect(allIds).toContain('model-whisper-l8t');
  });

  it('manifest carries sha256 + version for every resource', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const svc = new ManifestService(asStore(store), async (id, v) => `https://d.test/${id}@${v}`, 900);
    const manifest = await svc.buildManifest(true);
    for (const pack of manifest.packs) {
      for (const r of pack.resources) {
        expect(r.sha256).toMatch(/^[a-f0-9]{32,}$/);
        expect(r.downloadUrl).toContain(r.version);
        expect(r.sizeBytes).toBeGreaterThan(0);
      }
    }
  });
});

describe('resource download tokens', () => {
  it('accepts a valid signed short-lived URL', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const dl = new DownloadService(asStore(store), {} as never, SECRET, () => new Date('2026-01-01T00:00:00Z'));
    const url = await envResourceDownloadUrl(makeEnv(), 'https://api.test', 'lut-cinematic-v1', '1.0.0', 900);
    const u = new URL(url);
    const token = u.searchParams.get('token')!;
    const art = await dl.verifyToken(token, 'lut-cinematic-v1', '1.0.0');
    expect(art.sha256).toBe('abc123'.repeat(6));
    expect(art.r2Key).toBe('r2/lut.zip');
  });

  it('rejects a tampered token', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const dl = new DownloadService(asStore(store), {} as never, SECRET, () => new Date('2026-01-01T00:00:00Z'));
    const url = await envResourceDownloadUrl(makeEnv(), 'https://api.test', 'lut-cinematic-v1', '1.0.0', 900);
    const u = new URL(url);
    const token = u.searchParams.get('token')!;
    const tampered = token.slice(0, -3) + 'xyz';
    await expect(dl.verifyToken(tampered, 'lut-cinematic-v1', '1.0.0')).rejects.toThrow();
  });

  it('rejects an expired token', async () => {
    const store = new MemoryStore();
    seedResources(store);
    // token built with a past expiry (now-based), verified with a later now
    const dl = new DownloadService(asStore(store), {} as never, SECRET, () => new Date('2030-01-01T00:00:00Z'));
    const url = await envResourceDownloadUrl(makeEnv(), 'https://api.test', 'lut-cinematic-v1', '1.0.0', 900);
    const u = new URL(url);
    const token = u.searchParams.get('token')!;
    await expect(dl.verifyToken(token, 'lut-cinematic-v1', '1.0.0')).rejects.toMatchObject({ status: 401 });
  });

  it('rejects a token bound to a different resource', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const dl = new DownloadService(asStore(store), {} as never, SECRET, () => new Date('2026-01-01T00:00:00Z'));
    const url = await envResourceDownloadUrl(makeEnv(), 'https://api.test', 'lut-cinematic-v1', '1.0.0', 900);
    const u = new URL(url);
    const token = u.searchParams.get('token')!;
    await expect(dl.verifyToken(token, 'transition-20', '1.0.0')).rejects.toThrow();
  });
});

describe('resource versioning', () => {
  it('returns the registered version history for a resource', async () => {
    const store = new MemoryStore();
    seedResources(store);
    const v = await store.getResourceVersion('lut-cinematic-v1', '1.0.0');
    expect(v?.version).toBe('1.0.0');
    expect(await store.getResourceVersion('lut-cinematic-v1', '9.9.9')).toBeNull();
  });
});
