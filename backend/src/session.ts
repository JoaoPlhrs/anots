import type { Env } from "./env";
import { HttpError, now, randomToken, sha256, uuid } from "./util";
import type { DeviceInput } from "./validation";

export const SESSION_TTL_MS = 60 * 24 * 3600_000; // 60 days, sliding
export const RECENT_AUTH_MS = 15 * 60_000;
const TOUCH_INTERVAL_MS = 10 * 60_000; // limits D1 writes

export interface Session {
  tokenHash: string;
  accountId: string;
  deviceId: string;
  authAt: number;
  createdAt: number;
}

/** Creates a device record and a session; returns the bearer token (shown to the client once). */
export async function createSession(env: Env, accountId: string, device: DeviceInput) {
  const token = randomToken(32);
  const tokenHash = await sha256(token);
  const deviceId = uuid();
  const t = now();
  const expiresAt = t + SESSION_TTL_MS;
  await env.DB.batch([
    env.DB.prepare("INSERT INTO devices (id, account_id, name, platform, created_at, last_seen_at) VALUES (?, ?, ?, ?, ?, ?)").bind(
      deviceId, accountId, device.name, device.platform, t, t,
    ),
    env.DB.prepare(
      "INSERT INTO sessions (token_hash, account_id, device_id, created_at, auth_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
    ).bind(tokenHash, accountId, deviceId, t, t, t, expiresAt),
  ]);
  return { status: "ok", token, accountId, deviceId, expiresAt };
}

/** Validates the bearer token. Revoked devices/sessions and expired sessions get 401. */
export async function requireSession(env: Env, req: Request): Promise<Session> {
  const h = req.headers.get("authorization") ?? "";
  const m = /^Bearer ([A-Za-z0-9_-]{20,100})$/.exec(h);
  if (!m) throw new HttpError(401, "unauthorized");
  const tokenHash = await sha256(m[1]!);
  const row = await env.DB.prepare(
    `SELECT s.account_id, s.device_id, s.auth_at, s.created_at, s.last_used_at, s.expires_at, s.revoked_at, d.revoked_at AS device_revoked
     FROM sessions s JOIN devices d ON d.id = s.device_id WHERE s.token_hash = ?`,
  )
    .bind(tokenHash)
    .first<{
      account_id: string; device_id: string; auth_at: number; created_at: number; last_used_at: number;
      expires_at: number; revoked_at: number | null; device_revoked: number | null;
    }>();
  const t = now();
  if (!row || row.revoked_at || row.expires_at < t) throw new HttpError(401, "unauthorized");
  if (row.device_revoked) throw new HttpError(401, "device_revoked");
  if (t - row.last_used_at > TOUCH_INTERVAL_MS) {
    await env.DB.batch([
      env.DB.prepare("UPDATE sessions SET last_used_at = ?, expires_at = ? WHERE token_hash = ?").bind(t, t + SESSION_TTL_MS, tokenHash),
      env.DB.prepare("UPDATE devices SET last_seen_at = ? WHERE id = ?").bind(t, row.device_id),
    ]);
  }
  return { tokenHash, accountId: row.account_id, deviceId: row.device_id, authAt: row.auth_at, createdAt: row.created_at };
}

/** Sensitive operations (linking, password changes, account deletion) need a recent credential check. */
export function requireRecentAuth(s: Session): void {
  if (now() - s.authAt > RECENT_AUTH_MS) throw new HttpError(403, "reauth_required", "Confirme sua identidade novamente.");
}
