import type { Env } from "./env";
import { num } from "./env";
import type { Session } from "./session";
import { HttpError, UUID_RE, json, now, readJson } from "./util";
import { bool, int } from "./validation";

const KINDS = new Set(["space", "note"]);
// Workers Free allows 50 D1 queries per invocation; each change is one statement, plus ~7 fixed queries.
const MAX_PUSH = 40;
const SYNC_TOUCH_MS = 10 * 60_000;

interface RecordRow {
  id: string; kind: string; key_id: string | null; rev: number; deleted: number;
  payload: string | null; updated_at: number; device_id: string | null;
}

function view(r: RecordRow) {
  return {
    id: r.id, kind: r.kind, keyId: r.key_id ?? undefined, rev: r.rev, deleted: r.deleted === 1,
    payload: r.payload ?? undefined, updatedAt: r.updated_at, deviceId: r.device_id ?? undefined,
  };
}

async function touchSync(env: Env, s: Session): Promise<void> {
  const t = now();
  await env.DB.prepare("UPDATE devices SET last_sync_at = ? WHERE id = ? AND (last_sync_at IS NULL OR last_sync_at < ?)")
    .bind(t, s.deviceId, t - SYNC_TOUCH_MS).run();
}

/** Incremental pull: every record changed after revision `since`, ordered by revision. */
export async function changes(env: Env, url: URL, s: Session): Promise<Response> {
  const since = Number(url.searchParams.get("since") ?? "0");
  const limit = Math.min(Number(url.searchParams.get("limit") ?? "500"), 1000);
  if (!Number.isInteger(since) || since < 0 || !Number.isInteger(limit) || limit < 1) throw new HttpError(400, "invalid_query");
  const { results } = await env.DB.prepare(
    "SELECT id, kind, key_id, rev, deleted, payload, updated_at, device_id FROM records WHERE account_id = ? AND rev > ? ORDER BY rev LIMIT ?",
  ).bind(s.accountId, since, limit).all<RecordRow>();
  await touchSync(env, s);
  const cursor = results.length ? results[results.length - 1]!.rev : since;
  return json({ changes: results.map(view), cursor, hasMore: results.length === limit });
}

interface Change { id: string; kind: string; keyId: string | null; baseRev: number; deleted: boolean; payload: string | null }

function parseChange(v: unknown, maxBytes: number): Change {
  if (!v || typeof v !== "object") throw new HttpError(400, "invalid_change");
  const o = v as Record<string, unknown>;
  if (typeof o.id !== "string" || !UUID_RE.test(o.id)) throw new HttpError(400, "invalid_id");
  if (typeof o.kind !== "string" || !KINDS.has(o.kind)) throw new HttpError(400, "invalid_kind");
  const keyId = o.keyId === undefined || o.keyId === null ? null : String(o.keyId);
  if (keyId !== null && !UUID_RE.test(keyId)) throw new HttpError(400, "invalid_key_id");
  const deleted = bool(o.deleted, "deleted");
  const baseRev = int(o.baseRev, "baseRev", 0, Number.MAX_SAFE_INTEGER);
  let payload: string | null = null;
  if (!deleted) {
    if (typeof o.payload !== "string" || o.payload.length === 0 || !/^[A-Za-z0-9_-]+$/.test(o.payload)) throw new HttpError(400, "invalid_payload");
    if (o.payload.length > maxBytes) throw new HttpError(413, "record_too_large");
    payload = o.payload;
  }
  return { id: o.id, kind: o.kind, keyId, baseRev, deleted, payload };
}

/**
 * Optimistic-concurrency push. A change is accepted only if `baseRev` equals the record's current
 * revision (0 = must not exist). Accepted changes get the next per-account revision; others are
 * answered with status "conflict" and the current server version. Nothing is overwritten silently.
 */
export async function push(env: Env, req: Request, s: Session): Promise<Response> {
  const body = await readJson(req);
  if (!Array.isArray(body.changes) || body.changes.length === 0 || body.changes.length > MAX_PUSH) throw new HttpError(400, "invalid_changes");
  const maxBytes = num(env.MAX_RECORD_BYTES, 262144);
  const list = body.changes.map((c) => parseChange(c, maxBytes));
  if (new Set(list.map((c) => c.id)).size !== list.length) throw new HttpError(400, "duplicate_ids");

  const acct = await env.DB.prepare("SELECT record_count FROM accounts WHERE id = ?").bind(s.accountId).first<{ record_count: number }>();
  const newCount = list.filter((c) => c.baseRev === 0).length;
  if ((acct?.record_count ?? 0) + newCount > num(env.MAX_RECORDS, 50000)) {
    throw new HttpError(507, "quota_exceeded", "Limite de anotações da conta atingido.");
  }

  const t = now();
  const stmts: D1PreparedStatement[] = [];
  for (const c of list) {
    if (c.baseRev === 0) {
      stmts.push(
        env.DB.prepare(
          `INSERT INTO records (account_id, id, kind, key_id, rev, deleted, payload, updated_at, device_id)
           VALUES (?1, ?2, ?3, ?4, (SELECT COALESCE(MAX(rev), 0) + 1 FROM records WHERE account_id = ?1), ?5, ?6, ?7, ?8)
           ON CONFLICT(account_id, id) DO NOTHING RETURNING rev`,
        ).bind(s.accountId, c.id, c.kind, c.keyId, c.deleted ? 1 : 0, c.payload, t, s.deviceId),
      );
    } else {
      stmts.push(
        env.DB.prepare(
          `UPDATE records SET key_id = ?3, rev = (SELECT MAX(rev) + 1 FROM records WHERE account_id = ?1), deleted = ?4, payload = ?5, updated_at = ?6, device_id = ?7
           WHERE account_id = ?1 AND id = ?2 AND rev = ?8 AND kind = ?9 RETURNING rev`,
        ).bind(s.accountId, c.id, c.keyId, c.deleted ? 1 : 0, c.payload, t, s.deviceId, c.baseRev, c.kind),
      );
    }
  }
  const out = await env.DB.batch<{ rev: number }>(stmts);

  const results: Array<{ id: string; status: string; rev?: number; current?: ReturnType<typeof view> }> = [];
  const conflicts: string[] = [];
  let inserted = 0;
  list.forEach((c, i) => {
    const row = out[i]?.results?.[0];
    if (row) {
      results.push({ id: c.id, status: "ok", rev: row.rev });
      if (c.baseRev === 0) inserted++;
    } else {
      conflicts.push(c.id);
      results.push({ id: c.id, status: "conflict" });
    }
  });
  if (inserted > 0) {
    await env.DB.prepare("UPDATE accounts SET record_count = record_count + ? WHERE id = ?").bind(inserted, s.accountId).run();
  }
  if (conflicts.length > 0) {
    // D1 allows at most 100 bound parameters per statement; MAX_PUSH keeps this under the limit.
    const placeholders = conflicts.map(() => "?").join(",");
    const { results: cur } = await env.DB.prepare(
      `SELECT id, kind, key_id, rev, deleted, payload, updated_at, device_id FROM records WHERE account_id = ? AND id IN (${placeholders})`,
    ).bind(s.accountId, ...conflicts).all<RecordRow>();
    const byId = new Map(cur.map((r) => [r.id, r]));
    for (const r of results) {
      if (r.status !== "conflict") continue;
      const row = byId.get(r.id);
      const sent = list.find((c) => c.id === r.id)!;
      if (row && row.kind !== sent.kind) r.status = "rejected";
      else if (row) r.current = view(row);
    }
  }
  await touchSync(env, s);
  return json({ results });
}
