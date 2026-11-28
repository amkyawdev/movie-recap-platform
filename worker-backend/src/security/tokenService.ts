import { constantTimeEqual, hmacHex, randomToken, randomUuid, sha256Hex } from './crypto';
import { unauthorized } from './validation';

/**
 * Token design (documented in docs/AUTHENTICATION.md):
 *  - Access token:  signed, short-lived (default 15 min), carries {sub, sid, jti, exp, typ:access}.
 *                   The whole payload is contained in the token and HMAC-signed with a Worker secret.
 *  - Refresh token: 256-bit random opaque string, returned once. Only its SHA-256 is stored in Neon.
 *                   Rotated on every refresh; the rotation family allows revoking a whole device lineage.
 */

export interface AccessTokenClaims {
  sub: number;      // user id
  sid: string;      // session uuid
  jti: string;      // access token id (uuid) -> allows immediate revocation
  exp: number;      // epoch seconds
  iat: number;
  typ: 'access';
}

export interface RefreshTokenPayload {
  sid: string;
  jti: string;
  exp: number;
  typ: 'refresh';
}

export interface Issue {
  accessToken: string;
  refreshToken: string;
  refreshFamily: string;
  sessionId: string;
  /** jti of the issued access token; persisted as the session's access_token_id. */
  accessTokenId: string;
}

const b64u = (s: string) => btoa(unescape(encodeURIComponent(s))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

async function sign(secret: string, payload: string): Promise<string> {
  return hmacHex(secret, payload);
}

export class TokenService {
  constructor(
    private accessSecret: string,
    private refreshSecret: string,
    private accessTtlSeconds: number,
    private refreshTtlSeconds: number,
  ) {}

  nowSeconds(): number {
    return Math.floor(Date.now() / 1000);
  }

  /** Issue a fresh access + refresh token pair for a session. */
  async issue(sessionId: string, userId: number): Promise<Issue> {
    const now = this.nowSeconds();
    const accessJti = randomUuid();
    const refreshJti = randomUuid();
    const accessClaims: AccessTokenClaims = {
      sub: userId,
      sid: sessionId,
      jti: accessJti,
      iat: now,
      exp: now + this.accessTtlSeconds,
      typ: 'access',
    };
    const refreshPayload: RefreshTokenPayload = {
      sid: sessionId,
      jti: refreshJti,
      iat: now as never, // typed for serialization parity
      exp: now + this.refreshTtlSeconds,
      typ: 'refresh',
    } as unknown as RefreshTokenPayload;
    const accessToken = await this.encodeToken(accessClaims);
    const refreshToken = randomToken(32);
    return {
      accessToken,
      refreshToken,
      refreshFamily: randomUuid(),
      sessionId,
      accessTokenId: accessJti,
    };
  }

  private async encodeToken(payload: object): Promise<string> {
    const body = b64u(JSON.stringify(payload));
    const sig = await sign(this.accessSecret, body);
    return `${body}.${sig}`;
  }

  /** Verify + decode a signed access token. Throws unauthorized on any failure. */
  async verifyAccessToken(raw: string): Promise<AccessTokenClaims> {
    const parts = raw.split('.');
    if (parts.length !== 2) throw unauthorized('malformed access token');
    const [body, sig] = parts as [string, string];
    const expected = await sign(this.accessSecret, body);
    if (!constantTimeEqual(expected, sig)) throw unauthorized('invalid access token signature');
    let payload: Record<string, unknown>;
    try {
      payload = JSON.parse(decodeURIComponent(escape(atob(body.replace(/-/g, '+').replace(/_/g, '/')))));
    } catch {
      throw unauthorized('malformed access token payload');
    }
    if (payload.typ !== 'access' || typeof payload.sub !== 'number' || typeof payload.sid !== 'string' || typeof payload.jti !== 'string') {
      throw unauthorized('invalid access token claims');
    }
    const exp = Number(payload.exp);
    if (!Number.isFinite(exp) || exp < this.nowSeconds()) throw unauthorized('access token expired');
    return { sub: payload.sub, sid: payload.sid, jti: payload.jti, exp, iat: Number(payload.iat ?? 0), typ: 'access' };
  }

  async hashRefreshToken(raw: string): Promise<string> {
    return sha256Hex(`refresh:${raw}`);
  }
}
