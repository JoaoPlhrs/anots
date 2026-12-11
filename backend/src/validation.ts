import { HttpError } from "./util";

// Must match core/src/main/kotlin/app/anots/core/auth/Credentials.kt
const USERNAME_RE = /^[a-z0-9](?:[a-z0-9]|[._-](?=[a-z0-9])){2,31}$/;

export function normalizeUsername(input: unknown): string {
  if (typeof input !== "string") throw new HttpError(400, "invalid_username");
  return input.trim().normalize("NFKC").toLowerCase();
}

export function validUsername(input: unknown): string {
  const u = normalizeUsername(input);
  if (!USERNAME_RE.test(u)) throw new HttpError(400, "invalid_username");
  return u;
}

export function str(v: unknown, field: string, max: number, min = 1): string {
  if (typeof v !== "string" || v.length < min || v.length > max) throw new HttpError(400, "invalid_" + field);
  return v;
}

export function optStr(v: unknown, field: string, max: number): string | null {
  if (v === undefined || v === null) return null;
  return str(v, field, max, 0);
}

export function int(v: unknown, field: string, min: number, max: number): number {
  if (typeof v !== "number" || !Number.isInteger(v) || v < min || v > max) throw new HttpError(400, "invalid_" + field);
  return v;
}

export function bool(v: unknown, field: string): boolean {
  if (typeof v !== "boolean") throw new HttpError(400, "invalid_" + field);
  return v;
}

export interface Argon2Params {
  memoryKiB: number;
  iterations: number;
  parallelism: number;
}

export function argonParams(v: unknown): Argon2Params {
  if (!v || typeof v !== "object") throw new HttpError(400, "invalid_params");
  const o = v as Record<string, unknown>;
  return {
    memoryKiB: int(o.memoryKiB, "params", 19 * 1024, 256 * 1024),
    iterations: int(o.iterations, "params", 1, 10),
    parallelism: int(o.parallelism, "params", 1, 4),
  };
}

export const DEFAULT_LOGIN_PARAMS: Argon2Params = { memoryKiB: 46 * 1024, iterations: 2, parallelism: 1 };

/** base64url of exactly `bytes` bytes. */
export function b64Field(v: unknown, field: string, bytes: number): string {
  const expected = Math.ceil((bytes * 4) / 3);
  if (typeof v !== "string" || v.length !== expected || !/^[A-Za-z0-9_-]+$/.test(v)) throw new HttpError(400, "invalid_" + field);
  return v;
}

export interface DeviceInput {
  name: string;
  platform: string;
}

export function deviceInput(v: unknown): DeviceInput {
  if (!v || typeof v !== "object") throw new HttpError(400, "invalid_device");
  const o = v as Record<string, unknown>;
  const name = str(o.name, "device", 64).replace(/[\u0000-\u001f]/g, "");
  const platform = str(o.platform, "device", 32);
  if (!/^[a-z0-9_-]+$/.test(platform)) throw new HttpError(400, "invalid_device");
  return { name, platform };
}
