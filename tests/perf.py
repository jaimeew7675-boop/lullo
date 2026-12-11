#!/usr/bin/env python3
"""Lullo performance benchmark: main-thread CPU, script time, layout and style work, memory and
bitrate on the nursery and phones over a fixed real-time window, with 1 and 3 phones and with
Data saver. Same conditions every run (Chromium, fake camera and mic, local servers), so runs
before and after a change are comparable. Absolute numbers depend on the machine.

    python3 tests/perf.py [--seconds 60] [--label before] [--sound-analysis]
Writes tests/out/perf-<label>.json.
"""
import argparse
import asyncio
import json
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import e2e  # noqa: E402
from endurance import PROBE, COUNTS  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

KEYS = ["TaskDuration", "ScriptDuration", "LayoutCount", "RecalcStyleCount", "LayoutDuration", "RecalcStyleDuration", "JSHeapUsedSize", "Nodes"]


async def snap(cdp):
    return {x["name"]: x["value"] for x in (await cdp.send("Performance.getMetrics"))["metrics"] if x["name"] in KEYS}


def rate(a, b, secs):
    return {"cpu_pct": round((b["TaskDuration"] - a["TaskDuration"]) / secs * 100, 2),
            "script_pct": round((b["ScriptDuration"] - a["ScriptDuration"]) / secs * 100, 2),
            "layouts_per_min": round((b["LayoutCount"] - a["LayoutCount"]) / secs * 60, 1),
            "style_recalcs_per_min": round((b["RecalcStyleCount"] - a["RecalcStyleCount"]) / secs * 60, 1),
            "heap_mb": round(b["JSHeapUsedSize"] / 1e6, 2), "nodes": int(b["Nodes"])}


async def scenario(browser, phones, saver, secs, night, sa=False):
    nctx = await e2e.context(browser)
    await nctx.add_init_script(PROBE)
    n = await nctx.new_page()
    await e2e.start_nursery(n)
    if sa:  # Phase 7 and later: the experimental sound analysis, on
        await n.evaluate("window.__lullo.SND.saCtl('on')")
    pages, ctxs = [], [nctx]
    for i in range(phones):
        c = await e2e.context(browser, 390, 844)
        await c.add_init_script(PROBE)
        p = await c.new_page()
        await e2e.connect_phone(p, n, None if i == 0 else "parent")
        pages.append(p)
        ctxs.append(c)
    if night:
        await n.click("#startN")
    if saver:
        for p in pages:
            await p.click("[data-tab=set]")
            await p.click("#qSw")
    await n.wait_for_timeout(8000)  # settle (bitrate ramp-up, data saver applied)
    ncdp = await nctx.new_cdp_session(n)
    pcdp = await ctxs[1].new_cdp_session(pages[0])
    for c in (ncdp, pcdp):
        await c.send("Performance.enable")
    na, pa = await snap(ncdp), await snap(pcdp)
    await n.wait_for_timeout(secs * 1000)
    nb, pb = await snap(ncdp), await snap(pcdp)
    connected = await n.evaluate("window.__lullo.authed().length")
    kbps = [await p.evaluate("window.__lullo.C.net?Math.round(window.__lullo.C.net.kbps):null") for p in pages]
    sa_state = await n.evaluate("window.__lullo.SND?{on:window.__lullo.SND.SA.on,md:window.__lullo.SND.SAR.md}:null") if sa else None
    res = {"phones": phones, "sound_analysis": sa_state, "phones_connected": connected, "valid": connected == phones and (not sa or bool(sa_state and sa_state["on"])), "data_saver": saver, "night_screen": night, "seconds": secs,
           "nursery": {**rate(na, nb, secs), **await n.evaluate(COUNTS)},
           "phone1": {**rate(pa, pb, secs), **await pages[0].evaluate(COUNTS)},
           "phone_kbps": kbps}
    for c in ctxs:
        await c.close()
    return res


async def main(secs, label, only=None, sa=False):
    async with async_playwright() as pw:
        browser = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        out = []
        for phones, saver, night in [(1, False, False), (1, False, True), (3, False, True), (1, True, True)]:
            if only and phones != only:
                continue
            r = await scenario(browser, phones, saver, secs, night, sa)
            out.append(r)
            print(("" if r["valid"] else f"INVALID (only {r['phones_connected']} of {phones} phones connected) ") +
                  f"{phones} phone(s), data saver {'on' if saver else 'off'}, night screen {'on' if night else 'off'}: "
                  f"nursery CPU {r['nursery']['cpu_pct']}% (script {r['nursery']['script_pct']}%), "
                  f"{r['nursery']['layouts_per_min']} layouts/min | phone CPU {r['phone1']['cpu_pct']}% "
                  f"(script {r['phone1']['script_pct']}%), {r['phone1']['layouts_per_min']} layouts/min, "
                  f"{r['phone1']['style_recalcs_per_min']} style recalcs/min | kbit/s {r['phone_kbps']}" +
                  (f" | sound analysis {r['sound_analysis']}" if sa else ""), flush=True)
        await browser.close()
    e2e.OUT.mkdir(parents=True, exist_ok=True)
    (e2e.OUT / f"perf-{label}.json").write_text(json.dumps(out, indent=1))
    return 0 if all(r["valid"] for r in out) else 1


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--seconds", type=int, default=60)
    ap.add_argument("--label", default="run")
    ap.add_argument("--phones", type=int, help="only the scenarios with this many phones")
    ap.add_argument("--sound-analysis", action="store_true", help="turn on the experimental sound analysis (Phase 7 copies only)")
    a = ap.parse_args()
    sys.exit(asyncio.run(main(a.seconds, a.label, a.phones, a.sound_analysis)))
