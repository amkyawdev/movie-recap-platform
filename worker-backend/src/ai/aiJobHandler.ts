import type { Store, AiJob } from '../db/store';
import type { AuditLogger } from '../security/auditLogger';
import { constantTimeEqual } from '../security/crypto';
import { forbidden, notFound, validationError } from './errors';
import type { InferenceClient } from './aiProviderClient';

export interface JobCreateOpts {
  userId: number;
  jobType: 'recap' | 'transcribe' | 'summarize' | 'narrate' | 'scene_analysis';
  inputUri: string | null;
  inputMetadata: Record<string, unknown>;
  modelIds: Record<string, unknown>;
}

export class AiJobHandler {
  constructor(
    private store: Store,
    private inference: InferenceClient,
    private audit: AuditLogger,
    private callbackSecret: string,
    private now: () => Date = () => new Date(),
  ) {}

  /** Create + dispatch an AI job. Inference runs on the external service. */
  async create(opts: JobCreateOpts): Promise<AiJob> {
    const job = await this.store.createJob({
      userId: opts.userId,
      jobType: opts.jobType,
      stage: opts.jobType === 'recap' ? 'import' : inferStageFor(opts.jobType),
      inputUri: opts.inputUri,
      inputMetadata: opts.inputMetadata,
      modelIds: opts.modelIds,
      maxRetries: 3,
    });
    await this.audit.log({ event: 'ai_job_created', actorUserId: opts.userId, subjectUserId: opts.userId, metadata: { jobId: job.id, jobType: job.jobType }, now: this.now() });

    // Best-effort dispatch; failures transition to 'retry' and can be retried.
    const res = await this.inference.submit(job).catch((e) => ({ accepted: false, reason: e instanceof Error ? e.message : 'dispatch failed' }));
    if (!res.accepted) {
      await this.store.updateJob(job.id, { status: 'retry', error: res.reason ?? 'dispatch failed' });
    } else {
      await this.store.updateJob(job.id, { status: 'running' });
    }
    return { ...job, status: 'running' };
  }

  /**
   * Callback from the inference service. Guards with a shared secret and updates
   * the job, handling terminal failure and retry-with-backoff bookkeeping.
   */
  async onEvent(jobId: string, secret: string, ev: {
    status: string; stage?: string; progress?: number; error?: string | null; output?: Record<string, unknown>;
  }): Promise<AiJob> {
    if (!constantTimeEqual(secret, this.callbackSecret)) throw forbidden('invalid callback secret');
    const job = await this.store.getJob(jobId);
    if (!job) throw notFound('job not found');
    if (job.status === 'cancelled') return job;

    switch (ev.status) {
      case 'running':
        await this.store.updateJob(jobId, { status: 'running', stage: ev.stage, progress: ev.progress ?? job.progress });
        break;
      case 'completed':
        await this.store.updateJob(jobId, { status: 'completed', stage: 'export', progress: 100, outputMetadata: ev.output ?? {}, error: null });
        await this.audit.log({ event: 'ai_job_completed', actorUserId: job.userId, subjectUserId: job.userId, metadata: { jobId }, now: this.now() });
        break;
      case 'failed':
        if (job.retryCount < job.maxRetries) {
          await this.store.updateJob(jobId, { status: 'retry', stage: ev.stage, error: ev.error ?? 'job failed', retryCount: job.retryCount + 1 });
        } else {
          await this.store.updateJob(jobId, { status: 'failed', error: ev.error ?? 'job failed' });
          await this.audit.log({ event: 'ai_job_failed', actorUserId: job.userId, subjectUserId: job.userId, metadata: { jobId, error: ev.error }, now: this.now() });
        }
        break;
      default:
        throw validationError(`unknown status: ${ev.status}`);
    }
    return (await this.store.getJob(jobId))!;
  }

  async cancel(jobId: string): Promise<AiJob> {
    await this.inference.cancel(jobId).catch(() => {});
    await this.store.updateJob(jobId, { status: 'cancelled' });
    return (await this.store.getJob(jobId))!;
  }
}

function inferStageFor(t: string): string {
  switch (t) {
    case 'transcribe': return 'transcribe';
    case 'summarize': return 'script';
    case 'narrate': return 'narrate';
    case 'scene_analysis': return 'scenes';
    default: return 'import';
  }
}
