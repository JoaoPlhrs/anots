import type { Env } from "./env";

export class HttpError extends Error {
  constructor(public status: number, public code: string, message?: string, public retryAfter?: number) {
    super(message ?? code);
  }
}

export function json(data: unknown, status = 200, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      ...extra,
    },
  });
}

export function errorResponse(e: HttpError): Response {
  const body: Record<string, unknown> = { error: e.code };
  if (e.message && e.message !== e.code) body.message = e.message;
  const headers: Record<string, string> = {};
  if (e.retryAfter) {
    body.retryAfter = e.retryAfter;
    headers["retry-after"] = String(e.retryAfter);
  }
  return json(body, e.status, headers);
}

const MAX_JSON_BYTES = 8 * 1024 * 1024;

export async function readJson<T = Record<string, unknown>>(req: Request): Promise<T> {
  const len = Number(req.headers.get("content-length") ?? "0");
  if (len > MAX_JSON_BYTES) throw new HttpError(413, "too_large");
  const text = await req.text();
  if (text.length > MAX_JSON_BYTES) throw new HttpError(413, "too_large");
  try {
    const v = JSON.parse(text || "{}");
    if (v === null || typeof v !== "object" || Array.isArray(v)) throw new Error();
    return v as T;
  } catch {
    throw new HttpError(400, "invalid_json");
  }
}

// ---------- encoding ----------

export function b64url(bytes: ArrayBuffer | Uint8Array): string {
  const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  for (let i = 0; i < u8.length; i++) s += String.fromCharCode(u8[i]!);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function unb64url(text: string): Uint8Array {
  if (!/^[A-Za-z0-9_-]*$/.test(text)) throw new HttpError(400, "invalid_encoding");
  const pad = text.length % 4 === 0 ? "" : "=".repeat(4 - (text.length % 4));
  const bin = atob(text.replace(/-/g, "+").replace(/_/g, "/") + pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

const enc = new TextEncoder();

export function randomBytes(n: number): Uint8Array {
  return crypto.getRandomValues(new Uint8Array(n));
}

export function randomToken(n = 32): string {
  return b64url(randomBytes(n));
}

export async function sha256(data: string | Uint8Array): Promise<string> {
  const bytes = typeof data === "string" ? enc.encode(data) : data;
  return b64url(await crypto.subtle.digest("SHA-256", bytes));
}

const hmacKeys = new Map<string, Promise<CryptoKey>>();

function pepperKey(env: Env): Promise<CryptoKey> {
  if (!env.PEPPER || env.PEPPER.length < 32) throw new HttpError(500, "server_misconfigured");
  let k = hmacKeys.get(env.PEPPER);
  if (!k) {
    k = crypto.subtle.importKey("raw", enc.encode(env.PEPPER), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
    hmacKeys.set(env.PEPPER, k);
  }
  return k;
}

/** HMAC-SHA256 keyed with the server pepper, with a purpose label for domain separation. */
export async function hmac(env: Env, purpose: string, data: string | Uint8Array): Promise<Uint8Array> {
  const key = await pepperKey(env);
  const d = typeof data === "string" ? enc.encode(data) : data;
  const msg = new Uint8Array(purpose.length + 1 + d.length);
  msg.set(enc.encode(purpose + "\u0000"), 0);
  msg.set(d, purpose.length + 1);
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, msg));
}

export function constantTimeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i]! ^ b[i]!;
  return diff === 0;
}

export function now(): number {
  return Date.now();
}

export function uuid(): string {
  return crypto.randomUUID();
}

export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

export function clientIp(req: Request): string {
  return req.headers.get("cf-connecting-ip") ?? "local";
}
