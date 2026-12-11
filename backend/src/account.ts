import type { Env } from "./env";
import { checkPassword, verifierOf } from "./auth";
import { verifyGoogleIdToken } from "./google";
import { RULES, assertNotLocked, clearFailures, recordFailure } from "./ratelimit";
import { requireRecentAuth, type Session } from "./session";
import { HttpError, json, now, readJson } from "./util";
import { argonParams, b64Field, validUsername } from "./validation";

async function accountView(env: Env, s: Session, authAt = s.authAt) {
  const row = await env.DB.prepare(
    `SELECT a.id, a.created_at, p.username, g.sub IS NOT NULL AS google
     FROM accounts a LEFT JOIN password_logins p ON p.account_id = a.id LEFT JOIN google_logins g ON g.account_id = a.id
     WHERE a.id = ?`,
  ).bind(s.accountId).first<{ id: string; created_at: number; username: string | null; google: number }>();
  if (!row) throw new HttpError(401, "unauthorized");
  return { accountId: row.id, username: row.username ?? undefined, googleLinked: row.google === 1, createdAt: row.created_at, sessionAuthAt: authAt };
}

export async function getAccount(env: Env, s: Session): Promise<Response> {
  return json(await accountView(env, s));
}

/** Proves a credential again (password or Google) to unlock sensitive operations for 15 minutes. */
export async function reauth(env: Env, req: Request, s: Session): Promise<Response> {
  await assertNotLocked(env, "reauth", s.accountId);
  const body = await readJson(req);
  let ok = false;
  try {
    if (body.authKey !== undefined) {
      const row = await env.DB.prepare("SELECT username FROM password_logins WHERE account_id = ?").bind(s.accountId).first<{ username: string }>();
      if (!row) throw new HttpError(400, "no_password_login");
      ok = (await checkPassword(env, req, row.username, body.authKey)) === s.accountId;
    } else if (body.idToken !== undefined) {
      const sub = await verifyGoogleIdToken(env, body.idToken, body.nonce);
      const row = await env.DB.prepare("SELECT account_id FROM google_logins WHERE sub = ?").bind(sub).first<{ account_id: string }>();
      ok = row?.account_id === s.accountId;
    }
  } catch (e) {
    if (e instanceof HttpError && e.status === 401) ok = false;
    else throw e;
  }
  if (!ok) {
    await recordFailure(env, "reauth", s.accountId, RULES.reauthAccount);
    throw new HttpError(401, "invalid_credentials", "Não foi possível confirmar sua identidade.");
  }
  await clearFailures(env, "reauth", s.accountId);
  const t = now();
  await env.DB.prepare("UPDATE sessions SET auth_at = ? WHERE token_hash = ?").bind(t, s.tokenHash).run();
  return json(await accountView(env, s, t));
}

/** Adds (or replaces) the username + password login of the current account. */
export async function setUsername(env: Env, req: Request, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const body = await readJson(req);
  const username = validUsername(body.username);
  const salt = b64Field(body.salt, "salt", 16);
  const params = argonParams(body.params);
  const authKey = b64Field(body.authKey, "authKey", 32);
  const verifier = await verifierOf(env, authKey);
  try {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM password_logins WHERE account_id = ?").bind(s.accountId),
      env.DB.prepare("INSERT INTO password_logins (username, account_id, salt, params, verifier, updated_at) VALUES (?, ?, ?, ?, ?, ?)").bind(
        username, s.accountId, salt, JSON.stringify(params), verifier, now(),
      ),
    ]);
  } catch (e) {
    if (String(e).includes("UNIQUE")) throw new HttpError(409, "username_taken", "Este nome de usuário já está em uso.");
    throw e;
  }
  return json(await accountView(env, s));
}

export async function changePassword(env: Env, req: Request, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const body = await readJson(req);
  const salt = b64Field(body.salt, "salt", 16);
  const params = argonParams(body.params);
  const authKey = b64Field(body.authKey, "authKey", 32);
  const res = await env.DB.prepare("UPDATE password_logins SET salt = ?, params = ?, verifier = ?, updated_at = ? WHERE account_id = ?")
    .bind(salt, JSON.stringify(params), await verifierOf(env, authKey), now(), s.accountId).run();
  if (res.meta.changes !== 1) throw new HttpError(400, "no_password_login");
  // Other sessions keep working; the user can end them from "Dispositivos conectados".
  return json(await accountView(env, s));
}

export async function removeUsername(env: Env, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const g = await env.DB.prepare("SELECT 1 AS x FROM google_logins WHERE account_id = ?").bind(s.accountId).first();
  if (!g) throw new HttpError(400, "last_login_method", "Vincule outra forma de login antes de remover esta.");
  await env.DB.prepare("DELETE FROM password_logins WHERE account_id = ?").bind(s.accountId).run();
  return json(await accountView(env, s));
}

export async function linkGoogle(env: Env, req: Request, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const body = await readJson(req);
  const sub = await verifyGoogleIdToken(env, body.idToken, body.nonce);
  const existing = await env.DB.prepare("SELECT account_id FROM google_logins WHERE sub = ?").bind(sub).first<{ account_id: string }>();
  if (existing && existing.account_id !== s.accountId) {
    throw new HttpError(409, "google_already_linked", "Esta Conta Google já está vinculada a outra conta.");
  }
  if (!existing) {
    try {
      await env.DB.prepare("INSERT INTO google_logins (sub, account_id, created_at) VALUES (?, ?, ?)").bind(sub, s.accountId, now()).run();
    } catch (e) {
      if (String(e).includes("UNIQUE")) throw new HttpError(409, "google_already_linked", "Esta conta já tem uma Conta Google vinculada.");
      throw e;
    }
  }
  return json(await accountView(env, s));
}

export async function unlinkGoogle(env: Env, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const p = await env.DB.prepare("SELECT 1 AS x FROM password_logins WHERE account_id = ?").bind(s.accountId).first();
  if (!p) throw new HttpError(400, "last_login_method", "Vincule outra forma de login antes de remover esta.");
  await env.DB.prepare("DELETE FROM google_logins WHERE account_id = ?").bind(s.accountId).run();
  return json(await accountView(env, s));
}

/** Deletes the account, every encrypted record and every R2 object. Irreversible. */
export async function deleteAccount(env: Env, s: Session): Promise<Response> {
  requireRecentAuth(s);
  const prefix = `a/${s.accountId}/`;
  for (let i = 0; i < 20; i++) {
    const list = await env.BUCKET.list({ prefix, limit: 1000 });
    if (list.objects.length === 0) break;
    await env.BUCKET.delete(list.objects.map((o) => o.key));
    if (!list.truncated) break;
  }
  await env.DB.prepare("DELETE FROM accounts WHERE id = ?").bind(s.accountId).run();
  return json({ ok: true });
}

