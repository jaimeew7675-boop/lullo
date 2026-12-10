# Sound analysis: measured accuracy (Phase 7)

**Short version:** on synthetic recordings the experimental analysis separates synthetic crying from synthetic talking, TV, music and noise well. That says nothing reliable about real babies in real rooms. It has **not** been tested on a single real infant recording, so it stays **experimental and off by default**. It never decides alerts. Lullo is not a medical device and does not monitor breathing.

## Data

No real infant recordings were used: none with consent and a suitable licence was available, and the project rules don't allow taking recordings of real households. Instead `tools/sound-corpus.py` generates mono 24 kHz WAV clips with numpy:

- Each clip is 22 s: 10 s of the background alone, then 12 s with the event.
- Synthetic infant cries: voiced bursts at 350–650 Hz, with a pitch contour, vibrato, harmonics, formant-like shaping, breath gaps and noise.
- Synthetic fussing: shorter, quieter, lower bursts.
- Adult speech: 85–230 Hz voiced syllables with formants and pauses. TV is speech plus music and room reverb.
- Music: melodies of steady notes with harmonics. Clatter: short broadband hits.
- Fan, white noise and room tone.
- Lullo's own sounds, made the way the nursery makes them: shush, rain, ocean and heartbeat.
- 17 classes, 6 of them with crying: cry, fuss, and cry under fan, white noise, TV and Lullo's shush.

| Set | Seeds | Clips | With crying | Parameter ranges |
|---|---|---|---|---|
| Development | 1000+ | 102 (6 per class) | 36 | normal |
| Held-out test | 5000+ | 170 (10 per class) | 60 | **wider** (pitch, loudness, noise level, durations) |

The generated audio isn't committed (about 275 MB); the generator and seeds are, so it can be rebuilt exactly: `python3 tools/sound-corpus.py dev|test <dir>`.

## Method

- `tools/sound-eval.py` loads each clip into the real app page (`window.__lullo.SND.evalClip`, localhost only).
- It plays the clip through an `OfflineAudioContext` with the same `AnalyserNode` settings as the nursery (fftSize 2048, 48 kHz).
- Every 100 ms it runs the **same functions** the live nursery uses: `levelOf`, `ratioOf`, `floorStep`, `detStep`, `saFrame`, `saClassify`.
- Sensitivity is 60, the default.

What is counted for each clip:
- **Detector cry alert:** the existing detector reached Crying. For clips with crying, this only counts from 3 s into the event; for clips without crying, at any time.
- **Analysis verdict cry-like:** at least half of the event's seconds with sound were labelled cry-like, and there were at least 3 of them.

Steps, in order:
1. Weights were tuned on the development set only.
2. The weights were frozen in commit `687f8a6`.
3. The test set was generated after that commit.
4. The test set was evaluated once with the frozen weights.
5. It was evaluated again with an 8 s room profile (`--learn 8`).

No change was made after looking at test results.

## Results: held-out test set (170 clips, 60 with crying)

| | Precision | Recall | False-positive rate | False-negative rate | TP / FP / TN / FN |
|---|---|---|---|---|---|
| Existing cry detector: Crying alert (unchanged) | 0.526 | 0.833 | 0.409 | 0.167 | 50 / 45 / 65 / 10 |
| Existing detector: Fussing or Crying | 0.370 | 0.850 | 0.791 | 0.150 | 51 / 87 / 23 / 9 |
| Sound analysis verdict: cry-like (experimental) | 1.000 | 0.983 | 0.000 | 0.017 | 59 / 0 / 110 / 1 |

How the analysis labelled the detector's alerts:
- **True alerts:** 49 of 50 labelled cry-like.
- **False alerts:** 45 of 45 labelled something else (talking or TV, music, steady noise).

Learning the room changed nothing on this set. The results with `--learn 8` were identical, so the room profile has no measured benefit here.

Cost: about **0.21 ms per 100 ms frame** in headless Chromium on the test machine (`ms_per_frame_mean`). Real phones and old iPads will differ, and the cost guard exists for that reason.

Per class (test set):

| Class | Crying? | Clips | Detector cry alert | Analysis says cry-like | Labels over the event (seconds) |
|---|---|---|---|---|---|
| clatter | no | 10 | 0 | 0 | noise 1 |
| cry | yes | 10 | 10 | 10 | cry 90 |
| cry + fan | yes | 10 | 10 | 10 | cry 78, talk 3, music 8, noise 1 |
| cry + Lullo shush | yes | 10 | 10 | 10 | cry 90 |
| cry + TV | yes | 10 | 10 | 10 | cry 74, talk 11, music 5 |
| cry + white noise | yes | 10 | 10 | 9 | cry 77, noise 13 |
| fan | no | 10 | 1 | 0 | noise 90 |
| fuss | yes | 10 | 0 | 10 | cry 49, talk 2 |
| heartbeat (Lullo) | no | 10 | 0 | 0 | noise 90 |
| music | no | 10 | 10 | 0 | music 84, talk 6 |
| ocean (Lullo) | no | 10 | 8 | 0 | noise 41, unclear 32, talk 17 |
| quiet room | no | 10 | 0 | 0 | — |
| rain (Lullo) | no | 10 | 0 | 0 | noise 90 |
| shush (Lullo) | no | 10 | 6 | 0 | noise 90 |
| talking | no | 10 | 6 | 0 | talk 90 |
| TV | no | 10 | 9 | 0 | talk 90 |
| white noise | no | 10 | 5 | 0 | noise 90 |

The fussing row needs reading with care. The detector reports fussing as Fussing, not Crying, which is its intended behaviour, so those clips count as missed cry alerts. Fussing is in the "crying" class here, and the analysis labels it cry-like.

Development set, for comparison (the data the weights were tuned on, so expect it to look perfect): the analysis was 36 / 0 / 66 / 0 (precision and recall 1.0). The detector was 28 / 26 / 40 / 8.

Raw results: `docs/evidence/sound-dev2.json`, `sound-dev2L.json`, `sound-test.json` and `sound-testL.json`. Each has the summary and one row per clip.

## What these numbers do and don't mean

- **They are about synthetic sounds made by the same generator** that produced the development set. The test set used new seeds and wider ranges, but the same recipe. A classifier tuned on one recipe naturally does well on more of the same, so these figures are certainly **optimistic**.
- **Real cries vary far more:** different babies, ages, illness, hoarseness and distance from the microphone. Real rooms add phone and iPad microphones with automatic gain and noise suppression, echo, siblings, pets and street noise. None of that is represented.
- **Real speech, TV and music are richer** than the synthetic versions. In particular, singing and children's TV may well look cry-like.
- **The learning from caregivers' feedback** is covered by functional tests (it lowers the cry-like score and says so, and is deleted with its episode). Its effect on accuracy has not been measured.
- **No figure here is a claim** that Lullo can recognise infant crying.

## Decision

- Sound analysis stays **experimental and off by default**. An owner can turn it on in Settings › Intelligence. The UI says it was tested on synthetic recordings only, not on real babies.
- It only **labels**. Alerts, chimes and locked-phone alerts come from the unchanged detector whether it's on or off.
- To make it more than experimental, it needs a consented, licensed set of real recordings: different babies, devices and rooms, split by household, and reported the same way. This is listed in `docs/ROADMAP.md`.

## Reproduce

```bash
python3 tools/sound-corpus.py dev tests/out/sound/dev
python3 tools/sound-corpus.py test tests/out/sound/test
python3 -m http.server 8080 --bind 127.0.0.1 &
CHROME=/opt/pw-browsers/chromium python3 tools/sound-eval.py tests/out/sound/test out.json [--learn 8] [--sens 60]
```
