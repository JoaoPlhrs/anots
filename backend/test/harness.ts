import { build } from "esbuild";
import { Miniflare, convertV4MiniflareOptions } from "miniflare";
import { readFileSync, readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = dirname(fileURLToPath(import.meta.url));

export const TEST_CLIENT_ID = "test-client.apps.googleusercontent.com";

export async function buildWorker(): Promise<string> {
  const out = await build({
    entryPoints: [join(__dirname, "../src/index.ts")],
    bundle: true,
    format: "esm",
    target: "es2022",
    write: false,
    platform: "neutral",
  });
  return out.outputFiles[0]!.text;
}

export function migrationStatements(): string[] {
  const dir = join(__dirname, "../migrations");
  return readdirSync(dir)
    .filter((f) => f.endsWith(".sql"))
    .sort()
    .flatMap((f) =>
      readFileSync(join(dir, f), "utf8")
        .split("\n")
        .map((l) => l.replace(/--.*$/, ""))
        .join("\n")
        .split(";")
        .map((s) => s.trim())
        .filter(Boolean),
    );
}

export interface Harness {
  mf: Miniflare;
  fetch(path: string, init?: RequestInit & { ip?: string }): Promise<Response>;
  db(): Promise<D1Database>;
  dispose(): Promise<void>;
}

export async function startHarness(vars: Record<string, string> = {}): Promise<Harness> {
  const script = await buildWorker();
  const mf = new Miniflare(convertV4MiniflareOptions({
    name: "anots",
    modules: true,
    script,
    compatibilityDate: "2026-12-01",
    d1Databases: ["DB"],
    r2Buckets: ["BUCKET"],
    bindings: {
      PEPPER: "test-pepper-0123456789abcdefghijklmnopqrstuvwxyz",
      GOOGLE_CLIENT_IDS: TEST_CLIENT_ID,
      MAX_FILE_BYTES: "1048576",
      ACCOUNT_QUOTA_BYTES: "3000000",
      GLOBAL_QUOTA_BYTES: "100000000",
      MAX_ATTACHMENTS: "100",
      MAX_RECORDS: "1000",
      MAX_RECORD_BYTES: "262144",
      ...vars,
    },
  }));
  const db = (await mf.getD1Database("DB")) as unknown as D1Database;
  await db.batch(migrationStatements().map((s) => db.prepare(s)));
  return {
    mf,
    async fetch(path, init = {}) {
      const headers = new Headers(init.headers);
      headers.set("cf-connecting-ip", init.ip ?? "203.0.113.1");
      return (await mf.dispatchFetch("http://anots.test" + path, { ...init, headers } as never)) as unknown as Response;
    },
    db: async () => db,
    dispose: () => mf.dispose(),
  };
}

// ---------- client helpers (mirror what the Android app does) ----------

export function b64url(bytes: Uint8Array): string {
  return Buffer.from(bytes).toString("base64url");
}

export function randomIp(): string {
  const b = crypto.getRandomValues(new Uint8Array(3));
  return `10.${b[0]}.${b[1]}.${b[2]}`;
}

export function rand(n: number): string {
  return b64url(crypto.getRandomValues(new Uint8Array(n)));
}

export const PARAMS = { memoryKiB: 47104, iterations: 2, parallelism: 1 };
export const device = (name = "Pixel de teste") => ({ id: "", name, platform: "android" });

export async function signup(h: Harness, username: string, authKey = rand(32), ip?: string) {
  const r = await h.fetch("/v1/auth/signup", {
    method: "POST",
    body: JSON.stringify({ username, salt: rand(16), params: PARAMS, authKey, device: device() }),
    ip: ip ?? randomIp(),
  });
  const body = (await r.json()) as Record<string, any>;
  return { status: r.status, body, authKey, token: body.token as string };
}

export async function api(h: Harness, token: string, method: string, path: string, body?: unknown) {
  const r = await h.fetch(path, {
    method,
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await r.text();
  return { status: r.status, body: (text ? JSON.parse(text) : {}) as Record<string, any> };
}

// ---------- fake Google identity provider ----------

export async function googleKeys() {
  const pair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const jwk = (await crypto.subtle.exportKey("jwk", pair.publicKey)) as JsonWebKey;
  const jwks = JSON.stringify({ keys: [{ kid: "k1", kty: "RSA", n: jwk.n, e: jwk.e, alg: "RS256" }] });
  async function sign(claims: Record<string, unknown>, kid = "k1") {
    const enc = (o: unknown) => b64url(new TextEncoder().encode(JSON.stringify(o)));
    const head = enc({ alg: "RS256", kid, typ: "JWT" });
    const body = enc(claims);
    const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", pair.privateKey, new TextEncoder().encode(`${head}.${body}`)));
    return `${head}.${body}.${b64url(sig)}`;
  }
  return { jwks, sign };
}

export function googleClaims(sub: string, nonce: string, extra: Record<string, unknown> = {}) {
  const t = Math.floor(Date.now() / 1000);
  return { iss: "https://accounts.google.com", aud: TEST_CLIENT_ID, sub, iat: t, exp: t + 3600, nonce, ...extra };
}
