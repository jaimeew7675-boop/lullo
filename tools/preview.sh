#!/usr/bin/env bash
# Run the isolated test version on this computer only (nothing is published).
# Open http://localhost:8080/preview/?peer=localhost:9000 in two browser windows: one Nursery, one Phone.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -d node_modules/peer ] || npm ci --no-audit --no-fund
site="$(mktemp -d)"
bash tools/make-preview.sh "$site"
npx peerjs --port 9000 --host 127.0.0.1 > /dev/null 2>&1 &
PEER_PID=$!
trap 'kill $PEER_PID 2>/dev/null || true; rm -rf "$site"' EXIT
echo "Open http://localhost:8080/preview/?peer=localhost:9000  (Ctrl+C to stop)"
python3 -m http.server 8080 --bind 127.0.0.1 --directory "$site"
