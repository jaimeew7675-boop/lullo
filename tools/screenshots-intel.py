"""Screenshots of the Phase 7 (Lullo Intelligence) screens for review (docs/PHASE_7_SCREENSHOTS.md).

Like tools/screenshots.py: Chrome's fake camera and microphone, a local PeerJS server, and made-up care entries sent
through the normal protocol. No real nursery, video, sound or care history is shown. Crying is simulated through the
localhost-only test hooks, and the screenshots say so.

Usage (servers as in tests/run.sh, or set LULLO_URL / LULLO_PEER):
  python3 tools/screenshots-intel.py <output folder>
"""
import asyncio
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tests"))
import e2e  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "tests/out/screens-p7")
OUT.mkdir(parents=True, exist_ok=True)
PHONE = (390, 844)
Q = "window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;"


async def shot(page, name, full=False, sel=None):
    await page.wait_for_timeout(500)
    if sel:
        await page.locator(sel).screenshot(path=str(OUT / f"{name}.png"))
    else:
        await page.screenshot(path=str(OUT / f"{name}.png"), full_page=full)
    print("  " + name)


def day_at(i, h, m=0):
    return f"(()=>{{const d=new Date();d.setDate(d.getDate()-{i});d.setHours({h},{m},0,0);return d.getTime()}})()"


async def main():
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        nc = await e2e.context(b, 1180, 820)
        n = await nc.new_page()
        await n.emulate_media(color_scheme="dark")
        await e2e.start_nursery(n)
        pc = await e2e.context(b, *PHONE)
        p = await pc.new_page()
        await p.emulate_media(color_scheme="dark")
        await e2e.connect_phone(p, n, "owner")
        await p.evaluate("document.querySelector('#pname').value='Sam'")
        await p.dispatch_event("#pname", "change")
        await e2e.synced(p)
        await p.click("#nav [data-tab=home]")
        if await p.is_visible("#welX"):
            await p.click("#welX")

        # before there are enough records
        await p.click("#nav [data-tab=care]")
        await e2e.view(p, "ins")
        await shot(p, "p7-insights-learning")

        # two weeks of made-up records
        now = await n.evaluate("Date.now()")
        for r in await p.evaluate(e2e.sleeps(now, 14)):
            await e2e.put(p, r)
        for i in range(1, 15):
            for h in (7, 10, 13, 16, 19):
                t = await p.evaluate(day_at(i, h, 5 * (i % 3)))
                await e2e.put(p, {"id": e2e.rop(16), "k": "breast", "t": t, "e": t + 900e3, "sg": [["L" if h % 2 else "R", t, t + 900e3]]})
            for h in (8, 12, 17):
                await e2e.put(p, {"id": e2e.rop(16), "k": "diaper", "ty": "wet", "t": await p.evaluate(day_at(i, h))})
            if i <= 8:
                await e2e.put(p, {"id": e2e.rop(16), "k": "act", "a": "bath", "t": await p.evaluate(day_at(i, 18))})
                t = await p.evaluate(day_at(i, 11))
                await e2e.put(p, {"id": e2e.rop(16), "k": "act", "a": "tummy", "t": t, "e": t + 600e3})
        t = await p.evaluate("Date.now()-50*60000")
        await e2e.put(p, {"id": e2e.rop(16), "k": "breast", "t": t, "e": t + 900e3, "sg": [["R", t, t + 900e3]]})
        await e2e.put(p, {"id": e2e.rop(16), "k": "diaper", "ty": "wet", "t": await p.evaluate("Date.now()-30*60000")})
        await e2e.synced(p)

        # owner turns sound analysis on (experimental), a soothing sound plays, crying is simulated
        await p.click("#nav [data-tab=set]")
        await p.click("#sidx [data-sg=g-ai]")
        await p.click("#aiSAOn")
        await e2e.wait_for(n, "window.__lullo.SND.SA.on===true", 5000)
        await p.click("#nav [data-tab=soothe]")
        await p.click("[data-item='sound:shush']")
        await p.wait_for_timeout(11500)
        await p.click("#stopB")
        await p.click("#nav [data-tab=home]")
        await n.evaluate(Q + "window.__lullo.setSt('cry')")  # simulated
        await p.wait_for_timeout(1500)
        await shot(p, "p7-home-crying-context")
        await n.evaluate(Q + "window.__lullo.setSt('quiet')")
        await e2e.wait_for(p, "!document.querySelector('#fbC').hidden", 8000)
        await shot(p, "p7-home-crying-ended")
        await p.click("#fbA")
        await p.wait_for_timeout(500)
        await shot(p, "p7-what-happened-dialog")
        await p.keyboard.press("Escape")
        await p.wait_for_timeout(300)
        await p.click("#nav [data-tab=home]")
        await shot(p, "p7-home-full", full=True)

        await p.click("#nav [data-tab=care]")
        await e2e.view(p, "ins")
        await shot(p, "p7-insights-full", full=True)
        await p.evaluate("document.documentElement.dataset.theme='light'")
        await shot(p, "p7-insights-light")
        await p.evaluate("document.documentElement.dataset.theme='night'")
        await shot(p, "p7-insights-night")
        await p.evaluate("document.documentElement.dataset.theme='dark'")
        await e2e.view(p, "rtn")
        await shot(p, "p7-routines-suggested", full=True)
        await p.click("#nav [data-tab=monitor]")
        await shot(p, "p7-monitor-sound-analysis", full=True)
        await p.click("#nav [data-tab=soothe]")
        await shot(p, "p7-soothe-recent", full=True)
        await p.click("#nav [data-tab=set]")
        await p.click("#sidx [data-sg=g-ai]")
        await shot(p, "p7-settings-intelligence", sel="#g-ai")
        await p.click("#nav [data-tab=monitor]")
        await p.click("#standB")
        await shot(p, "p7-nightstand")
        await p.keyboard.press("Escape")
        await shot(n, "p7-nursery-dashboard", full=True)

        # a 320 px phone
        mc = await e2e.context(b, 320, 640)
        m = await mc.new_page()
        await m.emulate_media(color_scheme="dark")
        await e2e.connect_phone(m, n, "parent")
        await e2e.synced(m)
        await m.click("#nav [data-tab=care]")
        await e2e.view(m, "ins")
        await shot(m, "p7-insights-320", full=True)
        await mc.close()
        await pc.close()
        await nc.close()
        await b.close()


asyncio.run(main())
