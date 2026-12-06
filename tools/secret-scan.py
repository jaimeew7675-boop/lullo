#!/usr/bin/env python3
"""Look for credentials and private data in the files git tracks (and, with --history, in every
commit). Lullo should contain none: pairing codes, keys and alert topics are made on the device.

    python3 tools/secret-scan.py            # tracked files
    python3 tools/secret-scan.py --history  # also every past version of every file
Exits 1 if anything is found.
"""
import re
import subprocess
import sys

PATTERNS = {
    "private key": r"-----BEGIN (?:RSA |EC |OPENSSH |DSA |PGP )?PRIVATE KEY",
    "GitHub token": r"\b(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{50,})",
    "AWS access key": r"\bAKIA[0-9A-Z]{16}\b",
    "Slack token": r"\bxox[abprs]-[A-Za-z0-9-]{10,}",
    "Google API key": r"\bAIza[0-9A-Za-z_-]{35}\b",
    "Stripe live key": r"\b[sr]k_live_[0-9A-Za-z]{20,}",
    "OpenAI-style key": r"\bsk-[A-Za-z0-9]{32,}\b",
    "ntfy alert topic": r"\blullo-[a-z0-9]{26}\b",
    "TURN password in a URL": r"turns?:[^\s\"']*:[^\s\"'@]+@",
}
# synthetic values used by the tests on purpose
ALLOW = {"lullo-aaaaaaaaaaaaaaaaaaaaaaaaaa", "lullo-testtopictesttopictestto"}
SKIP = ("node_modules/", "docs/sbom.cdx.json", "package-lock.json", "fonts/", ".png")


def scan(name, text, hits):
    for what, pat in PATTERNS.items():
        for m in re.finditer(pat, text):
            if m.group(0) in ALLOW:
                continue
            hits.append(f"{name}: {what}: {m.group(0)[:12]}…")


def main():
    hits = []
    files = subprocess.run(["git", "ls-files"], capture_output=True, text=True, check=True).stdout.split("\n")
    for f in filter(None, files):
        if f.startswith(SKIP) or f.endswith(SKIP):
            continue
        try:
            scan(f, open(f, encoding="utf-8", errors="ignore").read(), hits)
        except (FileNotFoundError, IsADirectoryError):
            pass
    if "--history" in sys.argv:
        log = subprocess.run(["git", "log", "--all", "-p", "--no-color", "--", ".", ":!package-lock.json", ":!docs/sbom.cdx.json"],
                             capture_output=True, text=True, errors="ignore").stdout
        scan("history", log, hits)
    hits = sorted(set(hits))
    if hits:
        sys.exit("Possible secrets found:\n" + "\n".join(hits))
    print("no secrets found" + (" (tracked files and history)" if "--history" in sys.argv else " (tracked files)"))


if __name__ == "__main__":
    main()
