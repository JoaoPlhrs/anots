import type { Env } from "./env";
import { HttpError, b64url, constantTimeEqual, hmac, now, randomToken, unb64url } from "./util";

const ISSUERS = new Set(["accounts.google.com", "https://accounts.google.com"]);
const JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
const NONCE_TTL_MS = 10 * 60_000;
const TICKET_TTL_MS = 10 * 60_000;

interface Jwk { kid: string; kty: string; n: string; e: string; alg?: string }

let jwksCache: { keys: Jwk[]; until: number } | null = null;

async function jwks(env: Env): Promise<Jwk[]> {
  if (env.GOOGLE_JWKS_OVERRIDE) return (JSON.parse(env.GOOGLE_JWKS_OVERRIDE) as { keys: Jwk[] }).keys;
  if (jwksCache && jwksCache.until > now()) return jwksCache.keys;
  const resp = await fetch(JWKS_URL, { cf: { cacheTtl: 3600 } } as RequestInit);
  if (!resp.ok) throw new HttpError(503, "google_unavailable");
  const body = (await resp.json()) as { keys: Jwk[] };
  const maxAge = Number(/max-age=(\d+)/.exec(resp.headers.get("cache-control") ?? "")?.[1] ?? "3600");
  jwksCache = { keys: body.keys, until: now() + Math.min(maxAge, 86400) * 1000 };
  return body.keys;
}

/** Stateless nonce: ts.random.mac. Marked as used in D1 when consumed (single use). */
export async function issueNonce(env: Env): Promise<string> {
  const body = `${now()}.${randomToken(16)}`;
  return `${body}.${b64url((await hmac(env, "google-nonce", body)).slice(0, 16))}`;
}

async function consumeNonce(env: Env, nonce: string): Promise<void> {
  const parts = nonce.split(".");
  if (parts.length !== 3) throw new HttpError(400, "invalid_nonce");
  const body = `${parts[0]}.${parts[1]}`;
  const mac = (await hmac(env, "google-nonce", body)).slice(0, 16);
  if (!constantTimeEqual(mac, unb64url(parts[2]!))) throw new HttpError(400, "invalid_nonce");
  const ts = Number(parts[0]);
  if (!Number.isFinite(ts) || now() - ts > NONCE_TTL_MS) throw new HttpError(400, "invalid_nonce");
  const res = await env.DB.prepare("INSERT OR IGNORE INTO used_nonces (nonce, expires_at) VALUES (?, ?)").bind(nonce, ts + NONCE_TTL_MS).run();
  if (res.meta.changes !== 1) throw new HttpError(400, "invalid_nonce");
  // Opportunistic cleanup keeps the table small.
  await env.DB.prepare("DELETE FROM used_nonces WHERE expires_at < ?").bind(now()).run();
}

function decodePart<T>(part: string): T {
  return JSON.parse(new TextDecoder().decode(unb64url(part))) as T;
}

/**
 * Verifies a Google ID token (RS256) and returns the stable subject id.
 * Checks signature, issuer, audience (our web client id), expiry and the single-use nonce.
 */
export async function verifyGoogleIdToken(env: Env, idToken: unknown, nonce: unknown): Promise<string> {
  if (typeof idToken !== "string" || idToken.length > 4096 || typeof nonce !== "string" || nonce.length > 200) {
    throw new HttpError(400, "invalid_google_token");
  }
  const audiences = (env.GOOGLE_CLIENT_IDS ?? "").split(",").map((s) => s.trim()).filter(Boolean);
  if (audiences.length === 0) throw new HttpError(503, "google_not_configured");
  const parts = idToken.split(".");
  if (parts.length !== 3) throw new HttpError(401, "invalid_google_token");
  const header = decodePart<{ alg: string; kid: string }>(parts[0]!);
  if (header.alg !== "RS256") throw new HttpError(401, "invalid_google_token");
  const jwk = (await jwks(env)).find((k) => k.kid === header.kid);
  if (!jwk) throw new HttpError(401, "invalid_google_token");
  const key = await crypto.subtle.importKey(
    "jwk", { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true }, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"],
  );
  const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, unb64url(parts[2]!), new TextEncoder().encode(`${parts[0]}.${parts[1]}`));
  if (!ok) throw new HttpError(401, "invalid_google_token");
  const claims = decodePart<{ iss: string; aud: string; sub: string; exp: number; iat: number; nonce?: string }>(parts[1]!);
  const t = Math.floor(now() / 1000);
  if (!ISSUERS.has(claims.iss) || !audiences.includes(claims.aud) || typeof claims.sub !== "string" || !claims.sub
    || claims.exp < t || claims.iat > t + 300) {
    throw new HttpError(401, "invalid_google_token");
  }
  if (claims.nonce !== nonce) throw new HttpError(401, "invalid_google_token");
  await consumeNonce(env, nonce);
  return claims.sub;
}

/** Short-lived signed ticket allowing account creation for a verified, not-yet-linked Google subject. */
export async function issueSignupTicket(env: Env, sub: string): Promise<string> {
  const body = b64url(new TextEncoder().encode(JSON.stringify({ sub, exp: now() + TICKET_TTL_MS })));
  return `${body}.${b64url(await hmac(env, "google-signup-ticket", body))}`;
}

export async function verifySignupTicket(env: Env, ticket: unknown): Promise<string> {
  if (typeof ticket !== "string" || ticket.length > 1000) throw new HttpError(400, "invalid_ticket");
  const [body, mac] = ticket.split(".");
  if (!body || !mac) throw new HttpError(400, "invalid_ticket");
  if (!constantTimeEqual(await hmac(env, "google-signup-ticket", body), unb64url(mac))) throw new HttpError(400, "invalid_ticket");
  const { sub, exp } = decodePart<{ sub: string; exp: number }>(body);
  if (exp < now()) throw new HttpError(400, "invalid_ticket");
  return sub;
}
