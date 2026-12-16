# Performance and endurance report

Measured on 6 December 2026. Lullo is not a medical device and does not monitor breathing.

**Where these numbers come from:** Chromium on a Linux cloud container (not a phone or iPad), Chrome's fake camera (640×480 test pattern) and fake microphone, local PeerJS and web servers, all devices on one machine. They are useful for **comparing versions** and **finding leaks**, not for predicting battery life or heat on a real iPad or iPhone. Real devices: `docs/MANUAL_DEVICE_TESTING.md`, test 9.

## Before and after: production `2026.12.04-3` vs release candidate `2026.12.06-2`

`tests/perf.py --seconds 60`, both versions back to back on the same machine with nothing else running. Each row is 60 s of steady state after an 8 s settle. "CPU" is main-thread busy time as a percentage of one core (Chrome's `TaskDuration`). Every run was checked to have all its phones connected.

| Scenario | Nursery CPU, prod → RC | Phone CPU, prod → RC | Nursery heap (MB) | Phone heap (MB) | Video bitrate per phone (RC) |
|---|---|---|---|---|---|
| 1 phone | 1.77% → 1.96% | 1.25% → 1.44% | 3.16 → 3.00 | 1.94 → 2.07 | 709 kbit/s |
| 1 phone, night screen | 1.90% → 2.06% | 1.22% → 1.46% | 3.00 → 3.02 | 2.01 → 2.09 | 710 kbit/s |
| 3 phones, night screen | 2.92% → 3.29% | 1.51% → 1.84% | 3.63 → 3.61 | 2.13 → 2.20 | 749 / 738 / 740 kbit/s |
| 1 phone, Data saver, night screen | 1.99% → 2.26% | 1.43% → 1.66% | 3.34 → 3.03 | 2.78 → 2.94 | 269 kbit/s |

(Production has no bitrate readout; the RC's comes from the new Connection details measurements.)

**Reading it:**

- The RC costs about **0.2–0.4 percentage points** more main-thread CPU on each device. On the phone this is the new once-every-2-seconds connection check (`getStats`) that powers Video frozen detection, Can't hear the nursery, Weak connection and Connection details; on the nursery it is small per-phone work (talk-back watchdog, per-phone alert status). Both stay around 2–3% of one core.
- Memory is unchanged within noise.
- **Data saver** cuts video from about 710 to about 270 kbit/s (−62%) in this test. The fake camera is only 640×480, so on a real camera the full-quality stream, and the saving, are larger.
- Layout runs about once a second on both devices. The phone does about **1,800 style recalculations a minute** (≈ 30 a second) in both versions, from the live sound meter and status updates. Not a regression; a candidate for Phase 5 polish.
- Main-thread figures don't include video decoding and encoding, which run elsewhere and dominate battery use on a real device.

An earlier 3-phone measurement (nursery 10.3%) was discarded: it ran while another test was using the machine, and the benchmark didn't yet check that all phones had connected. `tests/perf.py` now marks such runs INVALID.

## Phase 5: Phase 4 RC `2026.12.06-4` vs interface overhaul `2026.12.06-5`

`tests/perf.py --seconds 60`, two runs of each version, mean shown; all runs valid. **Two endurance runs were streaming on the same machine throughout**, so CPU is several times higher than in the table above; the two versions shared those conditions. Raw: `docs/evidence/perf-phase5-*.json`. Detail: [PHASE_5_REPORT.md](PHASE_5_REPORT.md#performance).

| Scenario | Nursery CPU % | Phone CPU % | Phone style recalcs / min | Phone heap MB | Phone DOM nodes |
|---|---|---|---|---|---|
| 1 phone | 11.3 → 9.6 | 6.4 → 4.7 | 1854 → 90 | 2.44 → 3.62 | 1919 → 4597 |
| 1 phone, night screen | 10.1 → 8.5 | 5.3 → 4.5 | 1770 → 90 | 2.46 → 3.42 | 1919 → 4678 |
| 3 phones, night screen | 38.7 → 38.3 | 19.0 → 13.6 | 1654 → 89 | 2.60 → 3.40 | 1911 → 4766 |
| 1 phone, Data saver, night screen | 5.0 → 5.2 | 3.2 → 2.8 | 1852 → 90 | 3.05 → 3.52 | 1738 → 4816 |

The phone's 1,800 style recalculations a minute (noted above as a candidate for Phase 5) are down to 90, and its CPU is 12–28% lower; it holds more of the page in memory (+1 MB heap, 2.5× the DOM nodes). `index.html` is 74.3 KB gzip (+27.5 KB). First paint on a phone-sized window: median 278 ms before, 298 ms after, within the spread between loads.

## Phase 6: production `2026.12.06-8` vs care tracker `2026.12.08-4`

`tests/perf.py --seconds 60`, two runs of each version, alternating, mean shown; all runs valid.
- The old version was served from a local copy of `6d5c80e` (`LULLO_URL=http://127.0.0.1:8081/`).
- Nothing else was running on the machine (load average about 2).
- Raw: `docs/evidence/perf-phase6-*.json`.

| Scenario | Nursery CPU % | Phone CPU % | Phone style recalcs / min | Nursery heap MB | Phone heap MB | Phone DOM nodes | Phone kbit/s |
|---|---|---|---|---|---|---|---|
| 1 phone | 2.40 → 2.60 | 1.35 → 1.36 | 90 → 90 | 3.17 → 3.20 | 3.23 → 3.32 | 4587 → 4112 | 727 → 728 |
| 1 phone, night screen | 2.71 → 2.70 | 1.40 → 1.27 | 90 → 90 | 3.28 → 3.44 | 3.26 → 3.35 | 4694 → 4132 | 730 → 730 |
| 3 phones, night screen | 4.39 → 4.70 | 1.49 → 1.55 | 90 → 90 | 3.51 → 3.71 | 3.42 → 3.55 | 4796 → 4179 | 750 → 756 |
| 1 phone, Data saver, night screen | 2.62 → 2.50 | 1.36 → 1.45 | 90 → 90 | 3.29 → 3.28 | 3.31 → 3.45 | 4834 → 4167 | 272 → 266 |

Monitoring costs the same as before. The differences are within the spread between runs of the same version. For example, nursery CPU with 3 phones was 4.11 % and 4.68 % in the two "before" runs, and 4.59 % and 4.80 % after. Bitrate is unchanged.

The phone page has fewer DOM nodes, because the old care list was replaced by views that are drawn only when opened. Heap is about 0.1 MB higher on both devices, from the care store and its code.

`index.html` is 113.6 KB gzip, up 39.1 KB from 74.5 KB (353.5 KB uncompressed, up from 237.3 KB). Outside the Care section, the care code does little: a once-a-second update of running timers and a reminder check every 5 seconds on phones, and a reminder check every 30 seconds on the nursery. With 5,000 entries, every Care view rendered in 27–53 ms on this machine in the final run (`care` group checks under 500 ms).

## Phase 7: `2026.12.08-6` (production at the time) vs Lullo Intelligence `2026.12.10-2`

`tests/perf.py --seconds 60`, two runs of each, alternating (before, after with sound analysis off, after with it on), mean shown; all runs valid.
- The old version was served from a local copy of `d223f5a` (`LULLO_URL=http://127.0.0.1:8081/`).
- Nothing else was running on the machine.
- "Analysis on" uses `--sound-analysis`, which turns on the experimental sound analysis and confirms it stayed in full mode.
- Raw: `docs/evidence/perf-phase7-*.json`.

Each cell is before → after (analysis off) → after (analysis on).

| Scenario | Nursery CPU % | Phone CPU % | Nursery heap MB | Phone heap MB | Phone DOM nodes | Phone kbit/s |
|---|---|---|---|---|---|---|
| 1 phone | 2.37 → 2.22 → 2.55 | 1.25 → 1.16 → 1.20 | 3.20 → 3.29 → 3.62 | 3.25 → 3.66 → 3.61 | 4100 → 4400 → 4593 | 724 → 727 → 728 |
| 1 phone, night screen | 2.52 → 2.40 → 2.54 | 1.18 → 1.26 → 1.27 | 3.26 → 3.26 → 3.71 | 3.31 → 3.65 → 3.71 | 4112 → 4400 → 4534 | 722 → 712 → 722 |
| 3 phones, night screen | 3.94 → 3.30 → 3.40 | 1.50 → 1.33 → 1.21 | 3.74 → 3.67 → 4.00 | 3.53 → 3.82 → 3.84 | 4186 → 4456 → 4469 | 766 → 757 → 756 |
| 1 phone, Data saver, night screen | 2.33 → 2.43 → 2.42 | 1.25 → 1.23 → 1.27 | 3.36 → 3.54 → 3.53 | 3.41 → 3.74 → 3.64 | 4168 → 4493 → 4440 | 270 → 271 → 271 |

**CPU and bitrate are unchanged** within the spread between runs of the same version. For example, nursery CPU with 3 phones was 4.32 % and 3.56 % in the two "before" runs, and 2.84 % and 3.95 % with analysis on. Sound analysis measured about 0.21 ms per 100 ms frame in the accuracy evaluation, which is about 0.2 % of one core. That is below what these runs can resolve.

**Memory:**
- The phone's heap is about 0.3–0.4 MB higher, from the insight code and the extra Home and Settings markup.
- The nursery's heap is about 0.35 MB higher with analysis on, from its 3-second buffer of frame summaries.
- The phone has about 300 more DOM nodes (the Insights card, context and feedback cards, and Settings › Intelligence).

**Phase 7A (`2026.12.11-2`), one run, analysis off, 11 December 2026, nothing else running:** nursery CPU 2.34 / 2.65 / 3.87 / 2.54 % and phone CPU 1.41 / 1.32 / 1.34 / 1.36 % for the four scenarios above; bitrate 723 / 721 / 737–763 / 273 kbit/s. All within the spread of the runs above: the F32 change only affects the first seconds of a connection. Raw: `docs/evidence/perf-phase7a.json`.

`index.html` is 135.7 KB gzip, up 22.0 KB from 113.7 KB (413.4 KB uncompressed, up from 353.8 KB). Insights are computed only when Care › Insights, Home or the Nightstand is drawn, and reused until the records change or the minute turns over. Routines are checked every 5 seconds on phones. The nursery records episodes and soothing sessions only when the detector's state or the playing sound changes.

## Phase 8: production `2026.12.11-2` vs advanced monitoring `2026.12.13-2`

`tests/perf.py --seconds 60`, two runs of each, alternating before and after, mean shown; all runs valid. 13 December 2026.
- The released version was served from a local copy of `ffdc327` (`LULLO_URL=http://127.0.0.1:8081/`).
- Nothing else was running on the machine.
- The new version's phones use the new default, Automatic quality, which starts at full quality. "Data saver" is the Low mode.
- Raw: `docs/evidence/perf-phase8-*.json`.

| Scenario | Nursery CPU % | Phone CPU % | Nursery heap MB | Phone heap MB | Nursery DOM nodes | Phone DOM nodes | Phone kbit/s |
|---|---|---|---|---|---|---|---|
| 1 phone | 2.63 → 2.35 | 1.42 → 1.29 | 3.39 → 3.58 | 3.58 → 3.67 | 4131 → 4417 | 4402 → 4640 | 738 → 738 |
| 1 phone, night screen | 2.92 → 2.49 | 1.35 → 1.28 | 3.34 → 3.54 | 3.51 → 3.66 | 4117 → 4381 | 4366 → 4640 | 734 → 738 |
| 3 phones, night screen | 4.45 → 4.38 | 1.57 → 1.52 | 3.85 → 4.10 | 3.86 → 3.99 | 4248 → 4564 | 4467 → 4752 | 753 → 754 |
| 1 phone, Data saver (Low), night screen | 2.49 → 2.79 | 1.31 → 1.42 | 3.48 → 3.55 | 3.55 → 3.77 | 4150 → 4418 | 4408 → 4688 | 272 → 268 |

**CPU and bitrate are unchanged** within the spread between runs of the same version (for example, nursery CPU with 1 phone and Data saver was 2.62 % and 2.36 % in the two "before" runs). The nursery's extra work (Automatic quality reads its sender statistics every 4 s; the obstruction check reuses the movement frames twice a second) is below what these runs can resolve.

**Memory:** both heaps are about 0.1–0.25 MB higher, and each page has about 240–320 more DOM nodes (Cameras, picture dialog, quality settings, baby profiles, the new dashboard rows).

`index.html` is 155.9 KB gzip, up 19.6 KB from 136.3 KB (473.5 KB uncompressed, up from 415.0 KB).

**Not measured here:** All cameras with several live tiles on a real phone (battery, heat, memory). The wall-clock multi-camera run below checks memory and live video on this machine only.

## Phase 8 release: `2026.12.13-2` vs `2026.12.16-4`

`tests/perf.py --seconds 60`, two runs of each, alternating, 16 December 2026 (09:12–09:30 UTC). `2026.12.13-2` was served from a local copy of `957f005`. Mean of the two runs; every run valid. Raw: `docs/evidence/perf-1216-*.json`.

| Scenario | Nursery CPU % | Phone CPU % | Phone kbit/s |
|---|---|---|---|
| 1 phone | 2.74 → 2.60 | 1.54 → 1.49 | 728 → 735 |
| 1 phone, night screen | 2.81 → 2.74 | 1.35 → 1.33 | 738 → 729 |
| 3 phones, night screen | 4.50 → 4.52 | 1.52 → 1.48 | 757 → 764 |
| 1 phone, Data saver (Low), night screen | 2.74 → 2.71 | 1.36 → 1.41 | 271 → 273 |

No change beyond the spread between runs of the same version (for example 4.22 % and 4.78 % for 3 phones on `2026.12.13-2`). The release's changes (the frozen-video rebuild, the Automatic fixes and F35) do no work in a steady session.

## Endurance

`tests/endurance.py` runs a scripted night in real time: every minute volume and night-light changes; every 3 minutes fuss → cry → quiet; every 5 minutes a care-log entry and a sound change (white noise, rain, ocean, shush, deep hum, heartbeat); every 7 minutes the phone goes to the background for 20 s; every 10 minutes the second phone reloads and taps Watch the nursery. Night screen on. It samples once a minute.

| Run | Code | Wall-clock duration | Phones | Result |
|---|---|---|---|---|
| 1 | `6305f65` (`2026.12.06-1`, before the independent-review fixes) | **60.1 minutes** | 2 | **PASS**, all 11 checks |
| 2 | `84ff1af` (`2026.12.06-2`, release candidate; the final commit adds only the F27 first-connection retry) | **110.1 minutes** | 2 | **PASS**, all 11 checks |
| 3 | `37307a5` (`2026.12.06-3`; the release candidate `4bd34d8` changes only Data saver in WebKit, which this Chromium run doesn't use) | **240.1 minutes** (4 hours) | 2 | **PASS**, all 11 checks |
| 4 | `37307a5`, as run 3 | **480.1 minutes** (8 hours) | 3 | **PASS**, all 12 checks |
| 5 | Phase 5 `2026.12.06-8` (`index.html` identical to the released file) | **180.1 minutes** (3 hours) | 2 | **PASS**, all 11 checks |
| 6 | Phase 6 `2026.12.08-4` (`a58566c`; `index.html` identical to `523a398`, the final regression) | **60.1 minutes** (1 hour) | 2 | **PASS**, all 11 checks |
| 7a | Phase 7 `2026.12.10-4` (`33e2b70`), sound analysis on | **60.1 minutes** (1 hour) | 2 | **FAIL**: 12 of 13 checks passed. The new cry check failed because of a fault in the check itself (below) |
| 7b | Phase 7 `2026.12.10-4` (`index.html` as in 7a), sound analysis on, cry check fixed | **60.1 minutes** (1 hour) | 2 | **PASS**, all 13 checks |
| 7c | Phase 7A `2026.12.11-2` (`0bbf36d`, with the F32 connection fix), sound analysis on | **60.1 minutes** (1 hour) | 2 | **PASS**, all 13 checks |
| 8 | Phase 8 `2026.12.13-2` (`dbf1845`), sound analysis off (the default) | **60.1 minutes** (1 hour) | 3 | **PASS**, all 13 checks |
| 8b | Phase 8 release `2026.12.16-4` (`67b8574`, merged as `b90dd21`), sound analysis off | **60.1 minutes** (1 hour) | 3 | **PASS**, all 13 checks |

**Run 1 details (60.1 min):**

- Live at all 60 samples: both phones authenticated, video frames advancing; the reloading phone rejoined every 10 minutes (6 times).
- Nursery heap 2.8–3.8 MB (3.34 MB after warm-up → 3.62 MB at the end); phone heap 1.9–2.2 MB; DOM nodes 1,606–1,687. No growth trend.
- Open peer connections on the nursery: 4 (2 per phone) throughout; 1 AudioContext; 5–6 interval timers; at most 1 pending timeout.
- Nursery main-thread CPU 2.4% of one core averaged over the hour. Phone bitrate 610–774 kbit/s. Round trip 0–2 ms (same machine).
- 95 state changes, 12 care-log entries; no script or console errors.

**Run 2 details (110.1 min):**

- Live at all 110 samples: both phones authenticated, video frames advancing; the reloading phone rejoined every 10 minutes (11 times).
- Nursery heap 2.9–3.8 MB (3.41 MB after warm-up → 3.49 MB at the end); phone 1 heap 1.8–2.2 MB; phone 2 (reloads every 10 min) 2.55 → 3.07 MB, within the 1.5× limit; nursery DOM nodes 1,607–1,729, the same at warm-up and at the end.
- Open peer connections on the nursery: 4 throughout; 1 AudioContext; 5–6 interval timers; at most 1 pending timeout.
- Nursery main-thread CPU 2.3% of one core averaged over the run. Phone bitrate 643–778 kbit/s. Round trip 0–5 ms (same machine).
- 171 state changes, 22 care-log entries; no script or console errors.
- It ran at the same time as the final regression runs (machine heavily loaded for part of it).

**Run 3 details (240.1 min, 4 hours):**

- Live at all 240 samples: both phones authenticated, video frames advancing; the second phone reloaded and rejoined every 10 minutes (24 times).
- Nursery heap 2.8–3.8 MB (3.52 MB after warm-up → 3.41 MB at the end); phone heaps 1.8–3.2 MB, each ending within 1.5× of its warm-up value; nursery DOM nodes 1,608–1,741 (1,625 after warm-up → 1,643).
- Open peer connections on the nursery: at most 4; 1 AudioContext; 5–6 interval timers; at most 1 pending timeout. No script or console errors.
- Nursery main-thread CPU **15.5%** of one core, against 2.3% in run 2: runs 3 and 4 shared the 4-core machine for their whole length (5 browser pages streaming video), and the final regressions ran beside them. Compare it only with itself; the leak checks don't depend on it.
- An earlier start of run 3 was stopped after 4 minutes and started again; it is not counted.

**Run 4 details (480.1 min, 8 hours, 3 phones):**

- Live at all 480 samples: all three phones authenticated with video frames advancing and none ever marked lost; the reloading phone rejoined within 60 s each time (every 10 minutes).
- Nursery heap 2.9–3.9 MB (3.72 MB after warm-up → 3.24 MB at the end); phone heaps 1.8–3.4 MB, each ending within 1.5× of its warm-up value; nursery DOM nodes 1,623–1,789 (1,703 after warm-up → 1,789).
- Open peer connections on the nursery: at most 6 (2 per phone); 1 AudioContext; 5–6 interval timers; at most 1 pending timeout. No script or console errors.
- Nursery main-thread CPU 13.2% of one core, on the same shared, loaded machine as run 3 (the Phase 5 regression and a second endurance run ran beside it); compare it only with itself.
- Raw results: `docs/evidence/endurance-480m-37307a5.json`.

**Run 5 details (180.1 min, 3 hours, Phase 5):**

- Live at all 180 samples: both phones authenticated with video frames advancing and neither ever marked lost; the second phone reloaded and rejoined within 60 s every 10 minutes.
- Nursery heap 2.9–3.9 MB (3.22 MB after warm-up → 3.13 MB at the end); phone 1 heap 2.7–3.1 MB (3.04 → 2.91 MB); phone 2 (reloads) 2.7–5.2 MB, ending at 3.17 MB against 3.19 MB after warm-up. Nursery DOM nodes 3,751–3,948 (3,818 after warm-up → 3,752): the Phase 5 page is larger, and it doesn't grow.
- Open peer connections on the nursery: at most 4 (2 per phone); 1 AudioContext; 6–7 interval timers; at most 1 pending timeout. No script or console errors.
- Nursery main-thread CPU 20.8% of one core, on the same shared, loaded machine (the Phase 4 8-hour run and the Phase 5 regressions ran beside it for much of it); compare it only with itself.
- Raw results: `docs/evidence/endurance-180m-phase5-ca55f52.json`.

**Run 6 details (60.1 min, 1 hour, Phase 6 care tracker):**

- A 1-hour run, not a night: it was started at 05:44 and ended at 06:44 UTC on 8 December 2026. The 3-, 4- and 8-hour runs above were made on earlier versions and have not been repeated for Phase 6.
- Every 5 minutes a phone logged a care entry through the Phase 6 diary (`cput`: diaper, formula bottle or note); the nursery's care store held 12 live entries at the end. 91 state changes.
- Live at all 60 samples: both phones authenticated with video frames advancing and neither ever marked lost; the second phone reloaded and rejoined within 60 s every 10 minutes.
- Nursery heap 3.1–4.0 MB (3.15 MB after warm-up → 3.29 MB at the end); phone 1 heap 2.9–3.2 MB (2.90 → 2.97 MB); phone 2 (reloads) 2.9–3.8 MB (3.65 → 3.58 MB). Nursery DOM nodes 3,917–3,955 (3,918 after warm-up → 3,950).
- Open peer connections on the nursery: at most 4 (2 per phone); 1 AudioContext; 8–9 interval timers (the care tracker adds its timer tick and reminder check); at most 1 pending timeout. No script or console errors.
- Nursery main-thread CPU 12.8% of one core; phone bitrate 638–792 kbit/s; round trip 0–5 ms (same machine). CPU figures depend on machine load and page size, so compare them only within a run; the like-for-like comparison is the Phase 6 section above.
- Raw results: `docs/evidence/endurance-60m-phase6-523a398.json`.

An earlier attempt at run 1 was stopped at 17 minutes and discarded: the script didn't tap Watch the nursery after reloading, so from minute 10 only one phone was really being tested. The script now does, and fails the run if a phone doesn't rejoin within 60 s.

**Runs 7a and 7b (Phase 7, sound analysis on):**

- **What they covered:**
  - Two 1-hour runs, not a night. 7a ran from 03:31 to 04:31 UTC and 7b from 04:36 to 05:36 UTC, both on 10 December 2026.
  - The script turned the experimental sound analysis on for the whole run (`--sound-analysis`). It adds two checks:
    - every simulated cry reaches the main phone as Crying;
    - analysis stays on in full mode, and its learning store stays within 60 entries.
- **The fault in 7a's check.** 7a looked at the phone once, 5 s after each simulated cry, and recorded all 20 as missed.
  - A trace showed the nursery's own detector putting the state back to Quiet within about a second.
  - With a sound playing, the fake microphone's beeps fall below the raised lines.
  - The released `2026.12.08-6` does exactly the same with analysis off, so the detector is unchanged.
  - The check now watches for each cry as it arrives, as the e2e tests do. In 7b, all 20 reached the phone.
- **Sound analysis in 7b:** on and in full mode at the end, never slowed or paused by its cost guard. 8 detected episodes and 12 soothing sessions were recorded; 3 learning examples were kept.
- **Monitoring:**
  - Live at all 60 samples in both runs. Both phones were authenticated with video frames advancing, and neither was ever marked lost.
  - The second phone rejoined within 60 s after each reload.
- **Memory (7b):**
  - Nursery heap 3.2–4.2 MB (3.46 MB after warm-up → 3.64 MB at the end).
  - Phone 1 heap 3.0–3.5 MB (3.24 → 3.34 MB).
  - Phone 2, which reloads, 3.1–4.2 MB (3.51 → 4.20 MB, within the 1.5× limit).
  - Nursery DOM nodes 4,097–4,163.
- **Resources:**
  - At most 4 open peer connections on the nursery.
  - 1 AudioContext.
  - 8–9 interval timers and at most 1 pending timeout.
  - No script or console errors.
- **CPU and network:**
  - Nursery main-thread CPU 8.6% of one core (7a: 7.8%).
  - Phone bitrate 636–754 kbit/s; round trip 0–4 ms (same machine).
  - Compare CPU only within a run. The like-for-like comparison is the Phase 7 section above.
- **Raw results:** `docs/evidence/endurance-60m-sa.json` (7b) and `docs/evidence/endurance-60m-sa-run1.json` (7a).

**Run 7c (Phase 7A, `2026.12.11-2`, 60.1 min, 11 December 2026):** the same test on the code with the F32 connection fix, which changes only when the nursery sends its challenge, so the reloading phone's six reconnections (one every 10 minutes) go through the new code.
- All 13 checks pass. Live at all 60 samples; every simulated cry reached the main phone; the reloading phone rejoined within 60 s each time; sound analysis stayed in full mode (11 episodes, 12 soothing sessions recorded).
- Nursery heap 3.52 → 3.96 MB; phone 1 3.15 → 3.34 MB; phone 2 4.10 → 3.87 MB; DOM nodes 4,097–4,162; at most 4 peer connections, 1 AudioContext, 8–9 intervals, at most 1 pending timeout; no errors.
- Nursery main-thread CPU 10.7% of one core. For the first half the `attacks` test group ran beside it on the same 4-core machine (6 of 10 repeated runs), so compare it only with itself.
- Raw results: `docs/evidence/endurance-60m-sa-phase7a.json`.

**Run 8 (Phase 8, `2026.12.13-2`, 60.1 min, 14 December 2026, 00:00–01:00 UTC, nothing else running), all 13 checks pass:**
- **Monitoring:** live at all 60 samples. Every simulated cry reached the main phone as Crying. All three phones stayed connected, and the reloading phone rejoined within 60 s each time.
- **Memory:**
  - nursery heap 4.24 → 4.29 MB, DOM nodes 4,374–4,413;
  - phones 3.26 → 3.45, 4.22 → 4.38 and 3.24 → 3.43 MB.
- **Leaks:** at most 6 peer connections (2 per phone: video and data), 1 AudioContext, 9–10 interval timers, at most 1 pending timeout. No errors.
- **CPU and bitrate:**
  - nursery main-thread CPU 15.6 % of one core with three phones streaming (earlier runs had two phones), so compare it only with itself;
  - phone 1 at 636–753 kbit/s in Automatic.
- **Raw:** `docs/evidence/endurance-60m-3phones-phase8.json`.

**Run 8b (16 December 2026, 07:40–08:40 UTC, `2026.12.16-4`, the released version), all 13 checks pass:**
- **Monitoring:** live at all 60 samples; every phone stayed connected, and the reloading phone rejoined within 60 s each time; every simulated cry reached the main phone as Crying.
- **Memory:** nursery heap 3.49 → 3.78 MB, DOM nodes 4,412 → 4,375; phones 3.28 → 3.51, 4.18 → 3.78 and 3.21 → 3.42 MB.
- **Leaks:** at most 6 peer connections, 1 AudioContext, 9–10 interval timers, at most 1 pending timeout. No errors.
- **CPU:** nursery main-thread CPU 18.1 % of one core (run 8: 15.6 %). The short `perf.py` comparison below shows no difference between `2026.12.13-2` and `2026.12.16-4`, so this is read as run-to-run spread on a shared machine, not a change. Phone 1 at 692–768 kbit/s.
- **Raw:** `docs/evidence/endurance-60m-3phones-2026.12.16-4.json`.

### Multi-camera endurance (Phase 8)

`tests/endurance-grid.py --minutes 30 --cameras 3` pairs three nurseries with one phone as cameras 1–3, then opens All cameras (three live tiles, tablet-sized page) for real, unaccelerated time. Every minute:
- one camera in turn goes Fussing then Crying and back to Quiet;
- one camera in turn changes streaming quality (Low, Standard, High, Audio only, Automatic), so up to three cameras are in Audio only at once;
- every 6 minutes one tile reloads and must reconnect by itself.

Every minute it also samples video, states, memory and connections.

| Run | Code | Wall-clock duration | Cameras | Result |
|---|---|---|---|---|
| G1 | `2026.12.13-2` (`f2e752f`) | **30.1 minutes** | 3 | **FAIL**, 14 of 16 checks; both failures were faults in the new script (below) |
| G2 | `2026.12.13-2` (`f347e1e`, script fixed; `index.html` unchanged) | **30.1 minutes** | 3 | **PASS**, all 17 checks |
| G3 | `2026.12.16-4` (`67b8574`, the released version) | **30.1 minutes** | 3 | **PASS**, all 17 checks |

**Run G1 (13 December 2026):** the two failures were the script's, not the app's.
- "Video kept advancing" failed whenever more than one camera was in Audio only. The script tracked only one. In all 30 samples, a tile had no video exactly when its nursery was in Audio only.
- One of 30 cries didn't show as Crying on its tile within 6 s, although the alarm sounded. The script forced the state without clearing the detector's counters. After 20 quiet seconds, the nursery's next once-a-second decision is Quiet, so it undid the forced cry. The e2e tests have always cleared those counters first. A short run with added diagnostics reproduced it at minute 2 and showed the nursery back at Quiet, with a healthy tile.
- The script now clears the counters and takes Audio-only cameras from each nursery's own setting. It also gained a check that no video reaches an Audio-only tile.
- Raw: `docs/evidence/endurance-grid-30m-3cams-run1.json`.

**Run G2 (13–14 December 2026, 23:30–00:00 UTC), all 17 checks pass:**
- **Cries:** all 30 showed on their own tile within 6 s, never on another tile, and All cameras sounded the alarm for every one.
- **Video and states:** video advanced on every tile at every sample, except tiles in Audio only. Those received no video: 10 samples, with up to three cameras in Audio only at once. Every tile reported Quiet or Fussing at every sample.
- **Reloads and quality:** all 5 tile reloads reconnected within 60 s, and all 30 quality changes reached their nursery.
- **Memory:** All cameras heap 7.02 → 7.66 MB (range 6.65–7.84), DOM nodes 18,767 → 19,923. Nursery heaps 3.68 → 3.78, 3.18 → 3.47 and 3.74 → 3.67 MB. Each nursery kept exactly one phone connected throughout.
- **CPU and errors:** the All cameras page used 3.7 % of one core of main-thread CPU (same-origin tiles share its renderer). No script or console errors.
- **Raw:** `docs/evidence/endurance-grid-30m-3cams.json`.

**Run G3 (16 December 2026, 08:40–09:10 UTC, `2026.12.16-4`), all 17 checks pass:** every cry on its own tile within 6 s and never on another, the alarm for every cry, video advancing on every tile except those in Audio only (which received none), every tile connected at every sample, every reloaded tile back within 60 s, every quality change delivered, no errors. All cameras heap 7.26 → 7.11 MB, DOM nodes 19,473 → 20,819; nursery heaps 3.96 → 3.61, 3.59 → 3.87 and 3.89 → 4.05 MB; All cameras main-thread CPU 4.8 % of one core. Raw: `docs/evidence/endurance-grid-30m-3cams-2026.12.16-4.json`.

**Not shown by these runs:** battery, heat and memory with several live tiles on a real phone or tablet; real Wi-Fi.

### Not run here

- Runs 3 and 4 were started as detached jobs, which this environment let run past 2 hours. To repeat them on any computer with the repository:

```bash
npm ci && pip install playwright && python -m playwright install chromium
```

```bash
npx peerjs --port 9000 --host 127.0.0.1 &
```

```bash
python3 -m http.server 8080 --bind 127.0.0.1 &
```

```bash
python3 tests/endurance.py --minutes 240 --phones 2
```

```bash
python3 tests/endurance.py --minutes 480 --phones 3
```

  The two servers must keep running for the whole run; keep the computer awake. Results go to `tests/out/endurance-<minutes>m.json`.
- A real overnight run on the iPad and iPhone is manual test 9 in `docs/MANUAL_DEVICE_TESTING.md`: it also covers heat, battery, iOS power management and screen lock, which this harness can't.

Raw results: `docs/evidence/endurance-60m-6305f65.json`, `docs/evidence/endurance-110m-84ff1af.json`, `docs/evidence/endurance-240m-37307a5.json`, `docs/evidence/perf-prod-2026.12.04-3.json`, `docs/evidence/perf-rc-2026.12.06-2.json`.

## How to repeat

```bash
python3 tests/perf.py --seconds 60 --label after
```

Point it at another copy with `LULLO_URL=http://127.0.0.1:8091/ LULLO_PEER=127.0.0.1:9011` (a static server and a PeerJS server for that copy). Compare `tests/out/perf-<label>.json` files from the same machine only.
