-- anots: initial schema. The server stores only what accounts, devices, sync and quotas need.
-- Every private field arrives already encrypted by the device (records.payload, vaults.envelope, R2 objects).

CREATE TABLE accounts (
  id               TEXT PRIMARY KEY,           -- random UUID
  created_at       INTEGER NOT NULL,
  record_count     INTEGER NOT NULL DEFAULT 0,
  attachment_bytes INTEGER NOT NULL DEFAULT 0,
  attachment_count INTEGER NOT NULL DEFAULT 0
) STRICT;

-- Username + password login. The device sends authKey = Argon2id(password, salt);
-- we store verifier = HMAC-SHA256(PEPPER, authKey). No e-mail is ever required.
CREATE TABLE password_logins (
  username   TEXT PRIMARY KEY,                  -- normalised (NFKC + lower case)
  account_id TEXT NOT NULL UNIQUE REFERENCES accounts(id) ON DELETE CASCADE,
  salt       TEXT NOT NULL,
  params     TEXT NOT NULL,                     -- JSON Argon2id parameters
  verifier   TEXT NOT NULL,
  updated_at INTEGER NOT NULL
) STRICT;

-- Google login: only the stable subject id is stored (no e-mail, no name, no picture).
CREATE TABLE google_logins (
  sub        TEXT PRIMARY KEY,
  account_id TEXT NOT NULL UNIQUE REFERENCES accounts(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL
) STRICT;

CREATE TABLE devices (
  id           TEXT PRIMARY KEY,                -- server-generated UUID
  account_id   TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  name         TEXT NOT NULL,
  platform     TEXT NOT NULL,
  created_at   INTEGER NOT NULL,
  last_seen_at INTEGER,
  last_sync_at INTEGER,
  revoked_at   INTEGER
) STRICT;
CREATE INDEX devices_account ON devices(account_id);

-- Opaque bearer tokens; only SHA-256(token) is stored, so a database leak does not leak sessions.
CREATE TABLE sessions (
  token_hash   TEXT PRIMARY KEY,
  account_id   TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  device_id    TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  created_at   INTEGER NOT NULL,
  auth_at      INTEGER NOT NULL,                -- last time the user proved a credential
  last_used_at INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL,
  revoked_at   INTEGER
) STRICT;
CREATE INDEX sessions_device ON sessions(device_id);

-- Encrypted vault envelope (wrapped VMK + public KDF parameters). Opaque to the server.
CREATE TABLE vaults (
  account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
  version    INTEGER NOT NULL,
  envelope   TEXT NOT NULL,
  updated_at INTEGER NOT NULL
) STRICT;

-- Replicated encrypted records (spaces, notes). payload is NULL for tombstones.
-- rev = per-account monotonic revision (MAX(rev)+1 inside the write transaction); clients pull by rev.
CREATE TABLE records (
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  id         TEXT NOT NULL,
  kind       TEXT NOT NULL,
  key_id     TEXT,
  rev        INTEGER NOT NULL,
  deleted    INTEGER NOT NULL DEFAULT 0,
  payload    TEXT,
  updated_at INTEGER NOT NULL,
  device_id  TEXT,
  PRIMARY KEY (account_id, id)
) STRICT;
CREATE INDEX records_rev ON records(account_id, rev);

-- Encrypted attachments live in R2 under a/<account_id>/<id>; this table tracks ownership and size.
CREATE TABLE attachments (
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  id         TEXT NOT NULL,
  size       INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (account_id, id)
) STRICT;

-- Brute-force protection counters (keys are hashed usernames / IPs).
CREATE TABLE auth_attempts (
  key          TEXT PRIMARY KEY,
  count        INTEGER NOT NULL,
  window_start INTEGER NOT NULL,
  locked_until INTEGER
) STRICT;

-- Single-use nonces for Google ID tokens.
CREATE TABLE used_nonces (
  nonce      TEXT PRIMARY KEY,
  expires_at INTEGER NOT NULL
) STRICT;
