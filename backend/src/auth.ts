import type { Env } from "./env";
import { issueNonce, issueSignupTicket, verifyGoogleIdToken, verifySignupTicket } from "./google";
import { RULES, assertNotLocked, clearFailures, recordFailure } from "./ratelimit";
import { createSession, type Session } from "./session";
import { HttpError, b64url, clientIp, constantTimeEqual, hmac, json, now, readJson, unb64url, uuid } from "./util";
import { DEFAULT_LOGIN_PARAMS, argonParams, b64Field, deviceInput, normalizeUsername, validUsername } from "./validation";

const INVALID_CREDENTIALS = () => new HttpError(401, "invalid_credentials", "Usuário ou senha incorretos.");

export async function verifierOf(env: Env, authKeyB64: string): Promise<string> {
  return b64url(await hmac(env, "login-verifier", unb64url(authKeyB64)));
}

/**
 * Returns the salt/params needed to derive the auth key. For unknown usernames a deterministic
 * fake salt is returned, so the response does not reveal whether the account exists.
 */
export async function prelogin(env: Env, req: Request): Promise<Response> {
  const body = await readJson(req);
  const username = normalizeUsername(body.username);
  if (username.length > 64) throw new HttpError(400, "invalid_username");
  const row = await env.DB.prepare("SELECT salt, params FROM password_logins WHERE username = ?").bind(username).first<{ salt: string; params: string }>();
  if (row) return json({ salt: row.salt, params: JSON.parse(row.params) });
  const fake = (await hmac(env, "fake-salt", username)).slice(0, 16);
  return json({ salt: b64url(fake), params: DEFAULT_LOGIN_PARAMS });
}

export async function signup(env: Env, req: Request): Promise<Response> {
  const ip = clientIp(req);
  await assertNotLocked(env, "signup-ip", ip);
  const body = await readJson(req);
  const username = validUsername(body.username);
  const salt = b64Field(body.salt, "salt", 16);
  const params = argonParams(body.params);
  const authKey = b64Field(body.authKey, "authKey", 32);
  const device = deviceInput(body.device);
  await recordFailure(env, "signup-ip", ip, RULES.signupIp); // counts sign-ups per IP

  const accountId = uuid();
  const t = now();
  try {
    await env.DB.batch([
      env.DB.prepare("INSERT INTO accounts (id, created_at) VALUES (?, ?)").bind(accountId, t),
      env.DB.prepare("INSERT INTO password_logins (username, account_id, salt, params, verifier, updated_at) VALUES (?, ?, ?, ?, ?, ?)").bind(
        username, accountId, salt, JSON.stringify(params), await verifierOf(env, authKey), t,
      ),
    ]);
  } catch (e) {
    if (String(e).includes("UNIQUE")) throw new HttpError(409, "username_taken", "Este nome de usuário já está em uso.");
    throw e;
  }
  return json(await createSession(env, accountId, device), 201);
}

/** Checks username + auth key with lockout. Returns the account id. */
export async function checkPassword(env: Env, req: Request, rawUsername: unknown, rawAuthKey: unknown): Promise<string> {
  const ip = clientIp(req);
  const username = normalizeUsername(rawUsername);
  if (username.length > 64) throw INVALID_CREDENTIALS();
  await assertNotLocked(env, "login-ip", ip);
  await assertNotLocked(env, "login-user", username);
  const authKey = b64Field(rawAuthKey, "authKey", 32);
  const row = await env.DB.prepare("SELECT account_id, verifier FROM password_logins WHERE username = ?").bind(username).first<{ account_id: string; verifier: string }>();
  const candidate = unb64url(await verifierOf(env, authKey));
  // Compare against a dummy value when the user does not exist to keep timing similar.
  const expected = row ? unb64url(row.verifier) : new Uint8Array(candidate.length).fill(0xa5);
  if (!row || !constantTimeEqual(candidate, expected)) {
    await recordFailure(env, "login-user", username, RULES.loginUser);
    await recordFailure(env, "login-ip", ip, RULES.loginIp);
    throw INVALID_CREDENTIALS();
  }
  await clearFailures(env, "login-user", username);
  return row.account_id;
}

export async function login(env: Env, req: Request): Promise<Response> {
  const body = await readJson(req);
  const device = deviceInput(body.device);
  const accountId = await checkPassword(env, req, body.username, body.authKey);
  return json(await createSession(env, accountId, device));
}

export async function googleNonce(env: Env): Promise<Response> {
  return json({ nonce: await issueNonce(env) });
}

/** Sign in with Google. Unknown Google identities get a signup ticket instead of a silent new account. */
export async function googleLogin(env: Env, req: Request): Promise<Response> {
  const ip = clientIp(req);
  await assertNotLocked(env, "google-ip", ip);
  const body = await readJson(req);
  const device = deviceInput(body.device);
  let sub: string;
  try {
    sub = await verifyGoogleIdToken(env, body.idToken, body.nonce);
  } catch (e) {
    if (e instanceof HttpError && e.status === 401) await recordFailure(env, "google-ip", ip, RULES.googleIp);
    throw e;
  }
  const row = await env.DB.prepare("SELECT account_id FROM google_logins WHERE sub = ?").bind(sub).first<{ account_id: string }>();
  if (!row) return json({ status: "signup_required", ticket: await issueSignupTicket(env, sub) });
  return json(await createSession(env, row.account_id, device));
}

export async function googleSignup(env: Env, req: Request): Promise<Response> {
  const ip = clientIp(req);
  await assertNotLocked(env, "signup-ip", ip);
  const body = await readJson(req);
  const device = deviceInput(body.device);
  const sub = await verifySignupTicket(env, body.ticket);
  await recordFailure(env, "signup-ip", ip, RULES.signupIp);
  const accountId = uuid();
  const t = now();
  try {
    await env.DB.batch([
      env.DB.prepare("INSERT INTO accounts (id, created_at) VALUES (?, ?)").bind(accountId, t),
      env.DB.prepare("INSERT INTO google_logins (sub, account_id, created_at) VALUES (?, ?, ?)").bind(sub, accountId, t),
    ]);
  } catch (e) {
    if (String(e).includes("UNIQUE")) throw new HttpError(409, "google_already_linked", "Esta Conta Google já está vinculada a uma conta.");
    throw e;
  }
  return json(await createSession(env, accountId, device), 201);
}

export async function logout(env: Env, s: Session): Promise<Response> {
  await env.DB.prepare("UPDATE sessions SET revoked_at = ? WHERE token_hash = ?").bind(now(), s.tokenHash).run();
  return json({ ok: true });
}
