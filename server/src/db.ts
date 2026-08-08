import Database, { type Database as DatabaseType } from "better-sqlite3";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const dataDir = process.env.DATA_DIR || path.join(__dirname, "..", "data");

export const db: DatabaseType = new Database(path.join(dataDir, "yayacash.db"));

db.pragma("journal_mode = WAL");
db.pragma("foreign_keys = ON");


db.exec(`
  CREATE TABLE IF NOT EXISTS users (
    id              TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL UNIQUE,
    password_hash   TEXT NOT NULL,
    email           TEXT,
    api_key_hash    TEXT NOT NULL,
    api_key_prefix  TEXT NOT NULL,
    active          INTEGER DEFAULT 1,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS tenants (
    id              TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL REFERENCES users(user_id),
    device_id       TEXT,
    device_name     TEXT,
    active          INTEGER DEFAULT 1,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS machines (
    id              TEXT PRIMARY KEY,
    tenant_id       TEXT NOT NULL REFERENCES tenants(id),
    machine_id      TEXT NOT NULL UNIQUE,
    name            TEXT,
    location        TEXT,
    status          TEXT DEFAULT 'offline',
    last_seen_at    INTEGER,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS payments (
    id              TEXT PRIMARY KEY,
    tenant_id       TEXT NOT NULL REFERENCES tenants(id),
    amount          INTEGER NOT NULL CHECK (amount > 0 AND amount <= 100000000),
    currency        TEXT NOT NULL,
    wallet          TEXT NOT NULL,
    sender_name     TEXT,
    status          TEXT DEFAULT 'received',
    machine_id      TEXT REFERENCES machines(id),
    client_ref      TEXT,
    created_at      INTEGER NOT NULL
  );

  -- Idempotency: one client_ref per tenant can only ever create one payment.
  -- Retries (double-tap, flaky network, malicious replay) return the original.
  CREATE UNIQUE INDEX IF NOT EXISTS idx_payments_client_ref
    ON payments(tenant_id, client_ref) WHERE client_ref IS NOT NULL;

  CREATE TABLE IF NOT EXISTS sessions (
    id              TEXT PRIMARY KEY,
    machine_id      TEXT NOT NULL REFERENCES machines(id),
    payment_id      TEXT REFERENCES payments(id),
    duration_sec    INTEGER DEFAULT 180,
    started_at      INTEGER,
    ended_at        INTEGER,
    status          TEXT DEFAULT 'pending'
  );

  -- Performance index for users.active column (avoids full table scan in tryApiKey)
  CREATE INDEX IF NOT EXISTS idx_users_active ON users(active);

  -- Performance index for tenants.active column
  CREATE INDEX IF NOT EXISTS idx_tenants_active ON tenants(active);

  -- P2P wallets. Balance can NEVER go below zero — enforced by the database
  -- itself, so a buggy or malicious code path cannot create money.
  CREATE TABLE IF NOT EXISTS wallets (
    id              TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL UNIQUE REFERENCES users(user_id),
    balance_cents   INTEGER NOT NULL DEFAULT 0 CHECK (balance_cents >= 0),
    currency_code   TEXT NOT NULL DEFAULT 'USD',
    last_synced_at  INTEGER,
    created_at      INTEGER NOT NULL
  );

  -- P2P transfers. Append-only ledger: status transitions are one-way.
  CREATE TABLE IF NOT EXISTS transfers (
    id                      TEXT PRIMARY KEY,
    sender_user_id          TEXT NOT NULL REFERENCES users(user_id),
    receiver_user_id        TEXT NOT NULL REFERENCES users(user_id),
    amount_smallest_units   INTEGER NOT NULL CHECK (amount_smallest_units > 0 AND amount_smallest_units <= 100000000),
    currency_code           TEXT NOT NULL,
    description             TEXT,
    status                  TEXT DEFAULT 'COMPLETED' CHECK (status IN ('COMPLETED','FAILED','REFUNDED')),
    created_at              INTEGER NOT NULL
  );

  -- What each enrolled phone can currently do. One row per tenant, overwritten
  -- on every report: this is live state, not a log. The operational column is
  -- the only thing that decides whether a terminal can take money at all — it
  -- is false when notification access is missing, whatever else was granted.
  CREATE TABLE IF NOT EXISTS device_capabilities (
    tenant_id       TEXT PRIMARY KEY REFERENCES tenants(id),
    device_id       TEXT,
    device_name     TEXT,
    app_version     TEXT,
    version_code    INTEGER,
    flavor          TEXT,
    android_sdk     INTEGER,
    operational     INTEGER NOT NULL DEFAULT 0,
    permissions     TEXT NOT NULL,
    missing         TEXT NOT NULL DEFAULT '',
    reported_at     INTEGER NOT NULL
  );

  CREATE INDEX IF NOT EXISTS idx_device_caps_operational ON device_capabilities(operational);

  -- Login throttle: sliding-window attempt counter per userId.
  CREATE TABLE IF NOT EXISTS login_attempts (
    user_id     TEXT PRIMARY KEY,
    attempts    INTEGER NOT NULL DEFAULT 0,
    locked_until INTEGER,
    updated_at  INTEGER NOT NULL
  );
`);
