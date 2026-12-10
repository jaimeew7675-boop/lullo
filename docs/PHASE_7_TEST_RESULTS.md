# Phase 7 test results

Final regression on `33e2b70` (version `2026.12.10-4`, the code in the pull request), branch `phase-7-intelligence`, 10 December 2026. These are automated browser tests on Linux:
- fake cameras and microphones
- local PeerJS and static servers
- made-up care entries
- synthetic, generated sounds

**They are not real-device tests, and no real infant recording was used.** No iPhone, iPad or Android device has run this version (see `docs/MANUAL_DEVICE_TESTING.md`, test 13). Phone and tablet sizes are Chromium emulation. Lullo is not a medical device and does not monitor breathing.

## Summary

| Run | Command | Result |
|---|---|---|
| Playwright Chromium, every group (includes the new `intel` group) | `CHROME=/opt/pw-browsers/chromium bash tests/run.sh` | **501/502**: `intel` 84, `care` 88, other groups 329 of 330. The one failure, "a wrong invite code is denied" in `attacks`, was a test connection that closed before the nursery's challenge (see [Intermittent: a test connection closes before the challenge](#intermittent-a-test-connection-closes-before-the-challenge)). The earlier full run on `2026.12.10-2` passed 500/500 |
| `attacks` group repeated, after the full run | `bash tests/run.sh attacks`, 39 times | 35 of 39 runs passed 57/57. 4 hit the same intermittent connection problem |
| Cross-browser pairs (Chromium, Firefox, WebKit), with a care check and a Phase 7 check in every pair | `bash tests/run.sh compat` (here on `35a1699`, version `2026.12.10-2`; CI's cross-browser job ran it again on the pull request at `2026.12.10-4` and passed) | **182/182**, all 8 engine pairs. In each pair, sound analysis runs on the nursery's engine, a detected episode reaches the phone and Insights draws it. axe-core is clean on Care › Insights in Firefox and WebKit |
| Sound analysis accuracy, held-out synthetic test set (170 clips, run once with frozen weights) | `tools/sound-eval.py` | See below and `docs/INTELLIGENCE_ACCURACY.md` |
| CSP hashes | `python3 tools/csp-hash.py --check` | Up to date (on `33e2b70`, `2026.12.10-4`) |
| Vendored libraries byte-identical to npm, SRI hashes | `python3 tools/verify-vendor.py` | Pass: peerjs 1.5.5 and qrcode-generator 1.4.4 byte-identical to npm, SRI matches. An earlier run failed only because the local `node_modules` still held qrcode-generator 1.5.2 from the Dependabot branch; after `npm ci` it passed |
| Secret scan, tracked files and full history | `python3 tools/secret-scan.py --history` | No secrets found |
| `npm audit` | `npm audit` | 0 vulnerabilities |
| Performance, before and after | `tests/perf.py` | Released `2026.12.08-6` against `2026.12.10-2` with analysis off and on, 2 alternating runs each, every run valid. No measurable CPU change on the nursery or phones; phone heap about 0.3–0.4 MB higher, nursery about 0.35 MB higher with analysis on; bitrate unchanged. Page +22.0 KB gzip (135.7 KB). Details: `docs/PERFORMANCE_REPORT.md` |
| Endurance, real time, sound analysis on | `tests/endurance.py --sound-analysis` | 60.1 minutes of real time with 2 phones and analysis on: **all 13 checks pass** (run 7b). Every simulated cry reached the phone, monitoring stayed live at all 60 samples, analysis stayed in full mode, no leaks or errors. The first run (7a) failed only its cry check, which looked once 5 s after each cry while the nursery's own detector had already returned to Quiet, as the released version also does; the check was fixed and the run repeated. Details: `docs/PERFORMANCE_REPORT.md` |
| Lint of the inline script (ESLint 9, recommended rules, browser globals) | (not in the repository) | 0 problems apart from the `peerjs` global the vendored library defines |

## The `intel` group (84 checks)

What it covers, against a real nursery and real paired phones (owner, parent, viewer, and a phone running the released Phase 6 page):

- **Sound analysis is not in charge.**
  - It is off by default.
  - Only an owner can turn it on. A parent's `sactl`, malformed commands and extra keys change nothing.
  - With it on, crying still reaches every phone from the cry detector.
  - Phones learn its state through `sai`.
  - A nursery reloaded with analysis on and a learned room starts normally (F31).
- **Detected episodes.**
  - An episode is recorded when crying ends and synced to phones.
  - The context card shows recent care while crying is detected, says it isn't the reason, and leaves the crying status on screen.
  - "What happened?" saves outcomes and a "not crying" mark.
  - Malformed feedback, feedback on a record that isn't an episode, and `__proto__` keys are refused.
  - Phones can't create or rewrite `epi` or `sth` records (`kind`).
  - A burst of 60 feedback messages is cut to 20.
  - A viewer gets no episodes or insights and is refused feedback and settings.
- **Soothing sessions.** A sound played for 10 s or more is recorded, with who started it; one stopped within 10 s isn't. Soothe shows what was used, with the correlation caveat. The volume is never raised.
- **Insights from recorded sleep.**
  - The nap estimate shows "Learning your routine" until there is enough sleep recorded.
  - With a week of naps it gives an estimated window with confidence and sources. The window matches the recorded awake windows (85–100 min).
  - Shifting the estimate moves it by 15 minutes. It can be turned off on one phone.
  - Bedtime is 7:30 pm from recorded nights. The comparison columns show yesterday, the last 7 days, the 7 days before and the last 30 days.
  - Labels say Recorded, Detected and Estimated.
- **Edge cases.**
  - Missing days are averaged over days with sleep recorded (3 of 7).
  - Bedtimes either side of midnight stay together.
  - Across the daylight-saving change (America/New_York, 8 March 2026), bedtimes keep their local clock time and awake windows use the real elapsed time.
  - Sleep is never inferred: no sleep record comes from detection.
- **Weekly report.** It lists feeds, sleep, diapers, tummy time, crying and soothing with changes. The CSV is made on the phone. It has no judgement words, and it prints with the not-a-medical-device statement.
- **Routines.**
  - Suggestions come from history and are added only after Review and Save; Review fills the time from the records.
  - A due routine shows with Snooze and Dismiss, which are kept per phone.
  - Bad routine values are refused.
  - The nursery marks a routine as reminded when it is due.
  - Routine reminders can be turned off on one phone.
- **Deletion.**
  - Deleting an episode deletes what was learned from it.
  - Clear intelligence history deletes episodes, soothing sessions and learning on the nursery and every phone, and keeps care entries. No copy is left in the nursery's `localStorage`.
  - Episodes and sessions expire after at most 90 days (less with shorter retention); routines stay.
- **Older versions:** a Phase 6 phone (the released page, served from `tests/fixtures/`) pairs with this nursery, keeps working and skips the new record kinds.
- **Layout and accessibility.** At 320 px, Insights, Routines and Settings don't scroll sideways. axe-core is clean on Insights (dark, light, night), Routines, Settings › Intelligence and Home with Insights.
- **Monitoring and errors.** Video and sound levels carried on throughout, with no console errors on the nursery or any phone.

## Sound analysis accuracy (synthetic)

Full method and per-class results: `docs/INTELLIGENCE_ACCURACY.md`. Held-out synthetic test set, 170 clips, 60 with crying, weights frozen before it was generated:

| | Precision | Recall | False-positive rate | False-negative rate |
|---|---|---|---|---|
| Existing cry detector, Crying alert | 0.526 | 0.833 | 0.409 | 0.167 |
| Sound analysis verdict, cry-like (experimental) | 1.000 | 0.983 | 0.000 | 0.017 |

These clips come from Lullo's own generator, so the figures are optimistic and say nothing reliable about real babies. Sound analysis stays experimental and off by default.

## Bugs found by the tests and fixed

Each was fixed in the app or the test, and the affected groups were rerun. No check was removed or loosened.

| Found by | Problem | Kind | Fix |
|---|---|---|---|
| Code review during Phase 7 | The nursery's sound analysis card used a date helper before it was defined. With analysis on and a room learned, the nursery script would stop on reload (F31) | App bug (nursery, never released) | The card formats the date itself; `intel` reloads a nursery in that state |
| `intel` (axe at 320 px) | Below 380 px the live toolbar's labels were hidden with `display:none`, so the buttons had no accessible names | App bug (phone, since Phase 5) | Visually hidden instead |
| `intel` (axe, light and night themes) | The Detected label's colour failed contrast | App bug (phone) | Uses the default badge colours |
| `intel` (axe) | The scrollable comparison tables couldn't be reached by keyboard | App bug (phone) | Focusable regions with names |
| `intel` (320 px) | The weekly report's date bar was 329 px wide on a 320 px screen | App bug (phone) | Shorter dates; the comparison note on its own line |
| `a11y` (existing) | The five Settings › Intelligence switches were named with `aria-labelledby`. That is valid, but the check of visible controls counts only `aria-label`, text, labels, title and placeholder. | App consistency (phone) | `aria-label`, as every other switch uses; the check is unchanged |
| `ui` (existing) | The preferences check expected the Phase 6 Home cards and preferences | Test out of date | Expects the Insights card and the `ai` preferences, including hostile values being cleaned |
| `intel` | Text checks read `innerText`, which follows CSS upper-casing; ids starting with a digit weren't quoted in selectors; the print stub left the page in print mode | Test bugs | `textContent`, quoted selectors, `afterprint` dispatched |
| `intel` | The "Crying ended" card hides again if the fake microphone's beeps make the detector report fussing, so a click could miss it | Test timing | Waits for the card and retries up to 4 times |
| Screenshot review | After a night waking (here at 1:39 AM), Insights and the Nightstand showed "Next nap window about 3:07 AM – 3:17 AM", applying daytime awake windows to the night | App bug (phone) | No nap window after a night sleep that ended between 8 pm and 5 am; the card says nap windows are estimated for the daytime. `intel` checks a night waking and a morning wake-up with fixed dates |
| Screenshot review | "Yesterday" showed a typical wake-up of 4:04 PM. Wake-ups were measured from 4 am, so a night that ended at 1:38 AM counted as the following night, and the median of 1:38 AM and 6:30 AM came out in the afternoon | App bug (phone) | Wake-ups are measured from noon, like bedtimes; `intel` checks 1:38 AM and 6:30 AM |
| Screenshot review | "6:30 AM – 6:30 AM" when every recorded night was the same; the nursery card read "high confidence Room not learned yet" | Wording (phone, nursery) | One time ("about 6:30 AM"); a full stop |
| compat (new Phase 7 check) | The check looked for the word "Detected", but the episodes card says "Crying and fussing (detected)" | Test bug | Looks for the heading and the episode count line |
| Endurance run 7a | The cry check looked at the phone once, 5 s after each simulated cry. With a sound playing, the nursery's own detector had already put the state back to Quiet, since the fake microphone's beeps are below the raised lines. The released version does exactly the same, so the detector is unchanged | Test bug | The check now watches for each cry as it arrives; run 7b passed |

## Intermittent: a test connection closes before the challenge

**What happens.** Now and then, a test connection from `tests/attacker.html` to the nursery closes before the nursery sends its challenge (`chal`). The check that follows then has nothing to judge. It happened once in the final full run ("a wrong invite code is denied"). In 39 more runs of the `attacks` group it happened 4 times:
- run 3: "a phone running the old protocol is told to update" failed;
- run 14: "a valid invite still needs approval" failed with only `closed` in the log;
- runs 26 and 27: the new diagnostic itself stopped on a script error, since fixed.

It hit different checks each time, and none of them can pass without the challenge. 35 of the 39 runs passed 57/57.

**What changed.** The checks are unchanged. The `fresh()` helper now waits for the challenge. If a connection closes without one, the helper prints a `NOTE` line and connects again, up to twice, as a real phone does (it reconnects every 12 s). The `NOTE` line says whether the nursery still held an entry for that peer id.

**Not yet known.** I haven't found the cause. After the fix, 12 runs passed without hitting it, so no `NOTE` line has been captured yet.
- **One possible cause:** the nursery closes a new connection from a peer id it still holds.
- **Another:** WebRTC set-up failing on a busy machine.

**Why this doesn't affect the security result.** A failed set-up never gives an attacker anything. The nursery sends nothing before the challenge.

**Not checked:** whether the released Phase 6 code does the same. A real phone that hits this would see one slow connection and retry.

## Earlier runs

- **Full regression on `2026.12.10-2`** (`9f21f52`): **500/500**.
- **`intel` on `2026.12.10-4`**: the "Crying ended" card check timed out. The fake microphone's beeps kept the detector on Fussing, which hides the card. The test now silences the nursery's microphone track for that section and turns it back on afterwards. That changes the sound the detector hears, not what the app does or how health is reported. `intel` then passed 84/84 twice, and again in the final full run.

- **`intel` development runs** on `2026.12.10-1`: failures as listed above, each fixed. The final `intel` run on `2026.12.10-1` passed 81/81.
- **`ui` and `care`** on `2026.12.10-1`: `care` passed in full; `ui` had 3 failures (the preferences check, and contrast in the light and night themes), all fixed.
- **First full regression** on `e65d4fe` (`2026.12.10-1`): stopped by a container restart. Before that, 1 failure (the `a11y` switch names, above) and no others in the groups it reached.
- **Cross-browser run** on `35a1699`: the new Phase 7 check failed in every pair because it looked for the wrong word (above). Every other check passed (107 before it was stopped). The rerun with the corrected check passed 182/182.
