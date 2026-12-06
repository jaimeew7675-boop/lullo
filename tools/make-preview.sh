#!/usr/bin/env bash
# Copy the app into a folder named "preview" so it runs as an isolated test version:
# its own pairings, keys and history, and a TEST VERSION label (see docs/DEPLOYMENT_GUIDE.md).
# Usage: bash tools/make-preview.sh <parent folder>     (creates <parent folder>/preview/)
set -euo pipefail
cd "$(dirname "$0")/.."
dest="${1:?usage: make-preview.sh <parent folder>}/preview"
rm -rf "$dest" && mkdir -p "$dest"
cp -R index.html vendor fonts icon-180.png icon-192.png icon-512.png .nojekyll "$dest"/
# Home Screen name, so a test copy can't be mistaken for the live monitor
python3 - "$dest/manifest.webmanifest" <<'PY'
import json, sys
m = json.load(open("manifest.webmanifest"))
m["name"], m["short_name"] = "Lullo TEST VERSION", "Lullo TEST"
open(sys.argv[1], "w").write(json.dumps(m, indent=2) + "\n")
PY
echo "Preview copy written to $dest (version $(grep -m1 -o "^const VER='[^']*'" index.html | cut -d"'" -f2))"
