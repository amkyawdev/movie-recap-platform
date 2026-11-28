# Neon migrations

Apply in order with `psql`:

```bash
export DATABASE_URL="postgresql://..."
for f in migrations/*.sql; do psql "$DATABASE_URL" -f "$f"; done
```

Rules:
- Migrations are immutable once applied at least once.
- `schema.sql` at the repository root is the coalesced current schema and must
  stay in sync with the applied migrations.
- Seed data lives in `../seed.sql` (idempotent `INSERT ... ON CONFLICT DO NOTHING`).
