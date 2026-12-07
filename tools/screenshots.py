"""Screenshots of every Lullo screen for design review (docs/PHASE_5_SCREENSHOTS.md).

Uses Chrome's fake camera and microphone and a local PeerJS server, like tests/e2e.py: no real nursery, video or
care history is shown. Events (crying, a lost connection) are simulated through the localhost-only test hooks and
the screenshots say so.

Usage (servers as in tests/run.sh, or set LULLO_URL / LULLO_PEER):
  python3 tools/screenshots.py <output folder>
"""
import asyncio
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tests"))
import e2e  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "tests/out/screens")
OUT.mkdir(parents=True, exist_ok=True)
PHONE, TABLET, DESKTOP = (390, 844), (820, 1180), (1440, 900)


async def shot(page, name, full=False):
    await page.wait_for_timeout(400)
    await page.screenshot(path=str(OUT / f"{name}.png"), full_page=full)
    print("  " + name)


async def scheme(page, s):
    await page.emulate_media(color_scheme=s)


async def main():
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        # Landing page
        for k, (w, h), s in (("phone", PHONE, "dark"), ("tablet", TABLET, "dark"), ("desktop", DESKTOP, "light")):
            c = await e2e.context(b, w, h)
            p = await c.new_page()
            await scheme(p, s)
            await p.goto(e2e.url())
            await shot(p, f"landing-{k}-{s}", full=True)
            await c.close()

        # Nursery set-up guide and dashboard (tablet, landscape)
        nc = await e2e.context(b, 1180, 820)
        n = await nc.new_page()
        await scheme(n, "dark")
        await n.goto(e2e.url())
        await n.click("#goN")
        await shot(n, "nursery-step1")
        await n.click("#allowCam")
        await n.wait_for_timeout(3500)
        for st in (2, 3, 4):
            await shot(n, f"nursery-step{st}", full=True)
            await n.click("#nNext")
        await shot(n, "nursery-dashboard", full=True)

        # Caregiver phone, dark
        pc = await e2e.context(b, *PHONE)
        p = await pc.new_page()
        await scheme(p, "dark")
        await p.goto(await e2e.invite_link(n))
        await e2e.wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000)
        await shot(p, "phone-waiting-for-approval")
        await shot(n, "nursery-request")
        await n.click("#pendL [data-acc]")
        await e2e.wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
        await p.wait_for_timeout(1500)
        await p.click("#nav [data-tab=home]")
        await shot(p, "phone-home-dark")
        await shot(p, "phone-home-dark-full", full=True)
        await p.click("#welX")
        for k in ("feed", "diaper"):
            await p.evaluate(f"window.__lullo.C.conn.send({{t:'log',k:'{k}',at:Date.now()-{7200e3 if k == 'feed' else 2400e3}}})")
            await p.wait_for_timeout(600)
        await p.evaluate("window.__lullo.C.conn.send({t:'log',k:'sleep',at:Date.now()-5400e3})")
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('fuss')")
        await p.wait_for_timeout(1500)
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
        for sec in ("monitor", "soothe", "care", "set"):
            await p.click(f"#nav [data-tab={sec}]")
            await shot(p, f"phone-{sec}-dark")
        await p.click("#nav [data-tab=care]")
        await shot(p, "phone-care-dark-full", full=True)
        await p.click("#nav [data-tab=set]")
        await shot(p, "phone-settings-dark-full", full=True)
        for th in ("light", "night"):
            await p.evaluate(f"document.documentElement.dataset.theme='{th}'")
            await p.click("#nav [data-tab=home]")
            await shot(p, f"phone-home-{th}")
        await p.evaluate("document.documentElement.dataset.theme='dark'")
        # States (simulated on the local test nursery)
        await p.click("#nav [data-tab=home]")
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")  # simulated
        await p.wait_for_timeout(1500)
        await shot(p, "phone-state-crying")
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
        # Nightstand layouts
        await p.click("#nav [data-tab=monitor]")
        await p.click("#standB")
        for lay in ("status", "meter", "video", "full", "minimal"):
            await p.click("#nsSetB")
            await p.click(f"#nsLay [data-v={lay}]")
            if lay == "status":
                await shot(p, "nightstand-settings")
            await p.click("#nsSetB")
            await shot(p, f"nightstand-{lay}")
        await p.click("#nsSetB")
        await p.click("#nsLay [data-v=status]")
        await p.click("#nsSetB")
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")  # simulated
        await p.wait_for_timeout(1500)
        await shot(p, "nightstand-crying")
        await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
        await p.keyboard.press("Escape")

        # Tablet and desktop caregiver layouts
        for k, (w, h), th in (("tablet", TABLET, "dark"), ("desktop", DESKTOP, "dark"), ("desktop", DESKTOP, "light")):
            c = await e2e.context(b, w, h)
            q = await c.new_page()
            await scheme(q, th)
            await e2e.connect_phone(q, n)
            await q.wait_for_timeout(1500)
            await q.click("#nav [data-tab=home]")
            await shot(q, f"{k}-home-{th}")
            if k == "desktop" and th == "dark":
                await q.click("#nav [data-tab=care]")
                await shot(q, "desktop-care-dark")
                await q.click("#nav [data-tab=soothe]")
                await shot(q, "desktop-soothe-dark")
            await c.close()

        # Nursery with phones, then its night screen; then the phone loses the connection
        await shot(n, "nursery-dashboard-phones", full=True)
        await n.click("#startN")
        await n.wait_for_timeout(800)
        await shot(n, "nursery-night-screen")
        await n.mouse.click(600, 400)
        await shot(n, "nursery-night-controls")
        await nc.close()
        await e2e.wait_for(p, "!document.querySelector('#lostB').hidden", 15000)
        await p.click("#nav [data-tab=home]")
        await shot(p, "phone-state-lost")
        await b.close()


asyncio.run(main())
