import type { Env } from "./env";
import { num } from "./env";
import type { Session } from "./session";
import { HttpError, UUID_RE, json, now } from "./util";

function key(s: Session, id: string) {
  return `a/${s.accountId}/${id}`;
}

function checkId(id: string) {
  if (!UUID_RE.test(id)) throw new HttpError(404, "not_found");
}

export async function usage(env: Env, s: Session): Promise<Response> {
  const row = await env.DB.prepare("SELECT attachment_bytes, attachment_count, record_count FROM accounts WHERE id = ?")
    .bind(s.accountId).first<{ attachment_bytes: number; attachment_count: number; record_count: number }>();
  return json({
    attachmentBytes: row?.attachment_bytes ?? 0,
    attachmentCount: row?.attachment_count ?? 0,
    quotaBytes: num(env.ACCOUNT_QUOTA_BYTES, 1 << 30),
    maxFileBytes: num(env.MAX_FILE_BYTES, 20 << 20),
    maxAttachments: num(env.MAX_ATTACHMENTS, 5000),
    recordCount: row?.record_count ?? 0,
    maxRecordBytes: num(env.MAX_RECORD_BYTES, 262144),
  });
}

/**
 * Uploads an attachment that the device has already encrypted. Size and quotas are checked
 * before anything is written; when a free-tier limit would be crossed the upload is refused
 * (no paid upgrade is ever triggered) and the device keeps the file locally.
 */
export async function upload(env: Env, req: Request, s: Session, id: string): Promise<Response> {
  checkId(id);
  const size = Number(req.headers.get("content-length") ?? "NaN");
  const maxFile = num(env.MAX_FILE_BYTES, 20 << 20);
  if (!Number.isInteger(size) || size <= 0) throw new HttpError(411, "length_required");
  if (size > maxFile) throw new HttpError(413, "file_too_large", "Arquivo maior que o limite permitido.");
  if (!req.body) throw new HttpError(400, "empty_body");

  const existing = await env.DB.prepare("SELECT size FROM attachments WHERE account_id = ? AND id = ?").bind(s.accountId, id).first<{ size: number }>();
  if (existing) return json({ ok: true }); // blobs are immutable; a retried upload is a no-op

  const acct = await env.DB.prepare("SELECT attachment_bytes, attachment_count FROM accounts WHERE id = ?").bind(s.accountId)
    .first<{ attachment_bytes: number; attachment_count: number }>();
  if ((acct?.attachment_bytes ?? 0) + size > num(env.ACCOUNT_QUOTA_BYTES, 1 << 30)
    || (acct?.attachment_count ?? 0) + 1 > num(env.MAX_ATTACHMENTS, 5000)) {
    throw new HttpError(507, "quota_exceeded", "Cota de anexos da conta atingida.");
  }
  const total = await env.DB.prepare("SELECT COALESCE(SUM(attachment_bytes), 0) AS total FROM accounts").first<{ total: number }>();
  if ((total?.total ?? 0) + size > num(env.GLOBAL_QUOTA_BYTES, 9 * 1024 ** 3)) {
    throw new HttpError(507, "service_quota", "O armazenamento gratuito do serviço está cheio. Os arquivos continuam no seu aparelho.");
  }

  const obj = await env.BUCKET.put(key(s, id), req.body, { httpMetadata: { contentType: "application/octet-stream" } });
  if (!obj || obj.size !== size) {
    await env.BUCKET.delete(key(s, id));
    throw new HttpError(400, "incomplete_upload");
  }
  try {
    await env.DB.batch([
      env.DB.prepare("INSERT INTO attachments (account_id, id, size, created_at) VALUES (?, ?, ?, ?)").bind(s.accountId, id, size, now()),
      env.DB.prepare("UPDATE accounts SET attachment_bytes = attachment_bytes + ?, attachment_count = attachment_count + 1 WHERE id = ?").bind(size, s.accountId),
    ]);
  } catch (e) {
    if (!String(e).includes("UNIQUE")) {
      await env.BUCKET.delete(key(s, id));
      throw e;
    }
  }
  return json({ ok: true }, 201);
}

export async function download(env: Env, s: Session, id: string): Promise<Response> {
  checkId(id);
  const row = await env.DB.prepare("SELECT size FROM attachments WHERE account_id = ? AND id = ?").bind(s.accountId, id).first();
  if (!row) throw new HttpError(404, "not_found");
  const obj = await env.BUCKET.get(key(s, id));
  if (!obj) throw new HttpError(404, "not_found");
  return new Response(obj.body, {
    headers: { "content-type": "application/octet-stream", "content-length": String(obj.size), "cache-control": "no-store" },
  });
}

export async function remove(env: Env, s: Session, id: string): Promise<Response> {
  checkId(id);
  const row = await env.DB.prepare("SELECT size FROM attachments WHERE account_id = ? AND id = ?").bind(s.accountId, id).first<{ size: number }>();
  if (!row) return json({ ok: true });
  await env.BUCKET.delete(key(s, id));
  await env.DB.batch([
    env.DB.prepare("DELETE FROM attachments WHERE account_id = ? AND id = ?").bind(s.accountId, id),
    env.DB.prepare("UPDATE accounts SET attachment_bytes = MAX(0, attachment_bytes - ?), attachment_count = MAX(0, attachment_count - 1) WHERE id = ?").bind(row.size, s.accountId),
  ]);
  return json({ ok: true });
}
