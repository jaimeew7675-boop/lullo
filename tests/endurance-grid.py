#!/usr/bin/env python3
"""Lullo multi-camera endurance test (Phase 8): several nurseries streaming at once into one phone's All cameras page,
for a real, unaccelerated length of time.

Each nursery is paired with the same phone as its own camera (camera slots, own device key), then the phone opens
All cameras (?grid=1), which frames one live tile per camera. Every minute:
- one camera in turn goes Fussing then Crying (through the localhost-only test hook) and back to Quiet: its tile
  must show Crying, the others must not, and the All cameras page must sound its alarm;
- one camera in turn changes streaming quality (Automatic, Low, Standard, High, Audio only, back to Automatic);
- every 6 minutes one tile is reloaded and must reconnect by itself within 60 s;
- every tile's video must still be advancing, except tiles whose nursery is in Audio only, which must receive no video;
  every tile must report a state.
It records the All cameras page's JS heap, DOM nodes and CPU time (same-origin tiles share its renderer), each
nursery's heap and open connections, and console errors.

Usage (servers from tests/run.sh, or set LULLO_URL / LULLO_PEER):
    python3 tests/endurance-grid.py --minutes 30 --cameras 3
Results: tests/out/endurance-grid-<minutes>m-<cameras>cams.json. Exit 1 if a check fails.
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

QM = ["low", "std", "high", "audio", "auto"]
TILE_FRAMES = """(async()=>{const out={};for(const f of document.querySelectorAll('#gridW iframe')){const s=new URL(f.src).searchParams.get('slot')||'1';
 const d=f.contentDocument,v=d&&d.querySelector('#pv');out[s]=v&&v.getVideoPlaybackQuality?v.getVideoPlaybackQuality().totalVideoFrames:-1}return out})()"""
TILE_STATES = "Object.fromEntries([...document.querySelectorAll('.gt')].map(t=>[t.dataset.slot,t.querySelector('.gst').dataset.k]))"


def frame_of(g, slot):
    for f in g.frames:
        if f.parent_frame and (f"slot={slot}" in f.url or (slot == 1 and "slot=" not in f.url)) and "tile=1" in f.url:
            return f
    return None


async def run(minutes, cams):
    out = e2e.OUT
    out.mkdir(parents=True, exist_ok=True)
    errors = []
    async with async_playwright() as pw:
        browser = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        ns, nctxs = [], []
        for i in range(cams):
            c = await e2e.context(browser)
            n = await c.new_page()
            e2e.watch_errors(n, f"nursery{i + 1}", errors)
            await e2e.start_nursery(n)
            await n.evaluate("window.__lullo.N.sens=10;window.__lullo.setSt('quiet')")  # the fake mic's beeps shouldn't read as fussing
            ns.append(n)
            nctxs.append(c)
        pctx = await e2e.context(browser, 390, 844)
        p = await pctx.new_page()
        await e2e.connect_phone(p, ns[0])
        for i in range(1, cams):
            asked, req = await e2e.pair_second(p, ns[i])
            if not (asked and req):
                print(f"pairing camera {i + 1} failed: asked={asked} request={req}")
                await browser.close()
                return 1
        await p.goto("about:blank")
        g = await pctx.new_page()
        e2e.watch_errors(g, "all cameras", errors)
        await g.set_viewport_size({"width": 820, "height": 1180})  # a tablet, where 3–4 tiles are realistic
        await g.goto(e2e.url("&grid=1"))
        ok = await e2e.wait_for(g, f"document.querySelectorAll('#gridW iframe').length==={cams}&&[...document.querySelectorAll('.gst')].every(x=>['quiet','fuss'].includes(x.dataset.k))", 60000)
        if not ok:
            print("All cameras did not connect every camera:", await g.evaluate(TILE_STATES))
            await browser.close()
            return 1
        await g.click("#gTap")  # the tap browsers need before sound
        gcdp = await pctx.new_cdp_session(g)
        await gcdp.send("Performance.enable")
        ncdps = []
        for c, n in zip(nctxs, ns):
            s = await c.new_cdp_session(n)
            await s.send("Performance.enable")
            ncdps.append(s)

        async def metrics(cdp):
            m = {x["name"]: x["value"] for x in (await cdp.send("Performance.getMetrics"))["metrics"]}
            return {"heap_mb": round(m.get("JSHeapUsedSize", 0) / 1e6, 2), "nodes": int(m.get("Nodes", 0)), "task_s": round(m.get("TaskDuration", 0), 2)}

        samples, t0 = [], time.time()
        cry_fail, cross_fail, alarm_fail, live_fail, state_fail, reload_fail, q_fail, audio_fail = [], [], [], [], [], [], [], []
        for minute in range(1, minutes + 1):
            k = (minute - 1) % cams  # the camera that cries this minute
            for n in ns:
                await n.evaluate("window.__lullo.setSt('quiet')")
            await g.wait_for_timeout(1500)
            a0 = await g.evaluate("window.__lullo.GR.alarmAt||0")
            # Clear the detector's counters first, as tests/e2e.py does: after 20 quiet seconds its next decision (once a
            # second) is Quiet, which would undo a forced state within a second (the first 30-minute run missed one cry so).
            await ns[k].evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('fuss')")
            await ns[k].wait_for_timeout(2000)
            await ns[k].evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
            tc = time.time()
            if not await e2e.wait_for(g, f"document.querySelector('.gt[data-slot=\"{k + 1}\"] .gst').dataset.k==='cry'", 6000):
                # record what the tile showed instead, and whether (and when) Crying arrived later
                gst = await g.evaluate(f"(()=>{{const t=document.querySelector('.gt[data-slot=\"{k + 1}\"]');return {{k:t.querySelector('.gst').dataset.k,w:t.querySelector('.gst').textContent,warn:t.querySelector('.gwarn').textContent}}}})()")
                nst = await ns[k].evaluate("({st:window.__lullo.N.st,phones:window.__lullo.authed().length})")
                tf = frame_of(g, k + 1)
                tst = await tf.evaluate("({st:window.__lullo.C.st,hb:window.__lullo.C.hb,lost:window.__lullo.C.lost,auth:!!window.__lullo.C.auth})") if tf else None
                late = await e2e.wait_for(g, f"document.querySelector('.gt[data-slot=\"{k + 1}\"] .gst').dataset.k==='cry'", 20000)
                cry_fail.append({"minute": minute, "camera": k + 1, "tile": gst, "nursery": nst, "tile_phone": tst,
                                 "cry_shown_after_s": round(time.time() - tc, 1) if late else None})
                print("  cry not shown within 6 s:", cry_fail[-1], flush=True)
            st = await g.evaluate(TILE_STATES)
            if any(v == "cry" for s, v in st.items() if s != str(k + 1)):
                cross_fail.append((minute, st))
            if not await e2e.wait_for(g, f"(window.__lullo.GR.alarmAt||0)>{a0}", 4000):
                alarm_fail.append(minute)
            await ns[k].wait_for_timeout(3000)
            await ns[k].evaluate("window.__lullo.setSt('quiet')")
            # streaming quality on one camera, from its tile (the phone's own message, as the Settings chips send it)
            qk = (minute - 1) % cams + 1
            want = QM[(minute - 1) // cams % len(QM)]
            f = frame_of(g, qk)
            if f:
                try:
                    if await f.evaluate("!!window.__lullo.C.qi"):
                        await f.evaluate(f"window.__lullo.C.conn.send({{t:'qm',m:'{want}'}})")
                        if not await e2e.wait_for(ns[qk - 1], f"(window.__lullo.authed()[0]||{{}}).qm==='{want}'", 5000):
                            q_fail.append((minute, qk, want))
                except Exception as e:  # a tile that is reloading
                    q_fail.append((minute, qk, want, str(e)[:60]))
            # every 6 minutes one tile reloads (as after an update) and must reconnect by itself
            if minute % 6 == 0:
                rk = (minute // 6 - 1) % cams + 1
                await g.evaluate(f"document.querySelector('.gt[data-slot=\"{rk}\"] iframe').contentWindow.location.reload()")
                await g.wait_for_timeout(3000)
                if not await e2e.wait_for(g, f"['quiet','fuss'].includes(document.querySelector('.gt[data-slot=\"{rk}\"] .gst').dataset.k)", 60000):
                    reload_fail.append((minute, rk))
            # the rest of the minute in real time
            target = t0 + minute * 60
            while time.time() < target:
                await g.wait_for_timeout(min(5000, max(100, int((target - time.time()) * 1000))))
            # measure
            a = await g.evaluate(TILE_FRAMES)
            await g.wait_for_timeout(3000)
            b = await g.evaluate(TILE_FRAMES)
            live = {s: b.get(s, -1) > a.get(s, -1) >= 0 for s in b}
            states = await g.evaluate(TILE_STATES)
            s = {"minute": minute, "elapsed_s": round(time.time() - t0, 1), "grid": await metrics(gcdp), "states": states, "live": live,
                 "nurseries": []}
            for n, cdp in zip(ns, ncdps):
                m = await metrics(cdp)
                m.update(await n.evaluate("({phones:window.__lullo.authed().length,qm:(window.__lullo.authed()[0]||{}).qm||''})"))
                s["nurseries"].append(m)
            # Several cameras can be in Audio only at once; which ones comes from each nursery's own setting for this phone
            audio = sorted(str(i + 1) for i, m in enumerate(s["nurseries"]) if m["qm"] == "audio")
            s["audio_only"] = audio
            samples.append(s)
            if len(live) != cams or not all(v for sl, v in live.items() if sl not in audio):
                live_fail.append((minute, live, audio))
            if any(live.get(sl) for sl in audio):
                audio_fail.append((minute, live, audio))
            if not all(v in ("quiet", "fuss") for v in states.values()):
                state_fail.append((minute, states))
            print(f"[{s['elapsed_s'] / 60:6.1f} min] grid heap {s['grid']['heap_mb']} MB, nodes {s['grid']['nodes']} | states {states} | "
                  f"live {live} (audio only: {audio}) | nursery heaps {[x['heap_mb'] for x in s['nurseries']]} MB", flush=True)
        elapsed = time.time() - t0
        await browser.close()

    checks = []

    def check(name, okv, detail=""):
        checks.append({"name": name, "ok": bool(okv), "detail": detail})
        e2e.check(name, okv, detail)

    first = samples[min(len(samples) - 1, max(0, minutes // 6))]
    last = samples[-1]
    check("every simulated cry showed on its own tile as Crying within 6 s", not cry_fail, str(cry_fail))
    check("crying never showed on another camera's tile", not cross_fail, str(cross_fail[:3]))
    check("All cameras sounded its alarm for every cry", not alarm_fail, f"missed at minutes {alarm_fail}")
    check("every tile's video kept advancing at every sample (except tiles in Audio only)", not live_fail, str(live_fail[:3]))
    check("no video reached a tile whose nursery was in Audio only", not audio_fail, str(audio_fail[:3]))
    check("every tile reported Quiet or Fussing (connected) at every sample", not state_fail, str(state_fail[:3]))
    check("every reloaded tile reconnected by itself within 60 s", not reload_fail, str(reload_fail))
    check("every streaming-quality change from a tile reached its nursery", not q_fail, str(q_fail[:3]))
    check("no script or console errors", not errors, "; ".join(errors[:3]))
    check("All cameras heap did not keep growing (final ≤ 1.5 × after warm-up)", last["grid"]["heap_mb"] <= 1.5 * first["grid"]["heap_mb"] + 2,
          f"{first['grid']['heap_mb']} → {last['grid']['heap_mb']} MB")
    check("All cameras DOM nodes stayed bounded", last["grid"]["nodes"] <= 1.5 * first["grid"]["nodes"] + 300, f"{first['grid']['nodes']} → {last['grid']['nodes']}")
    for i in range(cams):
        check(f"nursery {i + 1} heap did not keep growing", last["nurseries"][i]["heap_mb"] <= 1.5 * first["nurseries"][i]["heap_mb"] + 2,
              f"{first['nurseries'][i]['heap_mb']} → {last['nurseries'][i]['heap_mb']} MB")
        check(f"nursery {i + 1} kept exactly one phone connected at every sample", all(s["nurseries"][i]["phones"] == 1 for s in samples))
    cpu = (last["grid"]["task_s"] - samples[0]["grid"]["task_s"]) / max(1, last["elapsed_s"] - samples[0]["elapsed_s"]) * 100
    summary = {"minutes_requested": minutes, "elapsed_minutes": round(elapsed / 60, 1), "cameras": cams,
               "grid_main_thread_cpu_percent_of_one_core": round(cpu, 1), "checks": checks, "samples": samples}
    name = out / f"endurance-grid-{minutes}m-{cams}cams.json"
    name.write_text(json.dumps(summary, indent=1))
    print(f"\nElapsed: {summary['elapsed_minutes']} min wall-clock, {cams} cameras. All cameras main-thread CPU ≈ {summary['grid_main_thread_cpu_percent_of_one_core']}% of one core.")
    print(f"Results: {name}")
    return 0 if all(c["ok"] for c in checks) else 1


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--minutes", type=int, default=30)
    ap.add_argument("--cameras", type=int, default=2, choices=[2, 3, 4])
    a = ap.parse_args()
    sys.exit(asyncio.run(run(a.minutes, a.cameras)))
