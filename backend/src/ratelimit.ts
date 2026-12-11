import type { Env } from "./env";
import { HttpError, b64url, hmac, now } from "./util";

interface Rule {
  /** Failures allowed inside the window before locking. */
  max: number;
  windowMs: number;
  lockMs: number;
}

export const RULES = {
  loginUser: { max: 5, windowMs: 15 * 60_000, lockMs: 15 * 60_000 },
  loginIp: { max: 30, windowMs: 15 * 60_000, lockMs: 30 * 60_000 },
  signupIp: { max: 10, windowMs: 60 * 60_000, lockMs: 60 * 60_000 },
  googleIp: { max: 30, windowMs: 15 * 60_000, lockMs: 30 * 60_000 },
  reauthAccount: { max: 5, windowMs: 15 * 60_000, lockMs: 15 * 60_000 },
} satisfies Record<string, Rule>;

/** Keys are HMAC'd so the table does not store usernames or IPs in clear text. */
async function keyOf(env: Env, kind: string, value: string): Promise<string> {
  return kind + ":" + b64url((await hmac(env, "ratelimit", kind + ":" + value)).slice(0, 16));
}

/** Throws 429 if the key is locked. Applies equally to existing and non-existing usernames. */
export async function assertNotLocked(env: Env, kind: string, value: string): Promise<void> {
  const key = await keyOf(env, kind, value);
  const row = await env.DB.prepare("SELECT locked_until FROM auth_attempts WHERE key = ?").bind(key).first<{ locked_until: number | null }>();
  const t = now();
  if (row?.locked_until && row.locked_until > t) {
    throw new HttpError(429, "too_many_attempts", "Muitas tentativas. Tente novamente mais tarde.", Math.ceil((row.locked_until - t) / 1000));
  }
}

/** Records one failure (or one use, for counted actions) and locks when the rule is exceeded. */
export async function recordFailure(env: Env, kind: string, value: string, rule: Rule): Promise<void> {
  const key = await keyOf(env, kind, value);
  const t = now();
  await env.DB.prepare(
    `INSERT INTO auth_attempts (key, count, window_start, locked_until) VALUES (?1, 1, ?2, NULL)
     ON CONFLICT(key) DO UPDATE SET
       count = CASE WHEN auth_attempts.window_start < ?2 - ?3 THEN 1 ELSE auth_attempts.count + 1 END,
       window_start = CASE WHEN auth_attempts.window_start < ?2 - ?3 THEN ?2 ELSE auth_attempts.window_start END,
       locked_until = CASE WHEN auth_attempts.window_start >= ?2 - ?3 AND auth_attempts.count + 1 >= ?4 THEN ?2 + ?5 ELSE auth_attempts.locked_until END`,
  )
    .bind(key, t, rule.windowMs, rule.max, rule.lockMs)
    .run();
}

export async function clearFailures(env: Env, kind: string, value: string): Promise<void> {
  const key = await keyOf(env, kind, value);
  await env.DB.prepare("DELETE FROM auth_attempts WHERE key = ?").bind(key).run();
}
