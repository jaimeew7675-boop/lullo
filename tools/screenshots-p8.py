"""Screenshots of the Phase 8 screens (advanced monitoring and baby profiles) on phone, tablet and desktop sizes.

Uses Chrome's fake camera and microphone and local PeerJS and static servers, like tests/e2e.py and
tools/screenshots.py. No real nursery, video or care history is shown. A crying state and a covered camera are
simulated through the localhost-only test hooks; the file names say so.

Usage (servers as in tests/run.sh, or set LULLO_URL / LULLO_PEER):
  python3 tools/screenshots-p8.py <output folder>
"""
import asyncio
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tests"))
import e2e  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "tests/out/p8-screens")
OUT.mkdir(parents=True, exist_ok=True)
PHONE, LAND, TABLET, DESKTOP = (390, 844), (844, 390), (820, 1180), (1440, 900)
DONE = []


async def shot(page, name, full=False):
    await page.wait_for_timeout(500)
    await page.screenshot(path=str(OUT / f"{name}.png"), full_page=full)
    DONE.append(name)
    print("  " + name)


async def ctx(b, w, h):
    # Screenshots a person looks at: 2× pixels (e2e.context has no scale option, so add it to the call it makes)
    orig = b.new_context

    async def scaled(**kw):
        return await orig(device_scale_factor=2, color_scheme="dark", **kw)  # the Midnight blue (dark) theme
    b.new_context = scaled
    try:
        return await e2e.context(b, w, h)
    finally:
        b.new_context = orig


async def main():
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        # Two nurseries (tablet size), one phone
        nc = await ctx(b, *TABLET)
        n = await nc.new_page()
        await e2e.start_nursery(n)
        pc = await ctx(b, *PHONE)
        p = await pc.new_page()
        await e2e.connect_phone(p, n)
        if not await e2e.wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000):
            sys.exit("the phone did not connect (are the PeerJS and static servers running?)")
        await p.wait_for_timeout(1500)
        await n.evaluate("window.__lullo.N.sens=10;window.__lullo.setSt('quiet')")

        # Live view, then zoomed in
        await p.click("#nav [data-tab=monitor]")
        await p.evaluate("window.scrollTo(0,0)")
        await shot(p, "phone-monitor")
        await p.evaluate("window.__lullo.zSet(2.5,0,0)")
        await shot(p, "phone-zoomed")
        await p.click("#zR")
        # Picture dialog
        await p.click("#picB")
        await p.wait_for_selector("#padj[open]")
        await p.click("#vaLow")
        await shot(p, "phone-picture-dialog")
        await p.click("#vaRst")
        await p.click("#vaOk")
        # Streaming quality chips, then Audio only
        await p.click("#nav [data-tab=set]")
        await p.evaluate("document.querySelector('#qmL').scrollIntoView({block:'center'})")
        await shot(p, "phone-settings-quality")
        await p.click("#qmL [data-qm=audio]")
        await p.wait_for_timeout(1500)
        await p.click("#nav [data-tab=monitor]")
        await p.evaluate("window.scrollTo(0,0)")
        await shot(p, "phone-audio-only")
        await p.click("#nav [data-tab=set]")
        await p.click("#qmL [data-qm=auto]")
        await p.wait_for_timeout(1500)
        # Connection details (measured)
        await p.click("#nav [data-tab=monitor]")
        await p.evaluate("document.querySelector('#diagD').open=true")
        await p.wait_for_timeout(4500)
        await p.evaluate("document.querySelector('#diagD').scrollIntoView({block:'start'})")
        await shot(p, "phone-connection-details")
        # Possible obstruction (simulated: the nursery's preview is replaced by a black picture)
        await n.evaluate("""(()=>{const O=window.__lullo.OB;O.tFlat=1500;O.tDark=1500;O.tClear=1500;
         const c=document.createElement('canvas');c.width=320;c.height=180;const x=c.getContext('2d');window.__blk=setInterval(()=>{x.fillStyle='#030303';x.fillRect(0,0,320,180)},100);
         const st=c.captureStream(10);document.querySelectorAll('.nprev').forEach(v=>{v.__src=v.srcObject;v.srcObject=st;v.play().catch(()=>{})})})()""")
        await e2e.wait_for(p, "/covered/.test(document.querySelector('#healthB').textContent)", 12000)
        await p.evaluate("window.scrollTo(0,0)")
        await shot(p, "phone-obstruction-simulated")
        await shot(n, "nursery-dashboard-obstruction-simulated", full=True)
        await n.evaluate("clearInterval(window.__blk);document.querySelectorAll('.nprev').forEach(v=>{v.srcObject=v.__src;v.play().catch(()=>{})})")
        await e2e.wait_for(p, "!window.__lullo.C.ob", 12000)

        # Baby profiles: an owner adds a second baby; the switcher appears in Care
        await p.evaluate("window.__lullo.C.conn.send({t:'pedit',a:'add',n:'Robin'})")
        await p.wait_for_timeout(1200)
        await p.click("#nav [data-tab=care]")
        await p.evaluate("window.scrollTo(0,0)")
        await shot(p, "phone-care-two-babies")
        await p.click("#nav [data-tab=set]")
        await p.evaluate("document.querySelector('#bpCard')&&document.querySelector('#bpCard').scrollIntoView({block:'start'})")
        await shot(p, "phone-settings-babies")

        # Phone on its side
        await p.set_viewport_size({"width": LAND[0], "height": LAND[1]})
        await p.click("#nav [data-tab=monitor]")
        await p.evaluate("window.scrollTo(0,0)")
        await shot(p, "phone-landscape-monitor")
        await p.set_viewport_size({"width": PHONE[0], "height": PHONE[1]})

        # A second nursery as camera 2
        n2c = await ctx(b, *TABLET)
        n2 = await n2c.new_page()
        await e2e.start_nursery(n2)
        await n2.evaluate("window.__lullo.N.sens=10;window.__lullo.setSt('quiet')")
        await n.evaluate("window.__lullo.N.sens=10;window.__lullo.setSt('quiet')")
        asked, req = await e2e.pair_second(p, n2)
        print("  second camera:", asked, req)
        await p.wait_for_timeout(1500)
        await p.click("#nav [data-tab=monitor]")
        await p.evaluate("document.querySelector('#camC').scrollIntoView({block:'center'})")
        await shot(p, "phone-cameras-card")
        await p.goto("about:blank")

        # All cameras on a phone, a tablet and a computer
        for k, (w, h) in (("phone", PHONE), ("tablet", TABLET), ("desktop", DESKTOP)):
            g = await pc.new_page()
            await g.set_viewport_size({"width": w, "height": h})
            await g.goto(e2e.url("&grid=1"))
            await e2e.wait_for(g, "[...document.querySelectorAll('iframe')].length===2&&[...document.querySelectorAll('iframe')].every(f=>f.contentDocument&&f.contentDocument.querySelector('#pv')&&f.contentDocument.querySelector('#pv').videoWidth>0)", 30000)
            await g.wait_for_timeout(1500)
            await shot(g, f"all-cameras-{k}-grid")
            if k == "phone":
                await g.click("#gTap")
                await n2.evaluate("window.__lullo.setSt('cry')")  # simulated
                await e2e.wait_for(g, "document.querySelector('.gt[data-slot=\"2\"] .gst').dataset.k==='cry'", 6000)
                await shot(g, "all-cameras-phone-crying-simulated")
                await n2.evaluate("window.__lullo.setSt('quiet')")
                await g.wait_for_timeout(1500)
                await g.click("#gridS [data-lay=focus]")
                await shot(g, "all-cameras-phone-focus")
                await g.click("#gridS [data-lay=grid]")
            if k == "tablet":
                await g.click("#gridS [data-lay=split]")
                await shot(g, "all-cameras-tablet-split")
                await g.click("#gNight")
                await shot(g, "all-cameras-tablet-night-view")
                await g.click("#gNight")
            await g.close()
        await shot(n, "nursery-dashboard", full=True)
        for c in (nc, n2c, pc):
            await c.close()
        await b.close()
    print(f"{len(DONE)} screenshots in {OUT}")


asyncio.run(main())
