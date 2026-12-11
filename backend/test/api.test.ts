import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { type Harness, api, device, googleClaims, googleKeys, rand, randomIp, signup, startHarness, PARAMS } from "./harness";

let h: Harness;
let g: Awaited<ReturnType<typeof googleKeys>>;

beforeAll(async () => {
  g = await googleKeys();
  h = await startHarness({ GOOGLE_JWKS_OVERRIDE: g.jwks });
});
afterAll(() => h.dispose());

const uid = () => crypto.randomUUID();

describe("username + password", () => {
  it("signs up without e-mail and logs in on a second device", async () => {
    const a = await signup(h, "Maria.Silva");
    expect(a.status).toBe(201);
    expect(a.token).toBeTruthy();
    const pre = await (await h.fetch("/v1/auth/prelogin", { method: "POST", body: JSON.stringify({ username: "maria.silva" }) })).json() as any;
    expect(pre.params).toEqual(PARAMS);
    const login = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "MARIA.SILVA", authKey: a.authKey, device: device("Celular B") }) });
    expect(login.status).toBe(200);
    const body = await login.json() as any;
    expect(body.accountId).toBe(a.body.accountId);
    expect(body.deviceId).not.toBe(a.body.deviceId);
  });

  it("rejects invalid and duplicate usernames", async () => {
    expect((await signup(h, "ab")).status).toBe(400);
    expect((await signup(h, "joão")).status).toBe(400);
    expect((await signup(h, "x@y.com")).status).toBe(400);
    await signup(h, "duplicado");
    const dup = await signup(h, "DUPLICADO");
    expect(dup.status).toBe(409);
    expect(dup.body.error).toBe("username_taken");
  });

  it("does not reveal whether a username exists", async () => {
    const pre = async (u: string) => (await h.fetch("/v1/auth/prelogin", { method: "POST", body: JSON.stringify({ username: u }) })).json() as any;
    const ghost1 = await pre("ninguem.aqui");
    const ghost2 = await pre("ninguem.aqui");
    expect(ghost1).toEqual(ghost2); // deterministic fake salt
    expect(ghost1.salt).toHaveLength(22);
    const wrongUser = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "ninguem.aqui", authKey: rand(32), device: device() }), ip: "198.51.100.7" });
    await signup(h, "existe.sim");
    const wrongPw = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "existe.sim", authKey: rand(32), device: device() }), ip: "198.51.100.7" });
    expect(wrongUser.status).toBe(401);
    expect(wrongPw.status).toBe(401);
    expect(await wrongUser.json()).toEqual(await wrongPw.json());
  });

  it("locks a username after repeated failures, even with the right password", async () => {
    const a = await signup(h, "alvo.ataque");
    const ip = "198.51.100.50";
    for (let i = 0; i < 5; i++) {
      const r = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "alvo.ataque", authKey: rand(32), device: device() }), ip });
      expect(r.status).toBe(401);
    }
    const locked = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "alvo.ataque", authKey: a.authKey, device: device() }), ip: "198.51.100.51" });
    expect(locked.status).toBe(429);
    expect(locked.headers.get("retry-after")).toBeTruthy();
  });

  it("rate-limits sign-ups per IP", async () => {
    const ip = "192.0.2.99";
    let last = 0;
    for (let i = 0; i < 12; i++) last = (await signup(h, `spam${i}x`, rand(32), ip)).status;
    expect(last).toBe(429);
  });
});

describe("sessions and devices", () => {
  it("rejects missing or forged tokens", async () => {
    expect((await api(h, "x".repeat(43), "GET", "/v1/account")).status).toBe(401);
    expect((await h.fetch("/v1/account")).status).toBe(401);
  });

  it("revoking a device blocks its sync immediately", async () => {
    const a = await signup(h, "dono.devices");
    const login = await (await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "dono.devices", authKey: a.authKey, device: device("Velho") }) })).json() as any;
    const list = await api(h, a.token, "GET", "/v1/devices");
    expect(list.body.devices).toHaveLength(2);
    expect(list.body.devices.filter((d: any) => d.current)).toHaveLength(1);
    expect((await api(h, login.token, "GET", "/v1/sync/changes?since=0")).status).toBe(200);
    const rev = await api(h, a.token, "POST", `/v1/devices/${login.deviceId}/revoke`);
    expect(rev.body.revokedAt).toBeTruthy();
    const after = await api(h, login.token, "GET", "/v1/sync/changes?since=0");
    expect(after.status).toBe(401);
    const push = await api(h, login.token, "POST", "/v1/sync/push", { changes: [{ id: uid(), kind: "note", baseRev: 0, deleted: false, payload: "AAAA" }] });
    expect(push.status).toBe(401);
  });

  it("renames devices and logs out", async () => {
    const a = await signup(h, "renomeia");
    const r = await api(h, a.token, "PATCH", `/v1/devices/${a.body.deviceId}`, { name: "Meu Pixel" });
    expect(r.body.name).toBe("Meu Pixel");
    expect((await api(h, a.token, "POST", "/v1/auth/logout")).status).toBe(200);
    expect((await api(h, a.token, "GET", "/v1/account")).status).toBe(401);
  });
});

describe("isolation between accounts", () => {
  it("cannot read, overwrite or revoke another account's data by changing ids", async () => {
    const a = await signup(h, "conta.a");
    const b = await signup(h, "conta.b");
    const id = uid();
    await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id, kind: "note", keyId: uid(), baseRev: 0, deleted: false, payload: "Y2lwaGVydGV4dA" }] });
    // B pushing the same id creates B's own record, never touching A's.
    const pb = await api(h, b.token, "POST", "/v1/sync/push", { changes: [{ id, kind: "note", baseRev: 1, deleted: true }] });
    expect(pb.body.results[0].status).toBe("conflict");
    expect(pb.body.results[0].current).toBeUndefined();
    const ca = await api(h, a.token, "GET", "/v1/sync/changes?since=0");
    expect(ca.body.changes[0].payload).toBe("Y2lwaGVydGV4dA");
    expect(ca.body.changes[0].deleted).toBe(false);
    const cb = await api(h, b.token, "GET", "/v1/sync/changes?since=0");
    expect(cb.body.changes).toHaveLength(0);
    // Devices and attachments of A are invisible to B.
    expect((await api(h, b.token, "POST", `/v1/devices/${a.body.deviceId}/revoke`)).status).toBe(404);
    const attId = uid();
    await h.fetch(`/v1/attachments/${attId}`, { method: "PUT", headers: { authorization: `Bearer ${a.token}` }, body: new Uint8Array([1, 2, 3]) });
    expect((await h.fetch(`/v1/attachments/${attId}`, { headers: { authorization: `Bearer ${b.token}` } })).status).toBe(404);
    expect((await h.fetch(`/v1/attachments/${attId}`, { method: "DELETE", headers: { authorization: `Bearer ${b.token}` } })).status).toBe(200);
    expect((await h.fetch(`/v1/attachments/${attId}`, { headers: { authorization: `Bearer ${a.token}` } })).status).toBe(200);
    expect((await api(h, b.token, "GET", "/v1/vault")).status).toBe(404);
  });
});

describe("sync", () => {
  it("assigns increasing revisions, detects conflicts and paginates", async () => {
    const a = await signup(h, "sync.user");
    const ids = [uid(), uid(), uid()];
    const p1 = await api(h, a.token, "POST", "/v1/sync/push", { changes: ids.map((id) => ({ id, kind: "note", keyId: ids[0], baseRev: 0, deleted: false, payload: "AAAA" })) });
    expect(p1.body.results.map((r: any) => r.rev)).toEqual([1, 2, 3]);
    const p2 = await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id: ids[0], kind: "note", keyId: ids[0], baseRev: 1, deleted: false, payload: "BBBB" }] });
    expect(p2.body.results[0]).toMatchObject({ status: "ok", rev: 4 });
    // Stale base -> conflict with the current version.
    const p3 = await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id: ids[0], kind: "note", keyId: ids[0], baseRev: 1, deleted: false, payload: "CCCC" }] });
    expect(p3.body.results[0].status).toBe("conflict");
    expect(p3.body.results[0].current).toMatchObject({ rev: 4, payload: "BBBB" });
    // Creating an id that exists -> conflict.
    const p4 = await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id: ids[1], kind: "note", keyId: ids[0], baseRev: 0, deleted: false, payload: "DDDD" }] });
    expect(p4.body.results[0].status).toBe("conflict");
    // Kind cannot change.
    const p5 = await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id: ids[1], kind: "space", baseRev: 2, deleted: false, payload: "DDDD" }] });
    expect(p5.body.results[0].status).toBe("rejected");
    // Tombstone.
    const p6 = await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id: ids[2], kind: "note", keyId: ids[0], baseRev: 3, deleted: true }] });
    expect(p6.body.results[0]).toMatchObject({ status: "ok", rev: 5 });
    const page1 = await api(h, a.token, "GET", "/v1/sync/changes?since=0&limit=2");
    expect(page1.body.hasMore).toBe(true);
    const page2 = await api(h, a.token, "GET", `/v1/sync/changes?since=${page1.body.cursor}&limit=10`);
    const all = [...page1.body.changes, ...page2.body.changes];
    expect(all.map((c: any) => c.rev)).toEqual([2, 4, 5]);
    expect(all.find((c: any) => c.id === ids[2])).toMatchObject({ deleted: true });
    expect(all.find((c: any) => c.id === ids[2]).payload).toBeUndefined();
  });

  it("validates input", async () => {
    const a = await signup(h, "sync.valida");
    const bad = (changes: unknown) => api(h, a.token, "POST", "/v1/sync/push", { changes });
    expect((await bad([{ id: "not-a-uuid", kind: "note", baseRev: 0, deleted: false, payload: "AA" }])).status).toBe(400);
    expect((await bad([{ id: uid(), kind: "evil", baseRev: 0, deleted: false, payload: "AA" }])).status).toBe(400);
    expect((await bad([{ id: uid(), kind: "note", baseRev: 0, deleted: false, payload: "plain text!" }])).status).toBe(400);
    expect((await bad([{ id: uid(), kind: "note", baseRev: 0, deleted: false, payload: "A".repeat(262145) }])).status).toBe(413);
    expect((await bad(Array.from({ length: 41 }, () => ({ id: uid(), kind: "note", baseRev: 0, deleted: false, payload: "AA" })))).status).toBe(400);
  });
});

describe("vault envelope", () => {
  it("creates once and updates with optimistic concurrency", async () => {
    const a = await signup(h, "cofre.user");
    expect((await api(h, a.token, "GET", "/v1/vault")).status).toBe(404);
    expect((await api(h, a.token, "PUT", "/v1/vault", { baseVersion: 0, envelope: "env-v1" })).body.version).toBe(1);
    expect((await api(h, a.token, "PUT", "/v1/vault", { baseVersion: 0, envelope: "other" })).status).toBe(409);
    expect((await api(h, a.token, "PUT", "/v1/vault", { baseVersion: 1, envelope: "env-v2" })).body.version).toBe(2);
    expect((await api(h, a.token, "PUT", "/v1/vault", { baseVersion: 1, envelope: "stale" })).status).toBe(409);
    expect((await api(h, a.token, "GET", "/v1/vault")).body).toEqual({ version: 2, envelope: "env-v2" });
  });
});

describe("attachments", () => {
  it("uploads, downloads, enforces size and quota, and frees space on delete", async () => {
    const a = await signup(h, "anexos.user");
    const put = (id: string, size: number) =>
      h.fetch(`/v1/attachments/${id}`, { method: "PUT", headers: { authorization: `Bearer ${a.token}` }, body: new Uint8Array(size).fill(7) });
    const id1 = uid();
    expect((await put(id1, 1000)).status).toBe(201);
    expect((await put(id1, 1000)).status).toBe(200); // idempotent retry
    const dl = await h.fetch(`/v1/attachments/${id1}`, { headers: { authorization: `Bearer ${a.token}` } });
    expect(new Uint8Array(await dl.arrayBuffer())).toHaveLength(1000);
    expect((await put(uid(), 2_000_000)).status).toBe(413); // > MAX_FILE_BYTES (1 MiB)
    for (let i = 0; i < 2; i++) expect((await put(uid(), 1_000_000)).status).toBe(201);
    const over = await put(uid(), 1_000_000); // would exceed 3 MB account quota
    expect(over.status).toBe(507);
    expect(((await over.json()) as any).error).toBe("quota_exceeded");
    const u1 = await api(h, a.token, "GET", "/v1/usage");
    expect(u1.body.attachmentBytes).toBe(2_001_000);
    await h.fetch(`/v1/attachments/${id1}`, { method: "DELETE", headers: { authorization: `Bearer ${a.token}` } });
    expect((await api(h, a.token, "GET", "/v1/usage")).body).toMatchObject({ attachmentBytes: 2_000_000, attachmentCount: 2 });
  });
});

describe("Google login and linking", () => {
  async function nonce() {
    return ((await (await h.fetch("/v1/auth/google/nonce", { method: "POST" })).json()) as any).nonce as string;
  }
  async function googleLogin(sub: string, extra: Record<string, unknown> = {}) {
    const n = await nonce();
    const idToken = await g.sign(googleClaims(sub, n, extra));
    const r = await h.fetch("/v1/auth/google", { method: "POST", body: JSON.stringify({ idToken, nonce: n, device: device() }), ip: randomIp() });
    return { status: r.status, body: (await r.json()) as any, idToken, nonce: n };
  }

  it("asks before creating an account, then logs in to the same account", async () => {
    const first = await googleLogin("google-sub-1");
    expect(first.body.status).toBe("signup_required");
    expect(first.body.token).toBeUndefined();
    const created = await (await h.fetch("/v1/auth/google/signup", { method: "POST", body: JSON.stringify({ ticket: first.body.ticket, device: device() }), ip: randomIp() })).json() as any;
    expect(created.token).toBeTruthy();
    const again = await googleLogin("google-sub-1");
    expect(again.body.accountId).toBe(created.accountId);
    // Replaying the same ticket does not create a duplicate account.
    const replay = await h.fetch("/v1/auth/google/signup", { method: "POST", body: JSON.stringify({ ticket: first.body.ticket, device: device() }), ip: randomIp() });
    expect(replay.status).toBe(409);
  });

  it("rejects bad tokens: wrong audience, expired, bad signature, reused nonce", async () => {
    expect((await googleLogin("s", { aud: "someone-else" })).status).toBe(401);
    expect((await googleLogin("s", { exp: Math.floor(Date.now() / 1000) - 10 })).status).toBe(401);
    expect((await googleLogin("s", { iss: "https://evil.example" })).status).toBe(401);
    const n = await nonce();
    const token = await g.sign(googleClaims("s", n));
    const forged = token.slice(0, -4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");
    expect((await h.fetch("/v1/auth/google", { method: "POST", body: JSON.stringify({ idToken: forged, nonce: n, device: device() }) })).status).toBe(401);
    const ok = await h.fetch("/v1/auth/google", { method: "POST", body: JSON.stringify({ idToken: token, nonce: n, device: device() }) });
    expect(ok.status).toBe(200);
    const replay = await h.fetch("/v1/auth/google", { method: "POST", body: JSON.stringify({ idToken: token, nonce: n, device: device() }) });
    expect(replay.status).toBe(400);
    const otherNonce = await nonce();
    expect((await h.fetch("/v1/auth/google", { method: "POST", body: JSON.stringify({ idToken: await g.sign(googleClaims("s", n)), nonce: otherNonce, device: device() }) })).status).toBe(401);
  });

  it("links Google to a username account: both methods reach the same account", async () => {
    const a = await signup(h, "vincula.google");
    const n = await nonce();
    const link = await api(h, a.token, "POST", "/v1/account/google", { idToken: await g.sign(googleClaims("google-sub-link", n)), nonce: n });
    expect(link.status).toBe(200);
    expect(link.body.googleLinked).toBe(true);
    const viaGoogle = await googleLogin("google-sub-link");
    expect(viaGoogle.body.accountId).toBe(a.body.accountId);
    // The same Google identity cannot be linked to another account.
    const b = await signup(h, "outra.conta");
    const n2 = await nonce();
    const dup = await api(h, b.token, "POST", "/v1/account/google", { idToken: await g.sign(googleClaims("google-sub-link", n2)), nonce: n2 });
    expect(dup.status).toBe(409);
    // Adding a username to a Google-only account.
    const gOnly = await googleLogin("google-only");
    const created = await (await h.fetch("/v1/auth/google/signup", { method: "POST", body: JSON.stringify({ ticket: gOnly.body.ticket, device: device() }), ip: randomIp() })).json() as any;
    const authKey = rand(32);
    const setU = await api(h, created.token, "POST", "/v1/account/username", { username: "agora.tenho", salt: rand(16), params: PARAMS, authKey });
    expect(setU.body.username).toBe("agora.tenho");
    const viaPw = await (await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "agora.tenho", authKey, device: device() }) })).json() as any;
    expect(viaPw.accountId).toBe(created.accountId);
    // Cannot remove the last method.
    const un = await api(h, a.token, "DELETE", "/v1/account/google");
    expect(un.status).toBe(200);
    expect((await api(h, a.token, "DELETE", "/v1/account/username")).body.error).toBe("last_login_method");
  });

  it("requires recent authentication for sensitive operations", async () => {
    const a = await signup(h, "reauth.user");
    const db = await h.db();
    await db.prepare("UPDATE sessions SET auth_at = 0 WHERE account_id = ?").bind(a.body.accountId).run();
    const n = await nonce();
    const link = await api(h, a.token, "POST", "/v1/account/google", { idToken: await g.sign(googleClaims("late", n)), nonce: n });
    expect(link.status).toBe(403);
    expect(link.body.error).toBe("reauth_required");
    expect((await api(h, a.token, "POST", "/v1/account/reauth", { authKey: rand(32) })).status).toBe(401);
    expect((await api(h, a.token, "POST", "/v1/account/reauth", { authKey: a.authKey })).status).toBe(200);
    const n2 = await nonce();
    expect((await api(h, a.token, "POST", "/v1/account/google", { idToken: await g.sign(googleClaims("late", n2)), nonce: n2 })).status).toBe(200);
  });
});

describe("account deletion", () => {
  it("removes records, attachments and sessions", async () => {
    const a = await signup(h, "apagar.tudo");
    const id = uid();
    await api(h, a.token, "POST", "/v1/sync/push", { changes: [{ id, kind: "space", baseRev: 0, deleted: false, payload: "AAAA" }] });
    await h.fetch(`/v1/attachments/${id}`, { method: "PUT", headers: { authorization: `Bearer ${a.token}` }, body: new Uint8Array(10) });
    expect((await api(h, a.token, "DELETE", "/v1/account")).status).toBe(200);
    expect((await api(h, a.token, "GET", "/v1/account")).status).toBe(401);
    const db = await h.db();
    const left = await db.prepare("SELECT (SELECT COUNT(*) FROM records WHERE account_id = ?1) + (SELECT COUNT(*) FROM attachments WHERE account_id = ?1) AS n").bind(a.body.accountId).first<{ n: number }>();
    expect(left!.n).toBe(0);
    const bucket = await h.mf.getR2Bucket("BUCKET");
    expect((await bucket.list({ prefix: `a/${a.body.accountId}/` })).objects).toHaveLength(0);
    const login = await h.fetch("/v1/auth/login", { method: "POST", body: JSON.stringify({ username: "apagar.tudo", authKey: a.authKey, device: device() }) });
    expect(login.status).toBe(401);
  });
});
