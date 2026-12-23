#!/usr/bin/env python3
"""Build a deployable copy of Lullo for one environment (Phase 9, docs/INFRASTRUCTURE_DEPLOYMENT.md).

    python3 tools/build-site.py OUT_DIR --env staging --api https://svc.example.org [--signal wss://svc.example.org/signal/]
                                [--ice] [--push] [--ntfy] [--preview] [--hsts-preload] [--extra-connect ORIGIN ...]

What it does, without touching the repository's own files:
- copies the served files (index.html, sw.js, vendor/, fonts/, icons, manifest, og-image) into OUT_DIR;
- writes OUT_DIR/lullo-config.json naming this environment's services (the app reads it at start);
- narrows the page's Content-Security-Policy to this environment: connect-src lists only the page itself and the
  services named here (the public PeerJS cloud only if no --signal is given; ntfy.sh never: ntfy.sh refuses
  browser publishing, alerts go through the service); worker-src 'self' only with --push (the notification
  service worker), else 'none';
- writes OUT_DIR/_headers (Cloudflare Pages format) and OUT_DIR/headers.caddy (Caddy) with the same policy as real
  HTTP headers, plus HSTS, frame-ancestors 'self' (the All cameras tiles are same-origin frames), Permissions-Policy,
  nosniff, Referrer-Policy, COOP and CORP;
- with --preview, builds the test version (PREVIEW=true: own storage and key database, TEST VERSION label).
The inline script and style are not changed, so their CSP hashes stay valid (checked at the end).
"""
import argparse
import base64
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
FILES = ["index.html", "sw.js", "manifest.webmanifest", "icon-180.png", "icon-192.png", "icon-512.png", "og-image.png"]
DIRS = ["vendor", "fonts"]

PERMISSIONS = ("camera=(self), microphone=(self), fullscreen=(self), picture-in-picture=(self), screen-wake-lock=(self), "
               "autoplay=(self), display-capture=(), geolocation=(), payment=(), usb=(), serial=(), hid=(), "
               "midi=(), accelerometer=(), gyroscope=(), magnetometer=(), browsing-topics=()")


def origin_of(u, schemes):
    p = urlparse(u)
    if p.scheme not in schemes or not p.hostname or p.username or p.password or p.query or p.fragment:
        raise SystemExit(f"not a valid {'/'.join(schemes)} URL: {u}")
    return f"{p.scheme}://{p.netloc}"


def sha(text):
    return base64.b64encode(hashlib.sha256(text.encode()).digest()).decode()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("out")
    ap.add_argument("--env", choices=["development", "staging", "production"], required=True)
    ap.add_argument("--api", help="origin of Lullo's services, e.g. https://svc.example.org")
    ap.add_argument("--signal", help="signalling URL, e.g. wss://svc.example.org/signal/ (same service as --api)")
    ap.add_argument("--ice", action="store_true", help="relay credentials from the service")
    ap.add_argument("--push", action="store_true", help="Web Push notifications from the service")
    ap.add_argument("--ntfy", action="store_true", help="ntfy alerts published by the service")
    ap.add_argument("--preview", action="store_true", help="build the test version (own storage, TEST VERSION label)")
    ap.add_argument("--hsts-preload", action="store_true", help="add preload to HSTS (only once the domain is final)")
    ap.add_argument("--extra-connect", nargs="*", default=[], help="more connect-src origins (rarely needed)")
    a = ap.parse_args()

    dev = a.env == "development"
    schemes_https = ["https", "http"] if dev else ["https"]
    schemes_wss = ["wss", "ws"] if dev else ["wss"]
    api = origin_of(a.api, schemes_https) if a.api else None
    sig = None
    if a.signal:
        if not api:
            raise SystemExit("--signal needs --api (signed requests name the service's origin)")
        p = urlparse(a.signal)
        origin_of(a.signal, schemes_wss)
        if not p.path.endswith("/") or p.hostname != urlparse(api).hostname:
            raise SystemExit("--signal must end with / and be on the same host as --api")
        sig = a.signal
    if (a.ice or a.push or a.ntfy) and not api:
        raise SystemExit("--ice, --push and --ntfy need --api")

    out = Path(a.out)
    if out.exists():
        if not (out / "lullo-config.json").exists() and any(out.iterdir()):
            raise SystemExit(f"{out} exists and is not an earlier build; refusing to overwrite")
        shutil.rmtree(out)
    out.mkdir(parents=True)
    for f in FILES:
        shutil.copy2(ROOT / f, out / f)
    for d in DIRS:
        shutil.copytree(ROOT / d, out / d)

    html = (out / "index.html").read_text()
    if a.preview:
        html, n = re.subn(r"const PREVIEW=false/\*PREVIEW-BUILD\*/", "const PREVIEW=true/*PREVIEW-BUILD*/", html)
        if n != 1:
            raise SystemExit("could not switch on PREVIEW")
        html = html.replace('<meta name="apple-mobile-web-app-title" content="Lullo">', '<meta name="apple-mobile-web-app-title" content="Lullo TEST">', 1)
        m = json.loads((out / "manifest.webmanifest").read_text())
        m["name"], m["short_name"] = "Lullo TEST VERSION", "Lullo TEST"
        (out / "manifest.webmanifest").write_text(json.dumps(m, indent=2) + "\n")
    # recompute the script hash (it changes with --preview), check the style hash
    scripts = re.findall(r"<script>(.*?)</script>", html, re.S)
    styles = re.findall(r"<style>(.*?)</style>", html, re.S)
    if len(scripts) != 1 or len(styles) != 1:
        raise SystemExit("expected one inline script and one inline style")
    script_hash, style_hash = sha(scripts[0]), sha(styles[0])

    connect = ["'self'"]
    if api:
        connect.append(api)
    if sig:
        connect.append(origin_of(sig, schemes_wss))
    else:
        connect += ["https://0.peerjs.com", "wss://0.peerjs.com"]
    connect += [origin_of(x, schemes_https + schemes_wss) for x in a.extra_connect]
    worker = "'self'" if a.push else "'none'"
    csp = ("default-src 'self'; "
           f"script-src 'self' 'sha256-{script_hash}'; style-src 'self' 'sha256-{style_hash}'; font-src 'self'; "
           f"frame-src 'self'; worker-src {worker}; manifest-src 'self'; img-src 'self' data: blob:; "
           f"media-src 'self' blob: mediastream:; connect-src {' '.join(connect)}; object-src 'none'; base-uri 'none'; form-action 'self'")
    meta_re = r'<meta http-equiv="Content-Security-Policy" content="[^"]*">'
    if len(re.findall(meta_re, html)) != 1:
        raise SystemExit("expected one CSP meta tag")
    html = re.sub(meta_re, f'<meta http-equiv="Content-Security-Policy" content="{csp}">', html)
    (out / "index.html").write_text(html)

    cfg = {"v": 1, "env": a.env}
    if api:
        cfg["api"] = api
    if sig:
        cfg["signal"] = sig
    for k in ("ice", "push", "ntfy"):
        if getattr(a, k):
            cfg[k] = True
    (out / "lullo-config.json").write_text(json.dumps(cfg, indent=1) + "\n")

    header_csp = csp + "; frame-ancestors 'self'"
    hsts = "max-age=31536000; includeSubDomains" + ("; preload" if a.hsts_preload else "")
    common = [
        ("Content-Security-Policy", header_csp),
        ("Strict-Transport-Security", hsts),
        ("X-Content-Type-Options", "nosniff"),
        ("Referrer-Policy", "no-referrer"),
        ("Permissions-Policy", PERMISSIONS),
        ("Cross-Origin-Opener-Policy", "same-origin"),
        ("Cross-Origin-Resource-Policy", "same-origin"),
        ("X-Frame-Options", "SAMEORIGIN"),
    ]
    if a.preview or a.env != "production":
        common.append(("X-Robots-Tag", "noindex"))
    rules = [("/*", common),
             ("/", [("Cache-Control", "no-cache")]),
             ("/index.html", [("Cache-Control", "no-cache")]),
             ("/sw.js", [("Cache-Control", "no-cache")]),
             ("/lullo-config.json", [("Cache-Control", "no-store")]),
             ("/vendor/*", [("Cache-Control", "public, max-age=86400")]),
             ("/fonts/*", [("Cache-Control", "public, max-age=604800")])]
    lines = []
    for path, hs in rules:
        lines.append(path)
        lines += [f"  {k}: {v}" for k, v in hs]
    (out / "_headers").write_text("\n".join(lines) + "\n")
    caddy = ["# Generated by tools/build-site.py: import inside the site block of your Caddyfile", "header {"]
    caddy += [f'\t{k} "{v}"' for k, v in common] + ["\t-Server", "}",
              "@nocache path / /index.html /sw.js", 'header @nocache Cache-Control "no-cache"',
              "@config path /lullo-config.json", 'header @config Cache-Control "no-store"']
    (out / "headers.caddy").write_text("\n".join(caddy) + "\n")
    for line in (out / "_headers").read_text().splitlines():
        if len(line) > 2000:
            raise SystemExit("a _headers line is over Cloudflare's 2,000-character limit")
    print(json.dumps({"out": str(out), "config": cfg, "csp_connect": connect, "worker_src": worker,
                      "script_hash": script_hash, "preview": a.preview}, indent=1))


if __name__ == "__main__":
    sys.exit(main())
