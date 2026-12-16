#!/usr/bin/env python3
"""Check a deployed copy of Lullo the way a browser sees it: security headers, config, version, the services'
health and CORS, and how long the TLS certificates have left. Read-only: a handful of GET/OPTIONS requests, no load.

    python3 tools/check-deploy.py --site https://staging.example.org/ [--api https://api.staging.example.org]
                                  [--expect-version 2026.12.16-5] [--admin-token-file FILE] [--cert-days 21]

Exit code 0 when every check passes, 1 otherwise. GitHub Pages can't send custom headers: against a github.io
site the header checks are reported as INFO (that is the reason for moving hosts), not as failures.
"""
import argparse
import json
import re
import socket
import ssl
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from urllib.parse import urlparse

FAIL = []


def say(ok, name, detail="", info=False):
    tag = "INFO" if info and not ok else ("PASS" if ok else "FAIL")
    print(f"{tag}  {name}" + (f"  [{detail}]" if detail else ""))
    if not ok and not info:
        FAIL.append(name)


def get(url, method="GET", headers=None):
    req = urllib.request.Request(url, method=method, headers={"user-agent": "lullo-check-deploy", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return r.status, {k.lower(): v for k, v in r.headers.items()}, r.read(2_000_000)
    except urllib.error.HTTPError as e:
        return e.code, {k.lower(): v for k, v in e.headers.items()}, e.read(100_000)
    except Exception as e:
        return 0, {}, str(e).encode()


def cert_days(host, port=443):
    ctx = ssl.create_default_context()
    with socket.create_connection((host, port), timeout=10) as s, ctx.wrap_socket(s, server_hostname=host) as t:
        na = t.getpeercert()["notAfter"]
    return (datetime.strptime(na, "%b %d %H:%M:%S %Y %Z").replace(tzinfo=timezone.utc) - datetime.now(timezone.utc)).days


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--site", required=True)
    ap.add_argument("--api")
    ap.add_argument("--expect-version")
    ap.add_argument("--admin-token-file")
    ap.add_argument("--cert-days", type=int, default=21)
    a = ap.parse_args()
    site = a.site if a.site.endswith("/") else a.site + "/"
    u = urlparse(site)
    origin = f"{u.scheme}://{u.netloc}"
    pages = u.netloc.endswith("github.io")
    print(f"== {site}")

    st, h, body = get(site + f"index.html?check={int(time.time())}")
    say(st == 200, "the page loads", str(st))
    html = body.decode("utf-8", "replace")
    ver = re.search(r"const VER='([^']+)'", html)
    if a.expect_version:
        say(bool(ver) and ver.group(1) == a.expect_version, "serves the expected version", ver.group(1) if ver else "none")
    else:
        say(bool(ver), "version", ver.group(1) if ver else "none")
    csp = h.get("content-security-policy", "")
    say("frame-ancestors 'self'" in csp, "CSP header with frame-ancestors 'self' (tiles only from the same page)", info=pages)
    say("script-src 'self' 'sha256-" in csp and "unsafe-inline" not in csp.split("script-src")[1].split(";")[0] if csp else False,
        "CSP header allows scripts only from the page and by hash", info=pages)
    meta = re.search(r'http-equiv="Content-Security-Policy" content="([^"]+)"', html)
    say(bool(meta), "meta CSP present in the page (kept as a second layer)")
    if u.scheme == "https":
        hsts = h.get("strict-transport-security", "")
        m = re.search(r"max-age=(\d+)", hsts)
        say(bool(m) and int(m.group(1)) >= 15552000, "HSTS for at least 180 days", hsts or "missing", info=pages)
    for k, want in [("x-content-type-options", "nosniff"), ("referrer-policy", "no-referrer"), ("cross-origin-opener-policy", "same-origin"),
                    ("cross-origin-resource-policy", "same-origin")]:
        say(h.get(k, "").lower() == want, f"{k}: {want}", h.get(k, "missing"), info=pages)
    pp = h.get("permissions-policy", "")
    say("camera=(self)" in pp and "microphone=(self)" in pp and "geolocation=()" in pp, "Permissions-Policy limits camera and mic to the page", pp[:80] or "missing", info=pages)
    say(h.get("x-frame-options", "").upper() == "SAMEORIGIN", "X-Frame-Options SAMEORIGIN (older browsers)", h.get("x-frame-options", "missing"), info=pages)

    st, h2, b = get(site + "lullo-config.json")
    cfg = None
    if st == 200:
        try:
            cfg = json.loads(b)
        except Exception:
            cfg = None
    say(st in (200, 404) and (st == 404 or (isinstance(cfg, dict) and cfg.get("v") == 1)), "lullo-config.json valid (or absent)", str(st))
    if cfg:
        print(f"      environment {cfg.get('env')!r}, services {cfg.get('api') or 'none'}")
        say("no-store" in h2.get("cache-control", "") or pages, "config is never cached", h2.get("cache-control", "missing"), info=pages)
        if cfg.get("api") and not a.api:
            a.api = cfg["api"]
    if cfg and cfg.get("push"):  # the notification worker only matters where Lullo's alert service is configured
        st, h3, b = get(site + "sw.js")
        say(st == 200 and "javascript" in h3.get("content-type", ""), "sw.js served as JavaScript", f"{st} {h3.get('content-type', '')}")
        say(b"'fetch'" not in b and b"caches." not in b, "sw.js has no fetch handler and no cache (alerts only)")

    if a.api:
        api = a.api.rstrip("/")
        print(f"== {api}")
        st, _, b = get(api + "/healthz")
        say(st == 200, "/healthz", str(st))
        st, _, b = get(api + "/status.json")
        try:
            s = json.loads(b)
        except Exception:
            s = {}
        say(st == 200 and s.get("service") == "lullo", "/status.json", json.dumps(s)[:160])
        for part in ("signalling", "relay", "notifications", "storage"):
            if part in s:
                say(s[part] in ("up", "ok", "off"), f"status: {part}", s[part])
        say(not any(k in json.dumps(s) for k in ("lullo-", "count", "clients")), "status page carries no ids or counts")
        st, hh, _ = get(api + "/v1/push/key", headers={"origin": origin})
        say(hh.get("access-control-allow-origin") == origin, "the site's origin may call the services (CORS)", hh.get("access-control-allow-origin", "none"))
        st, hh, _ = get(api + "/v1/push/key", headers={"origin": "https://evil.example"})
        say(st == 403 and "access-control-allow-origin" not in hh, "another origin is refused", str(st))
        st, _, _ = get(api + "/metrics")
        say(st in (401, 404), "/metrics needs the admin token", str(st))
        if a.admin_token_file:
            tok = open(a.admin_token_file).read().strip()
            st, _, b = get(api + "/metrics", headers={"authorization": "Bearer " + tok})
            say(st == 200, "/metrics with the admin token", str(st))
        st, _, _ = get(api + "/signal/lullo/peers")
        say(st in (401, 404), "the peer list is never served", str(st))
        hosts = {urlparse(site).hostname: urlparse(site).scheme, urlparse(api).hostname: urlparse(api).scheme}
    else:
        hosts = {u.hostname: u.scheme}
    for host, scheme in hosts.items():
        if scheme != "https":
            continue
        try:
            d = cert_days(host)
            say(d >= a.cert_days, f"TLS certificate for {host} has {a.cert_days}+ days left", f"{d} days")
        except Exception as e:
            say(False, f"TLS certificate for {host}", str(e)[:120])
    print(("\nAll checks passed" if not FAIL else f"\n{len(FAIL)} failed: " + "; ".join(FAIL)))
    return 1 if FAIL else 0


if __name__ == "__main__":
    sys.exit(main())
