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
  // `neon()` returns a tagged-template query function; for dynamic queries with
  // `$1`-style placeholders the driver requires the `.query(text, params)` form
  // (plain `sql(text, ...params)` calls were removed in v1). The published
  // types only expose the tagged form, so narrow-cast to expose `.query`.
  const sql = neon(connectionString) as {
    query<T = Record<string, unknown>>(text: string, params?: unknown[], opts?: object): Promise<T[]>;
  };
  return {
    async queryRows<T = Record<string, unknown>>(text: string, params?: unknown[]): Promise<T[]> {
      return (await sql.query(text, params ?? [])) as T[];
    },
    async execute(text: string, params?: unknown[]): Promise<void> {
      await sql.query(text, params ?? []);
    },
  };
}