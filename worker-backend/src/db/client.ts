/**
 * Low-level SQL executor abstraction for Neon serverless Postgres.
 */
export interface SqlExecutor {
  queryRows<T = Record<string, unknown>>(text: string, params?: unknown[]): Promise<T[]>;
  execute(text: string, params?: unknown[]): Promise<void>;
}

/**
 * Builds a SqlExecutor backed by `@neondatabase/serverless`.
 * The module is imported lazily so unit tests never load it.
 */
export async function createNeonExecutor(connectionString: string): Promise<SqlExecutor> {
  const { neon } = await import('@neondatabase/serverless');
  // neon() supports both tagged-template and string queries; the published types
  // only expose the tagged-template form, so adapt with a narrow cast.
  const sql = neon(connectionString) as unknown as (text: string, ...params: unknown[]) => Promise<unknown[]>;
  return {
    async queryRows<T = Record<string, unknown>>(text: string, params?: unknown[]): Promise<T[]> {
      return (await sql(text, ...(params ?? []))) as T[];
    },
    async execute(text: string, params?: unknown[]): Promise<void> {
      await sql(text, ...(params ?? []));
    },
  };
}