#!/usr/bin/env python3
"""Serve a built site (tools/build-site.py) on localhost and apply its _headers file the way Cloudflare Pages does:
every rule whose path pattern matches the request adds its headers ("*" matches anything, including "/").
For local testing only (the tests use it to run the app under the same HTTP headers as staging/production).

    python3 tools/serve-site.py DIR [--port 8090] [--host 127.0.0.1]
"""
import argparse
import functools
import http.server
import re
import socketserver
from pathlib import Path


def load_rules(d):
    rules, cur = [], None
    p = Path(d) / "_headers"
    if not p.exists():
        return rules
    for line in p.read_text().splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if not line.startswith((" ", "\t")):
            cur = (re.compile("^" + re.escape(line.strip()).replace(r"\*", ".*") + "$"), [])
            rules.append(cur)
        elif cur is not None and ":" in line:
            k, v = line.strip().split(":", 1)
            cur[1].append((k.strip(), v.strip()))
    return rules


class Handler(http.server.SimpleHTTPRequestHandler):
    rules = []
    extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map, ".webmanifest": "application/manifest+json",
                      ".js": "text/javascript", ".json": "application/json", ".woff2": "font/woff2"}

    def end_headers(self):
        path = self.path.split("?", 1)[0]
        for rx, hs in self.rules:
            if rx.match(path):
                for k, v in hs:
                    self.send_header(k, v)
        super().end_headers()

    def log_message(self, *a):
        pass


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("--port", type=int, default=8090)
    ap.add_argument("--host", default="127.0.0.1")
    a = ap.parse_args()
    Handler.rules = load_rules(a.dir)
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer((a.host, a.port), functools.partial(Handler, directory=a.dir)) as s:
        print(f"serving {a.dir} on http://{a.host}:{a.port}/ with {len(Handler.rules)} header rules", flush=True)
        s.serve_forever()


if __name__ == "__main__":
    main()
