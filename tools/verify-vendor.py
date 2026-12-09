#!/usr/bin/env python3
"""Check that the vendored libraries are exactly the pinned npm files and that index.html's
integrity hashes match them. Used by CI and the release checklist.

    python3 tools/verify-vendor.py      # exit 1 on any mismatch
"""
import base64
import hashlib
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# vendor file -> (npm package, file inside the package, pinned version)
LIBS = {
    "vendor/peerjs.min.js": ("peerjs", "dist/peerjs.min.js", "1.5.5"),
    "vendor/qrcode.js": ("qrcode-generator", "qrcode.js", "1.5.2"),
}


def sri(data):
    return "sha384-" + base64.b64encode(hashlib.sha384(data).digest()).decode()


def main():
    page = (ROOT / "index.html").read_text(encoding="utf-8")
    bad = []
    for vend, (pkg, inner, pinned) in LIBS.items():
        data = (ROOT / vend).read_bytes()
        meta = ROOT / "node_modules" / pkg / "package.json"
        if meta.exists():
            ver = json.loads(meta.read_text())["version"]
            if ver != pinned:
                bad.append(f"{pkg}: node_modules has {ver}, Lullo vendors {pinned}")
            elif (ROOT / "node_modules" / pkg / inner).read_bytes() != data:
                bad.append(f"{vend} differs from the npm file {pkg}@{pinned}/{inner}")
        else:
            print(f"note: node_modules/{pkg} not installed; skipped the byte-for-byte check (run npm ci)")
        tag = re.search(rf'<script src="{re.escape(vend)}"[^>]*integrity="([^"]+)"', page)
        if not tag:
            bad.append(f"index.html has no integrity attribute for {vend}")
        elif tag.group(1) != sri(data):
            bad.append(f"integrity hash for {vend} is stale: page has {tag.group(1)}, file is {sri(data)}")
        else:
            print(f"ok  {vend}  {pkg}@{pinned}  {tag.group(1)[:24]}…")
    if bad:
        sys.exit("\n".join(bad))
    print("vendored libraries and integrity hashes verified")


if __name__ == "__main__":
    main()
