#!/usr/bin/env python3
"""Evaluate Lullo's cry detector and the Phase 7 sound analysis on a labelled corpus (tools/sound-corpus.py).

Each clip runs in a real browser page through the app's own code (test hook __lullo.SND.evalClip: an OfflineAudioContext
analyser read 10 times a second, then levelOf / floorStep / detStep / saFrame / saClassify, exactly as on the nursery).
Needs a static server for the repository on 127.0.0.1:8080 (tests/run.sh starts one; or `python3 -m http.server 8080`).

Usage: python3 tools/sound-eval.py <corpus_dir> <out.json> [--learn 8] [--sens 60]
Clip-level results (the event part of each clip, from 3 s after it starts):
  detector cry alert  the detector reached Crying (for clips without crying: at any time, lead-in included)
  analysis verdict    at least half of the event seconds with sound were labelled cry-like
  label on alerts     the most common analysis label during the seconds the detector said Crying
"""
import asyncio
import json
import os
import sys
from pathlib import Path

from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
BASE = os.environ.get("LULLO_BASE", "http://127.0.0.1:8080/")


def rates(tp, fp, tn, fn):
    p = tp + fn
    n = tn + fp
    return {
        "tp": tp, "fp": fp, "tn": tn, "fn": fn,
        "precision": round(tp / (tp + fp), 3) if tp + fp else None,
        "recall": round(tp / p, 3) if p else None,
        "fpr": round(fp / n, 3) if n else None,
        "fnr": round(fn / p, 3) if p else None,
    }


async def main():
    corpus = Path(sys.argv[1])
    out_p = Path(sys.argv[2])
    args = sys.argv[3:]
    learn = int(args[args.index("--learn") + 1]) if "--learn" in args else 0
    sens = int(args[args.index("--sens") + 1]) if "--sens" in args else 60
    labels = json.loads((corpus / "labels.json").read_text())
    rel = corpus.resolve().relative_to(ROOT)
    async with async_playwright() as pw:
        kw = {"executable_path": os.environ["CHROME"]} if os.environ.get("CHROME") else {}
        br = await pw.chromium.launch(**kw)
        page = await br.new_page()
        await page.goto(BASE)
        for _ in range(100):  # the CSP blocks wait_for_function (it evaluates a string), so poll
            if await page.evaluate("!!(window.__lullo&&window.__lullo.SND)"):
                break
            await asyncio.sleep(0.1)
        rows = []
        for name in sorted(labels):
            lab = labels[name]
            if not (corpus / name).exists():
                continue
            res = await page.evaluate("([u,o])=>window.__lullo.SND.evalClip(u,o)", ["/" + str(rel / name), {"play": lab["play"], "learn": learn, "sens": sens}])
            ev0 = lab["event_from"] + 3
            secs = res["out"]
            evs = [s for s in secs if s["s"] >= ev0]
            snd = [s for s in evs if s["l"] not in ("quiet", "paused")]
            cry_share = sum(1 for s in snd if s["l"] == "cry") / len(snd) if snd else 0
            alert_secs = [s for s in (evs if lab["cry"] else secs) if s["st"] == "cry"]
            lbls = [s["l"] for s in alert_secs if s["l"] not in ("quiet", "paused")]
            on_alert = max(set(lbls), key=lbls.count) if lbls else None
            rows.append({
                "clip": name, "cls": lab["cls"], "cry": lab["cry"], "play": lab["play"],
                "det_cry": bool(alert_secs), "det_fuss": any(s["st"] in ("fuss", "cry") for s in (evs if lab["cry"] else secs)),
                "sa_cry": cry_share >= 0.5 and len(snd) >= 3, "cry_share": round(cry_share, 2), "sound_secs": len(snd),
                "label_on_alert": on_alert,
                "labels": {k: sum(1 for s in snd if s["l"] == k) for k in ("cry", "talk", "music", "noise", "other")},
                "ms_per_frame": round(res["ms"], 3),
            })
            print(f"{name:16} cry={lab['cry']!s:5} det_cry={rows[-1]['det_cry']!s:5} sa_cry={rows[-1]['sa_cry']!s:5} share={cry_share:.2f} on_alert={on_alert} {rows[-1]['labels']}", flush=True)
        await br.close()

    def conf(key):
        tp = sum(1 for r in rows if r["cry"] and r[key])
        fn = sum(1 for r in rows if r["cry"] and not r[key])
        fp = sum(1 for r in rows if not r["cry"] and r[key])
        tn = sum(1 for r in rows if not r["cry"] and not r[key])
        return rates(tp, fp, tn, fn)

    alerted = [r for r in rows if r["det_cry"]]
    summary = {
        "clips": len(rows), "with_crying": sum(r["cry"] for r in rows), "learn_seconds": learn, "sens": sens,
        "detector_cry_alert": conf("det_cry"),
        "detector_fuss_or_cry": conf("det_fuss"),
        "analysis_verdict": conf("sa_cry"),
        "label_on_detector_alerts": {
            "true_alerts": sum(1 for r in alerted if r["cry"]),
            "true_alerts_labelled_cry_like": sum(1 for r in alerted if r["cry"] and r["label_on_alert"] == "cry"),
            "false_alerts": sum(1 for r in alerted if not r["cry"]),
            "false_alerts_labelled_not_cry": sum(1 for r in alerted if not r["cry"] and r["label_on_alert"] not in ("cry", None)),
        },
        "per_class": {},
        "ms_per_frame_mean": round(sum(r["ms_per_frame"] for r in rows) / max(1, len(rows)), 3),
    }
    for c in sorted({r["cls"] for r in rows}):
        R = [r for r in rows if r["cls"] == c]
        summary["per_class"][c] = {"n": len(R), "crying": R[0]["cry"], "detector_cry": sum(r["det_cry"] for r in R), "analysis_cry": sum(r["sa_cry"] for r in R),
                                   "labels": {k: sum(r["labels"][k] for r in R) for k in ("cry", "talk", "music", "noise", "other")}}
    out_p.parent.mkdir(parents=True, exist_ok=True)
    out_p.write_text(json.dumps({"summary": summary, "rows": rows}, indent=1))
    print(json.dumps(summary, indent=1))


asyncio.run(main())
