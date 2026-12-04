#!/usr/bin/env python3
"""Keep the Content-Security-Policy hash of index.html's inline script up to date.

The CSP allows exactly one inline script, by its SHA-256 hash. Any edit to that script
changes the hash, so run this after every change to index.html:

    python3 tools/csp-hash.py          # rewrite the hash in index.html
    python3 tools/csp-hash.py --check  # exit 1 if the hash is out of date (used by tests/run.sh)
"""
import base64
import hashlib
import re
import sys
from pathlib import Path

PAGE = Path(__file__).resolve().parent.parent / "index.html"


def main():
    src = PAGE.read_text(encoding="utf-8")
    inline = re.findall(r"<script>(.*?)</script>", src, re.S)
    if len(inline) != 1:
        sys.exit(f"expected exactly one inline <script>, found {len(inline)}")
    digest = "sha256-" + base64.b64encode(hashlib.sha256(inline[0].encode("utf-8")).digest()).decode()
    current = re.search(r"script-src 'self' '(sha256-[A-Za-z0-9+/=]+)'", src)
    if not current:
        sys.exit("CSP script-src with a sha256 hash not found")
    if current.group(1) == digest:
        print("CSP hash is up to date:", digest)
        return
    if "--check" in sys.argv:
        sys.exit("CSP hash is out of date. Run: python3 tools/csp-hash.py")
    PAGE.write_text(src.replace(current.group(1), digest), encoding="utf-8")
    print("CSP hash updated:", digest)


if __name__ == "__main__":
    main()
