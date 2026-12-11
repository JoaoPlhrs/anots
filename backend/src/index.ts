import * as account from "./account";
import * as att from "./attachments";
import * as auth from "./auth";
import * as devices from "./devices";
import type { Env } from "./env";
import { requireSession } from "./session";
import * as sync from "./sync";
import { HttpError, errorResponse, json } from "./util";
import * as vault from "./vault";

export type { Env };

async function route(req: Request, env: Env): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname.replace(/\/+$/, "");
  const m = req.method;

  if (path === "/health" && m === "GET") return json({ ok: true });

  // Public endpoints.
  if (m === "POST") {
    switch (path) {
      case "/v1/auth/prelogin": return auth.prelogin(env, req);
      case "/v1/auth/signup": return auth.signup(env, req);
      case "/v1/auth/login": return auth.login(env, req);
      case "/v1/auth/google/nonce": return auth.googleNonce(env);
      case "/v1/auth/google": return auth.googleLogin(env, req);
      case "/v1/auth/google/signup": return auth.googleSignup(env, req);
    }
  }

  if (!path.startsWith("/v1/")) throw new HttpError(404, "not_found");
  // Everything below requires a valid session bound to a non-revoked device.
  const s = await requireSession(env, req);

  switch (`${m} ${path}`) {
    case "POST /v1/auth/logout": return auth.logout(env, s);
    case "GET /v1/account": return account.getAccount(env, s);
    case "DELETE /v1/account": return account.deleteAccount(env, s);
    case "POST /v1/account/reauth": return account.reauth(env, req, s);
    case "POST /v1/account/username": return account.setUsername(env, req, s);
    case "DELETE /v1/account/username": return account.removeUsername(env, s);
    case "POST /v1/account/password": return account.changePassword(env, req, s);
    case "POST /v1/account/google": return account.linkGoogle(env, req, s);
    case "DELETE /v1/account/google": return account.unlinkGoogle(env, s);
    case "GET /v1/devices": return devices.listDevices(env, s);
    case "GET /v1/vault": return vault.getVault(env, s);
    case "PUT /v1/vault": return vault.putVault(env, req, s);
    case "GET /v1/sync/changes": return sync.changes(env, url, s);
    case "POST /v1/sync/push": return sync.push(env, req, s);
    case "GET /v1/usage": return att.usage(env, s);
  }

  let mm: RegExpExecArray | null;
  if ((mm = /^\/v1\/devices\/([^/]+)$/.exec(path)) && m === "PATCH") return devices.renameDevice(env, req, s, mm[1]!);
  if ((mm = /^\/v1\/devices\/([^/]+)\/revoke$/.exec(path)) && m === "POST") return devices.revokeDevice(env, s, mm[1]!);
  if ((mm = /^\/v1\/attachments\/([^/]+)$/.exec(path))) {
    if (m === "PUT") return att.upload(env, req, s, mm[1]!);
    if (m === "GET") return att.download(env, s, mm[1]!);
    if (m === "DELETE") return att.remove(env, s, mm[1]!);
  }
  throw new HttpError(404, "not_found");
}

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    try {
      return await route(req, env);
    } catch (e) {
      if (e instanceof HttpError) return errorResponse(e);
      // Never log request bodies or tokens; only the error class/message for diagnostics.
      const msg = e instanceof Error ? e.message : String(e);
      if (/limit|quota|exceeded/i.test(msg)) {
        console.warn("service limit reached");
        return errorResponse(new HttpError(503, "service_quota", "Limite diário do serviço gratuito atingido. Tente mais tarde.", 3600));
      }
      console.error("internal error:", e instanceof Error ? e.name : "unknown");
      return errorResponse(new HttpError(500, "internal"));
    }
  },
} satisfies ExportedHandler<Env>;
