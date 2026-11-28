import type { Store } from '../db/store';
import type { TokenService } from '../security/tokenService';
import { forbidden, unauthorized } from '../security/validation';

export interface AuthContext {
  userId: number;
  sessionId: string;
  accessTokenId: string;
  user: { id: number; email: string; status: string };
  roles: string[];
}

export class AuthMiddleware {
  constructor(private store: Store, private tokens: TokenService) {}

  extractBearer(request: Request): string | null {
    const header = request.headers.get('authorization');
    if (!header || !header.startsWith('Bearer ')) return null;
    const token = header.slice('Bearer '.length).trim();
    return token || null;
  }

  /** Authenticate an API request from a Bearer access token. Throws on failure. */
  async authenticate(request: Request): Promise<AuthContext> {
    const raw = this.extractBearer(request);
    if (!raw) throw unauthorized('missing bearer token');
    const claims = await this.tokens.verifyAccessToken(raw);

    const session = await this.store.getSession(claims.sid);
    if (!session || session.revokedAt) throw unauthorized('session revoked or not found');
    if (session.accessTokenId && session.accessTokenId !== claims.jti) throw unauthorized('access token invalidated');

    const user = await this.store.findUserById(claims.sub);
    if (!user) throw unauthorized('account not found');
    if (user.status !== 'active') throw forbidden('account is not active');

    const roles = await this.store.getRoles(user.id);
    return {
      userId: user.id,
      sessionId: session.id,
      accessTokenId: claims.jti,
      user: { id: user.id, email: user.email, status: user.status },
      roles,
    };
  }

  /** Require a permission held by one of the user's roles. */
  async requirePermission(ctx: AuthContext, permission: string): Promise<AuthContext> {
    if (!ctx.roles.includes('admin') && !(await this.hasPermission(ctx.userId, ctx.roles, permission))) {
      throw forbidden(`missing permission: ${permission}`);
    }
    return ctx;
  }

  async hasPermission(_userId: number, roles: string[], permission: string): Promise<boolean> {
    // Base permission set from neon-db seed. Admin is granted admin:panel and
    // implicitly the union of all permissions.
    const permMatrix: Record<string, string[]> = {
      user: [
        'auth:login', 'auth:manage_sessions', 'telegram:link',
        'resource:download:essential', 'resource:download:optional',
        'ai:create_jobs', 'ai:view_own_jobs', 'preview:use',
      ],
      admin: [
        'user:list', 'user:ban', 'user:unban', 'session:revoke_any',
        'feature_flag:update', 'resource:manage', 'ai:view_all_jobs', 'admin:panel',
      ],
    };
    return roles.some((r) => permMatrix[r]?.includes(permission));
  }

  isAdmin(ctx: AuthContext): boolean {
    return ctx.roles.includes('admin');
  }
}
