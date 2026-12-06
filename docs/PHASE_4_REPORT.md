# Phase 4 report: security release, verification and production readiness

Work branch: `phase-4-rc` (release candidate `2026.12.06-2`), started from `main` at `5118ac7` (`2026.12.04-3`, live) on 6 December 2026. Nothing in this phase was merged into `main` or deployed; the live monitor was not touched.

Lullo is not a medical device and does not monitor breathing. It does not prevent SIDS and does not replace an adult checking on the baby.

**Evidence rules used in this report:** every result below was produced in this phase by a command named next to it. "PASS" means an automated check passed in a browser; it is never a real-device result. Every physical-device item is **NOT VERIFIED** until the owner runs `docs/MANUAL_DEVICE_TESTING.md`.

## 1. Summary

- **Five new defects found and fixed** on the release candidate: media flowing before call verification (F25, High against a hostile signalling server), a signalling-server outage ending live sessions (F26, High for reliability), a phone stuck on Connecting forever when its first attempt stalled (F27, Medium for reliability), talk-back held after a phone vanished (F24, Low/Medium; this is why CI had been red since 4 December), and alert status shared across phones (Low). An independent review of the changes found no Critical/High/Medium issue and six Low/Info points (R1–R6), all fixed or documented.
- **Reliability:** clearer connection states, a Connection details panel, Video frozen when no verified video arrives, sessions survive signalling outages, calls re-placed when the server returns.
- **Notifications:** test alerts go through the nursery like real ones; each phone sees only its own status (configured / handed to ntfy / failed / no alert yet / off); one retry; abuse limits.
- **Accessibility and mobile:** axe-core WCAG 2.1 AA clean on every screen; 44 px targets; screen-reader announcements; iPhone landscape fixed.
- **Testing:** new groups `a11y`, `mobile`, `outage`, `preview`, `stall`, `network`; a 60.1-minute real-time endurance run passed; performance compared with production; CI green, including network impairment with `tc netem`.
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

**PASS: 60.1 minutes real wall-clock time**, 2 phones, scripted night (sounds, light, cries, care log, background phone, reloading phone), no leaks, no errors, live at every sample. A {{E110_LABEL}}. **4-hour and 8-hour runs were not performed** (this environment stops jobs after 2 hours); commands to run them are in `docs/PERFORMANCE_REPORT.md`. No test was shortened and described as longer.

## 8. Mobile and Home Screen app (4E)

- 8 viewports (iPhone SE, iPhone 15 portrait and landscape, Pixel 7, 320 px, iPad portrait and landscape, laptop): no sideways scrolling, 44 px targets, video and Talk on screen. **Chromium emulation, not phones.**
- Safe-area insets and `viewport-fit=cover`; Home Screen manifest unchanged.
- **No service worker** (checked by test), so no device can be held on an old, possibly insecure version; updates still follow the VER check and never reload a monitoring device.
- Real Safari behaviour (autoplay, lock screen, Home Screen storage, Wake Lock) is **NOT VERIFIED**.

## 9. Notification reliability (4F)

- Distinct states on each phone: **Off**; **Set up on this phone** (nursery not yet confirmed); **Set up, no alert yet**; **handed to ntfy at …, delivery not confirmed**; **didn't reach ntfy, even after a retry** (keep the phone unlocked). Each phone sees only its own.
- **Send a test** now goes from the nursery, the same path as a real alert (new message `ptest`: schema, permission, limits of one per 30 s per device and 6 an hour per nursery).
- A failed alert is retried once after 15 s. Real delivery through ntfy.sh and Apple/Google push is **NOT VERIFIED** (ntfy is mocked in tests; manual test 5).
- Guide: `docs/NOTIFICATIONS.md`. Replacements evaluated in `docs/INFRASTRUCTURE_OPTIONS.md` (authenticated or self-hosted ntfy, Web Push for Home Screen apps, native apps); none deployed.

## 10. Performance (4G)

Production vs release candidate, same machine, nothing else running (`docs/PERFORMANCE_REPORT.md`): the RC uses about 0.2–0.4 percentage points more main-thread CPU (new 2-second connection checks), about 2–3% of one core on each device; memory unchanged; Data saver ≈ 270 kbit/s vs ≈ 710 kbit/s. No optimization was needed for this release; the phone's ~30 style recalculations a second (both versions) are noted for Phase 5.

## 11. Infrastructure (4H)

`docs/INFRASTRUCTURE_OPTIONS.md` compares GitHub Pages, Cloudflare Pages, Netlify and a small VPS (headers, previews, rollback, cost, privacy), signalling and TURN options, and notification options. Recommendation: stay on GitHub Pages and the free PeerJS cloud for family use; consider Cloudflare Pages (real security headers, separate preview origin) and a self-hosted PeerJS/TURN before any public release. Moving hosts means re-pairing every device. **Nothing was purchased or migrated.**

## 12. GitHub and CI (4I)

- CI (`.github/workflows/test.yml`, read-only permissions, actions pinned by SHA): **e2e** job runs every group in the headless Chromium shell, then `network` with `tc netem`; **supply-chain** job runs `npm audit`, `tools/verify-vendor.py`, the CSP check and `tools/secret-scan.py --history`.
- `.github/workflows/release.yml`: after a push to `main`, waits for Pages to serve the new VER, then pairs two browsers through the real PeerJS cloud against the live site.
- Dependabot updates for the three actions were taken; majors of the two vendored libraries are ignored.
- CI was **red since 4 December** (F24). It is green on the release candidate ({{CI_LINE}}).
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

{{REGRESSION}}

## 19. Adversarial testing (4O)

The `attacks` and `fake` groups ran against local servers only (no third-party service was load-tested). Each check below names the environment (local PeerJS + static server, Chromium), the expectation, and the actual result from the final run:

{{ADVERSARIAL}}

## 20. Release candidate and pull request (4P)

Branch `phase-4-rc`, version `2026.12.06-2`. {{PR_LINE}} Not merged; not deployed.

## 21. Remaining risks

- **Real devices untested** (Safari autoplay, iOS screen lock and background suspension, Home Screen storage, real cameras, heat and battery over a night).
- **Open findings:** F15 (`main` not protected; owner setting) and F22 (the page's integrity depends on the GitHub account; infrastructure).
- **Third-party services:** the free PeerJS cloud (no availability promise; a hostile server could block but, after F25, not watch), ntfy.sh (delivery not guaranteed; topic is a bearer secret).
- **Old phones during the upgrade** alarm "Not connected" until they update (R2): update the nursery and phones together.
- **Endurance beyond 60 minutes** of real time not yet measured{{E110_RISK}}.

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
| Monitoring reliability | **PARTIAL** | Outage, network impairment, frozen video and 60-minute endurance pass in browsers; real devices and longer runs NOT VERIFIED |
| Notification reliability | **PARTIAL** | States, retry and limits tested with a mocked ntfy; real ntfy and push delivery NOT VERIFIED |
| Browser compatibility | **PARTIAL** | Two Chromium builds pass; Safari, Firefox and Edge NOT VERIFIED |
| Mobile compatibility | **NOT VERIFIED** | Emulated viewports pass; no physical phone or iPad tested |
| Performance | **PASS** (automated) | ≈ 2–3% of one core, no leaks in 60 minutes; real-device battery and heat NOT VERIFIED |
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
