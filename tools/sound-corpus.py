#!/usr/bin/env python3
"""Synthetic sound corpus for Lullo's sound-analysis accuracy evaluation (Phase 7).

Every clip is made here from numbers (no recordings, no downloads): a synthetic infant-cry model, a synthetic adult-speech
model, music, fans, white noise, Lullo's own soothing sounds and household clatter. That makes the corpus free of privacy and
licensing problems, and also means results on it say nothing certain about real babies in real rooms.

Two splits with separate random seeds:
  dev   used while choosing the analysis weights
  test  held out: generated once with different seeds AND wider parameter ranges, evaluated once with the weights fixed

Usage: python3 tools/sound-corpus.py <dev|test> <out_dir> [class ...]
Writes <out_dir>/<class>-<n>.wav (mono, 24 kHz, 16-bit) and <out_dir>/labels.json.
"""
import json
import sys
import wave
from pathlib import Path

import numpy as np

SR = 24000
LEAD = 10.0     # seconds of background before the event (the detector's noise floor settles)
EVENT = 12.0    # seconds of event

# class -> (positive for infant crying?, Lullo is playing this sound itself?)
CLASSES = {
    "cry": (True, False), "fuss": (True, False),
    "cry_fan": (True, False), "cry_white": (True, False), "cry_tv": (True, False), "cry_shush": (True, True),
    "talk": (False, False), "tv": (False, False), "music": (False, False),
    "fan": (False, False), "white": (False, False),
    "shush": (False, True), "rain": (False, True), "ocean": (False, True), "heart": (False, True),
    "clatter": (False, False), "quiet": (False, False),
}
COUNT = {"dev": 6, "test": 10}
SEED = {"dev": 1000, "test": 5000}


def db(x):
    return 10 ** (x / 20)


def rms_to(x, dbfs):
    r = np.sqrt(np.mean(x ** 2)) + 1e-12
    return x * (db(dbfs) / r)


def fft_filter(x, gain_fn):
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    return np.fft.irfft(X * gain_fn(f), len(x))


def colored(rng, n, kind):
    w = rng.standard_normal(n)
    if kind == "white":
        return w
    p = {"pink": 0.5, "brown": 1.0}[kind]
    return fft_filter(w, lambda f: 1 / np.maximum(f, 20) ** p)


def room(rng, n):
    return rms_to(colored(rng, n, "pink"), rng.uniform(-62, -55))


def env(n, att, rel):
    e = np.ones(n)
    a, r = int(att * SR), int(rel * SR)
    if a:
        e[:a] = np.linspace(0, 1, a)
    if r:
        e[-r:] = np.minimum(e[-r:], np.linspace(1, 0, r))
    return e


def voice(rng, f0, formants, tilt, breath):
    """harmonic source with a per-sample f0 contour, shaped by formant peaks"""
    n = len(f0)
    ph = 2 * np.pi * np.cumsum(f0) / SR
    out = np.zeros(n)
    fm = float(np.mean(f0))
    for k in range(1, 40):
        if k * fm > SR / 2 - 500:
            break
        fk = k * fm
        a = 1 / k ** tilt
        a *= 0.15 + sum(np.exp(-((fk - F) / B) ** 2) for F, B in formants)
        out += a * np.sin(k * ph + rng.uniform(0, 2 * np.pi))
    out *= 1 + 0.06 * rng.standard_normal(n).cumsum() / np.sqrt(np.arange(1, n + 1))  # shimmer
    return out + breath * rng.standard_normal(n) * np.sqrt(np.mean(out ** 2))


def cry(rng, dur, wide, fuss=False):
    out = np.zeros(int(dur * SR))
    t = 0.2
    while t < dur - 0.3:
        if fuss:
            bl = rng.uniform(0.2, 0.6)
            base = rng.uniform(280, 520) if wide else rng.uniform(300, 480)
        else:
            bl = rng.uniform(0.5, 1.8) if wide else rng.uniform(0.6, 1.6)
            base = rng.uniform(300, 700) if wide else rng.uniform(350, 600)
        n = int(bl * SR)
        x = np.linspace(0, 1, n)
        arch = 1 + (0.25 if wide else 0.18) * np.sin(np.pi * x) - 0.08 * x
        vib = 1 + rng.uniform(0.01, 0.05) * np.sin(2 * np.pi * rng.uniform(4, 9) * x * bl)
        jit = 1 + 0.01 * rng.standard_normal(n).cumsum() / np.sqrt(np.arange(1, n + 1))
        f0 = base * arch * vib * jit
        if wide and rng.random() < 0.15:
            f0 = f0 * np.where(x > 0.5, rng.uniform(1.3, 1.8), 1)  # a hyperphonated jump
        form = [(rng.uniform(900, 1400), 450), (rng.uniform(2800, 3600), 700)]
        b = voice(rng, f0, form, rng.uniform(0.9, 1.7) if wide else rng.uniform(1.0, 1.5), rng.uniform(0.02, 0.15))
        b *= env(n, 0.05, 0.1)
        i = int(t * SR)
        out[i:i + n] += b[: len(out) - i]
        t += bl
        gap = rng.uniform(0.4, 2.0) if fuss else rng.uniform(0.2, 0.7)
        gi = int(t * SR)
        gn = int(min(gap, 0.25) * SR)
        if not fuss and gi + gn < len(out):  # inhalation
            out[gi:gi + gn] += 0.05 * fft_filter(rng.standard_normal(gn), lambda f: (f > 800) * (f < 5000)) * env(gn, 0.05, 0.05)
        t += gap
    return out


VOWELS = [(300, 2300, 3000), (400, 2000, 2600), (600, 1800, 2500), (700, 1200, 2500), (500, 900, 2400), (350, 800, 2300)]


def talk(rng, dur, wide):
    out = np.zeros(int(dur * SR))
    t = 0.1
    female = rng.random() < 0.5
    lo, hi = ((165, 260) if female else (85, 150)) if not wide else ((150, 290) if female else (80, 165))
    while t < dur - 0.5:
        phrase = rng.uniform(0.8, 3.0)
        start = rng.uniform(lo, hi)
        end_ = start * rng.uniform(0.7, 0.9)
        p0 = t
        while t < min(dur - 0.3, p0 + phrase):
            sl = rng.uniform(0.1, 0.3)
            n = int(sl * SR)
            frac = (t - p0) / phrase
            f0 = np.full(n, start + (end_ - start) * frac) * (1 + 0.04 * np.sin(np.linspace(0, np.pi, n)))
            F1, F2, F3 = VOWELS[rng.integers(len(VOWELS))]
            s = voice(rng, f0, [(F1, 120), (F2, 180), (F3, 250)], rng.uniform(1.2, 1.8), 0.03) * env(n, 0.02, 0.04)
            i = int(t * SR)
            out[i:i + n] += s[: len(out) - i]
            t += sl
            if rng.random() < 0.5:  # consonant
                cn = int(rng.uniform(0.03, 0.08) * SR)
                ci = int(t * SR)
                c = 0.3 * fft_filter(rng.standard_normal(cn), lambda f: (f > 2500) * (f < 7000)) * env(cn, 0.005, 0.01)
                out[ci:ci + cn] += c[: max(0, len(out) - ci)]
                t += cn / SR
        t += rng.uniform(0.2, 0.9)
    return out


def melody(rng, dur, wide):
    out = np.zeros(int(dur * SR))
    t = 0.0
    scale = [0, 2, 4, 5, 7, 9, 11, 12]
    root = rng.uniform(220, 440) if not wide else rng.uniform(200, 520)
    while t < dur - 0.4:
        nl = rng.uniform(0.3, 0.8)
        n = int(nl * SR)
        f = root * 2 ** (scale[rng.integers(len(scale))] / 12)
        x = np.arange(n) / SR
        s = sum(np.sin(2 * np.pi * f * k * x) / k ** 1.5 for k in range(1, 6)) * np.exp(-x * rng.uniform(1, 3))
        i = int(t * SR)
        out[i:i + n] += s[: len(out) - i]
        t += nl
    return out


def clatter(rng, dur):
    out = np.zeros(int(dur * SR))
    for _ in range(rng.integers(4, 10)):
        n = int(rng.uniform(0.05, 0.3) * SR)
        i = int(rng.uniform(0, dur - 0.4) * SR)
        b = rng.standard_normal(n) * np.exp(-np.arange(n) / (SR * rng.uniform(0.02, 0.1)))
        if rng.random() < 0.5:  # a ringing object
            fr = rng.uniform(600, 3000)
            b += 0.5 * np.sin(2 * np.pi * fr * np.arange(n) / SR) * np.exp(-np.arange(n) / (SR * 0.1))
        out[i:i + n] += b * rng.uniform(0.5, 1)
    return out


def lullo(rng, kind, n):
    """the nursery's own sounds, built like index.html's startSound()"""
    x = np.arange(n) / SR
    if kind == "shush":
        s = fft_filter(rng.standard_normal(n), lambda f: 1 / (1 + ((f - 2300) / 1600) ** 2)) * (0.5 + 0.42 * np.sin(2 * np.pi * 0.8 * x))
    elif kind == "rain":
        s = fft_filter(colored(rng, n, "pink"), lambda f: (f > 380))
    elif kind == "ocean":
        s = fft_filter(colored(rng, n, "brown"), lambda f: (f < 900)) * (0.55 + 0.45 * np.sin(2 * np.pi * 0.1 * x))
    elif kind == "heart":
        s = np.zeros(n)
        for b0 in np.arange(0, n / SR, 0.857):
            for o, a in ((0, 0.8), (0.28, 0.5)):
                i = int((b0 + o) * SR)
                m = min(int(0.3 * SR), n - i)
                if m > 0:
                    tt = np.arange(m) / SR
                    s[i:i + m] += a * np.sin(2 * np.pi * 58 * tt) * np.exp(-tt / 0.05)
    else:
        s = fft_filter(rng.standard_normal(n), lambda f: (f < 9000))
    return s


def make(cls, rng, wide):
    n_lead, n_ev = int(LEAD * SR), int(EVENT * SR)
    n = n_lead + n_ev
    y = room(rng, n)
    ev = np.zeros(n)
    bg = np.zeros(n)
    lvl = lambda a, b: rng.uniform(a - (3 if wide else 0), b + (3 if wide else 0))
    if cls in ("cry", "cry_fan", "cry_white", "cry_tv", "cry_shush"):
        ev[n_lead:] = rms_to(cry(rng, EVENT, wide), lvl(-26, -16))
    if cls == "fuss":
        ev[n_lead:] = rms_to(cry(rng, EVENT, wide, fuss=True), lvl(-36, -27))
    if cls in ("fan", "cry_fan"):
        f = colored(rng, n, "brown" if rng.random() < 0.5 else "pink")
        hum = 0.05 * sum(np.sin(2 * np.pi * h * rng.choice([50, 60]) * np.arange(n) / SR) / h for h in (1, 2, 3))
        bg += rms_to(f + hum * np.sqrt(np.mean(f ** 2)) * 5, lvl(-40, -28))
    if cls in ("white", "cry_white"):
        bg += rms_to(fft_filter(colored(rng, n, rng.choice(["white", "pink"])), lambda f: (f < rng.uniform(6000, 11000))), lvl(-38, -26))
    if cls in ("tv", "cry_tv"):
        sp = talk(rng, EVENT if cls == "tv" else LEAD + EVENT, wide)
        mu = melody(rng, len(sp) / SR, wide)
        mix = rms_to(sp, -20) + rms_to(mu, rng.uniform(-34, -26)) + rms_to(rng.standard_normal(len(sp)), -45)
        if cls == "tv":
            ev[n_lead:] = rms_to(mix, lvl(-34, -24))
        else:
            bg += rms_to(mix, lvl(-38, -30))
    if cls == "talk":
        ev[n_lead:] = rms_to(talk(rng, EVENT, wide), lvl(-34, -22))
    if cls == "music":
        ev[n_lead:] = rms_to(melody(rng, EVENT, wide), lvl(-34, -24))
    if cls == "clatter":
        ev[n_lead:] = rms_to(clatter(rng, EVENT), lvl(-32, -22))
    play = None
    if cls in ("shush", "rain", "ocean", "heart", "cry_shush"):
        play = "shush" if cls == "cry_shush" else cls
        s = rms_to(lullo(rng, play, n_ev), lvl(-36, -26) if cls != "cry_shush" else lvl(-38, -30))
        ev[n_lead:] += s  # Lullo starts playing when the event starts
    y = y + bg + ev
    peak = np.max(np.abs(y))
    if peak > 0.99:
        y *= 0.99 / peak
    return y, play


def write(path, y):
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((np.clip(y, -1, 1) * 32767).astype("<i2").tobytes())


def main():
    split, out = sys.argv[1], Path(sys.argv[2])
    only = sys.argv[3:] or list(CLASSES)
    out.mkdir(parents=True, exist_ok=True)
    labels_p = out / "labels.json"
    labels = json.loads(labels_p.read_text()) if labels_p.exists() else {}
    wide = split == "test"
    for ci, cls in enumerate(CLASSES):
        if cls not in only:
            continue
        for k in range(COUNT[split]):
            rng = np.random.default_rng(SEED[split] + ci * 100 + k)
            y, play = make(cls, rng, wide)
            name = f"{cls}-{k}.wav"
            write(out / name, y)
            labels[name] = {"cls": cls, "cry": CLASSES[cls][0], "play": bool(play), "event_from": LEAD, "split": split}
    labels_p.write_text(json.dumps(labels, indent=1))


if __name__ == "__main__":
    main()
