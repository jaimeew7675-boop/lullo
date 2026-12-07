# Phase 4 report: security release, verification and production readiness

Work branch: `phase-4-rc` (release candidate `2026.12.06-4`, commit `4bd34d8`; sections 1–24 were first written for `2026.12.06-2` and section 25 records what changed after), started from `main` at `5118ac7` (`2026.12.04-3`, live) on 6 December 2026. Nothing in this phase was merged into `main` or deployed; the live monitor was not touched.

**Released to production on 7 December 2026** with the owner's approval: merged into `main` as `33c5e65`; GitHub Pages served `2026.12.06-4` within a minute, the files on the site matched `main` byte for byte, the live test passed 7/7 against the production site (real PeerJS cloud) and the release check workflow passed. Phase 5 (`2026.12.06-8`) followed the same day. The real-device tests in `docs/MANUAL_DEVICE_TESTING.md` are still outstanding.

Lullo is not a medical device and does not monitor breathing. It does not prevent SIDS and does not replace an adult checking on the baby.

**Evidence rules used in this report:** every result below was produced in this phase by a command named next to it. "PASS" means an automated check passed in a browser; it is never a real-device result. Every physical-device item is **NOT VERIFIED** until the owner runs `docs/MANUAL_DEVICE_TESTING.md`.

## 1. Summary

- **Five new defects found and fixed** on the release candidate: media flowing before call verification (F25, High against a hostile signalling server), a signalling-server outage ending live sessions (F26, High for reliability), a phone stuck on Connecting forever when its first attempt stalled (F27, Medium for reliability), talk-back held after a phone vanished (F24, Low/Medium; this is why CI had been red since 4 December), and alert status shared across phones (Low). An independent review of the changes found no Critical/High/Medium issue and six Low/Info points (R1–R6), all fixed or documented.
- **Reliability:** clearer connection states, a Connection details panel, Video frozen when no verified video arrives, sessions survive signalling outages, calls re-placed when the server returns.
- **Notifications:** test alerts go through the nursery like real ones; each phone sees only its own status (configured / handed to ntfy / failed / no alert yet / off); one retry; abuse limits.
- **Accessibility and mobile:** axe-core WCAG 2.1 AA clean on every screen; 44 px targets; screen-reader announcements; iPhone landscape fixed.
- **Testing:** new groups `a11y`, `mobile`, `outage`, `preview`, `stall`, `network`; real-time endurance runs of 60.1 and 110.1 minutes passed; performance compared with production; CI green, including network impairment with `tc netem`.
- **After the first report** (section 25): cross-browser testing in Firefox, WebKit and Edge found and fixed F28 (Data saver could freeze the video in WebKit); a real alert was delivered to ntfy.sh; a second full regression ran on `4bd34d8`; 4-hour (2 phones) and 8-hour (3 phones) real-time endurance runs passed.
- **Not done (needs the owner):** physical-device tests, GitHub repository settings, approval to deploy a preview, approval to release.

## 2. Reconciliation (4A)

Checked on 6 December 2026 with `git fetch --all`, the GitHub REST API and the live site.

| Item | State | Action |
|---|---|---|
| `main` (production) | `5118ac7`, version `2026.12.04-3`. Released on 6 Dec at the owner's request ("Go live"). Live site served `2026.12.04-3` and the live test passed 7/7 against it. | Base of `phase-4-rc` |
| `claude/hopeful-fermat-mfir96` (security branch) | Same commit as `main` (`5118ac7`), nothing unmerged | None |
| `setup-check` | One commit adding `CHECK.md` (a version note for `2026.12.02-6`), 8 commits behind `main` | Nothing to carry over; can be deleted by the owner |
| Dependabot PRs 1–3 (actions/checkout 7.0.1, setup-node 7.2.0, setup-python 7.1.0) | Open. Pinned by commit SHA. Their CI runs reached the end-to-end tests and failed only on the talk-back bug below | **Taken into `phase-4-rc`** (cherry-picked, authorship kept) |
| Dependabot PR 4 (qrcode-generator 2.0.4) | Open. Changes only the lockfile; `vendor/qrcode.js` stays 1.4.4, so the byte-for-byte check fails (by design) | **Not taken.** Version 2 is a rewrite (new `dist/` layout) with nothing Lullo needs. Dependabot now ignores major versions of the two vendored libraries; the owner can close PR 4 |
| GitHub Actions (`tests` workflow) | **Failed on every run since it was added** (4 Dec), including `main` after the release: one test, "talk-back stops when the talking phone disconnects" | Root-caused and fixed (see 4B/4C, F24) |
| GitHub Pages settings | The API path is refused from this environment | Owner check in Settings → Pages |
| Documentation | `docs/SECURITY_TEST_RESULTS.md` said 165/165; true for the full Chromium build used locally, not for the headless build CI uses | Corrected in this phase; tests now run in both builds |

**Lesson recorded:** the `2026.12.04-3` release was checked with local tests and the live test, but CI's red status was not checked before release. The release checklist now requires a green CI run.

## 3. Independent security verification (4B)

- **Method:** re-ran every security group (`attacks`, `fake`, `security`, `data`, `health`) on the release candidate in two Chromium builds; added new attacker-page tests for media gating; then a **separate reviewer** (a fresh agent given only the code diff, the architecture docs and a list of attack questions, not the author's conclusions) reviewed `5118ac7..HEAD`.
- **Media before verification (asked for explicitly):** before this phase, the nursery's camera and microphone (and the phone's talk-back microphone) started flowing as soon as a call connected; the binding check (`mfp`) only dropped a mismatched call afterwards. An attacker page that answers the nursery's call measured **non-zero media bytes** before verification. Fixed (F25): calls are placed with tracks detached and the real tracks are attached only after the other side confirms the fingerprints. The same attacker now receives **0 bytes** until verification and nothing at all on a mismatch (`attacks`). Protocol version 2; older devices are refused with an update message that doesn't count towards the lockout.
- **Independent review result:** no Critical, High or Medium findings. Low/Info findings R1–R6 (test-alert limit per connection, old phones not told to update, calls during outages, preview separation by name only, talk-back end not sent to the phone, stale alert status) are recorded in `docs/THREAT_MODEL.md` and fixed or documented.
- **Earlier findings:** F1–F23 statuses unchanged (`docs/THREAT_MODEL.md`). F15 (unprotected `main`) and F22 (page integrity depends on the GitHub account) remain **Open**: both need owner action or infrastructure.

## 4. New findings this phase

| ID | Finding | Severity | Status | Test |
|---|---|---|---|---|
| F24 | Talk-back held after a talking phone vanished | Low/Medium | Fixed | `health` |
| F25 | Media sent before call verification | High (hostile signalling) | Fixed | `attacks` (0 bytes) |
| F26 | Signalling outage ended live sessions | High (reliability) | Fixed | `outage` |
| F27 | First connection attempt could stall forever on Connecting | Medium (reliability) | Fixed | `stall` |
| — | Alert status shared across phones; phone-side test didn't prove the nursery could reach ntfy | Low | Fixed | `extras`, `attacks` |
| R1–R6 | Independent review points | Low/Info | Fixed (R2 documented) | `extras`, `outage`, `preview` |
| — | iPhone landscape: video covered the tabs | Usability | Fixed | `mobile` |
| — | Contrast, unlabeled alerts, 30–40 px targets | Accessibility | Fixed | `a11y`, `mobile` |

## 5. Monitoring reliability (4C)

- Phone states now include **Not connected**, **Monitoring interrupted** (nursery page not on screen), **Can't hear the nursery** (audio packets stopped), **Weak connection**, **Video frozen** (no new frames for 6 s, or no verified video for 8 s), **Sound unavailable**, **Camera unavailable**. A stale picture is always labeled Not live.
- **Signalling outages (F26):** both sides keep live peer-to-peer sessions and reconnect to the PeerJS server in the background; calls that can't be placed meanwhile are re-placed when it returns; Talk says it isn't available. `outage` kills the local PeerJS server for 40 s: video stays live, a cry alert still arrives, pairing works afterwards.
- **Network impairment** (`network`, runs in CI with `tc netem`; this container's kernel has no netem): 300 ms round trip with 3% loss keeps monitoring live; 35% loss is reported (never shown as all clear); a total outage is announced within the 8 s watchdog and recovers by itself, re-authenticated, without a new invite.
- A reloaded or reopened phone shows **Watch the nursery**; one tap reconnects (needed so iPhones allow sound).
- **First connection (F27):** a phone's first attempt that gets no answer is retried after 15 s (`stall` makes the first attempt hang on purpose). Found when the final regression, run on a heavily loaded machine, had two phones stuck on Connecting; without the fix the `stall` test fails.

## 6. Diagnostics (4C)

Settings › **Connection details** on the phone: link state, Direct or Relayed path, round trip, video size and frames per second, packet loss, audio packets, last heartbeat, nursery camera/mic/screen/battery, both versions. All measured on the phone from its own connection; nothing is sent anywhere, and no IP addresses are shown.

## 7. Endurance (4D)

**PASS: 60.1 minutes real wall-clock time**, 2 phones, scripted night (sounds, light, cries, care log, background phone, reloading phone), no leaks, no errors, live at every sample. A second run on the release-candidate code (`84ff1af`, `2026.12.06-2`; the only later change is the F27 first-connection retry) **also PASSED: 110.1 minutes real wall-clock time**, all 11 checks, live at all 110 samples, the second phone reloaded and rejoined 11 times, nursery heap 2.9–3.8 MB with no growth trend. A **4-hour run (240.1 minutes) and an 8-hour run with 3 phones (480.1 minutes) also PASSED** on `37307a5` (section 25). No test was shortened and described as longer.

## 8. Mobile and Home Screen app (4E)

- 8 viewports (iPhone SE, iPhone 15 portrait and landscape, Pixel 7, 320 px, iPad portrait and landscape, laptop): no sideways scrolling, 44 px targets, video and Talk on screen. **Chromium emulation, not phones.**
- Safe-area insets and `viewport-fit=cover`; Home Screen manifest unchanged.
- **No service worker** (checked by test), so no device can be held on an old, possibly insecure version; updates still follow the VER check and never reload a monitoring device.
- Real Safari behaviour (autoplay, lock screen, Home Screen storage, Wake Lock) is **NOT VERIFIED**.

## 9. Notification reliability (4F)

- Distinct states on each phone: **Off**; **Set up on this phone** (nursery not yet confirmed); **Set up, no alert yet**; **handed to ntfy at …, delivery not confirmed**; **didn't reach ntfy, even after a retry** (keep the phone unlocked). Each phone sees only its own.
- **Send a test** now goes from the nursery, the same path as a real alert (new message `ptest`: schema, permission, limits of one per 30 s per device and 6 an hour per nursery).
- A failed alert is retried once after 15 s. **Delivery to ntfy.sh is verified** with the real service (`ntfy` group, section 25); delivery from ntfy.sh to a locked phone through the ntfy app and Apple/Google push is **NOT VERIFIED** (manual test 5).
- Guide: `docs/NOTIFICATIONS.md`. Replacements evaluated in `docs/INFRASTRUCTURE_OPTIONS.md` (authenticated or self-hosted ntfy, Web Push for Home Screen apps, native apps); none deployed.

## 10. Performance (4G)

Production vs release candidate, same machine, nothing else running (`docs/PERFORMANCE_REPORT.md`): the RC uses about 0.2–0.4 percentage points more main-thread CPU (new 2-second connection checks), about 2–3% of one core on each device; memory unchanged; Data saver ≈ 270 kbit/s vs ≈ 710 kbit/s. No optimization was needed for this release; the phone's ~30 style recalculations a second (both versions) are noted for Phase 5.

## 11. Infrastructure (4H)

`docs/INFRASTRUCTURE_OPTIONS.md` compares GitHub Pages, Cloudflare Pages, Netlify and a small VPS (headers, previews, rollback, cost, privacy), signalling and TURN options, and notification options. Recommendation: stay on GitHub Pages and the free PeerJS cloud for family use; consider Cloudflare Pages (real security headers, separate preview origin) and a self-hosted PeerJS/TURN before any public release. Moving hosts means re-pairing every device. **Nothing was purchased or migrated.**

## 12. GitHub and CI (4I)

- CI (`.github/workflows/test.yml`, read-only permissions, actions pinned by SHA): **e2e** job runs every group in the headless Chromium shell, then `network` with `tc netem`; **supply-chain** job runs `npm audit`, `tools/verify-vendor.py`, the CSP check and `tools/secret-scan.py --history`.
- `.github/workflows/release.yml`: after a push to `main`, waits for Pages to serve the new VER, then pairs two browsers through the real PeerJS cloud against the live site.
- Dependabot updates for the three actions were taken; majors of the two vendored libraries are ignored.
- CI was **red since 4 December** (F24). It is green on the release candidate (last checked on `c41ec8c`: e2e including `network`, and supply-chain jobs).
- **Owner actions (settings could not be changed from this session):** branch protection on `main` with required checks, private vulnerability reporting, Dependabot alerts and security updates, 2FA on the account.

## 13. Isolated preview (4J)

`tools/make-preview.sh` builds a test copy (TEST VERSION label, Home Screen name "Lullo TEST", separate storage names and key database); `tools/preview.sh` serves it on one computer. The `preview` test group checks the separation. On GitHub Pages it would share the live app's origin, so the separation is by name only and preview code is as trusted as live code (`docs/DEPLOYMENT_GUIDE.md`). **Not deployed: publishing `…/lullo/preview/` needs the owner's permission.**

## 14. Manual device testing (4K)

`docs/MANUAL_DEVICE_TESTING.md`: 10 tests with numbered steps and expected results (iPad nursery, iPhone parent, several caregivers, network interruption, locked-phone alerts, camera/mic failures, Windows webcam, upgrades including protocol 2, a synthetic overnight run, volume). **All NOT VERIFIED.**

## 15. Usability and accessibility (4L)

axe-core (WCAG 2.1 A/AA) finds no serious or critical problems on the home, nursery, join, Soothe, Tonight and Settings screens; every control has an accessible name and is keyboard reachable with visible focus; crying is announced in words; warnings use `role=alert`; Reduce Motion stops animation. Fixed: low-contrast version text, unannounced warnings, controls under 44 px, landscape layout. Real VoiceOver use is manual test 2.14. The plum, lavender and peach design is unchanged.

## 16. Documentation (4M)

New: `CHANGELOG.md`, `docs/PHASE_4_REPORT.md`, `docs/MANUAL_DEVICE_TESTING.md`, `docs/INFRASTRUCTURE_OPTIONS.md`, `docs/PERFORMANCE_REPORT.md`, `docs/DEPLOYMENT_GUIDE.md`, `docs/ROADMAP.md`, `docs/NOTIFICATIONS.md`, `docs/evidence/`. Updated: `README.md`, `CLAUDE.md`, `SECURITY.md`, `PRIVACY.md`, `docs/THREAT_MODEL.md`, `docs/SECURITY_ARCHITECTURE.md`, `docs/SECURITY_TEST_RESULTS.md`, `docs/RELEASE_CHECKLIST.md`, `docs/INCIDENT_RESPONSE.md`. The medical-device statement and the 1 m (3 ft) placement advice are kept everywhere monitoring is described.

## 17. Roadmap (4N)

`docs/ROADMAP.md` covers Phases 1–11, each with objective, features checklist, dependencies, acceptance criteria, security and testing requirements, complexity, status and blockers. Phase 4: release candidate ready, waiting for owner device tests and approval. Phases 5–11 were **not** started.

## 18. Final regression (4O)

Final commit `c41ec8c` (`2026.12.06-2`), 6 December 2026, `bash tests/run.sh` with each browser, local PeerJS and static servers, fake camera and microphone. Both runs shared the machine with the 110-minute endurance run (load average about 7 on 4 cores), which is harsher than normal.

| Group | Playwright Chromium | Headless shell (CI's browser) |
|---|---|---|
| Nursery on an iPad | 5/5 | 5/5 |
| Pairing, controls and connection loss | 28/28 | 28/28 |
| Camera failure modes | 10/10 | 10/10 |
| Auto-update | 6/6 | 6/6 |
| Security and recovery | 13/13 | 13/13 |
| Home Screen, movement, duty, care log, summary, alerts, data saver, relay | 28/28 | 28/28 |
| Security regression: pairing, identity, permissions, validation, media binding | 53/53 | 53/53 |
| Security regression: a fake nursery | 9/9 | 9/9 |
| Monitoring health: microphone, camera, frozen video | 13/13 | 13/13 |
| Stored data, alerts topics, clearing and deleting | 20/20 | 20/20 |
| Accessibility (axe-core, WCAG 2.1 A/AA) and keyboard use | 12/12 | 12/12 |
| Mobile and tablet viewports (Chromium emulation, not real devices) | 28/28 | 28/28 |
| Signalling outage: the PeerJS server stops and comes back | 9/9 | 9/9 |
| Isolated preview (test version in a /preview/ folder) | 8/8 | 8/8 |
| First connection attempt stalls | 3/3 | 3/3 |
| **Total** | **245/245** | **245/245** |

- **Live services:** `python3 tests/e2e.py live` (release candidate served locally, real PeerJS cloud): 7/7 passed. Production was not touched.
- **CI:** GitHub Actions green on `c41ec8c`: all groups in the headless shell, the `network` group with `tc netem` (300 ms + 3% loss, 35% loss, total outage and recovery), and the supply-chain job.
- **Supply chain:** `npm audit` 0 vulnerabilities; `tools/verify-vendor.py` and `tools/secret-scan.py --history` pass.
- **An earlier final run had two failures** (a phone stuck on Connecting in `attacks`, and again in `security`, under the same load). Re-running those groups alone passed, but the stall pointed to a real gap: F27. It was fixed and given its own test before the run above. No test was removed or loosened to get a clean result; the pairing helper now waits 30 s instead of 10 s because the app's own retry comes at 15 s.
- Full per-check results: `docs/SECURITY_TEST_RESULTS.md`.

## 19. Adversarial testing (4O)

The `attacks` and `fake` groups ran against local servers only (no third-party service was load-tested). Each check below names the environment (local PeerJS + static server, Chromium), the expectation, and the actual result from the final run:

| # | Test | Environment | Expected | Actual | Status |
|---|---|---|---|---|---|
| 1 | room code alone gets only a challenge: no history, status, levels or info | Attacker page with its own key vs local nursery | room code alone gets only a challenge: no history, status, levels or info | As expected (['chal']) | PASS |
| 2 | a command before authentication is refused and the connection closed | Attacker page with its own key vs local nursery | a command before authentication is refused and the connection closed | As expected | PASS |
| 3 | no media call is made to an unauthenticated device | Attacker page with its own key vs local nursery | no media call is made to an unauthenticated device | As expected | PASS |
| 4 | an unknown device without an invite is denied | Attacker page with its own key vs local nursery | an unknown device without an invite is denied | As expected | PASS |
| 5 | a phone running the old protocol (no media hold-back) is told to update | Attacker page with its own key vs local nursery | a phone running the old protocol (no media hold-back) is told to update | As expected | PASS |
| 6 | old-version refusals don't count towards the pairing lockout | Attacker page with its own key vs local nursery | old-version refusals don't count towards the pairing lockout | As expected (0) | PASS |
| 7 | a wrong invite code is denied | Attacker page with its own key vs local nursery | a wrong invite code is denied | As expected | PASS |
| 8 | connections that don't use the JSON protocol are closed | Attacker page with its own key vs local nursery | connections that don't use the JSON protocol are closed | As expected | PASS |
| 9 | a signature bound to another session (relay/man-in-the-middle) is rejected | Attacker page with its own key vs local nursery | a signature bound to another session (relay/man-in-the-middle) is rejected | As expected (signature) | PASS |
| 10 | a failed attempt does not use up the invite | Attacker page with its own key vs local nursery | a failed attempt does not use up the invite | As expected | PASS |
| 11 | a valid invite still needs approval: no media or history while waiting | Attacker page with its own key vs local nursery | a valid invite still needs approval: no media or history while waiting | As expected (['chal', 'wait']) | PASS |
| 12 | the nursery shows who is asking | Attacker page with its own key vs local nursery | the nursery shows who is asking | As expected | PASS |
| 13 | rejecting a request denies the device | Attacker page with its own key vs local nursery | rejecting a request denies the device | As expected | PASS |
| 14 | a replayed authentication message is rejected | Attacker page with its own key vs local nursery | a replayed authentication message is rejected | As expected | PASS |
| 15 | an invite works only once | Attacker page with its own key vs local nursery | an invite works only once | As expected | PASS |
| 16 | an expired invitation is rejected | Attacker page with its own key vs local nursery | an expired invitation is rejected | As expected | PASS |
| 17 | a device name containing HTML is refused and never rendered | Attacker page with its own key vs local nursery | a device name containing HTML is refused and never rendered | As expected | PASS |
| 18 | the nursery sends no camera or microphone data until the phone confirms the call's fingerprints | Attacker page with its own key vs local nursery | the nursery sends no camera or microphone data until the phone confirms the call's fingerprints | As expected ({'video': 0, 'audio': 0}) | PASS |
| 19 | media starts once the fingerprints are confirmed over the authenticated channel | Attacker page with its own key vs local nursery | media starts once the fingerprints are confirmed over the authenticated channel | As expected ({'video': 711, 'audio': 650}) | PASS |
| 20 | first phone is paired as owner | Attacker page with its own key vs local nursery | first phone is paired as owner | As expected | PASS |
| 21 | claiming a paired phone's public key without its private key fails | Attacker page with its own key vs local nursery | claiming a paired phone's public key without its private key fails | As expected | PASS |
| 22 | viewer gets video | Attacker page with its own key vs local nursery | viewer gets video | As expected | PASS |
| 23 | viewer gets no history (only live status from when it joined) | Attacker page with its own key vs local nursery | viewer gets no history (only live status from when it joined) | As expected | PASS |
| 24 | viewer has no talk or soothe controls | Attacker page with its own key vs local nursery | viewer has no talk or soothe controls | As expected | PASS |
| 25 | viewer cannot change the nursery, register alerts or remove phones | Attacker page with its own key vs local nursery | viewer cannot change the nursery, register alerts or remove phones | As expected | PASS |
| 26 | viewer cannot trigger test alerts | Attacker page with its own key vs local nursery | viewer cannot trigger test alerts | As expected | PASS |
| 27 | viewer's talk-back call is refused | Attacker page with its own key vs local nursery | viewer's talk-back call is refused | As expected | PASS |
| 28 | malformed, oversized and unknown messages are ignored | Attacker page with its own key vs local nursery | malformed, oversized and unknown messages are ignored | As expected | PASS |
| 29 | prototype pollution through a message has no effect | Attacker page with its own key vs local nursery | prototype pollution through a message has no effect | As expected | PASS |
| 30 | a phone sending a few bad messages stays connected | Attacker page with its own key vs local nursery | a phone sending a few bad messages stays connected | As expected | PASS |
| 31 | bursts of commands are rate-limited | Attacker page with its own key vs local nursery | bursts of commands are rate-limited | As expected (volume after 40 commands: 6) | PASS |
| 32 | a flooding phone is disconnected | Attacker page with its own key vs local nursery | a flooding phone is disconnected | As expected | PASS |
| 33 | other phones keep monitoring during a flood | Attacker page with its own key vs local nursery | other phones keep monitoring during a flood | As expected | PASS |
| 34 | phone drops a video call that doesn't match the authenticated nursery | Attacker page with its own key vs local nursery | phone drops a video call that doesn't match the authenticated nursery | As expected (The video didn’t come from your nursery, so it was blocked. Reconnecting…) | PASS |
| 35 | phone reconnects and re-authenticates afterwards | Attacker page with its own key vs local nursery | phone reconnects and re-authenticates afterwards | As expected | PASS |
| 36 | owner's talk-back plays in the nursery | Attacker page with its own key vs local nursery | owner's talk-back plays in the nursery | As expected | PASS |
| 37 | talk-back stops after 60 s even if the button is held | Attacker page with its own key vs local nursery | talk-back stops after 60 s even if the button is held | As expected | PASS |
| 38 | a talk-back call that doesn't match the session is dropped | Attacker page with its own key vs local nursery | a talk-back call that doesn't match the session is dropped | As expected | PASS |
| 39 | the phone sends no microphone audio until the nursery confirms the talk-back call | Attacker page with its own key vs local nursery | the phone sends no microphone audio until the nursery confirms the talk-back call | As expected (bytes=0) | PASS |
| 40 | owner phone lists paired phones | Attacker page with its own key vs local nursery | owner phone lists paired phones | As expected | PASS |
| 41 | owner phone can create an invite | Attacker page with its own key vs local nursery | owner phone can create an invite | As expected (Invite for Parent, works once until 2:05 PM.Room X8XF-WJUF-4JFU · Invite WNA9-3V) | PASS |
| 42 | owner phone can reject a request | Attacker page with its own key vs local nursery | owner phone can reject a request | As expected | PASS |
| 43 | removed phone is cut off at once | Attacker page with its own key vs local nursery | removed phone is cut off at once | As expected (This phone was removed from the nursery. Ask for a new invite.) | PASS |
| 44 | removed phone's video stops | Attacker page with its own key vs local nursery | removed phone's video stops | As expected | PASS |
| 45 | a removed phone cannot reconnect with its old key | Attacker page with its own key vs local nursery | a removed phone cannot reconnect with its old key | As expected (This phone isn’t paired with that nursery. Scan a new invite on the nursery screen.) | PASS |
| 46 | babysitter access is time-limited | Attacker page with its own key vs local nursery | babysitter access is time-limited | As expected (12.00 h) | PASS |
| 47 | temporary access is removed when it expires | Attacker page with its own key vs local nursery | temporary access is removed when it expires | As expected | PASS |
| 48 | repeated bad invites lock pairing for a minute | Attacker page with its own key vs local nursery | repeated bad invites lock pairing for a minute | As expected | PASS |
| 49 | at most 4 unauthenticated connections at a time | Attacker page with its own key vs local nursery | at most 4 unauthenticated connections at a time | As expected ([False, True, True, True, True]) | PASS |
| 50 | a newcomer still gets in while junk connections fill the slots (oldest is evicted) | Attacker page with its own key vs local nursery | a newcomer still gets in while junk connections fill the slots (oldest is evicted) | As expected | PASS |
| 51 | silent unauthenticated connections are closed after 10 s | Attacker page with its own key vs local nursery | silent unauthenticated connections are closed after 10 s | As expected | PASS |
| 52 | Remove all phones forgets every phone and changes the room code | Attacker page with its own key vs local nursery | Remove all phones forgets every phone and changes the room code | As expected | PASS |
| 53 | no script errors | Attacker page with its own key vs local nursery | no script errors | As expected | PASS |
| 54 | phone reconnects to whoever has the nursery's id | Fake nursery takes the real nursery's id vs local phone | phone reconnects to whoever has the nursery's id | As expected | PASS |
| 55 | phone refuses a nursery that can't prove its key | Fake nursery takes the real nursery's id vs local phone | phone refuses a nursery that can't prove its key | As expected (The nursery couldn’t prove who it is, so this phone stopped talking to it.) | PASS |
| 56 | phone sends no name, alert topic or settings to a fake nursery | Fake nursery takes the real nursery's id vs local phone | phone sends no name, alert topic or settings to a fake nursery | As expected (['incoming', 'auth']) | PASS |
| 57 | phone does not show a fake nursery's status as connected | Fake nursery takes the real nursery's id vs local phone | phone does not show a fake nursery's status as connected | As expected | PASS |
| 58 | an impostor can't silence the lost-connection alarm or make the phone forget its pairing | Fake nursery takes the real nursery's id vs local phone | an impostor can't silence the lost-connection alarm or make the phone forget its pairing | As expected | PASS |
| 59 | phone sends nothing to a nursery on the old protocol and says it needs updating | Fake nursery takes the real nursery's id vs local phone | phone sends nothing to a nursery on the old protocol and says it needs updating | As expected (The nursery is running an older version of Lullo. On the nursery, reload Lullo (or tap its update banner), then try again.) | PASS |
| 60 | a deny from an unverified nursery keeps the alarm and the pairing | Fake nursery takes the real nursery's id vs local phone | a deny from an unverified nursery keeps the alarm and the pairing | As expected | PASS |
| 61 | phone refuses a nursery with a different key and sends nothing | Fake nursery takes the real nursery's id vs local phone | phone refuses a nursery with a different key and sends nothing | As expected (["incoming"]) | PASS |
| 62 | a phone stops waiting for approval after 2.5 minutes | Fake nursery takes the real nursery's id vs local phone | a phone stops waiting for approval after 2.5 minutes | As expected | PASS |

Evidence: the run log for each line is in the final regression output summarized in `docs/SECURITY_TEST_RESULTS.md`; the test code is `tests/e2e.py` (`test_attacks`, `test_fake_nursery`) and `tests/attacker.html`. "Expected" is the property each check asserts, as named in the test.

## 20. Release candidate and pull request (4P)

Branch `phase-4-rc`, version `2026.12.06-4` (commit `4bd34d8`). Draft pull request: [jaimeew7675-boop/lullo#5](https://github.com/jaimeew7675-boop/lullo/pull/5) into `main`. Not merged; not deployed.

## 21. Remaining risks

- **Real devices untested** (Safari autoplay, iOS screen lock and background suspension, Home Screen storage, real cameras, heat and battery over a night).
- **Open findings:** F15 (`main` not protected; owner setting) and F22 (the page's integrity depends on the GitHub account; infrastructure).
- **Third-party services:** the free PeerJS cloud (no availability promise; a hostile server could block but, after F25, not watch), ntfy.sh (delivery not guaranteed; topic is a bearer secret).
- **Old phones during the upgrade** alarm "Not connected" until they update (R2): update the nursery and phones together.
- **Endurance:** 8 hours of real time measured in a browser on Linux with fake media; no real overnight run on the iPad and iPhone.
- **WebKit is not Safari on iOS:** Playwright's WebKit found F28, but Safari on the iPad and iPhone may behave differently (autoplay, Data saver, lock screen).

## 22. Owner actions

1. Run `docs/MANUAL_DEVICE_TESTING.md` on the iPad and iPhone (and Windows if used) and send the results.
2. GitHub settings: protect `main` (require the `tests` checks), turn on private vulnerability reporting, Dependabot alerts and security updates, confirm 2FA.
3. Close Dependabot PR 4 (qrcode-generator 2.0.4); optionally delete the `setup-check` branch.
4. Decide whether to publish a preview at `…/lullo/preview/` (option A in `docs/DEPLOYMENT_GUIDE.md`).
5. Review the draft pull request and approve the release when the device tests pass. Then update the nursery and phones together.

## 23. Readiness assessments

| Area | Rating | Basis |
|---|---|---|
| Security | **PARTIAL** | All automated security tests pass; independent review found no Critical/High/Medium; F15 and F22 open (owner/infrastructure) |
| Authentication | **PASS** (automated) | Device keys, invites, approval, signed handshake, protocol 2; `attacks`, `fake` |
| Authorization | **PASS** (automated) | Roles enforced on the nursery for every message, including `ptest`; `attacks` |
| Privacy | **PASS** (automated) | Nothing new leaves the device; per-phone alert status; no analytics; preview data kept apart (by name on a shared origin) |
| Monitoring reliability | **PARTIAL** | Outage, network impairment, frozen video and 60-, 110- and 240-minute real-time endurance pass in browsers; real devices NOT VERIFIED |
| Notification reliability | **PARTIAL** | States, retry and limits tested; a real alert reaches ntfy.sh with only the alert text; delivery to a locked phone (ntfy app, push) NOT VERIFIED |
| Browser compatibility | **PARTIAL** | Two Chromium builds and Edge pass the full suite; every pair of Chromium, Firefox and WebKit passes in CI; Safari on iPhone and iPad NOT VERIFIED |
| Mobile compatibility | **NOT VERIFIED** | Emulated viewports pass; no physical phone or iPad tested |
| Performance | **PASS** (automated) | ≈ 2–3% of one core on a quiet machine, no leaks in 4 hours; real-device battery and heat NOT VERIFIED |
| Accessibility | **PARTIAL** | axe-core WCAG 2.1 AA clean, keyboard and announcements tested; real screen readers NOT VERIFIED |
| Infrastructure | **PARTIAL** | Works on free services suitable for family use; no availability guarantees, no security headers on GitHub Pages |
| Deployment | **PARTIAL** | CI green, post-release live check, rollback documented; `main` unprotected |
| Commercial readiness | **FAIL** | Needs independent infrastructure, native apps for reliable alerts, real-device validation, legal and support work (Phases 9–11) |

## 24. Release decisions

| Use | Decision | Conditions |
|---|---|---|
| Isolated testing (preview or local) | **GO** | Use test devices and keep normal supervision |
| Family-use production (replace `2026.12.04-3`) | **CONDITIONAL GO** | Owner runs the manual device tests (at least tests 1, 2, 4, 5 and 8.5) with no FAIL; owner approves the merge; update nursery and phones together |
| Limited public beta | **NO-GO** | Needs `main` protection, real-device results across iOS and Android, longer endurance runs, and a decision on signalling and notification infrastructure |
| Commercial release | **NO-GO** | Phases 9–11 (independent infrastructure, native apps, commercial readiness) not started |

## 25. After the first report (`2026.12.06-3` and `-4`)

**Cross-browser testing.** `tests/compat.py` runs a nursery and a phone in every pair of Chromium, Firefox and WebKit (pairing, video, sound, Crying, sounds, talk-back, Data saver, Connection details, reopening, night screen, lost connection, axe-core in each engine), and CI's new `browsers` job runs it plus `pairing security attacks fake a11y` in Microsoft Edge. It found:

- **F28 (Medium, reliability):** asking WebKit to halve the video resolution for Data saver stalled the video. WebKit is now never asked to scale (bitrate and frame-rate caps only); other browsers fall back to the caps if no frames go out within 3 s of scaling. New `saver` group.
- Screen readers were not told about changes of state: `#srSt` (`role=status`) now announces "Nursery: Crying" and "Nursery: Quiet".
- The "for 5 min · on duty" line was cut off with wider text spacing; it wraps now. New text-spacing (WCAG 1.4.12) and 320 px reflow (1.4.10) checks.

**Real ntfy.sh.** New `ntfy` group (internet needed, not in `npm test`): Send a test and a crying alert from the nursery reach ntfy.sh and are read back from a fresh random topic; only the alert text, title and tag leave the house. Delivery from ntfy.sh to a locked phone is still manual test 5.

**Second full regression on `4bd34d8` (`2026.12.06-4`)**, run while the 4-hour and 8-hour endurance runs were using the same 4-core machine:

| Run | Result |
|---|---|
| Playwright Chromium, `bash tests/run.sh` | **255/255** |
| Chromium headless shell (CI's browser) | **255/255** |
| Microsoft Edge | **254/255**: "an expired invitation is rejected" timed out under the load; it passes in both Chromium builds and in CI's Edge job on this commit |
| Cross-browser pairs, `bash tests/run.sh compat` | 152 passed, 1 failed, then the WebKit-nursery + Firefox-phone pair hung under the load; **all 8 pairs pass in CI** on this commit |
| Real services, `python3 tests/e2e.py ntfy live` | **14/14** (7 ntfy.sh, 7 PeerJS cloud) |
| CI (GitHub Actions) on `4bd34d8` | **green**: end-to-end, cross-browser with Edge, supply chain |

No test was removed or loosened. Full list: `docs/SECURITY_TEST_RESULTS.md`.

**Endurance.** Run 3: **240.1 minutes of real time, 2 phones, PASS on all 11 checks**, live at all 240 samples, the second phone reloaded and rejoined 24 times, nursery heap 2.8–3.8 MB with no growth. Run 4: **480.1 minutes (8 hours), 3 phones, PASS on all 12 checks**, live at all 480 samples, no phone ever lost, nursery heap 2.9–3.9 MB with no growth, at most 6 peer connections (2 per phone). Details: `docs/PERFORMANCE_REPORT.md`.

**Readiness changes:** browser compatibility and notification reliability have more evidence but stay **PARTIAL** (Safari on iOS and delivery to a locked phone need the owner's devices); monitoring reliability stays **PARTIAL** for the same reason. The release decisions in section 24 are unchanged.

