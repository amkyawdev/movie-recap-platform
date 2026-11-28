import type { Store } from '../db/store';
import { AiJob } from '../db/store';
import { notFound } from '../security/validation';

export class JobStatusService {
  constructor(private store: Store) {}

  async getOwnedJob(jobId: string, userId: number): Promise<AiJob> {
    const job = await this.store.getJob(jobId);
    if (!job || job.userId !== userId) throw notFound('job not found');
    return job;
  }

  async listForUser(userId: number, limit: number): Promise<AiJob[]> {
    return this.store.listUserJobs(userId, limit);
  }

  async cancel(jobId: string, userId: number): Promise<AiJob> {
    const job = await this.getOwnedJob(jobId, userId);
    if (job.status === 'completed' || job.status === 'cancelled') return job;
    await this.store.updateJob(jobId, { status: 'cancelled' });
    return { ...job, status: 'cancelled' };
  }
}
