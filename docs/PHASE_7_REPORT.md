# Phase 7 report: Lullo Intelligence

Version `2026.12.11-2` (Phase 7 `2026.12.10-4` plus the Phase 7A stabilization), built on `2026.12.08-6` (`main` at `d223f5a`).

- **Implemented:** everything below, on branch `phase-7-intelligence`.
- **Released:** on 11 December 2026 with the owner's approval (jaimeew7675-boop/lullo#9, merged as `ffdc327`); see "Release record". The preview was not published.
- **Verified on physical devices:** no. Real-device tests are still outstanding (below).

Lullo is not a medical device and does not monitor breathing. Phase 7 makes no diagnosis and doesn't detect emergencies. It makes no claim about SIDS, doesn't explain why a baby cries, and doesn't replace an adult watching the baby. It shows observations and estimates from what caregivers record and what the existing detector hears, each one labelled as such.

**The evidence in this report comes from automated browser tests on Linux and from synthetic recordings.** The tests used Chromium, Firefox and WebKit through Playwright, fake cameras and microphones, made-up care entries, and generated sounds. **No physical iPhone, iPad or Android device has run this version, and no real infant recording has been analysed.** Everything that depends on either is listed under "Remaining real-device testing" and "Known limitations".

## Executive summary

- **On the device only.** There is no AI service, account, cloud processing, analytics or subscription; nothing new leaves the house. The work is plain statistics: medians, ranges, counts and a small scoring function with fixed weights.
- **The cry detector is unchanged and stays in charge.** It alone decides Quiet, Fussing and Crying, every chime, the lost-connection alarm and every locked-phone alert. It was refactored into pure functions so the evaluation runs exactly the same code; the earlier test groups pass unchanged.
- **Sound analysis (experimental, off by default).** An owner can turn on a labeller on the nursery. It sorts sounds into cry-like, talking or TV, music, steady noise or unclear, learns the room's background, and learns from "not crying" answers. It only labels sounds and can't mute or delay an alert.
  - On a held-out synthetic test set, its verdicts were precision 1.00 and recall 0.98.
  - On the same set, the existing detector's crying alert was precision 0.53 and recall 0.83.
  - All of these are synthetic, made by the same generator as the development data, so they are optimistic. They say nothing reliable about real babies ([INTELLIGENCE_ACCURACY.md](INTELLIGENCE_ACCURACY.md)).
- **Insights on the phone** are worked out from the care diary each time and never stored:
  - an estimated nap window (a range, with confidence and sources; "Learning your routine" until there is enough; adjustable and can be turned off)
  - typical bedtime and waking
  - sleep compared across days and weeks, from recorded sleep only
  - soothing summaries, with the note that correlation isn't causation
  - detected crying and fussing episodes, with "What happened?"
  - a weekly report (CSV or print)
  - the care context while crying is detected, labelled "not the reason for crying"
- **Routines:** morning, bedtime, feeding, pumping, tummy time, bath, handoff or custom. Suggestions from records are applied only after review. Snooze and Dismiss work per phone. An optional locked-phone alert carries no details. The app explains what a browser can't do while closed.
- **Settings › Intelligence:** per-phone switches, a review of what is used, and the estimate shift. Owners can also turn sound analysis on or off, learn the room, reset what it learned, and clear intelligence history. Deleting records deletes what was learned from them; nothing derived is kept on phones.
- **Security:** three new messages and three new record kinds, each with a schema, a permission, limits and tests. Viewers get no insights or episodes, and phones can't forge detected records. Older phones and nurseries keep working.
- **Phase 7A stabilization:** the intermittent connection failure before the nursery's challenge is found and fixed at its cause (F32, below). It also affected Phase 6 (`2026.12.08-6`), production until this release. qrcode-generator 1.5.2 is merged in (the served file is unchanged).
- **Tests:** a new `intel` group, the synthetic accuracy evaluation, and the full regression: **520/520** on `2026.12.11-2` (`attacks` 75, `intel` 84, `care` 88); cross-browser 182/182. Details: [PHASE_7_TEST_RESULTS.md](PHASE_7_TEST_RESULTS.md).
- **Screenshots:** [PHASE_7_SCREENSHOTS.md](PHASE_7_SCREENSHOTS.md) (synthetic data, fake camera and microphone, simulated crying).
- **Not verified:** no real device ([MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 13, plus tests 1–12 still outstanding from earlier phases) and no real infant recordings.

## What was built

### On the nursery

- **The cry detector, unchanged.** It was refactored into pure functions (`levelOf`, `ratioOf`, `floorStep`, `thrOf`, `detStep`) so the evaluation tool runs exactly the live code. Thresholds, timings and alerts are the same, and the earlier test groups pass unchanged.
- **Detected episodes.** An episode runs from the detector's own Fussing or Crying until Quiet. Episodes less than 2 minutes apart are merged. Each records start, end, peak, what was playing, and the analysis label if it was on. There are at most 150 a day, kept at most 90 days (less if care retention is shorter).
- **Soothing sessions.** A sound that played for 10 seconds or more is recorded with the sound, the times, the volume, whether auto-soothe started it, and who started it. There are at most 300 a day, kept at most 90 days. Recording never changes volume or playback.
- **Sound analysis (experimental, off by default; owners turn it on).**
  - It labels what the microphone hears, once a second: cry-like, talking or TV, music or tones, steady noise, or unclear, with a confidence.
  - It uses pitch and voicing, how steady the pitch is, spectral flatness, and how far each frequency band rises above the room's usual level.
  - **Learn the room** averages the background for 30 seconds.
  - "Not crying" answers become examples that lower the cry-like score of similar sounds, and the label says so.
  - It pauses while a parent talks. A cost guard switches it to a lighter mode over 3 ms per frame and pauses it over 6 ms.
  - It never changes an alert.
- **Routine reminders.** A routine that falls due is marked as reminded. If asked, the nursery sends the detail-free locked-phone alert "Routine reminder from Lullo. Open Lullo to see it.", within the existing limit of 12 reminders an hour.
- **The dashboard** has a Sound analysis card: status, Turn on/off, Learn the room, Reset learning.

### On phones

- **Care › Insights**, every item tagged Recorded, Detected or Estimated:
  - **Nap window:** the middle half of the awake windows before recorded naps (last 7 days, or 14 if needed).
    - It needs 6 windows on 3 days; until then it shows "Learning your routine" with progress.
    - It shows confidence and its sources: how many windows, over how many days, and the date range.
    - It can be shifted by ±15 or ±30 minutes, or turned off.
    - After the morning wake-up or a nap it shows the next window. After a night waking it says nap windows are estimated for the daytime only.
  - **Bedtime and waking:** the middle half of the last 14 nights' first bedtime and last wake-up, from recorded night sleep only. Times either side of midnight stay together, and daylight-saving changes don't move them.
  - **Sleep patterns:** yesterday, the last 7 days, the 7 days before and the last 30 days.
    - Shows sleep per day (day and night), average nap, average awake time before a nap, typical bedtime and wake-up, longest sleep and night wakings.
    - Averages are over the days with sleep recorded, and the table says how many.
  - **Soothing:** each sound's sessions, average length and last use, how many auto-soothe started, and the median time until a detected episode ended after it started (with 3 or more). Always with "babies often settle anyway; this doesn't mean the sound caused it".
  - **Crying and fussing (detected):** the last 7 days' episodes, with "What happened?" and what caregivers noted afterwards.
  - **Weekly report:** counts for this week, the week before, the change and the 4-week average. It covers feeds, breastfeeding time, bottles, pumping, diapers, recorded sleep, tummy time, detected crying and fussing, and soothing. It can be saved as a spreadsheet or printed, both made on the phone, and contains no judgement words.
- **Home:**
  - While crying is detected, a context card shows the last feed and side, last diaper, awake or asleep since, the usual awake window, sleep in the last 24 hours, recent activity and what is playing. It is headed "recent care, for context" and says it isn't the reason.
  - When the crying ends, "What happened?" can be answered or dismissed.
  - There is an Insights card and a due-routine card.
  - Crying, connection and health warnings always come first.
- **Care › Routines:**
  - Kinds: morning, bedtime, feeding, pumping, tummy time, bath, handoff or custom, at a time on chosen days.
  - Snooze 15 minutes and Dismiss are kept per phone.
  - Suggestions come from your records (bedtime, morning, bath, tummy time); Review opens a prefilled form, and nothing is added until Save.
  - The view explains plainly that browsers can't wake a closed app.
- **Soothe:** recent soothing sessions. **Monitor:** the sound analysis status. **Nightstand:** the nap window estimate.
- **Settings › Intelligence:**
  - Switches for this phone: insights, nap estimates, soothing summaries, the crying context card, routine reminders, and the estimate shift.
  - Review and correct opens Care › Insights, which lists the detected episodes and what each estimate is based on.
  - Owners also get the sound analysis controls and Clear intelligence history.

### Deletion

- Deleting an episode deletes what was learned from it.
- Clear intelligence history deletes every episode and soothing session (on the nursery and every phone), the room profile and all learning. Care entries stay.
- Clear care history, Delete all data and retention remove these too.
- Phones never store insights; they keep only switch settings and snoozed or dismissed ids.

## Measured accuracy

Sound analysis was evaluated on synthetic clips from `tools/sound-corpus.py`: crying, fussing, talking, TV, music, clatter, fan, white noise, and Lullo's own shush, rain, ocean and heartbeat, plus crying mixed with fan, white noise, TV and shush.
- Weights were tuned on a 102-clip development set and frozen in a commit (`687f8a6`).
- A 170-clip test set, generated afterwards with new seeds and wider ranges, was run once.
- Every clip went through the app's own code in an `OfflineAudioContext`.

| Held-out synthetic test (170 clips, 60 with crying) | Precision | Recall | False-positive rate | False-negative rate |
|---|---|---|---|---|
| Existing cry detector: Crying alert (unchanged) | 0.526 | 0.833 | 0.409 | 0.167 |
| Sound analysis verdict: cry-like (experimental) | 1.000 | 0.983 | 0.000 | 0.017 |

- The analysis labelled 49 of the detector's 50 true alerts cry-like, and all 45 of its false alerts as something else (music, talking or TV, steady noise).
- Learning the room made no measurable difference.
- Cost was about 0.21 ms per 100 ms frame.

**What this means:** the clips come from the same generator as the development set, so these figures are optimistic. Real cries, rooms, microphones (with automatic gain and noise suppression), singing and children's TV are not represented. **Lullo makes no claim that it can recognise real infant crying.** Sound analysis therefore stays experimental and off by default. It only labels sounds, and every alert still comes from the unchanged detector. Full method and per-class results: [INTELLIGENCE_ACCURACY.md](INTELLIGENCE_ACCURACY.md).

## Security review

The full list is in [THREAT_MODEL.md](THREAT_MODEL.md) (Phase 7). In short:

| Area | How it is held | Test |
|---|---|---|
| Alerts | Sound analysis and feedback only change a label; no path into `detStep` or `setSt` | `intel`: crying reaches every phone with analysis on; `extras`, `health`, `fake` unchanged |
| `cfb` (feedback) | Schema with known outcome keys and "not crying" values only, `NEED` log, care rate limit, idempotent op, only on an existing episode | `intel`: malformed, extra keys, `__proto__`, wrong record kind, burst of 60 cut to 20, viewer refused |
| `sactl` (sound analysis control) | Five fixed actions, `NEED` manage (owners) | `intel`: parent refused, malformed and extra keys change nothing |
| `sai` (label to phones) | Enumerated values, validated on the phone; same class of information as the state (`st`) | `intel` |
| Detected records (`epi`, `sth`) | Created only by the nursery; `cput` with those kinds refused | `intel` |
| Routines (`rtn`) | Existing `cput` path with a schema of their own | `intel`: bad values refused |
| Viewers, removed and expired phones | Episodes, sessions and routines are care records (`hist`); insights are computed from that copy only | `intel` (viewer), `care` (removed, expired) |
| Deletion | Learning pruned with its episode, on retention, clear and delete-all; nothing derived stored on phones | `intel` |
| ntfy | Fixed routine text, opt-in, existing hourly limit | `intel` (nursery marks reminders) |
| Older versions | A Phase 7 phone sends new messages only after the nursery announces `sai` (a Phase 6 nursery drops a phone after 20 unknown messages); Phase 6 phones skip new kinds | `intel` with the released Phase 6 page |
| Markup | Recorded values escaped; no `style` attributes; CSP unchanged apart from the hashes | `intel`, `security`, `a11y` |

**Findings:**
- **F32 (Medium, reliability; also in `2026.12.08-6`, production until 11 December 2026; fixed in Phase 7A).** Now and then a newly connected phone got no challenge and waited 12–15 s for its own retry: about 3–5 % of connections on a busy computer. Two causes in Chromium's WebRTC: a message sent at the very moment the channel opens can be silently lost, and the channel can report "open" twice, which the nursery took for a second connection and closed. The nursery now sends the challenge 100 ms after open and repeats the same challenge until the phone answers, and treats a repeated "open" as the same connection. Nothing new is sent before authentication. Under the same load: 0 of 300 connections missed, against 6–10 per 200–250 before. Two tests reproduce each cause on purpose. [Details](PHASE_7_TEST_RESULTS.md#f32-a-connection-that-stalled-before-the-challenge-root-cause-found-and-fixed-phase-7a).
- **F31 (Medium, reliability; never released).** With analysis on and a room learned, the nursery page would stop on reload: a date helper was used before it was defined. Fixed, and a test was added.
- **Accessibility (Low, since Phase 5).** Below 380 px the live toolbar buttons lost their names for screen readers. Fixed.

No new outside service was added, and nothing new leaves the house apart from the optional routine alert's fixed text.

## Automated test results

| Run | Result |
|---|---|
| Every group in Playwright Chromium (`bash tests/run.sh`), on `2026.12.11-2` | **520/520**, including the two new F32 tests. On `2026.12.10-4` it was 501/502; the failure was F32, now fixed ([details](PHASE_7_TEST_RESULTS.md#f32-a-connection-that-stalled-before-the-challenge-root-cause-found-and-fixed-phase-7a)) |
| Connection stress under CPU load (F32) | **0 of 300** connections without a challenge, against 6–10 per 200–250 before the fix and 7 of 200 on released Phase 6 |
| Cross-browser: every pair of Chromium, Firefox and WebKit (`bash tests/run.sh compat`), with a care check and a Phase 7 check in each | **182/182** on `2026.12.11-2` (also on `2026.12.10-2`). One CI run timed out reloading a WebKit phone page; see [test results](PHASE_7_TEST_RESULTS.md) |
| Endurance in real time, sound analysis on | **PASS**, 13/13 over 60.1 minutes on `2026.12.11-2` (run 7c), as on `2026.12.10-4` (run 7b). The first Phase 7 run's cry check was faulty and has been fixed; [details](PERFORMANCE_REPORT.md) |
| Vendored libraries, secret scan with history, `npm audit`, CSP hashes | All pass on `2026.12.11-2` (after `npm ci`, with qrcode-generator 1.5.2): libraries byte-identical to npm with matching SRI, no secrets, 0 vulnerabilities, hashes up to date |
| CI on the pull request | **Green** on the final commit of jaimeew7675-boop/lullo#9: end-to-end, security, accessibility and mobile; cross-browser (Firefox, WebKit, Edge); supply chain, secrets and CSP. Earlier pull-request runs had two cross-browser stalls and one WebKit reload timeout, still open ([details](PHASE_7_TEST_RESULTS.md#ci-cross-browser-stalls-open)) |
| After release, on `main` (`ffdc327`) | `tests` workflow green; release check workflow (live test against the site) green; live test by hand against the live site **7/7** |

Bugs the tests and the screenshot review found are listed in [PHASE_7_TEST_RESULTS.md](PHASE_7_TEST_RESULTS.md#bugs-found-by-the-tests-and-fixed). The ones caregivers would have seen:
- the nursery stopping on reload with analysis on (F31)
- a nap window shown after a night waking, with the same on the Nightstand
- a typical wake-up of 4:04 PM when one night ended at 1:38 AM
- toolbar buttons without names at 320 px
- a low-contrast label
- the weekly report's date bar wider than a 320 px screen

All were fixed before this pull request.

## Performance

Monitoring costs the same as before. The setup was `tests/perf.py --seconds 60`, two runs of each, alternating: `2026.12.08-6` (production at the time), Phase 7 with analysis off, and Phase 7 with analysis on. Details: [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md).

| Scenario | Nursery CPU % | Phone CPU % | Nursery heap MB | Phone heap MB | Phone kbit/s |
|---|---|---|---|---|---|
| 1 phone | 2.37 → 2.22 → 2.55 | 1.25 → 1.16 → 1.20 | 3.20 → 3.29 → 3.62 | 3.25 → 3.66 → 3.61 | 724 → 727 → 728 |
| 1 phone, night screen | 2.52 → 2.40 → 2.54 | 1.18 → 1.26 → 1.27 | 3.26 → 3.26 → 3.71 | 3.31 → 3.65 → 3.71 | 722 → 712 → 722 |
| 3 phones, night screen | 3.94 → 3.30 → 3.40 | 1.50 → 1.33 → 1.21 | 3.74 → 3.67 → 4.00 | 3.53 → 3.82 → 3.84 | 766 → 757 → 756 |
| 1 phone, Data saver, night screen | 2.33 → 2.43 → 2.42 | 1.25 → 1.23 → 1.27 | 3.36 → 3.54 → 3.53 | 3.41 → 3.74 → 3.64 | 270 → 271 → 271 |

- **CPU and bitrate:** within the spread between runs of the same version.
- **Sound analysis cost:** about 0.21 ms per frame, roughly 0.2 % of one core in this test. On an old iPad it will be higher; the cost guard is there for that.
- **Memory:** the phone's heap is about 0.3–0.4 MB higher, and the nursery's about 0.35 MB higher with analysis on.
- **Page size:** 135.7 KB gzip, up 22.0 KB.

## Known limitations

- **Synthetic-only accuracy.** No real infant recording was used, so how sound analysis does with real babies, rooms and devices is unknown. It needs a consented, licensed set of real recordings, split by household, before it could leave experimental status.
- **Feedback learning** is tested to work and to be deleted with its episode, but its effect on accuracy hasn't been measured.
- **Insights depend on what is recorded.** Missing or late entries make estimates wider or wrong. Sleep is never inferred.
- **Nap windows** are statistics of past awake windows, not predictions about the baby. They are shown only in the daytime.
- **Routine reminders** show on phones with Lullo open. A locked phone gets one only through ntfy (opt-in per routine). Browsers can't wake a closed app.
- **One profile per nursery** (multiple babies is Phase 8).
- **Sound analysis cost on old devices** is unmeasured. The cost guard drops to a lighter mode or pauses, and says so.
- **F32 on real devices:** the connection fix was found and measured in Chromium on Linux. Whether Safari on iOS shows either cause is unknown; the fix is harmless either way. Device check 13.13.
- **Daylight saving and time zones:** times are local clock times on each phone. Two phones in different time zones show the same records in their own local times.

## Remaining real-device testing

[MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 13 (Phase 7). All items are NOT VERIFIED:

| # | Test |
|---|---|
| 13.1 | Crying alert with analysis off, and the context card |
| 13.2 | Turning sound analysis on and learning the room |
| 13.3 | Labels for a played crying sound, speech or TV, and music; alarms unchanged |
| 13.4 | "Not crying" feedback, then crying again: the alarm still sounds |
| 13.5 | An hour on the iPad with analysis on: no pause, no heat |
| 13.6 | Nap window after a week of entries |
| 13.7 | Weekly report CSV and print on iOS |
| 13.8 | A routine reminder through ntfy on a locked iPhone |
| 13.9 | Insights off on one phone only |
| 13.10 | Clear intelligence history |
| 13.11 | Night theme in a dark room |
| 13.12 | VoiceOver on Insights and "What happened?" |
| 13.13 | The connection fix (F32): reopening Lullo on the iPhone 10 times, and switching between Wi-Fi and mobile data |

**Still outstanding from earlier phases:** tests 1–12, including the Phase 6 care diary (test 12) and the Phase 5 interface (test 11). None of them has been run on the owner's devices yet. All of them apply to the live version. Phase 7 doesn't replace them.

## Migration

- **Nursery:** no migration. New record kinds go into the existing care store. Sound analysis starts off; its store (`lullo-sa`) holds nothing learned until an owner turns it on.
- **Phones:** no migration. The new preferences (`ai`) default to on, except sound analysis, which is a nursery setting and defaults to off.
- **Order:** devices update themselves; a monitoring session finishes first. Either side can update first (see "Older versions" in the changelog).

## Rollback

Revert the Phase 7 merge (`ffdc327`) through a pull request into `main` (never a direct push; `docs/RELEASE_CHECKLIST.md`), with a **higher `VER`**.
- Phase 6 code ignores the new record kinds: they stay in the nursery's IndexedDB, unread, until retention removes them or history is cleared. It also ignores `lullo-sa` and the phones' `lullo-rtnS` / `lullo-fbX`.
- Care entries, pairings and keys are untouched.
- No re-pairing is needed.

## Readiness

| Area | Rating | Why |
|---|---|---|
| Insights, routines, settings | PASS | Every part of the Phase 7 brief that can be done on the device built and tested with synthetic data |
| Sound analysis | EXPERIMENTAL | Off by default; synthetic-only evaluation; never decides alerts |
| Alerts not suppressed | PASS | No code path from analysis or feedback into the detector; tested with analysis on |
| Security | PASS | New messages with schemas, permissions, limits and tests; viewers get nothing; older versions handled; no new services |
| Performance | PASS | Monitoring CPU and bitrate unchanged; memory +0.3–0.4 MB |
| Automated tests and CI | PASS | 520/520 on `2026.12.11-2`; the Phase 7 intermittent failure is fixed at its cause (F32), 0 of 300 under load; `intel` 84/84; cross-browser 182/182; endurance 13/13 over 60 minutes with analysis on (`2026.12.11-2`); CI green on the final pull-request commit and on `main` after the merge. Open: CI cross-browser stalls in earlier pull-request runs (two in Firefox nursery + WebKit phone, one WebKit reload timeout), not reproduced locally, carried into Phase 8 |
| Accessibility | PARTIAL | axe clean in three themes and in Firefox and WebKit, 320 px reflow; no real screen reader |
| Mobile | PARTIAL | Emulated sizes only |
| Production readiness | RELEASED, NOT VERIFIED | Released 11 December 2026 (`2026.12.11-2`) with the owner's approval. Device tests outstanding: 13 (including 13.13 for F32) and 1–12 |

## Release record

| Item | Value |
|---|---|
| Version on the live site | `2026.12.11-2` (https://jaimeew7675-boop.github.io/lullo/) |
| Released | 11 December 2026, with the owner's approval |
| Pull request | jaimeew7675-boop/lullo#9, from `phase-7-intelligence`, squash-merged into `main` |
| Merge commit | `ffdc327` |
| GitHub Pages | served the new version about a minute after the merge |
| `tests` workflow on `main` (`ffdc327`) | green |
| Release check workflow (live test against the site) | green on `ffdc327` |
| Live test by hand (`python3 tests/e2e.py live`) | 7/7 on the local copy before the merge, and 7/7 against the live site after it |
| Real-device tests | none run yet (`docs/MANUAL_DEVICE_TESTING.md`, tests 1–13) |
| Open after release | CI cross-browser stalls ([details](PHASE_7_TEST_RESULTS.md#ci-cross-browser-stalls-open)), carried into Phase 8 |

This record was written after the merge. A direct push of it to `main` was refused, so it reaches `main` with the Phase 8 pull request, as `docs/RELEASE_CHECKLIST.md` now asks.

## After this phase

Phase 8 (advanced monitoring: multiple cameras, zoom, multiple baby profiles and so on) started after this release. None of it is in `2026.12.11-2`.
