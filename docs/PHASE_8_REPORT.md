# Phase 8 report: Advanced monitoring

Version `2026.12.16-4` (reviewed as `2026.12.13-2`), built on `2026.12.11-2` (`main` at `ffdc327`, the live version), branch `claude/hopeful-fermat-mfir96`.

- **Implemented:** everything below, in a pull request for the owner's review.
- **Released:** yes, on 16 December 2026, with the owner's approval: jaimeew7675-boop/lullo#10, squash-merged as `b90dd21`. The live site serves `2026.12.16-4` (`curl`, 09:26 UTC). Release check workflow on the merge commit: green. Live test against the live site: 7/7. Record: `CHANGELOG.md`. The release record (jaimeew7675-boop/lullo#11) was merged as `9580e67`; `tests`, release check and Pages deploy on it all green.
- **Verified on physical devices:** no. Device test 14 (Phase 8) and tests 1–13 from earlier phases are all NOT VERIFIED.
- **Branch protection for `main`:** prepared and checked, but **blocked on the owner** (see "Production branch protection").

Lullo is not a medical device and does not monitor breathing. It doesn't prevent SIDS and doesn't replace an adult watching the baby. Keep every nursery device and its cables at least 1 m (3 ft) from the crib, out of reach.

**The evidence here comes from automated browser tests on Linux.** The tests used Chromium, Firefox and WebKit through Playwright, fake cameras and microphones, and made-up care entries. Phone and tablet sizes are Chromium emulation. **No physical iPhone, iPad or Android device has run this version.** Everything that depends on one is listed under "Remaining real-device testing".

## Executive summary

- **Several nurseries on one phone (up to 4 "cameras").** Each camera has its own device key, pairing, role, alerts, warnings and reconnection. Opening a second nursery's invite asks "Add as another camera?". Existing pairings keep working without migration. [MONITORING_ARCHITECTURE.md](MONITORING_ARCHITECTURE.md)
- **All cameras:** every camera live on one screen.
  - Layouts: Grid, Split, Focus and full screen.
  - Night view (the multi-camera Nightstand): a black page with a large clock, each camera's state and warnings in large type, and dimmed pictures that keep streaming.
  - Each tile runs the normal caregiver code for its camera, with its own alarm logic. The page sounds crying and lost-connection alarms for every camera and names the camera for screen readers.
- **Picture controls on the phone:**
  - zoom and pan to 4× (pinch, double-tap, drag, Ctrl+scroll, +/−);
  - brightness, contrast and shadows (gamma), plus a Low-light boost, saved per camera;
  - Float (picture-in-picture) where the browser supports it.

  These change only what that phone shows.
- **Streaming quality per phone:**
  - **Automatic** is the new default. It starts at full quality and lowers itself on measured packet loss, delay, bandwidth or CPU, saying why.
  - **Low** is the existing Data saver.
  - **Standard** is 900 kbit/s and 24 fps.
  - **High** is the camera's full quality.
  - **Audio only** sends no video at all. Sound, crying and every warning continue.
- **Measured diagnostics:** Connection details adds jitter, jitter-buffer delay, dropped frames, freezes, decoding time, filled-in sound and the quality mode, all from the phone's own WebRTC statistics. Each camera has its own.
- **Possible obstruction:** a picture that stays very dark (30 s) or has almost no detail (10 s) warns the phones and the dashboard. It is a warning, never an alarm, and it never changes crying alerts.
- **Baby profiles:** up to 6 babies per nursery, each with isolated care history, timers, milk, reminders, routines, insights and reports. Owners decide which phones see which baby, and the nursery enforces it on every message. [CARE_DATA_ARCHITECTURE.md](CARE_DATA_ARCHITECTURE.md#baby-profiles-phase-8)
- **Mobile-first look ("Midnight blue"),** chosen by the owner:
  - navy background, sky-blue buttons, mint for calm, amber for fussing, red for alarms;
  - 48 px touch targets on phones and tablets, bottom-sheet dialogs on phones, and a sideways phone layout;
  - the nursery's night screen stays black.

  [PHASE_8_STYLE.md](PHASE_8_STYLE.md)
- **Phase 7 and 7A release documentation reconciled.** Every document now records `2026.12.11-2` as released on 11 December 2026 through jaimeew7675-boop/lullo#9 (merge `ffdc327`), separately from physical verification, which hasn't happened.
- **Security:** eight new messages, each with a schema, a permission and tests. Every new or re-attached media stream is still sent only after fingerprint verification. Framing is allowed only for Lullo's own tiles (F33). No new outside service.
- **Tests:**
  - The full Chromium regression passes **643/643**. It includes the new `monitor` (59) and `profiles` (64) groups.
  - Cross-browser runs all 8 engine pairs, now with Phase 8 checks in each.
  - CI is green on the branch (649 end-to-end checks, cross-browser and supply chain on `4031bb6`).
  - The night endurance test ran 3 phones on one nursery for 60.1 minutes: all 13 checks pass.
  - A new wall-clock endurance test ran 3 cameras into one All cameras page for 30.1 minutes: all 17 checks pass. The first run failed 2 checks, and both were faults in the new script, now fixed.

  [PHASE_8_TEST_RESULTS.md](PHASE_8_TEST_RESULTS.md)

## What was built, by device

| Feature | Phone | Nursery (iPad, tablet, computer) | Notes |
|---|---|---|---|
| Cameras (up to 4 nurseries) | ✓ | — | Monitor › Cameras; invite asks Add / Replace |
| All cameras (Grid, Split, Focus, full screen, Night view) | ✓ (also tablets and computers used as caregivers) | — | `?grid=1` |
| Zoom, pan, picture adjustments, Float | ✓ | — | Gamma hidden on WebKit (iPhone, iPad) |
| Streaming quality and Audio only | chooses | applies per phone | Settings › Monitoring › Streaming quality |
| Measured diagnostics | ✓ | Dashboard shows each phone's quality | |
| Possible obstruction | warning | detects; dashboard "Picture" | never an alarm |
| Baby profiles | switcher in Care; owners manage in Settings › Family › Babies | stores and enforces | dashboard lists the names |
| Midnight blue, mobile-first | ✓ | colours only; night screen stays black | |

## Production branch protection: BLOCKED (owner action required)

This requirement is **not complete**. It is blocked by account permissions, not by missing work.

**What was done:**
- `docs/github/main-ruleset.json` is an importable ruleset for `main`. It covers:
  - pull request required;
  - the three CI checks, strict;
  - conversations resolved;
  - no force pushes;
  - no deletion;
  - no bypass list, so the rules apply to admins as well. The owner keeps admin rights, so they can still change or turn off the rules in Settings.
- `docs/BRANCH_PROTECTION.md` gives the owner's steps, click by click.
- `tools/check-protection.py` reads the live settings through the GitHub API and prints PASS / FAIL / UNKNOWN for each requirement. With `--probe-push`, it attempts a push to `main` that must be refused.
- The workflows were already least-privilege: top-level `permissions: contents: read`, and every action pinned to a 40-character SHA. The checker confirms both.

**Why it is blocked:**
- This session's GitHub access goes through a proxy that refuses repository-settings writes ("Write access to this GitHub API path is not permitted through this proxy", HTTP 403). It was tried again on 13 December 2026 with the private-vulnerability-reporting endpoint.
- The same proxy also refuses to read the Actions, Pages and environment settings, so those show as UNKNOWN.
- Changing protected settings without the owner is also outside what was authorised.

**Current state (`python3 tools/check-protection.py`, 13 December 2026): 6 PASS, 10 FAIL, 4 UNKNOWN.**

| Requirement | State |
|---|---|
| `main` protected; PR required; three CI checks (strict); force pushes blocked; deletion blocked; conversations resolved; applies to admins | **FAIL**: no ruleset or classic protection on `main` |
| Dependabot alerts, Dependabot security updates | **FAIL**: disabled |
| Private vulnerability reporting | **FAIL**: disabled |
| Secret scanning, push protection | PASS: enabled |
| Owner keeps admin | PASS |
| Workflows least-privilege, actions pinned by SHA, ruleset matches CI job names | PASS |
| Actions default token read-only and can't approve PRs; allowed actions; Pages from `main`; `github-pages` environment limited to `main` | UNKNOWN: not readable through the proxy |

**Owner actions** (about 10 minutes, all in GitHub on a computer; details in `docs/BRANCH_PROTECTION.md`):
1. Settings › Rules › Rulesets › New ruleset › Import a ruleset: choose `docs/github/main-ruleset.json`, check that the target is `main` and that the bypass list is empty, then **Create**.
2. Settings › Advanced Security (or "Code security"): turn on **Dependabot alerts**, **Dependabot security updates** and **Private vulnerability reporting**. Secret scanning and push protection are already on.
3. Settings › Actions › General › Workflow permissions: **Read repository contents**, with **Allow GitHub Actions to create and approve pull requests** unticked.
4. Settings › Environments › `github-pages` › Deployment branches: **Selected branches**, `main` only.
5. Verify: run `python3 tools/check-protection.py --probe-push` (or ask Claude to run it). Every line should be PASS, and the test push to `main` must be refused.

Until step 5 passes, `main` can still be pushed to directly (finding F15, Medium, open).

## Phase 7 and 7A release documentation

Reconciled against the repository and the live site:
- Production version `2026.12.11-2`: confirmed by fetching the live `index.html`.
- jaimeew7675-boop/lullo#9 squash-merged as `ffdc327` on 11 December 2026. Pages build, `tests` and release check all green on `ffdc327`; live test 7/7.
- Recorded in the changelog, README, ROADMAP, release checklist, incident response, PRIVACY and the Phase 7 reports:
  - the F32 connection fix;
  - qrcode-generator 1.5.2;
  - the 520/520 regression and the 182/182 cross-browser run.
- "Released" is kept separate from "Verified on devices" everywhere.
- Candidate and awaiting-release wording was removed where the release has happened.
- The release checklist now requires changes to reach `main` only through a pull request; the post-release record goes in the next PR.

## Outstanding reliability issues

- **Intermittent Firefox/WebKit cross-browser failures (carried over from Phase 7): investigated, cause located in the test engine, not fixable from Lullo.**
  - **The failure.** In local runs, the "WebKit nursery + Firefox phone" pair failed in 3 of 5 runs alone. The video stopped reaching the phone, and the WebKit page then stopped answering the test. The released `2026.12.11-2` fails the same way (2 of 5), once before any quality change. So it is not a Phase 8 regression.
  - **Isolated with `tests/stall-probe.py`.** With nothing changed by Lullo or the test, Playwright's Linux WebKit **sending video to Firefox** stopped by itself in 5 of 8 trials. WebKit sending to Chromium stopped in 0 of 4 trials, and Firefox sending to WebKit in 0 of 4.
  - **Monitoring when it happens.** The nursery page stays responsive, sound and states keep flowing, and the phone shows "Video frozen", not a false all-clear. The test's page hang follows only when a quality change lands on an already-stalled sender; even then the phone's lost-connection alarm is the backstop.
  - **The Phase 7 CI stalls** were the opposite direction (Firefox nursery + WebKit phone), which didn't stall in the probe. They are not proven to share this cause. Both are WebKit ↔ Firefox interop in Playwright's WebKit.
  - **What changed.**
    - The pair stays in the suite. It is not retried or relaxed, and still fails fast with the engine named.
    - Device check 14.14 asks whether a real iPad behaves this way with Firefox on Android.
    - **Since `2026.12.16-1`, a frozen video call is rebuilt automatically** (`rv`, below). One stall in six `recover` trials came back by itself 32 s later, after two rebuilds.
  - **CI.** Every CI cross-browser job since the Phase 7A time limits has completed: `7e438f4`, `ffdc327`, `6444ee0`, `4ae4340`, `957f005`, 13–14 minutes each. A future intermittent red in that pair should be read with this finding.
  - **Status:** explained. The engine stall isn't Lullo's code, but Lullo now recovers from it by itself. Real-device behaviour is unknown.
  - **CI on the pull request (`697e128`):** one of the two cross-browser runs failed in this pair ("Video frozen" seen during the 15 s check), the other passed. That was before the rebuild existed. It was not re-run to get green.
- **Open after the release (16 December): an intermittent PeerJS console error on the nursery** ("Failed to set local answer sdp … no identity available") failed the `care` group's no-errors check once, in the `tests` workflow on `main`. Every functional check passed. It was not reproduced locally and has no earlier occurrence. Details and status: [PHASE_8_TEST_RESULTS.md](PHASE_8_TEST_RESULTS.md).
- **F32 (the connection that stalled before the challenge)** is preserved. The two tests that reproduce each cause (`attacks`: "A lost first challenge (F32)" 8 checks, "A data channel that opens twice (F32)" 10 checks) pass in the full regression. The phone's pairing in the new camera slots, and every All cameras tile, uses the same handshake.
- **Security findings reviewed:** see "Security review". The only open findings are owner-dependent:
  - F15: branch protection;
  - F22: page integrity depends on the GitHub account, an infrastructure choice.
- **Bugs found in this phase and fixed:** see the test results. The ones a caregiver would have seen:
  - the phone toolbar squeezing nine buttons into one row;
  - All cameras tiles showing the picture at half size, because the tile's frame triggered the sideways-phone layout;
  - Automatic quality never stepping back up after a drop, because its own cap was read as a bandwidth limit;
  - blank tiles, because the CSP still blocked same-origin frames;
  - a second invite opened in a running page not being handled;
  - a removed camera's tile no longer reporting;
  - **F35: a phone showing Quiet while the nursery was fussing or crying,** after a (re)connection on a phone that checks the nursery's signature slowly. The nursery's opening messages arrived during the check and were dropped. This predates Phase 8. Fixed in `2026.12.16-4` (held until the check passes), with a test that fails on the old code;
  - Automatic quality dropping to Standard about 6 s after every pairing, and again about 26 s after leaving Audio only. A new call's encoder reports "bandwidth" while it ramps up, and at High the browser's own 2.5 Mbit/s ceiling also reads as "bandwidth" (measured with a network estimate of 5.9 Mbit/s). Fixed in `2026.12.16-2` and `2026.12.16-3`: a 20 s warm-up, and at High "bandwidth" counts only when the network estimate is below about 2.25 Mbit/s and not rising.
- **Test faults found and fixed (no app change):** see the test results.
  - A Phase 7 Routines check failed in CI only between 23:00 and 24:00 UTC. In the test's New York time, an earlier 18:00 routine was also due.
  - The first 30-minute multi-camera run reported two script errors:
    - it tracked only one Audio-only camera while several were in Audio only;
    - it forced a cry without clearing the detector's counters, so the nursery put the state back to Quiet.

    In every sample, video was missing exactly from the tiles whose nursery was in Audio only. The rerun passed all 17 checks in 30.1 minutes ([PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md#multi-camera-endurance-phase-8)).

## Security review

Full list: [THREAT_MODEL.md](THREAT_MODEL.md) ("Phase 8") and [SECURITY_ARCHITECTURE.md](SECURITY_ARCHITECTURE.md).

| Area | How it is held | Test |
|---|---|---|
| New media streams | Every call still goes through `hold` → `mfp` echo → `release`. Audio only detaches the camera with `replaceTrack(null)`, and leaving it re-attaches only through `release` on the verified call. Each camera slot is its own authenticated session | `monitor` (audio only: no video track sent; back to Automatic re-attaches on the verified call), `attacks` (0 media bytes before verification), compat (each engine pair) |
| `qm` (quality) | Five fixed values, unknown keys refused, `NEED` view, controls rate limit; changes only the sender's own stream | `monitor`: three malformed `qm` refused and logged |
| `qi`, `ob` | Nursery → phone, enumerated values, validated on the phone; nothing identifying | `monitor` |
| Baby profiles (`prof`, `pedit`, `pacc`, `profs`, `pacl`) | Nursery-enforced allowed lists per device; one profile per connection; another baby's record refused as `gone` for every care message; `bp` never leaves the nursery | `profiles` (64 checks: isolation in each phone's IndexedDB, every care message with another baby's ids, `__proto__`, limited parent, viewer refused) |
| Cross-nursery isolation | Each camera slot has its own key database, storage prefix and pinned nursery key; a nursery never sees another's pairing; removal or Delete all data in slot k touches only slot k | `monitor`: two device ids, separate pairings, removing camera 2 leaves camera 1 |
| Framing (F33) | CSP `frame-src 'self'` (was `'none'`); the frame guard runs a page in a frame only if it is a `?tile=1` page whose parent is the top-level Lullo page at the same origin and path. `postMessage` is checked for origin and source window; tiles send state words only | `monitor`: a tile framed by another page refuses to run; `security`: framing by another site still blocked |
| Alarms | Each tile keeps its own crying, lost-connection and health logic; the grid page only sounds them and repeats every 15 s. Obstruction is never an alarm and never changes states | `monitor`: crying on camera 2 only, lost nursery 1 alarms while camera 2 stays live; endurance-grid |
| Sound analysis | Unchanged: experimental, off by default, never decides alerts | `intel` |
| CSP and dependencies | Hashes regenerated; vendored libraries byte-identical to npm with SRI; no new outside host | `csp-hash.py --check`, `verify-vendor.py`, `npm audit` 0, `secret-scan.py --history` clean |

**Findings in this phase:**
- **F33 (Low, by design).** Allowing same-origin frames for All cameras widens what the CSP permits. It is held by the frame guard (tested) and same-origin `postMessage` checks. No other site can frame Lullo.

No new outside service, account, analytics or cloud storage. Nothing new leaves the house.

## Performance

Released `2026.12.11-2` vs `2026.12.13-2`, `tests/perf.py --seconds 60`, two alternating runs each, all valid (details: [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md#phase-8-production-20261211-2-vs-advanced-monitoring-20261213-2)):
- **CPU unchanged** within run-to-run spread: nursery 2.63 → 2.35 % (1 phone) and 4.45 → 4.38 % (3 phones); phone 1.42 → 1.29 %.
- **Bitrate unchanged:** 738 → 738 kbit/s in Automatic (starts at full quality); Low (Data saver) 272 → 268 kbit/s.
- **Memory:** heaps +0.1–0.25 MB; about 240–320 more DOM nodes per page.
- **Page size:** 155.9 KB gzip, up 19.6 KB.
- **Not measured:** several live tiles on a real phone (battery, heat, memory).

## Known limitations

- **Real devices:** none of Phase 8 has run on a real iPhone, iPad or Android phone. Unchecked there:
  - picture-in-picture;
  - pinch;
  - full screen on iPhone (Lullo falls back to a CSS full screen);
  - four live frames at once (battery, heat, memory);
  - bottom sheets with the iOS keyboard;
  - the obstruction thresholds in a real dark nursery.
- **All cameras and iPhone audio:** an iPhone pauses web audio when locked, so locked-phone alerts (ntfy) are still needed for each camera.
- **Automatic quality** reacts to the nursery's own sender statistics. It has been tested with simulated loss (`monitor`) and with real loss on the loopback interface (`network`, in CI with tc netem; this container has no netem module). It has not been tested on real Wi-Fi or mobile networks.
- **Obstruction detection** uses brightness and detail only. It can't tell a covered lens from a very dark room, and it says so. It was not tuned on real nurseries.
- **Gamma** is hidden on WebKit, which doesn't reliably apply SVG filters to video.
- **Baby profiles:** episodes and soothing sessions are room-level, so with two babies in one room they appear in both histories.

## Remaining real-device testing

[MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 14 (Phase 8), items 14.1–14.16, all NOT VERIFIED. Among them:
- two nurseries on one iPhone;
- All cameras overnight on an iPad;
- pinch and Float on iPhone;
- Audio only on mobile data;
- Automatic on a weak Wi-Fi;
- a covered lens;
- babies on two phones with different access;
- VoiceOver on All cameras;
- the Midnight blue look in a dark room;
- an iPad nursery with Firefox on Android for 30 minutes (the engine stall seen in tests, 14.14);
- Talk, Listen and diagnostics per camera (14.15);
- the F35 fix: reopening the iPhone while the nursery is fussing shows Fussing at once (14.16).

Tests 1–13 from earlier phases are also still outstanding.

## Migration

- **Phones:** none. Camera 1 uses the original storage names. Cameras 2–4 are new. Quality defaults to Automatic, which starts at the earlier full quality. A phone that had Data saver on keeps it as Low.
- **Nursery:** none. Records without a baby belong to the first baby ("Baby"), so all existing history stays with it.
- **Mixed versions:** a Phase 8 phone sends `qm`, `prof`, `pedit` and `pacc` only after the nursery announces `qi` or `profs`, so an older nursery is never sent message types it doesn't know. Older phones ignore `qi`, `ob`, `profs` and `pacl`, and get the first baby. Tested with the released Phase 6 and 7 pages in the `care`, `intel` and `profiles` groups.

## Rollback

Revert the Phase 8 merge through a pull request into `main`, with a **higher `VER`**.
- Phase 7 code ignores cameras 2–4 (their storage stays unread), the `vadj` setting and the profile maps `lullo-bp` / `lullo-bpa`.
- Records of other babies stay in the nursery's IndexedDB with their `bp` field. Phase 7 would show them all together in one history, so remove or re-pair before rolling back if that matters.
- Pairings and keys for camera 1 are untouched.

## Readiness

| Area | Rating | Why |
|---|---|---|
| Advanced monitoring features | PASS (browser) | Every item in the Phase 8 brief built and tested in Chromium; quality, audio only and All cameras also in Firefox and WebKit |
| Baby profiles | PASS (browser) | Isolation enforced on the nursery and tested on every care message |
| Security | PASS | New messages with schemas, permissions and tests; media still verified first; framing limited to own tiles |
| Branch protection | **BLOCKED** | Owner must apply the ruleset and settings; checker currently 6 PASS / 10 FAIL / 4 UNKNOWN |
| Phase 7/7A documentation | PASS | Reconciled with the live site and PR #9 |
| Cross-browser failures | EXPLAINED, MITIGATED | WebKit nursery → Firefox phone video stalls in Playwright's Linux WebKit, also in `2026.12.11-2`; the app warns and, since `2026.12.16-1`, rebuilds the video call (`rv`); real Safari unknown (14.14). 230/230 on `2026.12.16-4` |
| F35 (phone showing Quiet while the nursery cried) | FIXED | Found 16 December by the cross-browser tile check; fixed in `2026.12.16-4`; test fails on the old code, passes now |
| Automated tests | PASS | See [PHASE_8_TEST_RESULTS.md](PHASE_8_TEST_RESULTS.md) |
| Accessibility | PARTIAL | axe clean (Chromium all themes; Firefox and WebKit); no real screen reader |
| Mobile, tablet | PARTIAL | Emulated sizes only |
| Production readiness | **RELEASED, NOT VERIFIED** | Released 16 December 2026 (`2026.12.16-4`) with the owner's approval; device test 14 (14.1–14.16) and tests 1–13 outstanding |

**Phase 8 is not fully complete:** branch protection (mandatory) is blocked until the owner completes the steps above, and no physical-device testing has been done.

## Screenshots

`docs/screenshots/phase-8/` (Chromium, fake camera with its green test picture, Midnight blue dark theme, device scale 2; crying and the covered camera are simulated through the localhost-only test hooks and named so):

| File | Screen |
|---|---|
| `phone-monitor.png`, `phone-zoomed.png`, `phone-landscape-monitor.png` | phone live view, zoomed 2.5×, and held sideways |
| `phone-picture-dialog.png` | Picture dialog (bottom sheet) with the Low-light boost |
| `phone-settings-quality.png`, `phone-audio-only.png` | Streaming quality chips; Audio only |
| `phone-connection-details.png` | measured diagnostics |
| `phone-obstruction-simulated.png`, `nursery-dashboard-obstruction-simulated.png` | covered-camera warning on the phone and the nursery dashboard |
| `phone-care-two-babies.png`, `phone-settings-babies.png` | baby switcher in Care; owners' Babies card |
| `phone-cameras-card.png` | Monitor › Cameras with two nurseries |
| `all-cameras-phone-grid.png`, `all-cameras-phone-crying-simulated.png`, `all-cameras-phone-focus.png` | All cameras on a phone |
| `all-cameras-tablet-grid.png`, `all-cameras-tablet-split.png`, `all-cameras-tablet-night-view.png` | All cameras on a tablet, including Night view |
| `all-cameras-desktop-grid.png` | All cameras on a computer |
| `nursery-dashboard.png` | nursery dashboard (tablet) |

The Midnight blue before/after set is in `docs/screenshots/p8-style/`. Regenerate with `python3 tools/screenshots-p8.py <dir>`.
