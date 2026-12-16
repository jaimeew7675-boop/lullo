#!/usr/bin/env bash
# Run Lullo's end-to-end tests locally.
# Starts a PeerJS signalling server and a static web server, runs tests/e2e.py, then stops both.
# Usage: bash tests/run.sh [pairing|camera|update ...]
#        bash tests/run.sh compat [webkit:webkit ...]   (cross-browser: needs Firefox and WebKit installed)
#        bash tests/run.sh infra [signal relay outage alerts cameras migrate watch]   (Phase 9 services; needs coturn)
set -euo pipefail
cd "$(dirname "$0")/.."

[ -d node_modules/peer ] || npm install --no-audit --no-fund

# The CSP allows the inline script only by its hash; a stale hash would stop the app from running.
python3 tools/csp-hash.py --check

npx peerjs --port 9000 --host 127.0.0.1 > /tmp/lullo-peer.log 2>&1 &
PEER_PID=$!
python3 -m http.server 8080 --bind 127.0.0.1 > /tmp/lullo-http.log 2>&1 &
HTTP_PID=$!
trap 'kill $PEER_PID $HTTP_PID 2>/dev/null || true' EXIT

for _ in $(seq 1 30); do
  if curl -s -o /dev/null 127.0.0.1:9000 && curl -s -o /dev/null 127.0.0.1:8080; then break; fi
  sleep 0.5
done

if [ "${1:-}" = infra ]; then
  # Phase 9: Lullo's own services, coturn and the built site (starts and stops its own stack; needs coturn)
  shift
  [ -d services/node_modules/ws ] || (cd services && npm ci --no-audit --no-fund)
  (cd services && npm test)
  python3 tests/infra.py "$@"
elif [ "${1:-}" = compat ]; then
  shift
  python3 tests/compat.py "$@"
else
  python3 tests/e2e.py "$@"
fi
