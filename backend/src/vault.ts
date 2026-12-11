import type { Env } from "./env";
import type { Session } from "./session";
import { HttpError, json, now, readJson } from "./util";
import { int, str } from "./validation";

/** The envelope is opaque ciphertext produced by the device; the server only versions it. */
export async function getVault(env: Env, s: Session): Promise<Response> {
  const row = await env.DB.prepare("SELECT version, envelope FROM vaults WHERE account_id = ?").bind(s.accountId).first<{ version: number; envelope: string }>();
  if (!row) throw new HttpError(404, "no_vault");
  return json(row);
}

/**
 * Creates (baseVersion 0) or replaces the envelope with optimistic concurrency, so two devices
 * changing the vault password at the same time cannot silently overwrite each other.
 */
export async function putVault(env: Env, req: Request, s: Session): Promise<Response> {
  const body = await readJson(req);
  const baseVersion = int(body.baseVersion, "baseVersion", 0, Number.MAX_SAFE_INTEGER);
  const envelope = str(body.envelope, "envelope", 16 * 1024);
  const t = now();
  let res;
  if (baseVersion === 0) {
    res = await env.DB.prepare("INSERT OR IGNORE INTO vaults (account_id, version, envelope, updated_at) VALUES (?, 1, ?, ?)").bind(s.accountId, envelope, t).run();
  } else {
    res = await env.DB.prepare("UPDATE vaults SET version = version + 1, envelope = ?, updated_at = ? WHERE account_id = ? AND version = ?")
      .bind(envelope, t, s.accountId, baseVersion).run();
  }
  if (res.meta.changes !== 1) throw new HttpError(409, "vault_conflict", "O cofre foi alterado em outro dispositivo.");
  return json({ version: baseVersion + 1 });
}
