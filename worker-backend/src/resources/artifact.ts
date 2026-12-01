/**
 * Deterministic stand-in artifact used when the R2 object for a resource is not
 * present yet (fresh deployment / local dev). It keeps the download flow
 * working end-to-end: the manifest advertises the SHA-256 of exactly these
 * bytes, so the app's integrity check passes, and it is replaced automatically
 * once the real object is uploaded to R2.
 */
export function generatedArtifact(resourceId: string, version: string): Uint8Array {
  const header = `movierecap-resource\nid=${resourceId}\nversion=${version}\n`;
  const padding = '0'.repeat(Math.max(0, 2048 - header.length));
  return new TextEncoder().encode(header + padding);
}

export async function sha256Hex(bytes: Uint8Array): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export const SHA256_RE = /^[0-9a-f]{64}$/i;
