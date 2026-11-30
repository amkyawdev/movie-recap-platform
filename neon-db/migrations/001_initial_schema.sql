-- =====================================================================
-- movie-recap-platform — Neon serverless PostgreSQL schema
-- Versioned via ./migrations. This file is the canonical current schema.
-- Conventions: snake_case, BIGINT identities, timestamptz, soft deletes.
-- =====================================================================

BEGIN;

-- ---------------------------------------------------------------------
-- Users & identities
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS users (
    id              BIGSERIAL PRIMARY KEY,
    email           TEXT NOT NULL UNIQUE,             -- normalized lowercase
    display_name    TEXT,
    status          TEXT NOT NULL DEFAULT 'active'    -- active | banned | deleted | pending
                    CHECK (status IN ('active','banned','deleted','pending')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_login_at   TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS user_identities (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider        TEXT NOT NULL,                    -- email_otp | telegram | google
    provider_key    TEXT NOT NULL,                    -- hashed/normalized external key (email hash or telegram user id)
    metadata        JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (provider, provider_key)
);
CREATE INDEX IF NOT EXISTS idx_user_identities_user ON user_identities(user_id);

-- One-time OTP codes / magic-link codes (never stored in clear)
CREATE TABLE IF NOT EXISTS one_time_codes (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT REFERENCES users(id) ON DELETE CASCADE, -- may be NULL pre-registration
    purpose         TEXT NOT NULL,                    -- registration | login | pairing
    code_hash       TEXT NOT NULL,                    -- SHA-256 of raw code
    expires_at      TIMESTAMPTZ NOT NULL,
    consumed_at     TIMESTAMPTZ,
    attempts        INT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (purpose, code_hash)
);
CREATE INDEX IF NOT EXISTS idx_one_time_codes_user ON one_time_codes(user_id);

-- Email OTP delivery is best-effort; if no mail provider is configured the
-- Worker returns 501 and never fakes delivery.
CREATE TABLE IF NOT EXISTS email_delivery_log (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT REFERENCES users(id) ON DELETE SET NULL,
    purpose         TEXT NOT NULL,
    to_email        TEXT NOT NULL,
    provider        TEXT,                             -- configured provider, NULL if none
    status          TEXT NOT NULL,                    -- queued | sent | failed | skipped
    error           TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- Sessions (access + refresh)
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS user_sessions (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id           TEXT NOT NULL,                -- opaque client-generated stable id
    device_name         TEXT,
    -- "One-time rotating token" as documented in Worker. storing ONLY a hash;
    -- the raw refresh token is never persisted.
    refresh_token_hash  TEXT NOT NULL,
    refresh_family      UUID NOT NULL DEFAULT gen_random_uuid(),
    refresh_issued_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    refresh_expires_at  TIMESTAMPTZ NOT NULL,
    -- current opaque access token id (for immediate revocation)
    access_token_id     UUID,
    access_expires_at   TIMESTAMPTZ,
    ip                  TEXT,
    user_agent          TEXT,
    last_used_at        TIMESTAMPTZ,
    revoked_at          TIMESTAMPTZ,
    revoked_by          TEXT,                         -- 'user' | 'admin' | 'refresh_rotation'
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_user_sessions_user ON user_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_user_sessions_rth ON user_sessions(refresh_token_hash);

-- ---------------------------------------------------------------------
-- Roles & permissions (RBAC)
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS user_roles (
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role        TEXT NOT NULL,
    granted_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, role)
);
CREATE INDEX IF NOT EXISTS idx_user_roles_role ON user_roles(role);

CREATE TABLE IF NOT EXISTS role_permissions (
    role        TEXT NOT NULL,
    permission  TEXT NOT NULL,
    PRIMARY KEY (role, permission)
);

-- ---------------------------------------------------------------------
-- Pairing codes (Telegram linking) — short-lived, single-use
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS pairing_codes (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code_hash       TEXT NOT NULL,                    -- SHA-256 of the raw code
    expires_at      TIMESTAMPTZ NOT NULL,
    consumed_at     TIMESTAMPTZ,
    created_by_ip   TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_pairing_codes_user ON pairing_codes(user_id);

-- Telegram account links. Link is derived from numeric telegram user id only;
-- username is informational and never an identity source.
CREATE TABLE IF NOT EXISTS telegram_links (
    user_id             BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    telegram_user_id    BIGINT NOT NULL UNIQUE,
    telegram_username   TEXT,
    linked_by_user_id   BIGINT REFERENCES users(id) ON DELETE SET NULL,
    linked_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    unlinked_at         TIMESTAMPTZ
);

-- Explicit admin allowlist (numeric telegram ids) + server-side role checks.
CREATE TABLE IF NOT EXISTS telegram_admin_allowlist (
    telegram_user_id    BIGINT PRIMARY KEY,
    role                TEXT NOT NULL DEFAULT 'admin',
    added_by            TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Telegram update deduplication / idempotency receipts.
CREATE TABLE IF NOT EXISTS telegram_update_receipts (
    update_id       BIGINT PRIMARY KEY,
    processed_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- Feature flags
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS feature_flags (
    key         TEXT PRIMARY KEY,
    value       JSONB NOT NULL DEFAULT 'true'::jsonb,
    description TEXT,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- Resource metadata (R2 objects)
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS resource_packs (
    id              TEXT PRIMARY KEY,                 -- e.g. 'essential', 'fonts', 'ai-whisper'
    display_name    TEXT NOT NULL,
    kind            TEXT NOT NULL DEFAULT 'pack',     -- pack | single
    category        TEXT NOT NULL CHECK (category IN ('essential','optional','ai')),
    description     TEXT,
    min_storage_mb  INT NOT NULL DEFAULT 0,
    status          TEXT NOT NULL DEFAULT 'active'    -- active | deprecated | disabled
);

CREATE TABLE IF NOT EXISTS resources (
    id              TEXT PRIMARY KEY,                 -- e.g. 'lut-cinematic-v1'
    pack_id         TEXT NOT NULL REFERENCES resource_packs(id) ON DELETE CASCADE,
    name            TEXT NOT NULL,
    kind            TEXT NOT NULL,                    -- lut | transition | sfx | font | template | model
    version         TEXT NOT NULL,                    -- semver-ish active version
    r2_key          TEXT NOT NULL,
    size_bytes      BIGINT NOT NULL,
    sha256          TEXT NOT NULL,                    -- active version checksum
    requires_features JSONB NOT NULL DEFAULT '[]'::jsonb,
    optional        BOOLEAN NOT NULL DEFAULT false,
    is_private      BOOLEAN NOT NULL DEFAULT false,   -- needs auth to fetch
    status          TEXT NOT NULL DEFAULT 'active',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (pack_id, name)
);

-- Full version history; every released artifact is immutable.
CREATE TABLE IF NOT EXISTS resource_versions (
    id          BIGSERIAL PRIMARY KEY,
    resource_id TEXT NOT NULL REFERENCES resources(id) ON DELETE CASCADE,
    version     TEXT NOT NULL,
    r2_key      TEXT NOT NULL,
    size_bytes  BIGINT NOT NULL,
    sha256      TEXT NOT NULL,
    released_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (resource_id, version)
);

CREATE TABLE IF NOT EXISTS resource_downloads (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    resource_id TEXT NOT NULL REFERENCES resources(id) ON DELETE CASCADE,
    version     TEXT NOT NULL,
    status      TEXT NOT NULL DEFAULT 'downloaded',   -- downloaded | installed | activated | rolled_back | failed
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_resource_downloads_user ON resource_downloads(user_id);

-- ---------------------------------------------------------------------
-- AI recap jobs (orchestrated by Worker, executed on separate inference
-- service; Worker never runs inference itself)
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS ai_jobs (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_type        TEXT NOT NULL CHECK (job_type IN ('recap','transcribe','summarize','narrate','scene_analysis')),
    status          TEXT NOT NULL DEFAULT 'queued'
                    CHECK (status IN ('queued','running','awaiting_device','completed','failed','cancelled','retry')),
    stage           TEXT NOT NULL DEFAULT 'import'    -- import|extract_audio|transcribe|script|scenes|narrate|assemble|export
                    CHECK (stage IN ('import','extract_audio','transcribe','script','scenes','narrate','assemble','export')),
    progress        NUMERIC(5,2) NOT NULL DEFAULT 0,
    input_uri       TEXT,
    input_metadata  JSONB NOT NULL DEFAULT '{}'::jsonb,
    output_metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    model_ids       JSONB NOT NULL DEFAULT '{}'::jsonb, -- {whisper:, summarization:, tts:, vision:}
    error           TEXT,
    retry_count     INT NOT NULL DEFAULT 0,
    max_retries     INT NOT NULL DEFAULT 3,
    cancelled_at    TIMESTAMPTZ,
    completed_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_jobs_user ON ai_jobs(user_id);
CREATE INDEX IF NOT EXISTS idx_ai_jobs_status ON ai_jobs(status);

-- ---------------------------------------------------------------------
-- Audit logs
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS auth_audit_logs (
    id          BIGSERIAL PRIMARY KEY,
    actor_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
    event       TEXT NOT NULL,           -- register|login|verify_otp|refresh|logout|logout_all|revoke_session|pair_generated|telegram_linked|telegram_unlinked|admin_action|ban|unban|feature_flag|resource_action|report
    actor_type  TEXT NOT NULL DEFAULT 'user',  -- user|admin|system|telegram
    subject_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
    metadata    JSONB NOT NULL DEFAULT '{}'::jsonb,
    ip          TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_audit_user ON auth_audit_logs(actor_user_id);
CREATE INDEX IF NOT EXISTS idx_auth_audit_event ON auth_audit_logs(event);
CREATE INDEX IF NOT EXISTS idx_auth_audit_created ON auth_audit_logs(created_at DESC);

-- ---------------------------------------------------------------------
-- Rate limiting counter (serverless-safe best-effort via Neon upsert;
-- production deployments should layer Cloudflare Rate Limiting on top)
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS rate_limit_counters (
    key         TEXT NOT NULL,           -- e.g. 'email:registrations:<bucket>'
    window_start TIMESTAMPTZ NOT NULL,
    count       INT NOT NULL DEFAULT 1,
    PRIMARY KEY (key, window_start)
);

-- =====================================================================
-- Row-level security guard: the Worker uses a single service role; RLS is
-- NOT enabled by default because the app is server-backed. Kept as
-- documentation for future multi-tenant Worker Direct access.
-- =====================================================================

COMMIT;
