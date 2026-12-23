#!/usr/bin/env python3
"""Lullo endurance test: a nursery and phones running for a real, unaccelerated length of time.

Every minute it measures, from inside the browsers (Chrome DevTools Performance metrics and counters
injected before the app loads): JS heap, DOM nodes, event listeners, CPU time, open RTCPeerConnections,
open AudioContexts, active intervals and pending timeouts, the app's own history sizes, received
bitrate and round trip, console errors, and whether video is still live.

While it runs it does what a family's night does, on a loop: a sound playing continuously (changing
every 5 minutes), soothing commands (volume, night light) every minute, cry/fuss/quiet episodes every
3 minutes, care-diary entries every 5 minutes, the main phone hidden and shown again every 7 minutes,
and a second phone disconnecting and reconnecting every 10 minutes. Movement detection runs the whole
time on Chrome's moving fake-camera picture.

Usage (servers from tests/run.sh, or set LULLO_URL / LULLO_PEER; LULLO_PEER=config uses the services named in the site's lullo-config.json, for example deploy/compose.dev.yml):
    python3 tests/endurance.py --minutes 30
    python3 tests/endurance.py --minutes 480 --phones 3     # an overnight run
    python3 tests/endurance.py --minutes 60 --sound-analysis  # Phase 7: the experimental sound analysis on
Results: tests/out/endurance-<minutes>m.json and a summary on stdout. Exit 1 if a check fails.
Durations are wall-clock: nothing is sped up.
"""
import argparse
import asyncio
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import e2e  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

SOUNDS = ["white", "rain", "ocean", "shush", "brown", "heart"]

PROBE = r"""(()=>{const W=window;if(W.__end)return;const E=W.__end={pcs:[],acs:[],iv:new Set(),to:new Set()};
 const P=W.RTCPeerConnection;if(P){const R=function(...a){const pc=new P(...a);E.pcs.push(new WeakRef(pc));return pc};R.prototype=P.prototype;Object.setPrototypeOf(R,P);W.RTCPeerConnection=R}
 for(const n of['AudioContext','webkitAudioContext']){const A=W[n];if(!A)continue;const R=function(...a){const c=new A(...a);E.acs.push(new WeakRef(c));return c};R.prototype=A.prototype;Object.setPrototypeOf(R,A);W[n]=R}
 const si=W.setInterval,ci=W.clearInterval,st=W.setTimeout,ct=W.clearTimeout;
 W.setInterval=function(f,ms,...r){const id=si.call(W,f,ms,...r);E.iv.add(id);return id};
 W.clearInterval=function(id){E.iv.delete(id);return ci.call(W,id)};
 W.setTimeout=function(f,ms,...r){let id;const g=typeof f==='function'?function(){E.to.delete(id);return f.apply(this,arguments)}:f;id=st.call(W,g,ms,...r);E.to.add(id);return id};
 W.clearTimeout=function(id){E.to.delete(id);E.iv.delete(id);return ct.call(W,id)};
})()"""

COUNTS = """(()=>{const E=window.__end,live=a=>a.map(r=>r.deref()).filter(Boolean);
 return {pcs:live(E.pcs).filter(p=>p.connectionState!=='closed').length,acs:live(E.acs).filter(c=>c.state!=='closed').length,
  intervals:E.iv.size,timeouts:E.to.size}})()"""


async def page_metrics(cdp, page, extra):
    m = {x["name"]: x["value"] for x in (await cdp.send("Performance.getMetrics"))["metrics"]}
    c = await page.evaluate(COUNTS)
    c.update(heap_mb=round(m.get("JSHeapUsedSize", 0) / 1e6, 2), nodes=int(m.get("Nodes", 0)),
             listeners=int(m.get("JSEventListeners", 0)), task_s=round(m.get("TaskDuration", 0), 2))
    c.update(await page.evaluate(extra))
    return c


async def run(minutes, phones, sa=False):
    out = e2e.OUT
    out.mkdir(parents=True, exist_ok=True)
    errors = []
    async with async_playwright() as pw:
        browser = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        nctx = await e2e.context(browser)
        await nctx.add_init_script(PROBE)
        n = await nctx.new_page()
        e2e.watch_errors(n, "nursery", errors)
        await e2e.start_nursery(n)
        if sa:  # Phase 7 and later: the experimental sound analysis, on for the whole run
            await n.evaluate("window.__lullo.SND.saCtl('on')")
        ph, cdps = [], []
        for i in range(phones):
            pctx = await e2e.context(browser, 390, 844)
            await pctx.add_init_script(PROBE)
            p = await pctx.new_page()
            e2e.watch_errors(p, f"phone{i + 1}", errors)
            await e2e.connect_phone(p, n, None if i == 0 else "parent")
            ph.append(p)
            cdps.append(await pctx.new_cdp_session(p))
        await n.click("#startN")  # night screen on, as in a real night
        ncdp = await nctx.new_cdp_session(n)
        for c in [ncdp, *cdps]:
            await c.send("Performance.enable")
        a = ph[0]
        C = "window.__lullo.C"
        await a.evaluate(f"{C}.conn.send({{t:'timer',v:0}})")  # play until stopped
        sounds = SOUNDS
        await a.evaluate(f"{C}.conn.send({{t:'snd',k:'white'}})")
        lights = ["peach", "candle", "rose", "lilac", "sea"]
        samples, t0, alive_fail, rejoin_fail, cry_fail = [], time.time(), [], [], []
        task0 = None
        for minute in range(1, minutes + 1):
            # one minute of a family's night
            await a.evaluate(f"{C}.conn.send({{t:'vol',v:{30 + (minute % 2) * 10}}})")
            await a.evaluate(f"{C}.conn.send({{t:'light',c:{json.dumps(lights[minute % len(lights)])},b:{20 + minute % 3 * 10}}})")
            if minute % 3 == 0:
                await n.evaluate("window.__lullo.setSt('fuss')")
                await n.wait_for_timeout(3000)
                await n.evaluate("window.__lullo.setSt('cry')")
                # Watch for it as it arrives. The nursery's own detector keeps listening to the (fake) microphone and
                # may put the state back to Quiet within a second, as the released version does too: with a sound
                # playing, the fake microphone's beeps are below the raised lines. A single look 5 s later would miss it.
                t_cry = time.time()
                if not await e2e.wait_for(a, f"{C}.st==='cry'", 5000):
                    cry_fail.append(minute)
                await n.wait_for_timeout(max(0, int(5000 - (time.time() - t_cry) * 1000)))
                await n.evaluate("window.__lullo.setSt('quiet')")
            if minute % 5 == 0:
                # a care entry through the Phase 6 diary messages (the nursery stores it in IndexedDB and sends it to the phones)
                rec = [{"k": "diaper", "ty": "wet"}, {"k": "bottle", "mk": "formula", "ml": 90}, {"k": "note", "n": "endurance"}][minute // 5 % 3]
                await a.evaluate("r=>{const A='ABCDEFGHJKLMNPQRSTUVWXYZ23456789',id=n=>Array.from(crypto.getRandomValues(new Uint8Array(n)),b=>A[b%32]).join('');"
                                 "window.__lullo.C.conn.send({t:'cput',op:id(12),r:Object.assign({id:id(16),t:Date.now()},r)})}", rec)
                await a.evaluate(f"{C}.conn.send({{t:'snd',k:{json.dumps(sounds[minute // 5 % len(sounds)])}}})")
            if minute % 7 == 0:
                await a.evaluate("Object.defineProperty(document,'visibilityState',{configurable:true,get:()=>'hidden'});document.dispatchEvent(new Event('visibilitychange'))")
                await a.wait_for_timeout(20000)
                await a.evaluate("delete document.visibilityState;document.dispatchEvent(new Event('visibilitychange'))")
            if minute % 10 == 0 and len(ph) > 1:
                # a parent reloads the page: it opens on "Watch the nursery" (a tap is needed for sound on iPhone)
                await ph[1].reload()
                await ph[1].click("#resume")
                if not await e2e.wait_for(ph[1], f"{C}.auth&&{C}.vok", 60000):
                    rejoin_fail.append(minute)
            # wait out the rest of the minute in real time
            target = t0 + minute * 60
            while time.time() < target:
                await a.wait_for_timeout(min(5000, max(100, int((target - time.time()) * 1000))))
            # measure
            nx = "(()=>{const N=window.__lullo.N;return {events:N.events.length,moves:N.moves.length,logs:window.__lullo.CS?[...window.__lullo.CS.recs.values()].filter(r=>!r.del).length:(N.log||[]).length,phones:window.__lullo.authed().length,playing:!!N.play}})()"
            px = f"(()=>{{const C={C},n=C.net;return {{auth:C.auth,lost:C.lost,kbps:n?Math.round(n.kbps):null,rtt:n?n.rtt:null,events:C.events.length}}}})()"
            s = {"minute": minute, "elapsed_s": round(time.time() - t0, 1), "nursery": await page_metrics(ncdp, n, nx)}
            for i, p in enumerate(ph):
                s[f"phone{i + 1}"] = await page_metrics(cdps[i], p, px)
            s["video_live"] = await e2e.video_moving(a, 3000)
            task0 = task0 if task0 is not None else s["nursery"]["task_s"]
            samples.append(s)
            if not (s["video_live"] and all(s[f"phone{i + 1}"]["auth"] and not s[f"phone{i + 1}"]["lost"] for i in range(phones))):
                alive_fail.append(minute)
            print(f"[{s['elapsed_s'] / 60:6.1f} min] nursery heap {s['nursery']['heap_mb']} MB, nodes {s['nursery']['nodes']}, "
                  f"pcs {s['nursery']['pcs']}, audio {s['nursery']['acs']}, intervals {s['nursery']['intervals']}, "
                  f"timeouts {s['nursery']['timeouts']}, phones connected {s['nursery']['phones']} | phone heap {s['phone1']['heap_mb']} MB, {s['phone1']['kbps']} kbit/s, "
                  f"video {'live' if s['video_live'] else 'NOT LIVE'}", flush=True)
        elapsed = time.time() - t0
        sa_end = await n.evaluate("window.__lullo.SND?{on:window.__lullo.SND.SA.on,md:window.__lullo.SND.SAR.md,ef:Object.keys(window.__lullo.SND.SA.ef).length,fb:window.__lullo.SND.SA.fb.length,"
                                  "epi:[...window.__lullo.CS.recs.values()].filter(r=>r.k==='epi'&&!r.del).length,sth:[...window.__lullo.CS.recs.values()].filter(r=>r.k==='sth'&&!r.del).length}:null")
        await browser.close()

    # verdicts
    first = samples[min(len(samples) - 1, max(0, minutes // 6))]  # after warm-up (~1/6 of the run)
    last = samples[-1]
    checks = []

    def check(name, ok, detail=""):
        checks.append({"name": name, "ok": bool(ok), "detail": detail})
        e2e.check(name, ok, detail)

    nurs = [s["nursery"] for s in samples]
    check("monitoring stayed live at every sample (phone authenticated, video frames advancing)", not alive_fail,
          f"not live at minutes {alive_fail}" if alive_fail else f"{len(samples)} samples")
    check("every phone stayed connected at every sample, and a reloaded phone rejoined within 60 s",
          not rejoin_fail and all(s[f"phone{i + 1}"]["auth"] for s in samples for i in range(phones)),
          f"rejoin failed at minutes {rejoin_fail}" if rejoin_fail else "")
    check("every simulated cry reached the main phone as Crying", not cry_fail, f"missed at minutes {cry_fail}")
    if sa:
        check("sound analysis stayed on in full mode (not slowed or paused by its cost guard), its learning store stayed bounded",
              sa_end and sa_end["on"] and sa_end["md"] == "full" and sa_end["ef"] <= 60 and sa_end["fb"] <= 60, str(sa_end))
    check("no script or console errors", not errors, "; ".join(errors[:3]))
    check("nursery heap did not keep growing (final ≤ 1.5 × after warm-up)",
          last["nursery"]["heap_mb"] <= 1.5 * first["nursery"]["heap_mb"] + 2, f"{first['nursery']['heap_mb']} → {last['nursery']['heap_mb']} MB")
    for i in range(phones):
        k = f"phone{i + 1}"
        check(f"{k} heap did not keep growing (final ≤ 1.5 × after warm-up)",
              last[k]["heap_mb"] <= 1.5 * first[k]["heap_mb"] + 2, f"{first[k]['heap_mb']} → {last[k]['heap_mb']} MB")
    check("nursery DOM nodes stayed bounded", last["nursery"]["nodes"] <= 1.5 * first["nursery"]["nodes"] + 200,
          f"{first['nursery']['nodes']} → {last['nursery']['nodes']}")
    check("no RTCPeerConnection leak on the nursery (open connections ≤ 3 per phone at every sample)",
          max(x["pcs"] for x in nurs) <= 3 * phones, f"max {max(x['pcs'] for x in nurs)}")
    check("no AudioContext leak (at most 2 open on any device)",
          all(s[k]["acs"] <= 2 for s in samples for k in s if isinstance(s.get(k), dict)),
          f"nursery max {max(x['acs'] for x in nurs)}")
    check("no interval-timer leak on the nursery (count stable after warm-up)",
          max(x["intervals"] for x in nurs[len(nurs) // 6:]) - min(x["intervals"] for x in nurs[len(nurs) // 6:]) <= 2,
          f"{min(x['intervals'] for x in nurs)}–{max(x['intervals'] for x in nurs)}")
    check("pending timeouts stayed bounded (< 300 on every device)",
          all(s[k]["timeouts"] < 300 for s in samples for k in s if isinstance(s.get(k), dict)),
          f"nursery max {max(x['timeouts'] for x in nurs)}")
    cpu = (last["nursery"]["task_s"] - task0) / max(1, last["elapsed_s"] - samples[0]["elapsed_s"]) * 100
    kb = [s["phone1"]["kbps"] for s in samples if s["phone1"]["kbps"] is not None]
    summary = {"minutes_requested": minutes, "sound_analysis": sa_end if sa else None, "elapsed_minutes": round(elapsed / 60, 1), "phones": phones,
               "nursery_cpu_percent_of_one_core": round(cpu, 1),
               "phone1_kbps_first_last": [kb[0], kb[-1]] if kb else None,
               "checks": checks, "samples": samples}
    name = out / f"endurance-{minutes}m{'-sa' if sa else ''}.json"
    name.write_text(json.dumps(summary, indent=1))
    print(f"\nElapsed: {summary['elapsed_minutes']} min wall-clock, {phones} phones. Nursery main-thread CPU ≈ {summary['nursery_cpu_percent_of_one_core']}% of one core.")
    print(f"Results: {name}")
    return 0 if all(c["ok"] for c in checks) else 1


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--minutes", type=int, default=30)
    ap.add_argument("--phones", type=int, default=2)
    ap.add_argument("--sound-analysis", action="store_true", help="turn on the experimental sound analysis (Phase 7 copies only)")
    a = ap.parse_args()
    sys.exit(asyncio.run(run(a.minutes, a.phones, a.sound_analysis)))
