#!/usr/bin/env python3
"""Cross-browser video stall probe (Phase 8 investigation of the intermittent cross-browser failures).

Pairs a nursery and a phone in two engines (fresh browsers each trial), checks that video plays, then either
watches it untouched ("idle", 6 readings of 4 s), waits up to 90 s for a stall and then checks whether the nursery
page still answers ("hang"), waits up to 120 s for a stall and then whether the video comes back through the phone's
request for a new call, rv ("recover"), or applies one RTCRtpSender parameter change directly on the nursery's video sender
("b", "f", "bf", "bfs1", "none") and watches the result.

Finding (13 December 2026, docs/PHASE_8_TEST_RESULTS.md): Playwright's Linux WebKit sending video to Firefox stops
intermittently with no change made by Lullo; WebKit to Chromium and Firefox to WebKit don't. Playwright's WebKit
is not Safari.

Usage (servers from tests/run.sh; Firefox and WebKit installed):
    python3 tests/stall-probe.py <variants,comma-separated> <repeats> [phone engine] [nursery engine]
    python3 tests/stall-probe.py idle 4 firefox webkit
"""
import asyncio, sys, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
import compat as C
from playwright.async_api import async_playwright

VARIANTS = {
    "b": "e.maxBitrate=250000",
    "f": "e.maxFramerate=15",
    "bf": "e.maxBitrate=250000;e.maxFramerate=15",
    "bfs1": "e.maxBitrate=250000;e.maxFramerate=15;e.scaleResolutionDownBy=1",
    "none": "",
    "idle": "",
    "hang": "",
    "recover": "",
}


NURSE = "webkit"


async def trial(pw, var, phone="firefox"):
    nb = await C.launch(pw, NURSE); pb = await C.launch(pw, phone)
    try:
        nctx, pctx = await C.context(nb, NURSE, 1280, 800), await C.context(pb, phone, 390, 844)
        n, p = await nctx.new_page(), await pctx.new_page()
        await n.goto(f"{C.BASE}?peer={C.PEER}"); await n.click("#goN"); await n.click("#allowCam")
        await C.wait_for(n, "document.querySelector('#linkT').textContent==='Ready to pair'")
        if await n.is_visible("#nSkip"):
            await n.click("#nSkip")
        link = await C.answer(n, "document.querySelector('#qr').dataset.link||''")
        await p.goto(link)
        if not await C.wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000):
            return "nopair"
        await n.click("#pendL [data-acc]")
        if not await C.wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000):
            if var != "recover":
                return "novideo"
            # Phase 9: video that never starts is the same engine stall, earlier. Does the phone's rv bring it?
            back = await C.wait_for(p, "document.querySelector('#pv').videoWidth>0", 60000)
            rv = await p.evaluate("({asked:window.__lullo.C.rvN||0,frozen:window.__lullo.C.frozen,link:document.querySelector('#linkT').textContent})")
            placed = await n.evaluate("window.__lullo.N.rvN||0")
            return (f"novideo for 20 s; " + ("video came within 60 s more" if back else "still no video 60 s later")
                    + f"; rebuilds asked {rv['asked']}, placed {placed}; frozen {rv['frozen']}; phone {rv['link']}")
        ok, d = await C.advancing(p, C.FRAMES, 3000)
        if not ok:
            return "notmoving-before"
        codec = await C.answer(p, """(async()=>{const pc=window.__lullo.C.vcall.peerConnection;let id='',m='';const st=await pc.getStats();st.forEach(s=>{if(s.type==='inbound-rtp'&&(s.kind||s.mediaType)==='video')id=s.codecId});st.forEach(s=>{if(s.id===id)m=s.mimeType+' '+(s.sdpFmtpLine||'')});return m})()""")
        print("   codec", codec, flush=True)
        if var == "hang":
            for _ in range(30):
                ok, d = await C.advancing(p, C.FRAMES, 3000)
                if not ok:
                    break
            if ok:
                return "never stalled in 90 s"
            t0 = time.time()
            try:
                await asyncio.wait_for(n.evaluate("(()=>{const q=window.__lullo.authed()[0];const s=q.call.peerConnection.getSenders().find(x=>x.track&&x.track.kind==='video');return JSON.stringify(s.getParameters().encodings[0])})()"), 20)
                gp = f"getParameters answered in {time.time()-t0:.1f}s"
            except Exception as e:
                gp = f"getParameters BLOCKED >20s"
            out = []
            for _ in range(6):
                t1 = time.time()
                try:
                    v = await asyncio.wait_for(n.evaluate("({st:window.__lullo.N.st,lv:Math.round((window.__lullo.N.lv||0)*100)})"), 10)
                    out.append(f"alive({time.time()-t1:.1f}s)")
                except Exception:
                    out.append("BLOCKED")
                await p.wait_for_timeout(5000)
            ph = await p.evaluate("({lost:window.__lullo.C.lost,frozen:window.__lullo.C.frozen,link:document.querySelector('#linkT').textContent})")
            return f"stalled; {gp}; nursery main thread then: {' '.join(out)}; phone {ph}"
        if var == "recover":
            # since 2026.12.16-1: does the phone's request for a new video call (rv) bring a stalled video back?
            t0 = time.time()
            while time.time() - t0 < 120:
                ok, d = await C.advancing(p, C.FRAMES, 3000)
                if not ok:
                    break
            if ok:
                return "never stalled in 120 s"
            ts = time.time()
            back = False
            while time.time() - ts < 45:
                await p.wait_for_timeout(2000)
                ok, d = await C.advancing(p, C.FRAMES, 2000)
                if ok:
                    back = True
                    break
            rv = await p.evaluate("({asked:window.__lullo.C.rvN||0,frozen:window.__lullo.C.frozen})")
            placed = await n.evaluate("window.__lullo.N.rvN||0")
            return (f"stalled after {ts - t0:.0f}s; " + (f"video back after {time.time() - ts:.0f}s" if back else "video NOT back within 45 s")
                    + f"; rebuilds asked {rv['asked']}, placed {placed}; frozen now {rv['frozen']}")
        if var == "idle":
            res = []
            for _ in range(6):
                try:
                    ok, d = await C.advancing(p, C.FRAMES, 4000)
                except Exception as e:
                    ok, d = False, type(e).__name__
                try:
                    alive = await asyncio.wait_for(n.evaluate("1+1"), 10) == 2
                except Exception:
                    alive = False
                res.append(("moving" if ok else "STOPPED") + ("" if alive else "+NURSERY-HUNG"))
            return " ".join(res)
        t0 = time.time()
        try:
            r = await asyncio.wait_for(n.evaluate("""async v=>{const q=window.__lullo.authed()[0];const s=q.call.peerConnection.getSenders().find(x=>x.track&&x.track.kind==='video');
              const pr=s.getParameters();const e=pr.encodings[0];(new Function('e',v))(e);await s.setParameters(pr);return JSON.stringify(s.getParameters().encodings[0])}""", VARIANTS[var]), 20)
        except Exception as e:
            return f"setParameters hung ({type(e).__name__}) after {time.time()-t0:.1f}s"
        await p.wait_for_timeout(3000)
        res = []
        for _ in range(3):
            try:
                ok, d = await C.advancing(p, C.FRAMES, 3000)
            except Exception as e:
                ok, d = False, type(e).__name__
            try:
                alive = await asyncio.wait_for(n.evaluate("1+1"), 10) == 2
            except Exception:
                alive = False
            res.append(("moving" if ok else "STOPPED") + ("" if alive else "+NURSERY-HUNG") + f"({d})")
        return " ".join(res)
    finally:
        for b in (nb, pb):
            try:
                await asyncio.wait_for(b.close(), 20)
            except Exception:
                pass


async def main():
    vars_ = sys.argv[1].split(",")
    reps = int(sys.argv[2])
    phone = sys.argv[3] if len(sys.argv) > 3 else "firefox"
    global NURSE
    NURSE = sys.argv[4] if len(sys.argv) > 4 else "webkit"
    async with async_playwright() as pw:
        for i in range(reps):
            for v in vars_:
                print(f"{NURSE}->{phone} {v} #{i+1}: {await trial(pw, v, phone)}", flush=True)

asyncio.run(main())
