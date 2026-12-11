#!/usr/bin/env bash
# Starts the Worker locally (workerd + local D1 + local R2), applies migrations and runs the
# Kotlin end-to-end tests (two/three simulated phones) against it.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${PORT:-8799}"
STATE="$(mktemp -d)"
export WRANGLER_SEND_METRICS=false
cd "$ROOT/backend"
[ -d node_modules ] || npm ci --legacy-peer-deps
# Throwaway pepper for this local run only.
printf 'PEPPER=%s\nGOOGLE_CLIENT_IDS=local-test\n' "$(head -c 32 /dev/urandom | base64 | tr -d '\n')" > "$STATE/.dev.vars"
npx wrangler d1 migrations apply anots --local --persist-to "$STATE" >/dev/null
setsid npx wrangler dev --local --persist-to "$STATE" --port "$PORT" --env-file "$STATE/.dev.vars" >"$STATE/wrangler.log" 2>&1 &
WPID=$!
trap 'kill -- -$WPID 2>/dev/null || true; [ "${KEEP_LOG:-}" ] && cp "$STATE/wrangler.log" /tmp/claude-0/wrangler.log; rm -rf "$STATE"' EXIT
for _ in $(seq 1 60); do
  curl -sf "http://127.0.0.1:$PORT/health" >/dev/null && break
  sleep 1
done
curl -sf "http://127.0.0.1:$PORT/health" >/dev/null || { cat "$STATE/wrangler.log"; exit 1; }
cd "$ROOT"
ANOTS_BACKEND_URL="http://127.0.0.1:$PORT" ./gradlew :core:test --tests '*BackendIntegrationTest*' --rerun-tasks --console=plain "$@"
