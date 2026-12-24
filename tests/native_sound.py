#!/usr/bin/env python3
"""Does the native cry detector decide like the web nursery's?

Runs the same synthetic clips (tools/sound-corpus.py, not recordings of babies) through the web app's own code in Chromium
and through the native core, and compares them second by second. It says nothing about accuracy on real babies.
Needs a static server for the repository on 127.0.0.1:8080 and native/core/build/probe.cp (./gradlew :core:probeClasspath).
"""
import asyncio, json, os, pathlib, shutil, subprocess, sys, wave
import numpy as np
from playwright.async_api import async_playwright

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "tests" / "out" / "native-sound"


async def main():
    shutil.rmtree(OUT, ignore_errors=True)
    subprocess.run([sys.executable, str(ROOT / "tools/sound-corpus.py"), "dev", str(OUT / "src")], check=True, stdout=subprocess.DEVNULL)
    clips = []
    for f in sorted((OUT / "src").glob("*-[012].wav")):  # three clips of each of the 17 kinds
        with wave.open(str(f)) as w:
            x = np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(float)
            assert w.getframerate() == 24000
        y = np.interp(np.arange(len(x) * 2) / 2, np.arange(len(x)), x)  # 48 kHz, so neither side resamples
        g = OUT / f.name
        with wave.open(str(g), "wb") as w:
            w.setnchannels(1), w.setsampwidth(2), w.setframerate(48000), w.writeframes(np.round(y).astype("<i2").tobytes())
        clips.append(g)
    cp = (ROOT / "native/core/build/probe.cp").read_text()
    p = subprocess.run(["java", "-cp", cp, "app.lullo.core.ProbeKt", *map(str, clips), "sound"], capture_output=True, text=True, timeout=280)
    nat = {pathlib.Path(a).name: b for a, b in (json.loads(l) for l in p.stdout.splitlines() if l.startswith("["))}
    assert len(nat) == len(clips) and len(clips) >= 48, (len(nat), len(clips), p.stderr[-800:])
    async with async_playwright() as pw:
        kw = {"executable_path": os.environ["CHROME"]} if os.environ.get("CHROME") else {}
        b = await pw.chromium.launch(**kw)

        async def one(names):
            page = await b.new_page()
            await page.goto("http://127.0.0.1:8080/")
            await page.wait_for_timeout(800)
            r = {}
            for n in names:
                o = await page.evaluate("u=>window.__lullo.SND.evalClip(u,{sens:60})", f"/tests/out/native-sound/{n}")
                r[n] = [[s["st"], s["l"], s["c"], s["cry"]] for s in o["out"]]
            return r
        names = [c.name for c in clips]
        web = {k: v for d in await asyncio.gather(*(one(names[i::3]) for i in range(3))) for k, v in d.items()}
        await b.close()
    secs = same = lab = 0
    alarms, late = [], []
    for n in names:
        a, c = web[n], nat[n]
        k = min(len(a), len(c))
        secs += k
        same += sum(a[i][0] == c[i][0] for i in range(k))
        lab += sum(a[i][1] == c[i][1] for i in range(k))
        fa, fc = ([i for i in range(k) if z[i][0] == "cry"][:1] for z in (a, c))
        if bool(fa) != bool(fc):
            alarms.append(n)
        elif fa and abs(fa[0] - fc[0]) > 1:
            late.append((n, fa[0], fc[0]))
    print(f"{len(names)} clips, {secs} s: same state {same / secs:.1%}, same experimental sound label {lab / secs:.1%}")
    print("clips where only one of the two alarmed:", alarms or "none", "| alarm more than 1 s apart:", late or "none")
    if alarms or late or same / secs < .98 or lab / secs < .95:
        sys.exit("the native detector differs from the web app's")


asyncio.run(main())
