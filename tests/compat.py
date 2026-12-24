#!/usr/bin/env python3
"""Cross-browser check: a nursery and a phone in different browser engines.

Runs the core monitoring flow with each pair of engines Playwright offers:
Chromium (Chrome, Edge, Android), Firefox and WebKit (the engine behind Safari).
Playwright's WebKit is not Safari on an iPhone or iPad: autoplay rules, screen
lock, background suspension and real cameras still need the manual device tests
(docs/MANUAL_DEVICE_TESTING.md).

Usage (servers as in tests/run.sh: PeerJS on 127.0.0.1:9000, static on 8080):
    python3 tests/compat.py                     # every pair
    python3 tests/compat.py webkit:webkit chromium:firefox
Firefox and WebKit must be installed: python -m playwright install firefox webkit
"""
import asyncio
import os
import re
import sys
from pathlib import Path

from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "tests" / "out"
BASE = os.environ.get("LULLO_URL", "http://127.0.0.1:8080/")
PEER = os.environ.get("LULLO_PEER", "127.0.0.1:9000")
VER = re.search(r"const VER='([^']+)'", (ROOT / "index.html").read_text()).group(1)
PAIRS = [("webkit", "webkit"), ("chromium", "webkit"), ("webkit", "chromium"), ("firefox", "firefox"),
         ("chromium", "firefox"), ("firefox", "chromium"), ("firefox", "webkit"), ("webkit", "firefox")]
NAMES = {"chromium": "Chromium", "firefox": "Firefox", "webkit": "WebKit"}
failures = []


def check(name, ok, detail=""):
    print(("PASS  " if ok else "FAIL  ") + name + (f"  [{detail}]" if detail else ""))
    if not ok:
        failures.append(name)


async def launch(pw, engine):
    if engine == "chromium":
        return await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=[
            "--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream", "--autoplay-policy=no-user-gesture-required"])
    if engine == "firefox":
        return await pw.firefox.launch(firefox_user_prefs={
            "media.navigator.streams.fake": True, "media.navigator.permission.disabled": True,
            "media.autoplay.default": 0, "media.autoplay.blocking_policy": 0,
            # test machine only: it has no mDNS responder, so another engine can't resolve Firefox's private .local
            # names (real home networks can, and STUN adds public candidates); offer the plain local address instead
            "media.peerconnection.ice.obfuscate_host_addresses": False})
    return await pw.webkit.launch()  # WebKit uses its built-in mock camera and microphone


async def context(browser, engine, w, h):
    perms = ["camera", "microphone"] if engine in ("chromium", "webkit") else []
    ctx = await browser.new_context(viewport={"width": w, "height": h}, permissions=perms)

    async def outside(route):  # nothing leaves the machine; ntfy is answered locally
        if route.request.url.startswith("https://ntfy.sh/"):
            await route.fulfill(body="{}", content_type="application/json", headers={"Access-Control-Allow-Origin": "*"})
        else:
            await route.abort()
    await ctx.route("https://**/*", outside)
    return ctx


PAUSED = {"on": False}  # during a reload (Firefox logs the closing sockets of the page being left) or a screenshot


def watch(page, tag, sink):
    page.on("pageerror", lambda e: sink.append(f"{tag}: {e}") if not PAUSED["on"] else None)
    page.on("console", lambda m: sink.append(f"{tag} console: {m.text} @ {(m.location or {}).get('url','')}:"
                                             f"{(m.location or {}).get('lineNumber','')}")
            if m.type == "error" and not PAUSED["on"] else None)


async def wait_for(page, js, ms=15000):
    for _ in range(ms // 250):
        if await answer(page, js):
            return True
        await page.wait_for_timeout(250)
    return False


async def answer(page, js, arg=None, s=20):
    """page.evaluate with a limit. A page that stops answering would otherwise stall the whole job until CI cancels it
    (seen in CI with a Firefox nursery and a WebKit phone); this fails the pair at once and says which page hung.
    The cause, from a stack of the hung process: GStreamer, which plays media in WebKit on Linux, deadlocks in playbin
    (docs/PHASE_10_TEST_RESULTS.md). The pair stays strict."""
    try:
        return await asyncio.wait_for(page.evaluate(js) if arg is None else page.evaluate(js, arg), s)
    except asyncio.TimeoutError:
        who = f"{page.context.browser.browser_type.name} page {page.url.split('?')[0].rsplit('/', 1)[-1] or 'index'}"
        raise RuntimeError(f"{who} did not answer within {s} s: {js[:90]}") from None


FRAMES = """(async()=>{const c=window.__lullo.C.vcall,pc=c&&c.peerConnection;if(!pc)return -1;let n=-1;
(await pc.getStats()).forEach(s=>{if(s.type==='inbound-rtp'&&(s.kind||s.mediaType)==='video')n=s.framesDecoded||0});return n})()"""
BYTES = """(async()=>{const c=window.__lullo.C.vcall,pc=c&&c.peerConnection;if(!pc)return -1;let n=-1;
(await pc.getStats()).forEach(s=>{if(s.type==='inbound-rtp'&&(s.kind||s.mediaType)==='video')n=s.bytesReceived||0});return n})()"""
AUDIO = """(async()=>{const c=window.__lullo.C.vcall,pc=c&&c.peerConnection;if(!pc)return -1;let n=-1;
(await pc.getStats()).forEach(s=>{if(s.type==='inbound-rtp'&&(s.kind||s.mediaType)==='audio')n=s.packetsReceived||0});return n})()"""


async def advancing(page, js, ms=4000):
    a = await answer(page, js)
    await page.wait_for_timeout(ms)
    b = await answer(page, js)
    return a >= 0 and b > a, f"{a} -> {b}"


AXE = ROOT / "node_modules" / "axe-core" / "axe.min.js"


SETTLE = """Promise.race([Promise.all(document.getAnimations().filter(a=>{const t=a.effect&&a.effect.getTiming();return t&&t.iterations!==Infinity})
  .map(a=>a.finished.catch(()=>{}))),new Promise(r=>setTimeout(r,3000))])"""  # contrast is judged on the settled page, not mid-fade


async def axe(page, label):
    """axe-core WCAG 2.1 A/AA in this engine (evaluated by the test driver; the page's CSP is unchanged)."""
    if not await answer(page, "typeof window.axe!=='undefined'"):
        await answer(page, AXE.read_text(), s=60)
    await answer(page, SETTLE, s=60)
    res = await answer(page, """async()=>{const r=await axe.run(document,{runOnly:{type:'tag',values:['wcag2a','wcag2aa','wcag21a','wcag21aa']},
      resultTypes:['violations']});return r.violations.filter(v=>v.impact==='serious'||v.impact==='critical').map(v=>v.id+'×'+v.nodes.length)}""", s=60)
    check(f"{label}: no serious or critical WCAG 2.1 AA problems (axe-core)", not res, ", ".join(res))


async def g_wait(page):
    await page.wait_for_timeout(500)  # the closing sockets' log lines arrive just after the navigation


async def run_pair(pw, ne, pe):
    tag = f"{NAMES[ne]} nursery + {NAMES[pe]} phone"
    print(f"\n== {tag} ==")
    errors = []
    nb = await launch(pw, ne)
    pb = nb if pe == ne else await launch(pw, pe)
    nctx, pctx = await context(nb, ne, 1280, 800), await context(pb, pe, 390, 844)
    n, p = await nctx.new_page(), await pctx.new_page()
    watch(n, "nursery", errors)
    watch(p, "phone", errors)
    try:
        await n.goto(f"{BASE}?peer={PEER}")
        await n.click("#goN")
        await n.click("#allowCam")  # the nursery set-up guide: allow the camera, then skip to the dashboard
        ready = await wait_for(n, "document.querySelector('#linkT').textContent==='Ready to pair'")
        if await n.is_visible("#nSkip"):
            await n.click("#nSkip")
        check(f"{tag}: nursery starts camera and microphone", ready and await answer(n, 
            "(()=>{const s=window.__lullo.N.stream;return !!s&&s.getVideoTracks().length>0&&s.getAudioTracks().length>0})()"),
            await n.text_content("#linkT"))
        check(f"{tag}: device key is non-extractable", await answer(n, 
            "new Promise(r=>{const q=indexedDB.open('lullo');q.onsuccess=()=>{const t=q.result.transaction('keys').objectStore('keys').get('device');"
            "t.onsuccess=()=>{const k=t.result;r(!!k&&k.priv&&k.priv.extractable===false)};t.onerror=()=>r(false)};q.onerror=()=>r(false)})"))
        link = await answer(n, "document.querySelector('#qr').dataset.link||''")
        await p.goto(link)
        asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000)
        check(f"{tag}: nursery asks before the phone can watch", asked, await p.text_content("#pwaitT"))
        if not asked:
            return
        await n.click("#pendL [data-acc]")
        ok = await wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
        check(f"{tag}: phone connects and gets video", ok and await p.text_content("#linkT") == "Connected",
              await p.text_content("#linkT"))
        moving, d = await advancing(p, FRAMES)
        check(f"{tag}: video frames keep arriving", moving, d)
        if ne == pe and AXE.exists():  # once per engine
            await axe(n, f"{NAMES[ne]} nursery screen")
            for tab in ("home", "monitor", "soothe", "care", "set"):
                await p.click(f"[data-tab={tab}]")
                await p.wait_for_timeout(300)
                await axe(p, f"{NAMES[pe]} phone, {tab} tab")
        await p.click("[data-tab=soothe]")  # the phone opens on Home; sounds are in Soothe
        heard, d = await advancing(p, AUDIO, 2000)
        check(f"{tag}: nursery sound arrives", heard, d)
        check(f"{tag}: sound level messages arrive", await wait_for(p, "window.__lullo.C.c>0", 5000))

        # care diary (Phase 6): the nursery keeps it in IndexedDB, the phone keeps a copy in IndexedDB too
        await p.click("[data-tab=care]")
        synced = await wait_for(p, "window.__lullo.PC.ok", 10000)
        await p.click("#cDock [data-q=diaper]")
        await p.click("#cpickL [data-i='0']")
        diaper = await wait_for(n, "[...window.__lullo.CS.recs.values()].some(r=>r.k==='diaper'&&!r.del)", 8000)
        await p.click("#cdL")
        timing = await wait_for(n, "[...window.__lullo.CS.recs.values()].some(r=>r.k==='breast'&&r.e===0)", 8000)
        await p.wait_for_timeout(1200)
        await p.click("#cTim [data-ca=tmr][data-a=stop]")
        fed = await wait_for(n, "[...window.__lullo.CS.recs.values()].some(r=>r.k==='breast'&&r.e>0)", 8000)
        on_phone = await wait_for(p, "[...window.__lullo.PC.recs.values()].filter(r=>!r.del&&(r.k==='diaper'||r.k==='breast'&&r.e>0)).length===2", 8000)
        idb = "st=>new Promise(r=>{const q=indexedDB.open('lullo');q.onsuccess=()=>{try{const t=q.result.transaction(st).objectStore(st).count();t.onsuccess=()=>r(t.result);t.onerror=()=>r(-1)}catch(e){r(-2)}};q.onerror=()=>r(-3)})"
        n_idb = p_idb = 0
        for _ in range(20):
            n_idb, p_idb = await answer(n, idb, "care"), await answer(p, idb, "pcare")
            if n_idb >= 2 and p_idb >= 2:
                break
            await p.wait_for_timeout(250)
        check(f"{tag}: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone",
              synced and diaper and timing and fed and on_phone and n_idb >= 2 and p_idb >= 2,
              f"synced {synced}, diaper {diaper}, timer {timing}, finished {fed}, phone {on_phone}, nursery db {n_idb}, phone db {p_idb}")
        await p.click("[data-tab=soothe]")

        await answer(n, "window.__lullo.SND.saCtl('on')")  # Phase 7: the experimental sound analysis, on in this engine
        await answer(n, "window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
        cried = await wait_for(p, "/Crying/.test(document.querySelector('#pH').textContent)", 5000)
        check(f"{tag}: phone shows Crying", cried, await p.text_content("#pH"))
        await answer(n, "window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
        await wait_for(p, "!/Crying/.test(document.querySelector('#pH').textContent)", 5000)

        # Lullo Intelligence (Phase 7): sound analysis runs in the nursery's engine, the detected episode reaches the phone,
        # and the phone's Insights view draws it
        sa = await wait_for(n, "window.__lullo.SND.SAR.fr.length>0&&window.__lullo.SND.SAR.md!=='paused'&&!!window.__lullo.SND.SAR.l", 8000)
        sa_st = await answer(n, "(()=>{const R=window.__lullo.SND.SAR;return R.l+' '+R.md+' '+R.fr.length})()")
        epi = await wait_for(p, "[...window.__lullo.PC.recs.values()].some(r=>r.k==='epi'&&!r.del)", 8000)
        await p.click("[data-tab=care]")
        await p.click("#ctabs [data-cv=ins]")
        shown = await wait_for(p, "(t=>/Crying and fussing \\(detected\\)/.test(t)&&/\\d+ episodes? in the last 7 days/.test(t)&&/Learning your routine/.test(t))(document.querySelector('#cView').textContent)", 5000)
        check(f"{tag}: insights: sound analysis runs on the nursery, the detected crying reaches the phone and Insights shows it",
              sa and epi and shown, f"analysis {sa} ({sa_st}), episode on phone {epi}, Insights {shown}")
        if ne == pe and AXE.exists():
            await axe(p, f"{NAMES[pe]} phone, Care › Insights")
        await answer(n, "window.__lullo.SND.saCtl('off')")
        await p.click("[data-tab=soothe]")

        await p.click('[data-item="sound:white"]')
        played = await wait_for(p, "/White noise/.test(document.querySelector('#playS').textContent)", 5000)
        check(f"{tag}: phone starts white noise on the nursery", played and await answer(n, "!!window.__lullo.N.play"))
        await p.click("#stopB")
        await wait_for(p, "/Nothing playing/.test(document.querySelector('#playS').textContent)", 5000)

        await p.click("#talkB")  # the first press asks for the microphone
        await p.wait_for_timeout(1500)
        box = await p.locator("#talkB").bounding_box()
        await p.mouse.move(box["x"] + 20, box["y"] + 20)
        await p.mouse.down()
        talking = await wait_for(n, "!document.querySelector('#talkA').muted&&!!document.querySelector('#talkA').srcObject", 8000)
        live = talking and await answer(n, 
            "document.querySelector('#talkA').srcObject.getAudioTracks().some(t=>t.readyState==='live')")
        check(f"{tag}: hold-to-talk plays in the nursery", live)
        await p.mouse.up()
        stopped = await wait_for(n, "document.querySelector('#talkA').muted", 5000)
        check(f"{tag}: talk-back stops on release", stopped)

        await p.click("[data-tab=set]")
        await p.click("#qSw")
        await p.wait_for_timeout(3000)
        moving, d = await advancing(p, FRAMES, 3000)
        check(f"{tag}: video keeps playing with Data saver on", moving, d)
        b0 = await answer(p, BYTES)
        await p.wait_for_timeout(10000)
        kbps = (await answer(p, BYTES) - b0) * 8 / 10000
        enc = await answer(n, """(()=>{const q=window.__lullo.authed()[0];const s=q.call.peerConnection.getSenders().find(x=>x.track&&x.track.kind==='video');
          return s.getParameters().encodings[0]})()""")
        asked = enc.get("maxBitrate") == 250000 and enc.get("maxFramerate") == 15
        if ne == "webkit":
            # Lullo never asks WebKit to scale the resolution (it stalls, F28). Playwright's Linux WebKit doesn't enforce
            # maxBitrate either, so only the request can be checked here; Safari's real rate is manual test 1.10.
            check(f"{tag}: Data saver asks WebKit for 250 kbit/s and 15 fps without scaling the resolution",
                  asked and enc.get("scaleResolutionDownBy", 1) == 1,
                  f"{enc}; measured {kbps:.0f} kbit/s, not enforced by Playwright's WebKit")
        else:
            check(f"{tag}: Data saver keeps video near 250 kbit/s", asked and 0 < kbps <= 330, f"{kbps:.0f} kbit/s over 10 s")
        await p.click("#qSw")

        # Phase 8: streaming quality and Audio only in this pair of engines (Settings › Monitoring)
        if await answer(p, "!!document.querySelector('#qmL [data-qm=std]')"):
            await wait_for(p, "!!window.__lullo.C.qi", 8000)
            vs = """(()=>{const q=window.__lullo.authed()[0];const t=q.call.peerConnection.getTransceivers().find(x=>x.receiver&&x.receiver.track&&x.receiver.track.kind==='video');
              const e=(t.sender.getParameters().encodings||[{}])[0]||{};return{track:!!t.sender.track,b:e.maxBitrate||0,f:e.maxFramerate||0,s:e.scaleResolutionDownBy||1,qm:q.qm||''}})()"""
            await p.click("#qmL [data-qm=std]")
            std = await wait_for(n, f"(s=>s.qm==='std'&&s.b===900000&&s.f===24&&s.s===1&&s.track)({vs})", 6000)
            check(f"{tag}: Standard quality caps the nursery's video at 900 kbit/s and 24 fps", std, str(await answer(n, vs)))
            await p.click("#qmL [data-qm=audio]")
            aud = await wait_for(n, f"(s=>s.qm==='audio'&&!s.track)({vs})", 6000)
            await p.wait_for_timeout(2000)
            sound, d = await advancing(p, AUDIO, 2000)
            panel = await answer(p, "!document.querySelector('#aOnly').hidden")
            check(f"{tag}: Audio only sends no video, keeps the sound and shows Sound only", aud and sound and panel, f"sender {await answer(n, vs)}, audio {d}, panel {panel}")
            await answer(n, "window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
            cried = await wait_for(p, "window.__lullo.C.st==='cry'", 5000)
            await answer(n, "window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
            await p.wait_for_timeout(9000)  # longer than the phone's frozen-video limit
            calm = not await answer(p, "window.__lullo.C.frozen")
            check(f"{tag}: Audio only: crying still reaches the phone and no false Video frozen", cried and calm, f"cry {cried}, frozen {not calm}")
            await p.click("#qmL [data-qm=auto]")
            back = await wait_for(n, f"(s=>s.qm==='auto'&&s.track)({vs})", 6000)
            await p.wait_for_timeout(2500)
            moving, d = await advancing(p, FRAMES, 3000)
            check(f"{tag}: back to Automatic, the camera is re-attached on the verified call and video plays", back and moving, d)

        await p.click("[data-tab=monitor]")
        await answer(p, "document.querySelector('#diagD').open=true")
        await p.wait_for_timeout(2500)
        diag = await p.text_content("#diag")
        check(f"{tag}: Connection details shows the path and frames", bool(re.search(r"Direct|Relayed", diag)) and
              bool(re.search(r"\d+ frames/s", diag)), re.sub(r"\s+", " ", diag)[:160])

        await p.wait_for_timeout(12000)  # the phone's 2 s video check must not cry wolf in this engine
        check(f"{tag}: no false Video frozen or lost-connection warning over 15 s",
              not await answer(p, "window.__lullo.C.frozen") and not await p.is_visible("#lostB"),
              (await p.text_content("#healthB") or "").strip()[:80])
        # video calls rebuilt after a freeze (F34): reported, so a pair that only stays live by rebuilding is visible
        print(f"INFO  {tag}: video rebuilds asked by the phone {await answer(p, 'window.__lullo.C.rvN||0')}, "
              f"placed by the nursery {await answer(n, 'window.__lullo.N.rvN||0')}", flush=True)

        PAUSED["on"] = True
        await p.reload()
        await p.wait_for_load_state("load")
        PAUSED["on"] = False
        if await p.is_visible("#resume"):
            await p.click("#resume")
        back = await wait_for(p, "document.querySelector('#pv').videoWidth>0&&window.__lullo.C.auth", 30000)
        check(f"{tag}: phone reopens and reconnects without pairing again", back, await p.text_content("#linkT"))

        # Phase 8: All cameras in the phone's engine: the camera runs in a same-origin tile and reports to the page
        if await answer(p, "!!document.querySelector('#camAll')"):
            PAUSED["on"] = True  # leaving the page: Firefox logs the closing sockets, as on a reload
            await p.goto("about:blank")
            await g_wait(p)
            PAUSED["on"] = False
            g = await pctx.new_page()
            watch(g, "all cameras", errors)
            await g.goto(f"{BASE}?peer={PEER}&grid=1")
            # the tile shows the nursery's own state. Not "Quiet" alone: WebKit's built-in fake microphone plays tones loud
            # enough for the cry detector to hear crying (measured: a WebKit nursery cycles Crying/Fussing/Quiet, with
            # Crying spells of up to 37 s), so a WebKit nursery is often, rightly, Crying here
            tile = False
            for _ in range(60):
                k = await answer(g, "(t=>t?t.dataset.k:'')(document.querySelector('.gt[data-slot=\"1\"] .gst'))")
                if k in ("quiet", "fuss", "cry") and k == await answer(n, "window.__lullo.N.st"):
                    tile = True
                    break
                await g.wait_for_timeout(500)
            fr = next((f for f in g.frames if "tile=1" in f.url), None)
            # decoded frames from the tile's own WebRTC statistics, as elsewhere here (Firefox reports 0 frames in
            # getVideoPlaybackQuality() for a live stream, so that can't be used)
            # The nursery's state arrives before the first video packet, and WebKit has no frame counter (-1) until then, so wait
            # for the counter; the frames must still advance over 4 s
            for _ in range(40):
                if not fr or await answer(fr, FRAMES) >= 0:
                    break
                await g.wait_for_timeout(250)
            vid, d = await advancing(fr, FRAMES) if fr else (False, "no tile frame")
            word = await answer(g, "(t=>t?t.textContent:'none')(document.querySelector('.gst'))")
            check(f"{tag}: All cameras: the camera connects inside its tile, shows the nursery's state and plays video", tile and vid, f"tile {word}, nursery {await answer(n, 'window.__lullo.N.st')}, frames {d}")
            PAUSED["on"] = True
            await asyncio.wait_for(g.close(), 20)
            await g_wait(p)
            PAUSED["on"] = False
            await p.goto(f"{BASE}?peer={PEER}")
            if await p.is_visible("#resume"):
                await p.click("#resume")
            back = await wait_for(p, "document.querySelector('#pv').videoWidth>0&&window.__lullo.C.auth", 30000)
            check(f"{tag}: the phone page reconnects after All cameras", back, await p.text_content("#linkT"))

        await n.click("#startN")
        await n.wait_for_timeout(800)
        check(f"{tag}: night screen opens and streaming continues", await n.is_visible("#nmon") and
              (await advancing(p, FRAMES, 3000))[0])
        PAUSED["on"] = True  # Playwright's screenshot injects a stylesheet in WebKit; the page's CSP rightly refuses it
        await p.screenshot(path=str(OUT / f"compat-{ne}-{pe}-phone.png"))
        PAUSED["on"] = False

        await n.close()
        lost = await wait_for(p, "document.querySelector('#lostB')&&!document.querySelector('#lostB').hidden", 15000)
        check(f"{tag}: phone raises the lost-connection banner when the nursery closes", lost)
        check(f"{tag}: no script errors", not errors, "; ".join(errors[:3]))
    finally:
        # a hung page can also hang its close; give each close a limit so the other pairs still run
        for c in (nctx, pctx, nb, pb if pb is not nb else None):
            if c is not None:
                try:
                    await asyncio.wait_for(c.close(), 30)
                except Exception as e:
                    print(f"NOTE  closing after {NAMES[ne]} nursery + {NAMES[pe]} phone: {type(e).__name__}")


async def main(pairs):
    OUT.mkdir(parents=True, exist_ok=True)
    async with async_playwright() as pw:
        for ne, pe in pairs:
            try:
                await run_pair(pw, ne, pe)
            except Exception as e:  # a crash in one pair is a failure, not the end of the run
                check(f"{NAMES[ne]} nursery + {NAMES[pe]} phone: ran to the end", False, str(e).splitlines()[0][:200])
    print(f"\n{'All tests passed' if not failures else str(len(failures)) + ' failed: ' + ', '.join(failures)}"
          f"  (index.html version {VER})")
    return 1 if failures else 0


if __name__ == "__main__":
    picked = [tuple(a.split(":")) for a in sys.argv[1:] if ":" in a] or PAIRS
    sys.exit(asyncio.run(main(picked)))
