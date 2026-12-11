export interface Env {
  DB: D1Database;
  BUCKET: R2Bucket;
  PEPPER: string;
  GOOGLE_CLIENT_IDS: string;
  /** Test/dev only: JSON JWKS used instead of fetching Google's keys. Never set in production. */
  GOOGLE_JWKS_OVERRIDE?: string;
  MAX_FILE_BYTES: string;
  ACCOUNT_QUOTA_BYTES: string;
  GLOBAL_QUOTA_BYTES: string;
  MAX_ATTACHMENTS: string;
  MAX_RECORDS: string;
  MAX_RECORD_BYTES: string;
}

export function num(v: string | undefined, fallback: number): number {
  const n = Number(v);
  return Number.isFinite(n) && n > 0 ? n : fallback;
}
