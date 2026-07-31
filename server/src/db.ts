import Database, { type Database as DatabaseType } from "better-sqlite3";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const dataDir = process.env.DATA_DIR || path.join(__dirname, "..", "data");

export const db: DatabaseType = new Database(path.join(dataDir, "yayacash.db"));

db.pragma("journal_mode = WAL");
db.pragma("foreign_keys = ON");

// ---------- schema ----------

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
    amount          INTEGER NOT NULL,
    currency        TEXT NOT NULL,
    wallet          TEXT NOT NULL,
    sender_name     TEXT,
    status          TEXT DEFAULT 'received',
    machine_id      TEXT REFERENCES machines(id),
    created_at      INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS sessions (
    id              TEXT PRIMARY KEY,
    machine_id      TEXT NOT NULL REFERENCES machines(id),
    payment_id      TEXT REFERENCES payments(id),
    duration_sec    INTEGER DEFAULT 180,
    started_at      INTEGER,
    ended_at        INTEGER,
    status          TEXT DEFAULT 'pending'
  );
`);
