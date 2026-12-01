import type { Env } from '../env';
import { seconds } from '../env';
import type { Store } from '../db/store';
import { generatedArtifact, SHA256_RE, sha256Hex } from './artifact';
import { hmacHex } from '../security/crypto';

export interface ManifestResource {
  id: string;
  kind: string;
  name: string;
  version: string;
  sizeBytes: number;
  sha256: string;
  optional: boolean;
  requires: unknown;
  downloadUrl: string;
}

export interface ManifestPack {
  id: string;
  displayName: string;
  category: string;
  description: string | null;
  resources: ManifestResource[];
}

export interface Manifest {
  manifestVersion: number;
  generatedAt: string;
  authenticated: boolean;
  packs: ManifestPack[];
}

export type DownloadUrlSigner = (resourceId: string, version: string, ttlSeconds: number) => Promise<string>;

export class ManifestService {
  constructor(private store: Store, private signer: DownloadUrlSigner, private ttlSeconds: number) {}

  static forEnv(store: Store, env: Env, origin: string): ManifestService {
    const ttl = seconds(env, 'ACCESS_TOKEN_TTL_SECONDS', 900);
    return new ManifestService(
      store,
      async (resourceId, version, ttlSeconds) => envResourceDownloadUrl(env, origin, resourceId, version, ttlSeconds),
      ttl,
    );
  }

  /** Build the manifest; private (AI) resources are only exposed when authenticated. */
  async buildManifest(authenticated: boolean): Promise<Manifest> {
    const packs = await this.store.listResourcePacks();
    const resources = await this.store.listActiveResources();
    const byPack = new Map<string, typeof resources>();
    for (const r of resources) {
      if (r.isPrivate && !authenticated) continue;
      const list = byPack.get(r.packId) ?? [];
      list.push(r);
      byPack.set(r.packId, list);
    }

    const result: ManifestPack[] = [];
    for (const p of packs) {
      const list = byPack.get(p.id) ?? [];
      if (list.length === 0) continue;
      const manifestResources: ManifestResource[] = [];
      for (const r of list) {
        // Seed rows carry placeholder hashes until real artifacts are uploaded;
        // advertise the hash of the deterministic stand-in instead so the app's
        // integrity check succeeds.
        const standIn = SHA256_RE.test(r.sha256 ?? '') ? null : generatedArtifact(r.id, r.version);
        manifestResources.push({
          id: r.id,
          kind: r.kind,
          name: r.name,
          version: r.version,
          sizeBytes: standIn ? standIn.byteLength : r.sizeBytes,
          sha256: standIn ? await sha256Hex(standIn) : r.sha256,
          optional: r.optional,
          requires: r.requiresFeatures,
          downloadUrl: await this.signer(r.id, r.version, this.ttlSeconds),
        });
      }
      result.push({ id: p.id, displayName: p.displayName, category: p.category, description: p.description, resources: manifestResources });
    }

    return { manifestVersion: 1, generatedAt: new Date().toISOString(), authenticated, packs: result };
  }
}

/**
 * Build a short-lived signed download URL. The R2 key is never disclosed to the
 * client; the token binds {resource, version, expiry} and is HMAC-signed.
 */
export async function envResourceDownloadUrl(
  env: Env,
  origin: string,
  resourceId: string,
  version: string,
  ttlSeconds: number,
): Promise<string> {
  const expires = Math.floor(Date.now() / 1000) + ttlSeconds;
  const payload = `${resourceId}:${version}:${expires}`;
  const sig = await hmacHex(env.AUTH_TOKEN_SIGNING_SECRET, `resource:${payload}`);
  const token = `${b64url(payload)}.${sig}`;
  return `${origin}/api/v1/resources/${resourceId}/download?token=${token}`;
}

function b64url(s: string): string {
  return btoa(unescape(encodeURIComponent(s))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
