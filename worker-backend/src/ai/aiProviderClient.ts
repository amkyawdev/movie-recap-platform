import type { AiJob } from '../db/store';

/**
 * Client for the self-hosted AI inference service (CPU/GPU, OUTSIDE Cloudflare).
 * The Worker only orchestrates; it never runs inference.
 * Model selection is configurable and validated at job creation time.
 */
export interface InferenceClient {
  /** Request the inference service to process a queued job. */
  submit(job: AiJob): Promise<{ accepted: boolean; reason?: string }>;
  /** Ask the inference service to stop working on a job. */
  cancel(jobId: string): Promise<void>;
  /** Optional health check of the inference endpoint. */
  health(): Promise<{ ok: boolean }>;
}

export interface InferenceClientOpts {
  baseUrl: string;
  apiKey: string;
  timeoutMs?: number;
}

export class HttpInferenceClient implements InferenceClient {
  constructor(private opts: InferenceClientOpts) {}

  private authHeaders(): Record<string, string> {
    return { Authorization: `Bearer ${this.opts.apiKey}`, 'Content-Type': 'application/json' };
  }

  async submit(job: AiJob): Promise<{ accepted: boolean; reason?: string }> {
    const res = await fetch(`${this.opts.baseUrl}/v1/jobs`, {
      method: 'POST',
      headers: this.authHeaders(),
      body: JSON.stringify({
        jobId: job.id,
        type: job.jobType,
        stage: job.stage,
        inputUri: job.inputUri,
        inputMetadata: job.inputMetadata,
        modelIds: job.modelIds,
        callbackUrl: undefined, // set by caller via env; excluded here
      }),
      signal: AbortSignal.timeout(this.opts.timeoutMs ?? 15000),
    });
    if (!res.ok) return { accepted: false, reason: `inference submit HTTP ${res.status}` };
    return { accepted: true };
  }

  async cancel(jobId: string): Promise<void> {
    await fetch(`${this.opts.baseUrl}/v1/jobs/${jobId}`, {
      method: 'DELETE',
      headers: this.authHeaders(),
      signal: AbortSignal.timeout(10000),
    }).catch(() => {});
  }

  async health(): Promise<{ ok: boolean }> {
    const res = await fetch(`${this.opts.baseUrl}/health`, { signal: AbortSignal.timeout(5000) }).catch(() => null);
    return { ok: res?.ok ?? false };
  }
}

/** In-process resolver used in unit tests. */
export type SubmitHook = (job: AiJob) => Promise<{ accepted: boolean; reason?: string }>;
export class StubInferenceClient implements InferenceClient {
  constructor(private hook: SubmitHook, private failCancel = false) {}
  async submit(job: AiJob) {
    if (this.hook) return this.hook(job);
    return { accepted: true };
  }
  async cancel() {
    if (this.failCancel) throw new Error('cancel failed');
  }
  async health() {
    return { ok: true };
  }
}
