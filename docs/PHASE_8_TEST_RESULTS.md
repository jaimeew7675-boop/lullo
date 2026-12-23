# Phase 8 test results

Version `2026.12.16-4`, 16 December 2026 (first reviewed as `2026.12.13-2` on 13 December; the results for that version follow the 16 December section). **Released** on 16 December 2026 (jaimeew7675-boop/lullo#10, merge `b90dd21`); **not verified on physical devices.**

These are automated browser tests on Linux:
- Playwright Chromium, Firefox and WebKit;
- Chrome's fake camera and microphone, and the other engines' built-in mock devices;
- local PeerJS and static servers;
- made-up care entries.

**They are not real-device tests.** No iPhone, iPad or Android device has run this version (`docs/MANUAL_DEVICE_TESTING.md`, test 14). Phone and tablet sizes are Chromium emulation. Crying, a covered camera and network loss are simulated, and each result says how. Lullo is not a medical device and does not monitor breathing.

## 16 December 2026: `2026.12.16-4`, the release version

What changed since `2026.12.13-2`:
- the frozen-video rebuild (`rv`);
- two fixes to Automatic quality;
- Midnight blue icons;
- one cross-browser test fix;
- the F35 fix (a phone could show Quiet while the nursery cried).

The changes are listed in `CHANGELOG.md`.

| Run | Command | Result |
|---|---|---|
| Full regression, Playwright Chromium, every group | `CHROME=/opt/pw-browsers/chromium python3 tests/e2e.py` on `2026.12.16-4` | **656/656**, no `NOTE` or `SKIP` lines (07:05–07:26 UTC): `attacks` now includes the F35 test (4 checks), `fake` 10 |
| Full regression on `2026.12.16-3` | the same, 05:59–06:20 UTC | **651/651**, no `NOTE` or `SKIP` lines (`monitor` now 67, with the rebuild and Automatic checks) |
| F35 test against the old and new code | the `attacks` F35 test alone | On `2026.12.16-3`: **2 FAIL** (phone Quiet with its own page-load time, nursery Fussing; no `qi`). On `2026.12.16-4`: **4/4** |
| `fake` group | `python3 tests/e2e.py fake` on `2026.12.16-4` | **10/10**, with the new check that a fake `hello` sent behind a bad `ok` is never shown |
| `monitor` alone | `python3 tests/e2e.py monitor` | **67/67** on `2026.12.16-3` |
| CI on `f4f183a` (`2026.12.16-3`) | GitHub Actions, push and pull-request runs | End-to-end **green in both runs**; supply chain green in both; cross-browser green in one run, and in the other **1 FAIL**: the All cameras tile check in "WebKit nursery + Chromium phone" (tile showed Crying). That was a test fault, explained below and fixed |
| Cross-browser, every pair | `python3 tests/compat.py` on `2026.12.16-4` | **230/230, all 8 pairs** (07:26–07:37 UTC). Every pair ran to the end, including WebKit nursery + Firefox phone (27). Video rebuilds asked and placed: 0 in every pair |
| Cross-browser on `2026.12.16-3`, after the first test fix | `python3 tests/compat.py`, 06:48–07:03 UTC | 216 PASS, **3 FAIL**. Two: the All cameras tile showed Quiet while the nursery was Fussing, in both pairs with a Chromium nursery and a slower phone (WebKit, Firefox). That was the F35 bug, found by the stronger check. One: "WebKit nursery + Firefox phone: ran to the end": the WebKit page stopped answering for 20 s right after the Standard quality change, so the pair stopped after 15 checks. That is the F34 engine hang (a sender change landing on a stalled WebKit sender); a rebuild can't help a page that has stopped answering |
| Real stall recovery (F34) | `python3 tests/stall-probe.py recover 6 firefox webkit` on `2026.12.16-1` | 5 trials never stalled in 120 s. In 1 trial the video stalled after 54 s and **came back by itself 32 s later**: the phone asked for 2 rebuilds, the nursery placed 2, and the phone was no longer frozen |
| Endurance, real time, 3 phones | `python3 tests/endurance.py --minutes 60 --phones 3` on `2026.12.16-4`, 07:40–08:40 UTC | **PASS, 13/13, 60.1 minutes wall-clock.** Raw: `docs/evidence/endurance-60m-3phones-2026.12.16-4.json` |
| Multi-camera endurance, real time | `python3 tests/endurance-grid.py --minutes 30 --cameras 3` on `2026.12.16-4`, 08:40–09:10 UTC | **PASS, 17/17, 30.1 minutes wall-clock** |
| Performance | `tests/perf.py --seconds 60`, alternating `2026.12.13-2` and `2026.12.16-4`, 2 runs each | Unchanged within run-to-run spread (`docs/PERFORMANCE_REPORT.md`) |
| Supply chain | `verify-vendor.py`, `secret-scan.py --history`, `npm audit` on `2026.12.16-4` | Pass, none found, 0 vulnerabilities |
| Live test, local copy, real PeerJS cloud | `python3 tests/e2e.py live` on `2026.12.16-4` | **7/7** |
| CI on `67b8574` (final branch commit) | GitHub Actions, push and pull-request runs | **Green: all three jobs in both runs** |
| After release | release check workflow on `b90dd21`; `LULLO_LIVE=https://jaimeew7675-boop.github.io/lullo/ python3 tests/e2e.py live` | Release check green; live site **7/7**, serving `2026.12.16-4` |
| `tests` workflow on `main` (`b90dd21`, the same code as `67b8574`) | GitHub Actions push run | Supply chain and cross-browser green. End-to-end **FAILED 1 check**: "no script errors in the care tests" (open issue below). Re-run of the failed job: **green** (10:16–10:38 UTC). The failure stays recorded as an open issue |
| The pair that stalls, alone | `python3 tests/compat.py webkit:firefox`, 5 times on `2026.12.16-1` | **5/5 "All tests passed"**, no stall and 0 rebuilds in those runs |

**Bugs found on 16 December and fixed (nursery, all devices):**
- **Automatic dropped to Standard about 6 s after every pairing.**
  - A new call's encoder reports `qualityLimitationReason` "bandwidth" while it ramps up. Measured with a probe: within 6 s of every pairing.
  - Fixed in `2026.12.16-2`: no decisions for 20 s after a new call or a re-attached camera.
- **Automatic dropped to Standard about 26 s after leaving Audio only, and so after a rebuilt call too.**
  - At High, the browser's own ceiling (2.5 Mbit/s for 720p) holds the encoder, and that also reads as "bandwidth". In a traced run, the encoder said so for over 50 s while the network estimate (`availableOutgoingBitrate`) was 5.9 Mbit/s.
  - The `monitor` checks "…and Automatic stays at full quality while the re-attached video ramps up" and "the quality mode survives the new call" caught it. They failed in the full regression, in one CI run on `af702be` and in `monitor` alone.
  - Fixed in `2026.12.16-3`: at High, "bandwidth" counts only when the network estimate is below about 2.25 Mbit/s and not still rising. Loss, delay and CPU still count at once. The real-loss check (`network`, tc netem, CI) still requires a step down.

**F35, found on 16 December by the stronger tile check and fixed in `2026.12.16-4` (phones, all earlier versions too).**
- **Symptom.** A tile showed Quiet for the whole 30 s check while the nursery was Fussing. With per-poll logging, in 1 of 6 runs of the two Chromium-nursery pairs, the tile's state timestamp was its own page-load time, not one the nursery had sent.
- **Cause.** The phone drops every message before it is authenticated. It checks `ok`'s signature asynchronously, and the nursery's `hello` (current state), `info` and `qi` follow right behind `ok`. When the check was slow, they were dropped, and the phone kept its default Quiet until the state next changed.
- **Fix.** Messages on that connection are held during the check (at most 60), handled in order once it passes, and dropped if it fails.
- **Tests.**
  - `attacks` › F35: the phone's check is slowed by 1.5 s. It reproduces the bug on the old code and passes on the new.
  - `fake`: a `hello` right behind a bad `ok` is never shown.
  - Details: `docs/THREAT_MODEL.md` F35.

**Open issue (16 December, after the release): one console error from PeerJS on the nursery in the `care` group.**
- **What failed.** In the `tests` workflow on `main` after the merge, "no script errors in the care tests" failed with one nursery console error: `PeerJS: Error: (OperationError) Failed to execute 'setLocalDescription' on 'RTCPeerConnection': Failed to set local answer sdp: … Fingerprint provided but no identity available.` Every functional check in every group passed.
- **What it means.** The nursery answers two kinds of incoming connection: a phone's data connection and a talk-back call. One of them was torn down while PeerJS was still answering it, so its answer could not be applied. That connection is lost and the phone's normal retry makes a new one. No other check in the run, including monitoring during care logging, showed an effect.
- **Not reproduced here.** The same code passed end-to-end in both CI runs on `67b8574` and in 3 full local runs. The error also did not appear in 4 `care` runs with instrumentation recording every peer-connection close and failed answer, or in a probe that reloaded the nursery 12 times while two phones reconnected. It does not appear in any earlier failed CI log (8 checked back to 8 December).
- **Status:** open, tracked here. If it recurs, record which step it follows. The `care` check still fails on it: the check is not relaxed and the error is not filtered out.
- **Phase 9 follow-up (16 December):** a stress probe with 3 phones and 150 cycles of drops, reloads and double drops (about 5 minutes) produced 0 fingerprint errors and 0 nursery console errors. CI on the release-record merge `9580e67` (jaimeew7675-boop/lullo#11) was green in all jobs, so it hasn't recurred. Still open; still not filtered.

**Test fault found on 16 December and fixed (no app change).**
- **Check:** `compat.py`, All cameras: "the camera connects inside its tile, reports Quiet and plays video".
- **Failure:** it failed once in CI, in the WebKit nursery + Chromium phone pair (tile Crying, video playing).
- **Cause:** WebKit's built-in fake microphone plays tones loud enough for the cry detector to hear crying. With diagnostics, in 3 local runs of that pair, the WebKit nursery's own detector cycled Crying → Fussing → Quiet, with Crying spells of up to 37 s; its counters showed real detection, not a forced state. The check waited up to 30 s for Quiet or Fussing, so it passed only when it caught a gap.
- **Fix:** the check now requires the tile to show **the nursery's actual state** (Quiet, Fussing or Crying, the same as the nursery's own), which is a stronger check than "Quiet".

## Summary (13 December 2026, `2026.12.13-2`)

| Run | Command | Result |
|---|---|---|
| Full regression, Playwright Chromium, every group | `CHROME=/opt/pw-browsers/chromium python3 tests/e2e.py` on `2026.12.13-1` (the code at `4ae4340`) | **643/643**, no `NOTE` or `SKIP` lines. By group: `ipad` 5, `pairing` 30, `camera` 10, `update` 6, `security` 13, `extras` 28, `attacks` 57 + F32 lost challenge 8 + F32 channel opening twice 10, `fake` 9, `health` 13, `data` 20, `a11y` 21, `mobile` 36, `outage` 9, `preview` 8, `stall` 3, `saver` 4, **`monitor` 59 (new)**, `ui` 58, `care` 88, `intel` 84, **`profiles` 64 (new)** |
| After the layout fix (`2026.12.13-2`, CSS only) | `python3 tests/e2e.py monitor ui mobile a11y security` | **187/187** |
| CI on the branch, `tests` workflow | GitHub Actions on `4ae4340`, `957f005`, `f2e752f` and `4031bb6` | **Green, all three jobs, on `4ae4340`, `957f005` and `4031bb6`.** On `4031bb6`, end-to-end had 649 PASS and 0 FAIL; it ran at 23:31–23:51 UTC, and the fixed Routines checks passed in the hour that had failed (one other routine due). On `f2e752f` (documents only), end-to-end failed 2 checks in `intel` because of the hour it ran (see "Test faults"); fixed in `f347e1e`. On `957f005`, end-to-end had 649 PASS and 0 FAIL: every group, plus the `network` group with tc netem. Cross-browser (Firefox, WebKit, Edge) had 330 PASS in 13.4 minutes. Supply chain was green |
| Network conditions with real packet loss (tc netem) | CI `network` step on `957f005` (this container has no netem kernel module, so the group skips here and says so) | **6/6**. 296 ms measured round trip at 150 ms ± 20 ms delay and 3 % loss: monitoring continued. At 35 % loss the phone showed "Degraded: Weak connection", and **Automatic stepped down** from High to Standard (reason measured: bandwidth). A total outage was announced, then recovered by itself, re-authenticated, with live video |
| Cross-browser, every pair of Chromium, Firefox and WebKit | `python3 tests/compat.py` | Before the Phase 8 checks were added: **182/182**, all 8 pairs. With them, the full run: **216 PASS, 2 FAIL**. Every pair passed except **WebKit nursery + Firefox phone**: its video stopped during the (existing) Data saver step, then the WebKit page stopped answering. The cause is in Playwright's Linux WebKit, not in Lullo, and it affects the released version too; see [the investigation](#cross-browser-a-webkit-nursery-streaming-to-a-firefox-phone-stops-intermittently-engine-issue). The three Firefox-phone pairs also passed on their own after the test fix below |
| Multi-camera endurance, real time | `python3 tests/endurance-grid.py --minutes 30 --cameras 3` | **PASS, all 17 checks, 30.1 minutes wall-clock** (run G2, 23:30–00:00 UTC, script fixed, `index.html` unchanged):
- all 30 cries shown on their own tile only, and the alarm sounded each time;
- video live on every tile at every sample, except tiles in Audio only, which received none (up to 3 at once);
- 5 tile reloads reconnected;
- heaps flat (All cameras 7.02 → 7.66 MB);
- no errors.

The first run (G1) failed 2 checks, both faults in the new script: see "Test faults" and PERFORMANCE_REPORT.md |
| Endurance, real time, 3 phones on one nursery | `python3 tests/endurance.py --minutes 60 --phones 3` | **PASS, all 13 checks, 60.1 minutes wall-clock** (14 December 2026, 00:00–01:00 UTC): live at all 60 samples, every cry reached the phone, the reloading phone rejoined each time, heaps flat (nursery 4.24 → 4.29 MB), no leaks or errors. Raw: `docs/evidence/endurance-60m-3phones-phase8.json` |
| Performance before and after | `tests/perf.py --seconds 60`, alternating released `2026.12.11-2` and `2026.12.13-2` | All 8 runs valid. CPU and bitrate unchanged within run-to-run spread (nursery 2.63 → 2.35 %, 3 phones 4.45 → 4.38 %; 738 → 738 kbit/s; Low 272 → 268). Heaps +0.1–0.25 MB. Raw: `docs/evidence/perf-phase8-*.json` |
| Live test through the real PeerJS cloud | `python3 tests/e2e.py live` (local copy, real `0.peerjs.com`) | **7/7** on `2026.12.13-2` |
| Branch protection | `python3 tools/check-protection.py` | **6 PASS, 10 FAIL, 4 UNKNOWN: BLOCKED on the owner.** See `docs/PHASE_8_REPORT.md` |
| Live site version | `curl` of the live `index.html` | `2026.12.11-2`: production unchanged by this work |
| CSP hashes | `python3 tools/csp-hash.py --check` | Up to date |
| Vendored libraries, SRI | `python3 tools/verify-vendor.py` | peerjs 1.5.5 and qrcode-generator 1.5.2 byte-identical to npm, SRI matches |
| Secret scan, tracked files and history | `python3 tools/secret-scan.py --history` | No secrets found |
| `npm audit` | | 0 vulnerabilities |
| Lint of the inline script (ESLint 9, recommended rules, browser globals; empty `catch` blocks and unused caught errors allowed) | not in the repository | 0 problems apart from the `peerjs` / `Peer` globals the vendored library defines |
| Screenshots | `python3 tools/screenshots-p8.py docs/screenshots/phase-8` | 20 screens: phone, phone sideways, tablet and desktop |

## The `monitor` group (59 checks, new)

Against a real nursery and real paired phones, in Chromium:
- **Streaming quality.**
  - A Phase 8 nursery announces `qi` after pairing.
  - Automatic is the default and starts uncapped.
  - Low, Standard and High set the nursery's actual video sender to 250 kbit/s / 15 fps / half size, 900 kbit/s / 24 fps, and no caps. These are read from `RTCRtpSender.getParameters()`.
  - The toolbar Saver and the Low chip are the same setting.
- **Audio only.**
  - The nursery's sender has no video track for that phone, and the phone shows "Sound only".
  - Sound still arrives, and there is no false "Video frozen" after 11 s.
  - Crying still reaches the phone.
  - Leaving it re-attaches the camera on the verified call, and the picture moves again.
- **Automatic.**
  - With 20 % loss simulated in the nursery's statistics, it steps down to Low in two readings, and the phone says "packet loss".
  - It steps back up after calm readings.
  - Real loss on the network is in the `network` group (CI).
- **Malformed `qm`** (unknown mode, extra key, object value): refused and logged.
- **Connection details:** quality, jitter, dropped frames, freezes, decoding time and concealment are measured, not "Not reported".
- **Possible obstruction.**
  - The nursery's preview is replaced by a black picture: the phone warns "may be covered", the link stays not-red (no alarm), and the dashboard shows "Very dark".
  - It clears when the picture returns.
- **Zoom.**
  - Double-click zooms to 2.5× and shows the controls; drag pans.
  - Zoom stops at 4×, Reset restores the picture, and Ctrl+wheel zooms.
- **Picture dialog.**
  - axe-clean.
  - Brightness, Low-light boost with the gamma filter, Brighten stacking, saved on this phone only, Reset.
  - The Float button shows exactly when the browser supports it.
- **A second nursery as camera 2.**
  - The invite asks Add as another camera, and the phone moves to `?slot=2`.
  - Each camera keeps its own pairing and its own device key (different device ids).
  - The camera list holds only room codes and names.
  - Each nursery sees one phone, and the address keeps the camera number.
- **All cameras.**
  - One tile per camera; both connect, report their state and show live video.
  - Crying on nursery 2 shows on its tile only; the page sounds the alarm and announces it with the camera's name.
  - Grid, Split and Focus layouts; Night view dims both pictures while they keep streaming; axe-clean.
  - Closing nursery 1 shows Not connected and a warning on its tile and sounds the lost-connection alarm, while camera 2 stays Quiet and live.
  - Removing the phone on nursery 2 ends camera 2's pairing only and drops it from the list.
- **Framing:** a tile framed by another page refuses to run.
- **No errors** on any page. The only exception is PeerJS's expected "Could not connect to peer" on the All cameras page after nursery 1 is closed on purpose.

## The `profiles` group (64 checks, new)

The default profile is unchanged for existing data. The group also covers:
- adding, renaming and deleting babies;
- isolation in each phone's IndexedDB copy;
- per-baby timers and milk;
- another baby's ids refused for every care message (`cput`, `cdel`, `ctmr`, `cmilk`, `chack`, `cfb`, `log`, `edlog`, `unlog`);
- `bp` never reaching a phone;
- a limited parent, a viewer, and a parent refused management;
- malformed and `__proto__` messages;
- a switch refused while changes are queued;
- a reload with a copy for a different baby;
- a Phase 6 phone getting the first baby;
- detected episodes shared by every baby;
- CSV and print per baby;
- backup and restore mapping;
- the 6-baby limit;
- 320 px layout and axe.

## Cross-browser (Phase 8 additions)

Each of the 8 engine pairs now also checks, in that pair:
- Standard sets 900 kbit/s and 24 fps on the nursery's sender.
- Audio only: no video sent, sound continues, "Sound only" shows, crying still arrives, and no false "Video frozen".
- Back to Automatic: the camera is re-attached on the verified call and video plays.
- All cameras in the phone's engine: the camera connects inside its tile, shows the nursery's state and plays video (decoded frames advancing). Until `2026.12.16-3` this required "Quiet"; see the 16 December test fault. The phone page then reconnects normally.

The first run with these checks failed 6 checks, all in the three pairs with a Firefox phone. Two test problems, now fixed (the app was working):
- The tile check read `getVideoPlaybackQuality()`, which in Firefox reports 0 frames for a live WebRTC stream. A separate run showed the tile playing, with `currentTime` advancing and the app's own frozen-video check calm. The check now reads decoded frames from the tile's WebRTC statistics, as every other video check in `compat.py` does.
- The test's own navigation to `about:blank` made Firefox log the closing sockets ("Lost connection to server", "Navigated away from page"). The script already ignores those during its reload step, and now does the same around this navigation.

After the fix, those three pairs passed on their own, and then in the full run below.

The full run after the fix (13 December 2026), checks passed per pair:

| Pair | Passed |
|---|---|
| WebKit nursery + WebKit phone | 34 (includes axe-core in WebKit) |
| Chromium nursery + WebKit phone | 27 |
| WebKit nursery + Chromium phone | 27 |
| Firefox nursery + Firefox phone | 34 (includes axe-core in Firefox) |
| Chromium nursery + Firefox phone | 27 |
| Firefox nursery + Chromium phone | 27 |
| Firefox nursery + WebKit phone | 27 |
| WebKit nursery + Firefox phone | 13, then 2 FAIL: video stopped, then the WebKit page didn't answer within 20 s (below) |

## Cross-browser: a WebKit nursery streaming to a Firefox phone stops intermittently (engine issue)

This is the outstanding reliability item ("intermittent Firefox/WebKit CI stalls"), investigated here rather than retried.

**What fails.** In the "WebKit nursery + Firefox phone" pair, video sometimes stops reaching the phone. The phone's frame counter stops (for example 100 → 100). Then the next synchronous call into the WebKit page doesn't return within 20 s, and the pair is reported as not run to the end.

**Same failure in the released version.** The pair was run alone 10 times, alternating the released `2026.12.11-2` (served from `ffdc327`) and `2026.12.13-2`:
- released: failed 2 of 5. Once, the video froze **right after pairing, before any quality change** ("phone connects and gets video: Video frozen");
- Phase 8: failed 3 of 5: twice in the Data saver step, once after the camera was re-attached.

So it is not a Phase 8 regression.

**Isolating the cause.** `tests/stall-probe.py` pairs fresh browsers each trial and watches the video untouched ("idle"), with no quality change and no messages from the test:

| Nursery → phone | Video stopped by itself |
|---|---|
| WebKit → Firefox | 2 of 3 trials within 24 s; in a second series, 3 of 5 within 90 s |
| WebKit → Chromium | 0 of 4 |
| Firefox → WebKit | 0 of 4 |

All of these negotiate VP8; Firefox's answer adds `max-fs=12288;max-fr=60`. So **Playwright's Linux WebKit, sending video to Firefox, stops sending with no action by Lullo.** Lullo can't cause or prevent it from the page.

**What happens to monitoring when it does.** In the 3 stalls caught by the "hang" probe:
- the WebKit nursery's page stayed responsive: its main thread answered at once, `getParameters()` returned at once, and sound and states kept flowing;
- the phone showed **"Video frozen"**, with the picture greyed and "Not live", not a false all-clear.

The page hang appears only when a sender parameter change (Data saver, a quality change) lands on a sender that has already stalled. Even then the phone's lost-connection alarm is the backstop: the nursery's 2-second heartbeat would stop.

**Earlier CI stalls.** The Phase 7 CI stalls were in the opposite direction (Firefox nursery + WebKit phone), and that direction did not stall in the idle probe. So those stalls are not proven to share this cause. Both are WebKit ↔ Firefox interop in Playwright's WebKit, and both show up as a WebKit or Firefox page that stops answering.

**Decisions:**
- The pair stays in `tests/compat.py` and is not retried or relaxed. It fails with the engine named, within the existing time limits. CI has passed it in every run so far, so CI may now and then show this failure. It names the pair, and should be read as this engine issue only if the video stopped first.
- Playwright's WebKit is not Safari. Whether an iPad nursery streaming to Firefox on an Android phone does this is unknown: device check 14.14.
- Since `2026.12.16-1` Lullo rebuilds a video call that has frozen while sound still arrives (`rv`, `docs/MONITORING_ARCHITECTURE.md`). The "Video frozen" warning still shows until frames move again. Cross-browser runs print each pair's rebuilds (`INFO … video rebuilds`), so a pair that stays live only by rebuilding is visible.

## CI cross-browser jobs

Every CI cross-browser job since the bounded page calls (Phase 7A) completed without a stall or timeout, in 13–14 minutes each: `7e438f4` (both runs), `ffdc327`, `6444ee0`, `4ae4340` and `957f005`. Locally the pairs fail only as described above.

## Bugs found by the tests and screenshots, and fixed

| Bug | Device | Found by | Fix |
|---|---|---|---|
| The live toolbar squeezed up to nine buttons into one row on phones, and labels ran together ("Listening Brighten") | phones | screenshot review | rows of four below 641 px |
| All cameras tiles showed the picture at half width with the buttons beside it: the tile's short, wide frame matched the sideways-phone layout | phones, tablets, computers (All cameras) | screenshot review | tiles keep a single column |
| Tiles blank: the CSP had `frame-src 'none'` | All cameras | `monitor` | `frame-src 'self'` plus the frame guard (F33) |
| Automatic never stepped back up: its own cap was read as a bandwidth limit | nursery | `monitor` | bandwidth reasons only count when uncapped |
| Turning Data saver off left Standard caps instead of full quality | nursery | `saver` | High means no caps, and Automatic starts at High |
| An invite opened in an already running page (only the fragment changed) was ignored | phones | `monitor` | reload on `hashchange` with an invite |
| A removed camera's tile stopped reporting, so All cameras couldn't show "removed" | All cameras | `monitor` | the tile reports before stopping |
| `aria-pressed` on the grid container (axe) | All cameras | `monitor` (axe) | layout buttons scoped to `.gctl` |

## Test faults found and fixed (no app change)

| Fault | Found by | Cause | Fix |
|---|---|---|---|
| `intel`: "Snooze hides it on this phone only" and "Dismiss hides it until the next day" failed | CI on `f2e752f`, at 23:06 UTC; reproduced here at 23:17 UTC | The test's phones run in New York time. Between 18:00 and 19:00 there (23:00–24:00 UTC), the 18:00 Bath routine saved earlier in the same test is also due, so the Routines card rightly stayed visible after the other routine was snoozed. It is a Phase 7 test, so this was not a Phase 8 regression | The check now requires the snoozed or dismissed routine's own row to be gone, and the card to hide when no other routine is due. Passed at 23:21 UTC, in the failing hour, reporting the one other due routine |
| `endurance-grid`, first 30-minute run: "every tile's video kept advancing" failed at minutes 11, 12, 26 and later | the run itself | The script tracked one Audio-only camera, but its schedule puts up to three cameras in Audio only at once (minutes 10–12 and 25–27). In all 30 samples, a tile had no video exactly when its nursery was in Audio only | Expected Audio-only tiles now come from each nursery's actual setting, and a new check requires that no video reaches them |
| `endurance-grid`, first run: one cry (minute 30) not shown as Crying on its tile within 6 s, although the alarm sounded | the run itself; reproduced at minute 2 of a short run with added diagnostics | The script forced Fussing and Crying without clearing the detector's counters. After 20 quiet seconds, the detector's next decision (once a second) is Quiet, which undid the forced state within a second. The nursery was back to Quiet 6 s later; the tile and its heartbeat were healthy | The script clears the counters first, as `tests/e2e.py` always did. Real crying resets them, so the app's behaviour is right |

The first run's results are kept in `docs/evidence/endurance-grid-30m-3cams-run1.json`.

## Not covered here

- **Real devices:** all of device test 14, plus tests 1–13 from earlier phases.
- **Real networks:** Wi-Fi and mobile data were not tested; netem loopback is the nearest.
- **Real screen readers:** VoiceOver and TalkBack were not tested; axe-core only.
