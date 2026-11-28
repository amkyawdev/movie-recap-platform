import type { Store } from '../db/store';

export interface AuditEvent {
  event: string;
  actorUserId?: number | string | null;
  actorType?: string; // user | admin | system | telegram
  subjectUserId?: number | string | null;
  metadata?: Record<string, unknown>;
  ip?: string | null;
  now?: Date;
}

/**
 * Writes immutable audit events to `auth_audit_logs` via the Store.
 * Never logs secrets: callers must not pass tokens/passwords in metadata.
 */
export class AuditLogger {
  constructor(private store: Store) {}

  async log(ev: AuditEvent): Promise<void> {
    const now = ev.now ?? new Date();
    await this.store
      .insertAuditLog({
        actorUserId: ev.actorUserId == null ? null : Number(ev.actorUserId),
        event: ev.event,
        actorType: ev.actorType ?? 'user',
        subjectUserId: ev.subjectUserId == null ? null : Number(ev.subjectUserId),
        metadata: JSON.stringify(ev.metadata ?? {}),
        ip: ev.ip ?? null,
        now: now.toISOString(),
      })
      .catch((e) => {
        // Audit must never break the primary request path.
        console.error('audit log write failed', e);
      });
  }
}
