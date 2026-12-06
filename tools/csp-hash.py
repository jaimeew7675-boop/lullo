#!/usr/bin/env python3
"""Keep the Content-Security-Policy hashes of index.html's inline script and style up to date.

The CSP allows exactly one inline <script> and one inline <style>, each by its SHA-256 hash.
Any edit to either changes its hash, so run this after every change to index.html:

    python3 tools/csp-hash.py          # rewrite the hashes in index.html
    python3 tools/csp-hash.py --check  # exit 1 if a hash is out of date (used by tests/run.sh)
    python3 tools/csp-hash.py path/to/index.html   # another copy (tools/make-preview.sh uses this)
"""
import base64
import hashlib
import re
import sys
from pathlib import Path

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
PAGE = Path(ARGS[0]) if ARGS else Path(__file__).resolve().parent.parent / "index.html"


def digest(text):
    return "sha256-" + base64.b64encode(hashlib.sha256(text.encode("utf-8")).digest()).decode()


def main():
    src = PAGE.read_text(encoding="utf-8")
    stale = []
    for tag, directive in (("script", "script-src"), ("style", "style-src")):
        blocks = re.findall(rf"<{tag}>(.*?)</{tag}>", src, re.S)
        if len(blocks) != 1:
            sys.exit(f"expected exactly one inline <{tag}>, found {len(blocks)}")
        want = digest(blocks[0])
        current = re.search(rf"{directive} 'self' '(sha256-[A-Za-z0-9+/=]+)'", src)
        if not current:
            sys.exit(f"CSP {directive} with a sha256 hash not found")
        if current.group(1) != want:
            stale.append(directive)
            src = src.replace(current.group(1), want)
        print(f"{directive}: {want}")
    if not stale:
        print("CSP hashes are up to date")
        return
    if "--check" in sys.argv:
        sys.exit("CSP hash out of date for " + ", ".join(stale) + ". Run: python3 tools/csp-hash.py")
    PAGE.write_text(src, encoding="utf-8")
    print("CSP hashes updated:", ", ".join(stale))


if __name__ == "__main__":
    main()
