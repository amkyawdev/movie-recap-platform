import { MemoryStore } from '../src/db/memoryStore';
import type { Store, ResourceItem, ResourcePack, ResourceVersion } from '../src/db/store';

/** Test email provider that records messages and reports delivery success. */
export class FakeEmailProvider {
  readonly name = 'fake';
  sent: Array<{ to: string; subject: string; text: string }> = [];
  shouldFail = false;
  async send(message: { to: string; subject: string; text: string }) {
    if (this.shouldFail) throw new Error('smtp down');
    this.sent.push(message);
    return { delivered: true, provider: 'fake' as const, id: 'm_1' };
  }
}

export function seedUser(store: MemoryStore, email: string, roles: string[] = ['user']) {
  // createUser directly (bypasses OTP) for tests not exercising OTP path
  return store.createUser(email, null).then((u) => {
    for (const r of roles) store.addRole(u.id, r);
    return u;
  });
}

export function seedResources(store: MemoryStore) {
  const packs: ResourcePack[] = [
    { id: 'pack-essential', displayName: 'Essential', category: 'essential', description: null, status: 'active' },
    { id: 'pack-ai', displayName: 'AI models', category: 'ai', description: null, status: 'active' },
  ];
  const resources: ResourceItem[] = [
    { id: 'lut-cinematic-v1', packId: 'pack-essential', name: 'Cinematic LUT', kind: 'lut', version: '1.0.0', r2Key: 'r2/lut.zip', sizeBytes: 100, sha256: 'abc123'.repeat(6), requiresFeatures: [], optional: false, isPrivate: false, status: 'active' },
    { id: 'model-whisper-l8t', packId: 'pack-ai', name: 'Whisper L8T', kind: 'model', version: '1.0.0', r2Key: 'r2/whisper.zip', sizeBytes: 500, sha256: 'def456'.repeat(6), requiresFeatures: ['device_android'], optional: true, isPrivate: true, status: 'active' },
  ];
  const versions: ResourceVersion[] = [
    { resourceId: 'lut-cinematic-v1', version: '1.0.0', r2Key: 'r2/lut.zip', sizeBytes: 100, sha256: 'abc123'.repeat(6) },
    { resourceId: 'model-whisper-l8t', version: '1.0.0', r2Key: 'r2/whisper.zip', sizeBytes: 500, sha256: 'def456'.repeat(6) },
  ];
  store.resourcePacks = packs;
  store.resources = resources;
  store.resourceVersions = versions;
  return { packs, resources, versions };
}

export function asStore(m: MemoryStore): Store {
  return m;
}
