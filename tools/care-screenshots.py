"""Screenshots of the Phase 6 care screens with synthetic data (docs/PHASE_6_SCREENSHOTS.md).

Uses Chrome's fake camera and microphone and a local PeerJS server, like tests/e2e.py. The care data is made up
here (a synthetic two-week diary restored on the nursery through its Restore button), so no real nursery, video
or care history is shown.

Usage (servers as in tests/run.sh, or set LULLO_URL / LULLO_PEER):
  python3 tools/care-screenshots.py <output folder>
"""
import asyncio
import json
import os
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tests"))
import e2e  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "tests/out/care-screens")
OUT.mkdir(parents=True, exist_ok=True)
SIZES = {"phone": (390, 844), "tablet": (820, 1180), "desktop": (1440, 900)}
H, M, D = 3600e3, 60e3, 86400e3
ALPH = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"


def rid():
    return "".join(random.choice(ALPH) for _ in range(16))


def diary(now):
    """Two weeks of made-up care entries, in the nursery's backup format."""
    random.seed(6)
    R = []
    day0 = now - now % D  # UTC midnight is close enough for synthetic data

    def add(r):
        r.setdefault("id", rid())
        r["rev"], r["u"] = 1, r["t"]
        r.setdefault("by", random.choice(["Sam", "Alex"]))
        R.append(r)
    for d in range(14, -1, -1):
        base = day0 - d * D
        t = base + 6.5 * H
        while t < base + 22 * H and t < now - 40 * M:
            if random.random() < .65:
                l, r_ = random.randint(6, 14) * M, random.randint(5, 12) * M
                s = random.choice("LR")
                o = "R" if s == "L" else "L"
                add({"k": "breast", "t": t, "e": t + l + r_, "sg": [[s, t, t + l], [o, t + l, t + l + r_]]})
            else:
                ml = random.choice([90, 100, 110, 120])
                add({"k": "bottle", "t": t, "e": t + 15 * M, "mk": random.choice(["breast", "formula"]), "of": ml, "ml": ml - random.choice([0, 10, 20])})
            if random.random() < .8:
                add({"k": "diaper", "t": t + 25 * M, "ty": random.choice(["wet", "wet", "dirty", "mixed"])})
            if random.random() < .7 and t + 2 * H < now and t + 145 * M < base + 21 * H:  # naps end before the night sleep
                add({"k": "sleep", "t": t + 50 * M, "e": t + 50 * M + random.randint(35, 95) * M, "ca": "nap"})
            t += random.randint(150, 200) * M
        if base + 21 * H < now:
            add({"k": "sleep", "t": base + 21 * H, "e": min(now - 30 * M, base + 21 * H + 4.5 * H), "ca": "night"})
        if d % 2 == 0:
            add({"k": "pump", "t": base + 9 * H, "e": base + 9 * H + 15 * M, "sd": "B", "l": 60 + d, "r": 50 + d})
        if d % 3 == 0:
            add({"k": "act", "a": "tummy", "t": base + 11 * H, "e": base + 11 * H + 8 * M})
    for i, (ml, st, age) in enumerate([(120, "freezer", 9), (100, "freezer", 5), (80, "fridge", 1), (60, "fridge", 0.3)]):
        t = now - age * D
        add({"k": "milk", "t": t, "ml": ml, "st": st, "pa": t, "lf": ml, "hs": [["store", t, ml]], "mt": t, "lb": f"Bag {i + 1}", "lc": "Top shelf" if st == "fridge" else "Door"})
    for i, (g, ln, hc) in enumerate([(3400, 500, 345), (3650, 510, 352), (4100, 523, 360), (4520, 535, 368)]):
        add({"k": "growth", "t": now - (60 - i * 18) * D, "wg": g, "ln": ln, "hc": hc})
    add({"k": "appt", "a": "vaccine", "nm": "2-month vaccinations", "t": now + 6 * D})
    add({"k": "rem", "nm": "Vitamin D drops", "t": now + 2 * H})
    add({"k": "hand", "t": now - 20 * M, "n": "Fed on the left at 6. Nap due around 8. Bottle in the fridge, top shelf."})
    return R


async def shot(page, name, full=False):
    await page.wait_for_timeout(500)
    await page.evaluate("document.querySelector('#toast').classList.remove('show')")  # a passing message would cover the quick-log bar
    await page.wait_for_timeout(300)
    await page.screenshot(path=str(OUT / f"{name}.png"), full_page=full)
    print("  " + name)


async def main():
    async with async_playwright() as pw:
        b = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=e2e.ARGS)
        nc = await e2e.context(b)
        n = await nc.new_page()
        await e2e.start_nursery(n)
        now = await n.evaluate("Date.now()")
        bp = OUT / "synthetic-care-backup.json"
        bp.write_text(json.dumps({"lullo": "care-backup", "v": 1, "app": e2e.VER, "made": "synthetic", "from": "screenshots", "records": diary(now)}))
        await n.set_input_files("#nRes", str(bp))
        await e2e.confirm_ok(n)
        await n.wait_for_timeout(2000)
        await n.evaluate("document.querySelector('#nCare').scrollIntoView({block:'center'})")
        await shot(n, "nursery-care-card")
        for size, (w, h) in SIZES.items():
            c = await e2e.context(b, w, h)
            p = await c.new_page()
            await e2e.connect_phone(p, n, "owner")
            await e2e.wait_for(p, "window.__lullo.PC.ok", 20000)
            await p.click("#nav [data-tab=care]")
            await p.click("#cdL")
            await p.wait_for_timeout(1500)
            for v in ["today", "feed", "sleep", "diaper", "pump", "milk", "growth", "act", "hand", "hist", "rep"]:
                await p.click(f"#ctabs [data-cv={v}]")
                await p.evaluate("scrollTo(0,0)")
                await shot(p, f"{size}-care-{v}", full=(size == "phone" and v in ("today", "milk")))
            if size == "phone":
                for th in ("light", "dark", "night"):
                    await p.evaluate(f"document.documentElement.dataset.theme='{th}'")
                    await p.click("#ctabs [data-cv=today]")
                    await shot(p, f"phone-care-today-{th}")
                await p.evaluate("document.documentElement.dataset.theme='dark'")
                await p.click("#cDock [data-q=bottle]")
                await shot(p, "phone-care-bottle-form")
                await p.click("#cedNo")
                await p.click("#cDock [data-q=more]")
                await shot(p, "phone-care-more")
                await p.click("#cpickX")
                await p.click("#nav [data-tab=home]")
                await p.evaluate("document.querySelector('#careC').scrollIntoView({block:'center'})")
                await shot(p, "phone-home-last-care")
            await c.close()
        await b.close()


asyncio.run(main())
