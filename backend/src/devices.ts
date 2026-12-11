import type { Env } from "./env";
import type { Session } from "./session";
import { HttpError, UUID_RE, json, now, readJson } from "./util";
import { str } from "./validation";

interface DeviceRow {
  id: string; name: string; platform: string; created_at: number;
  last_seen_at: number | null; last_sync_at: number | null; revoked_at: number | null;
}

function view(r: DeviceRow, current: string) {
  return {
    id: r.id, name: r.name, platform: r.platform, createdAt: r.created_at,
    lastSeenAt: r.last_seen_at ?? undefined, lastSyncAt: r.last_sync_at ?? undefined,
    revokedAt: r.revoked_at ?? undefined, current: r.id === current,
  };
}

export async function listDevices(env: Env, s: Session): Promise<Response> {
  const { results } = await env.DB.prepare(
    "SELECT id, name, platform, created_at, last_seen_at, last_sync_at, revoked_at FROM devices WHERE account_id = ? ORDER BY revoked_at IS NOT NULL, last_seen_at DESC LIMIT 200",
  ).bind(s.accountId).all<DeviceRow>();
  return json({ devices: results.map((r) => view(r, s.deviceId)) });
}

async function ownDevice(env: Env, s: Session, id: string): Promise<DeviceRow> {
  if (!UUID_RE.test(id)) throw new HttpError(404, "not_found");
  const row = await env.DB.prepare("SELECT id, name, platform, created_at, last_seen_at, last_sync_at, revoked_at FROM devices WHERE id = ? AND account_id = ?")
    .bind(id, s.accountId).first<DeviceRow>();
  if (!row) throw new HttpError(404, "not_found");
  return row;
}

export async function renameDevice(env: Env, req: Request, s: Session, id: string): Promise<Response> {
  await ownDevice(env, s, id);
  const body = await readJson(req);
  const name = str(body.name, "name", 64).replace(/[\u0000-\u001f]/g, "");
  await env.DB.prepare("UPDATE devices SET name = ? WHERE id = ? AND account_id = ?").bind(name, id, s.accountId).run();
  return json(view(await ownDevice(env, s, id), s.deviceId));
}

/**
 * Revokes a device: all its sessions stop working immediately and it can no longer sync.
 * Data already on that device cannot be erased remotely (documented to the user).
 */
export async function revokeDevice(env: Env, s: Session, id: string): Promise<Response> {
  await ownDevice(env, s, id);
  const t = now();
  await env.DB.batch([
    env.DB.prepare("UPDATE devices SET revoked_at = COALESCE(revoked_at, ?) WHERE id = ? AND account_id = ?").bind(t, id, s.accountId),
    env.DB.prepare("UPDATE sessions SET revoked_at = COALESCE(revoked_at, ?) WHERE device_id = ? AND account_id = ?").bind(t, id, s.accountId),
  ]);
  return json(view(await ownDevice(env, s, id), s.deviceId));
}
