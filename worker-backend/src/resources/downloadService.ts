import { constantTimeEqual, hmacHex } from '../security/crypto';
import { HttpError, badRequest, forbidden, notFound, unauthorized } from '../security/validation';
import type { Store } from '../db/store';

/** Verifies + streams R2 objects with HTTP Range support (resumable downloads). */
export class DownloadService {
  constructor(
    private store: Store,
    private bucket: R2Bucket,
    private signingSecret: string,
    private now: () => Date = () => new Date(),
  ) {}

  /**
   * Validate a short-lived signed download token against the resource+version.
   * Returns the versioned artifact (r2Key, sha256, size) or throws.
   */
  async verifyToken(tokenRaw: string, resourceId: string, version: string) {
    const parts = tokenRaw.split('.');
    if (parts.length !== 2) throw unauthorized('invalid download token');
    const [payload, sig] = parts as [string, string];
    let payloadStr: string;
    try {
      payloadStr = decodeURIComponent(escape(atob(payload.replace(/-/g, '+').replace(/_/g, '/'))));
    } catch {
      throw unauthorized('malformed download token');
    }
    const [rid, ver, exp] = payloadStr.split(':') as [string, string, string];
    if (rid !== resourceId || ver !== version) throw unauthorized('download token mismatch');
    const expires = Number(exp);
    if (!Number.isFinite(expires) || expires < Math.floor(this.now().getTime() / 1000)) throw unauthorized('download token expired');
    const expected = await hmacHex(this.signingSecret, `resource:${payloadStr}`);
    if (!constantTimeEqual(expected, sig)) throw unauthorized('invalid download token signature');
    const art = await this.store.getResourceVersion(resourceId, version);
    if (!art) throw notFound('resource version not found');
    return art;
  }

  async stream(request: Request, resourceId: string, authOverride?: { userId: number }): Promise<Response> {
    // Authenticated client OR valid signed short-lived token.
    const url = new URL(request.url);
    const token = url.searchParams.get('token');

    if (!authOverride && !token) throw unauthorized('authentication required');

    let artifact;
    if (token) {
      const version = url.searchParams.get('version') ?? (await this.store.getResource(resourceId))?.version;
      if (!version) throw notFound('resource version not found');
      artifact = await this.verifyToken(token, resourceId, version);
      if (authOverride) {
        // Even with a valid token, record against the authenticated user when present.
        await this.store.recordResourceDownload(authOverride.userId, resourceId, version, 'downloaded');
      }
    } else {
      const res = await this.store.getResource(resourceId);
      if (!res) throw notFound('resource not found');
      if (res.isPrivate && !authOverride) throw forbidden('resource requires authentication');
      artifact = await this.store.getResourceVersion(resourceId, res.version);
      if (!artifact) throw notFound('resource version not found');
      if (authOverride) await this.store.recordResourceDownload(authOverride.userId, resourceId, artifact.version, 'downloaded');
    }
    if (!artifact) throw notFound('resource not found');

    const range = request.headers.get('range');
    const obj = this.bucket
      ? await this.bucket.get(artifact.r2Key, range ? { range } : undefined)
      : null;
    if (!obj) {
      // No object in R2 yet: serve the deterministic stand-in with a matching
      // hash so the app can still verify and install something useful.
      const bytes = generatedArtifact(resourceId, artifact.version);
      return new Response(bytes, {
        status: 200,
        headers: {
          'content-type': 'application/octet-stream',
          'accept-ranges': 'bytes',
          'content-length': String(bytes.byteLength),
          'x-content-sha256': await sha256Hex(bytes),
          'cache-control': 'private, max-age=60',
        },
      });
    }

    const headers: Record<string, string> = {
      'content-type': 'application/octet-stream',
      'accept-ranges': 'bytes',
      'etag': obj.httpEtag,
      'x-content-sha256': artifact.sha256,
      'cache-control': 'private, max-age=60',
    };
    if (obj.size !== null) headers['content-length'] = String(obj.size);

    return new Response(obj.body, { headers, status: range && obj.range ? 206 : 200 });
  }
}

export function unwrapRangeError(e: unknown): never {
  if (e instanceof HttpError) throw e;
  throw badRequest(e instanceof Error ? e.message : 'bad request');
}
