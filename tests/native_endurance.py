#!/usr/bin/env python3
"""The shared native core for real time: a native nursery, a native phone and a web phone, on one computer.

Every 5 minutes: crying is played into the nursery's microphone (both phones must show it, the native one must alarm), then
quiet; a sound; a care entry from each phone. Every 15 minutes the native phone is killed and started again. Memory, threads
and processor time of both native processes are read each time. It is not a phone or tablet: no phone operating system, screen
or battery is involved, and the time stated is the time that really passed.

    python3 tests/native_endurance.py --minutes 60
"""
import argparse, asyncio, os, time
import native as N
from native import Phone, check, nstart, wphone, wait_for, async_playwright, e2e


async def main(minutes):
    t0 = time.time()
    errors, rows = [], []
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        n = await nstart()
        w = await wphone(b, errors)
        await n.take(w)
        p = await Phone().start()
        inv = await n.do("invite", role="parent")
        await p.do("typed", room=inv["room"], code=inv["code"])
        st = await n.until(lambda s: s["asking"], 20)
        await n.do("accept", rid=st["asking"][0]["rid"])
        check("both phones watch the native nursery", await p.until(lambda s: s["live"] and s["word"] == "Quiet", 30) and await wait_for(w, N.LIVE, 20000))
        await p.do("alarms")
        bad, false, k, seen = [], [], 0, 0
        while time.time() - t0 < minutes * 60:
            k += 1
            end = min(t0 + k * 300, t0 + minutes * 60)
            while time.time() < end:  # in between: nothing may alarm, drop or freeze
                await asyncio.sleep(min(10, max(.1, end - time.time())))
                st = await p.do("state")
                seen += 1
                if st["word"] != "Quiet" or not st["live"] or st["warnings"] or not await w.evaluate("__lullo.C.st==='quiet'&&!document.querySelector('#watch').classList.contains('lost')"):
                    false.append((round(time.time() - t0), st["word"], st["live"], st["warnings"]))
            false += [(round(time.time() - t0), a) for a in await p.do("alarms") if a[0] != "-"]
            if k % 3 == 0:
                await p.quit()
                p = await Phone(p.dir).start()
                await p.do("resume")
                if not await p.until(lambda s: s["live"] and s["word"] == "Quiet", 40):
                    bad.append((k, "didn't come back after a restart"))
                await p.do("alarms")
            await n.do("amp", v=.35)
            a = await p.until(lambda s: s["word"] == "Crying", 15)
            if not (a and await wait_for(w, "__lullo.C.st==='cry'", 5000) and "CRY" in await p.do("alarms")):
                bad.append((k, "crying missed"))
            await n.do("amp", v=0)
            if not await p.until(lambda s: s["word"] == "Quiet", 40):
                bad.append((k, "stayed on crying"))
            await p.do("alarms")
            now = int(time.time() * 1000)
            await p.do("put", r={"id": "", "k": "note", "t": now, "n": f"native {k}"})
            await w.evaluate("m=>__lullo.C.conn.send(m)", {"t": "vol", "v": 20 + k % 40})
            if not await n.until(lambda s: s["care"] >= k and s["vol"] == 20 + k % 40, 10):
                bad.append((k, "a care entry or a control got lost"))
            m, q = await n.do("mem"), await p.do("mem")
            rows.append((round(time.time() - t0), m, q))
            print(f"{rows[-1][0] / 60:6.1f} min   nursery {m['heap']:.0f} MB heap, {m['rss']:.0f} MB, {m['threads']} threads, {m['cpu']:.0f} s cpu   phone {q['heap']:.0f} MB heap, {q['rss']:.0f} MB, {q['threads']} threads", flush=True)
        real = (time.time() - t0) / 60
        check(f"{k} cries, controls and care entries over {real:.1f} minutes of real time all arrived", not bad, bad)
        check(f"nothing alarmed, froze or dropped in between ({seen} looks)", not false, false[:10])
        first, last = rows[min(1, len(rows) - 1)][1], rows[-1][1]
        check("the nursery's memory and threads stay level", last["heap"] - first["heap"] < 25 and last["threads"] - first["threads"] <= 3, (first, last))
        check("no errors", not errors and N.clean(n) and N.clean(p), (errors[:5], n.err[-5:], p.err[-5:]))
        await n.quit(); await p.quit(); await b.close()
    fails = [x for x, ok in N.RES if not ok]
    print(f"\n{len(N.RES) - len(fails)} of {len(N.RES)} checks passed over {real:.1f} minutes of real time")
    return 1 if fails else 0


if __name__ == "__main__":
    a = argparse.ArgumentParser(); a.add_argument("--minutes", type=float, default=60)
    raise SystemExit(asyncio.run(main(a.parse_args().minutes)))
