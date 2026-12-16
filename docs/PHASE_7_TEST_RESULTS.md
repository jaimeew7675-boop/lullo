# Phase 7 test results

Final regression on `0bbf36d` (version `2026.12.11-2`: Phase 7 plus the Phase 7A connection fix, F32), branch `phase-7-intelligence`, 11 December 2026. **Released** the same day (jaimeew7675-boop/lullo#9, merged as `ffdc327`; see "Release record"). **Not verified on physical devices.** The Phase 7 results from 10 December (`2026.12.10-4`) are kept below where they still apply. These are automated browser tests on Linux:
- fake cameras and microphones
- local PeerJS and static servers
- made-up care entries
- synthetic, generated sounds

**They are not real-device tests, and no real infant recording was used.** No iPhone, iPad or Android device has run this version (see `docs/MANUAL_DEVICE_TESTING.md`, test 13). Phone and tablet sizes are Chromium emulation. Lullo is not a medical device and does not monitor breathing.

## Summary

| Run | Command | Result |
|---|---|---|
| Playwright Chromium, every group, on `2026.12.11-2` | `CHROME=/opt/pw-browsers/chromium bash tests/run.sh` | **520/520**: `attacks` 75 (57 before, plus 8 for a lost challenge and 10 for a channel that opens twice), `intel` 84, `care` 88, every other group as before. No `NOTE` lines. On `2026.12.10-4` it was 501/502, the failure being F32 |
| Live test through the real PeerJS cloud | `python3 tests/e2e.py live`, local copy and then the live site after release | **7/7** both times on `2026.12.11-2`; the release check workflow on `main` (`ffdc327`) was green |
| CI | GitHub Actions `tests` workflow | Green on the final pull-request commit and on `main` at `ffdc327` (all three jobs). Earlier pull-request runs: see [CI cross-browser stalls](#ci-cross-browser-stalls-open) |
| Connection stress under CPU load (not in the repository; F32) | connect → challenge → refusal, 6 busy loops on 4 cores | **0 of 300** connections without a challenge on `2026.12.11-2`; 6–10 per 200–250 before the fix, 7 of 200 on Phase 6 (`2026.12.08-6`). See [F32](#f32-a-connection-that-stalled-before-the-challenge-root-cause-found-and-fixed-phase-7a) |
| `attacks` group repeated | `bash tests/run.sh attacks`, 10 times on `2026.12.11-2` | **10 of 10 runs passed 75/75**, no `NOTE` lines; runs 5–10 with a 60-minute endurance test running at the same time. Before the fix (`2026.12.10-4`): 35 of 39 runs passed, 4 hit F32 |
| Cross-browser pairs (Chromium, Firefox, WebKit), with a care check and a Phase 7 check in every pair | `bash tests/run.sh compat` on `2026.12.11-2` | **182/182**, all 8 engine pairs. In each pair, sound analysis runs on the nursery's engine, a detected episode reaches the phone and Insights draws it. axe-core is clean on Care › Insights in Firefox and WebKit. CI's cross-browser job failed once on this code: a WebKit phone page's `reload()` in Playwright timed out after 30 s ("Chromium nursery + WebKit phone: ran to the end"); every check before it passed, and the same job passed in the other CI run of the same commit. Locally that pair then passed 5 more times out of 5 (21/21 each). The CI re-run of that job passed. The same reload timeout happened once before Phase 7A (`d3bcf88`). See [CI cross-browser stalls](#ci-cross-browser-stalls-open). |
| Sound analysis accuracy, held-out synthetic test set (170 clips, run once with frozen weights) | `tools/sound-eval.py` | See below and `docs/INTELLIGENCE_ACCURACY.md` |
| CSP hashes | `python3 tools/csp-hash.py --check` | Up to date (on `0bbf36d`, `2026.12.11-2`) |
| Vendored libraries byte-identical to npm, SRI hashes | `npm ci`, then `python3 tools/verify-vendor.py` | Pass on `2026.12.11-2`: peerjs 1.5.5 and qrcode-generator **1.5.2** (merged from `deps-qrcode-1.5.2`) byte-identical to npm, SRI matches. `qrcode.js` in 1.5.2 is byte-identical to 1.4.4 (sha256 `18ae399f…1780`, checked against `npm pack`), so the served file and its hash are unchanged |
| Secret scan, tracked files and full history | `python3 tools/secret-scan.py --history` | No secrets found (`2026.12.11-2`) |
| `npm audit` | `npm audit` | 0 vulnerabilities (`2026.12.11-2`, after the qrcode merge) |
| Performance, before and after | `tests/perf.py` | Released `2026.12.08-6` against `2026.12.10-2` with analysis off and on, 2 alternating runs each, every run valid. No measurable CPU change on the nursery or phones; phone heap about 0.3–0.4 MB higher, nursery about 0.35 MB higher with analysis on; bitrate unchanged. Page +22.0 KB gzip (135.7 KB). Details: `docs/PERFORMANCE_REPORT.md`. On `2026.12.11-2` (one run, analysis off, 11 December): nursery CPU 2.34 / 2.65 / 3.87 / 2.54 %, phone 1.32–1.41 %, bitrate 723 / 721 / 737–763 / 273 kbit/s for the four scenarios, all within the spread of the earlier runs (`docs/evidence/perf-phase7a.json`) |
| Endurance, real time, sound analysis on | `tests/endurance.py --minutes 60 --phones 2 --sound-analysis` | **13/13** on `2026.12.11-2` (run 7c, 60.1 minutes of real time, 2 phones; the reloading phone reconnected through the new challenge code each time). Earlier on `2026.12.10-4`: run 7b 13/13; run 7a failed only its own faulty cry check, since fixed. Details: `docs/PERFORMANCE_REPORT.md` |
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

## F32: a connection that stalled before the challenge (root cause found and fixed, Phase 7A)

**Symptom.** Now and then a new connection got no challenge (`chal`) from the nursery. In the tests the next check failed (5 of 40 `attacks` runs before Phase 7A); a real phone would have waited until it rebuilt the connection, 12–15 s later.

**How it was found.** A stress script (not in the repository) repeats the `attacks` group's connect → challenge → refusal cycle, and on a miss records both sides: the nursery's connection table, `getStats` message counters for the data channel, every `RTCDataChannel.send`, and a wrapped `RTCPeerConnection` that logs each state change and who called `close()`. On an idle machine it never missed (300 cycles). On the same 4-core machine with six busy-loop processes (CPU load, nothing else changed) it missed regularly. There were two causes, both in Chromium 158's WebRTC with PeerJS 1.5.5:
- **A: the first message is lost.** The nursery sent the challenge in the moment the channel reported "open". `send` returned without an error, but the nursery's `messagesSent` stayed 0 and the phone's `messagesReceived` stayed 0. A probe sent seconds later on the same channel arrived.
- **B: "open" fires twice.** On some connections the nursery's data channel fired `open` twice. PeerJS passes both on. The nursery's handler took the second for a new connection from a peer id it already held and closed the connection, its own.

**Phase 6 had the same problem.** The handler and the immediate send were unchanged since protocol 2. `2026.12.08-6` (production until 11 December 2026) under the same load: 7 misses in 200 cycles. The new double-open test (below) also fails on `2026.12.08-6`: the challenge arrives, then the nursery closes the connection.

**Fix (nursery only, `2026.12.11-2`).** The challenge goes out 100 ms after "open" and again at about 0.8, 2.3 and 5.3 s until the phone answers, always the same challenge (same nonce and key). Phones have answered only the first challenge they see since protocol 2, so repeats change nothing in the handshake. A repeated "open" on the same connection is ignored. A new connection may replace an entry whose own connection is already closed; one whose connection is still open is refused, as before. Nothing new is sent before authentication. The 10 s watchdog and the four unauthenticated slots are unchanged.

**Measurements under the same load (connect, challenge, refusal; 6 busy loops on 4 cores):**

| Code | Cycles | No challenge |
|---|---|---|
| Phase 6 `2026.12.08-6` (production at the time) | 200 | 7 |
| Phase 7 `2026.12.10-4` | 250 / 200 / 200 / 250 | 10 / 9 / 6 / 9 |
| Variant: send at "open", repeat if unanswered | 250 | 2 (cause B), 5 more recovered by a repeat |
| `2026.12.11-1`: first send after 100 ms, repeats (cause A fixed) | 300 | 7 (all cause B) |
| **`2026.12.11-2`: also ignores a repeated "open"** | **300** | **0**, and no challenge later than 0.6 s |

**Tests (in `attacks`, so in every `npm test` and CI run):**
- "A lost first challenge (F32)": a test-side script drops the first challenge on every nursery channel. The repeat must arrive within about a second; every repeat must be identical; repeats must stop once the phone answers; only `chal` and `wait` may arrive before approval; a real phone must reach Accept in under 10 s and get live video.
- "A data channel that opens twice (F32)": a test-side script fires `open` a second time on every nursery channel. Three attacker connections must stay up with only the challenge, and still be refused as unknown; a real phone must pair and get live video. On `2026.12.11-1` this test failed 11 of 13 checks; on `2026.12.11-2` it passes.
- The `fresh()` helper no longer reconnects after a missing challenge (the Phase 7 workaround is gone): a missing challenge fails the run, with both sides' state printed.

**Not verified on real devices.** This was found and measured in Chromium on Linux. Whether Safari on iOS shows either cause is unknown; the fix is harmless there either way. Device check: `docs/MANUAL_DEVICE_TESTING.md` 13.13.

## CI cross-browser stalls (open)

**Status: open, carried into Phase 8.** Tests only: this concerns CI's cross-browser job, not the app. Not caused by the Phase 7A change as far as the evidence goes, and not reproduced here; recorded so it isn't lost.
- **What happened.** In 2 of the 7 CI cross-browser job runs that completed on Phase 7A commits (one of them a re-run) (`4a9852f` and `7bdccd6`, both pull-request runs), the job stopped making progress in "Firefox nursery + WebKit phone", right after "phone shows Crying" passed, until CI cancelled it at its 40-minute limit. No check failed; one of the test driver's calls into a page never returned. The push runs of the same two commits passed, and the merge tested by a pull-request run is identical to the branch.
- **Not reproduced.** Locally, that pair passed in every run: 6 runs on their own and 3 full cross-browser runs (21/21 each time). Before 7A, 20 Phase 7 cross-browser runs completed in CI with no stall: 19 passed, and 1 failed with the WebKit reload timeout (`d3bcf88`). The other runs were cancelled when a newer push superseded them.
- **Why the change is unlikely to be the cause.** Phase 7A changes only what the nursery does in the first seconds of a connection, and here the phone had been connected for minutes. The stalled step runs the Firefox nursery's state change and the WebKit phone's view, which Phase 7A doesn't touch.
- **What changed in the test.** Every call `tests/compat.py` makes into a page now has a limit (20 s; 60 s for axe-core). Closing the browsers after a pair also has a limit. A page that stops answering now fails that pair with "… did not answer within 20 s" and names the engine, and the other pairs still run. A hang still fails, so nothing is loosened. Locally, all 8 pairs passed 182/182 with the limits in place.
- **Since then.** 4 CI runs of the `tests` workflow completed with the limits in place without a stall: the final pull-request commit (`7e438f4`, push and pull-request runs), `main` at `ffdc327` after the merge, and `6444ee0`.
- **Still to do (Phase 8).** Read the next CI failure, if there is one, to find which engine's page stops answering.

## Release record

| Item | Value |
|---|---|
| Version on the live site | `2026.12.11-2`, released 11 December 2026 |
| Pull request and merge | jaimeew7675-boop/lullo#9, squash-merged into `main` as `ffdc327`; GitHub Pages served it about a minute later |
| `tests` workflow on `main` (`ffdc327`) | green (end-to-end, security, accessibility and mobile; cross-browser; supply chain, secrets and CSP) |
| Release check workflow (live test against the site) | green on `ffdc327` |
| Live test by hand against the live site | 7/7 |
| Physical devices | not tested (`docs/MANUAL_DEVICE_TESTING.md`, tests 1–13 all NOT VERIFIED) |

## Earlier runs

- **Full regression on `2026.12.10-2`** (`9f21f52`): **500/500**.
- **`intel` on `2026.12.10-4`**: the "Crying ended" card check timed out. The fake microphone's beeps kept the detector on Fussing, which hides the card. The test now silences the nursery's microphone track for that section and turns it back on afterwards. That changes the sound the detector hears, not what the app does or how health is reported. `intel` then passed 84/84 twice, and again in the final full run.

- **`intel` development runs** on `2026.12.10-1`: failures as listed above, each fixed. The final `intel` run on `2026.12.10-1` passed 81/81.
- **`ui` and `care`** on `2026.12.10-1`: `care` passed in full; `ui` had 3 failures (the preferences check, and contrast in the light and night themes), all fixed.
- **First full regression** on `e65d4fe` (`2026.12.10-1`): stopped by a container restart. Before that, 1 failure (the `a11y` switch names, above) and no others in the groups it reached.
- **Cross-browser run** on `35a1699`: the new Phase 7 check failed in every pair because it looked for the wrong word (above). Every other check passed (107 before it was stopped). The rerun with the corrected check passed 182/182.
