#!/usr/bin/env python3
"""Draw Lullo's Home Screen icons and link preview in the "Midnight blue" palette.

Writes icon-180.png, icon-192.png, icon-512.png (full-bleed squares: iOS and Android round the corners themselves)
and og-image.png (1200x630). The moon is the in-app logo's own path; text uses the self-hosted fonts in fonts/.
Nothing is fetched from the network.

Usage:
    python3 tools/make-icons.py            # writes into the repository root
    python3 tools/make-icons.py <dir>      # writes somewhere else, to compare first
"""
import asyncio
import io
import os
import sys
import tempfile
from pathlib import Path

from PIL import Image
from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
OUT = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT

# the palette roles from index.html (dark theme): --bg, --p1, --p2, --line, --ink, --mute, --glow
BG, P1, P2, LINE, INK, MUTE, GLOW = "#0f1724", "#18233a", "#22304d", "#3a4d72", "#eef3fb", "#a9b8d1", "#7cc4ff"
MOON = "M20 19.5A8 8 0 1 1 13 7a6.5 6.5 0 0 0 7 12.5z"  # the logo's moon, in a 30x30 box

FONTS = f"""
@font-face{{font-family:"Young Serif";src:url("{(ROOT / 'fonts/young-serif-latin.woff2').as_uri()}") format("woff2")}}
@font-face{{font-family:"Nunito Sans";font-weight:200 1000;src:url("{(ROOT / 'fonts/nunito-sans-latin.woff2').as_uri()}") format("woff2")}}
"""

ICON = f"""<!doctype html><html><head><style>html,body{{margin:0;background:{BG}}}svg{{display:block}}</style></head><body>
<svg width="512" height="512" viewBox="0 0 30 30"><rect width="30" height="30" fill="{BG}"/>
<g transform="translate(15 15) scale(1.05) translate(-12.6 -15.2)"><path d="{MOON}" fill="{GLOW}"/></g></svg></body></html>"""

OG = f"""<!doctype html><html><head><style>{FONTS}
html,body{{margin:0}}
.c{{width:1200px;height:630px;position:relative;overflow:hidden;box-sizing:border-box;padding:68px 90px;font-family:"Nunito Sans",sans-serif;color:{INK};
 background:radial-gradient(circle at 88% 12%,#1d3156 0,transparent 45%),radial-gradient(circle at 75% 50%,rgba(124,196,255,.13) 0,transparent 34%),{BG}}}
.b{{display:flex;align-items:center;gap:16px;font-family:"Young Serif",serif;font-size:40px}}
h1{{font-family:"Young Serif",serif;font-weight:400;font-size:76px;line-height:1.08;margin:34px 0 26px;letter-spacing:-.5px}}
p{{font-size:29px;line-height:1.4;color:{MUTE};margin:0;width:600px}}
.ch{{display:flex;gap:14px;margin-top:48px}}.ch span{{border:2px solid {LINE};border-radius:999px;padding:10px 20px;font-size:21px;font-weight:700}}
.o{{position:absolute;right:150px;top:165px;width:300px;height:300px;border-radius:50%;background:{P1};display:grid;place-items:center}}
</style></head><body><div class="c">
<div class="b"><svg width="54" height="54" viewBox="0 0 30 30"><circle cx="15" cy="15" r="14" fill="{P2}"/><path d="{MOON}" fill="{GLOW}"/></svg>Lullo</div>
<h1>Little moments.<br>Peaceful nights.</h1>
<p>A private baby monitor for the devices you already own. Video and sound go straight between your devices.</p>
<div class="ch"><span>No account</span><span>Nothing recorded</span><span>Free</span></div>
<div class="o"><svg width="170" height="170" viewBox="0 0 30 30"><path d="{MOON}" fill="{GLOW}"/><circle cx="23.5" cy="7.5" r="1" fill="{GLOW}"/><circle cx="26" cy="11" r=".6" fill="{INK}"/></svg></div>
</div></body></html>"""


async def main():
    OUT.mkdir(parents=True, exist_ok=True)
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None)
        tmp = Path(tempfile.mkdtemp())
        (tmp / "icon.html").write_text(ICON)
        (tmp / "og.html").write_text(OG)
        pg = await b.new_page(viewport={"width": 512, "height": 512})
        await pg.goto((tmp / "icon.html").as_uri())
        big = Image.open(io.BytesIO(await pg.screenshot())).convert("RGB")
        for size in (512, 192, 180):
            (big if size == 512 else big.resize((size, size), Image.LANCZOS)).save(OUT / f"icon-{size}.png", optimize=True)
        pg = await b.new_page(viewport={"width": 1200, "height": 630})
        await pg.goto((tmp / "og.html").as_uri())
        await pg.evaluate("document.fonts.ready")
        await pg.wait_for_timeout(300)
        Image.open(io.BytesIO(await pg.screenshot())).convert("RGB").save(OUT / "og-image.png", optimize=True)
        await b.close()
    print("wrote", ", ".join(f"{OUT / n}" for n in ("icon-180.png", "icon-192.png", "icon-512.png", "og-image.png")))


if __name__ == "__main__":
    asyncio.run(main())
