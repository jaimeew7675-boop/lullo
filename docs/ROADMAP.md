# Lullo roadmap

This is the maintained plan for Lullo. Update it whenever a phase changes status.

**Status words:** Implemented (built and covered by automated tests), Released (on the live site, with the date and version), Verified (also confirmed by the owner on real devices), In progress, Planned, Blocked. Each is separate: released doesn't mean verified.
Automated browser tests are not real-device verification. As of 23 December 2026 **no feature is marked Verified**, because the physical-device checklist in `docs/MANUAL_DEVICE_TESTING.md` has not been run yet. Phases 4 and 5 were released on 7 December 2026, Phase 6 on 8 December 2026 Phase 7 on 11 December, Phase 8 on 16 December and Phase 9 on 23 December 2026, each by the owner's decision with that checklist still outstanding.

**Production:** `2026.12.16-5` (Phase 9, released 23 December 2026; pull request jaimeew7675-boop/lullo#12, merged as `f9721d6`) at https://jaimeew7675-boop.github.io/lullo/.

Lullo is not a medical device and does not monitor breathing. No phase changes that. Intelligent features (Phase 7) are estimates and observations, never diagnoses or guarantees.

| Phase | Name | Status |
|---|---|---|
| 1 | Core baby monitor | Implemented; on production; not Verified |
| 2 | Expanded monitoring | Implemented; on production; not Verified |
| 3 | Security overhaul | Implemented; on production since `2026.12.04-3` (6 Dec 2026); not Verified |
| 4 | Release verification | Implemented; released 7 Dec 2026 (`2026.12.06-4`); not Verified (owner device tests outstanding) |
| 5 | Complete UI/UX overhaul | Implemented; released 7 Dec 2026 (`2026.12.06-8`); not Verified (owner device tests outstanding) |
| 6 | Advanced baby care | Implemented; released 8 Dec 2026 (`2026.12.08-6`); not Verified (owner device tests outstanding) |
| 7 | Lullo Intelligence | Implemented; released 11 Dec 2026 (`2026.12.11-2`, with the Phase 7A connection fix F32); not Verified (owner device tests outstanding). Sound analysis experimental and off by default |
| 8 | Advanced monitoring | Implemented; released 16 Dec 2026 (`2026.12.16-4`, with the F35 fix; record PR jaimeew7675-boop/lullo#11 merged as `9580e67`, checks green); not Verified (owner device tests outstanding). Branch protection for `main` blocked on the owner applying it (`docs/BRANCH_PROTECTION.md`) |
| 9 | Independent infrastructure | Implemented; web app part released 23 Dec 2026 (`2026.12.16-5`); **services not deployed**: hosting, domain and spending need the owner's decisions (`docs/INFRASTRUCTURE_DEPLOYMENT.md`), so F36 is still open on the live site. Not Verified |
| 10 | Native applications | Implemented (iPhone, iPad, Apple Watch and Android apps 10.0.0), pull request; **not released**, not signed, not in a store, not run on physical devices. Stores, signing and push need the owner's developer accounts (`docs/STORE_SUBMISSION.md`) |
| 11 | Commercial release | Planned; blocked on Phases 4, 9 and 10 |

---

## Phase 1: Core baby monitor

- **Objective:** a nursery device streams live video and sound to a parent's phone, with soothing tools.
- **Features:** [x] live video and audio · [x] device pairing (replaced by Phase 3 pairing) · [x] two-way talk (hold to talk) · [x] cry detection · [x] soothing sounds · [x] 3 public-domain lullabies + "Moon drift" · [x] night light
- **Dependencies:** WebRTC (PeerJS), Web Audio, camera and microphone permissions.
- **Acceptance criteria:** the phone shows live video and sound within seconds of pairing; crying for 3 s triggers an alert; sounds start and stop from the phone.
- **Security requirements:** media only to authenticated phones (Phase 3).
- **Testing:** `ipad`, `pairing`, `camera` groups; manual tests 1, 2, 7.
- **Complexity:** Medium. **Status:** Implemented. **Blockers:** none.

## Phase 2: Expanded monitoring

- **Objective:** more than one caregiver, a night's history and better reliability.
- **Features:** [x] movement alerts (not a breathing monitor) · [x] care log · [x] caregiver on duty · [x] night summary (Tonight tab) · [x] data saver · [x] Add to Home Screen (PWA manifest, no service worker) · [x] connection recovery (lost alarm, reconnect)
- **Dependencies:** Phase 1.
- **Acceptance criteria:** two phones watch at once; the on-duty phone chimes first; a dropped connection is announced within about 8 s and recovers without a new invite.
- **Security requirements:** history only for roles that may see it; alert topics never shared between phones.
- **Testing:** `extras`, `update`, `pairing`; manual tests 2–4.
- **Complexity:** Medium. **Status:** Implemented. **Blockers:** none.

## Phase 3: Security overhaul

- **Objective:** only invited, approved devices can see, hear or control the nursery.
- **Features:** [x] device authentication (ECDSA P-256, non-extractable keys) · [x] single-use, 10-minute invitations (QR + 10-character typed code) · [x] nursery approval · [x] roles: owner, parent, viewer, babysitter · [x] session verification (signed transcript with DTLS fingerprints) · [x] individual and full revocation · [x] hash-based CSP for script and style, SRI, frame refusal · [x] privacy controls (clear history, delete all data) · [x] security regression tests (`attacks`, `fake`, `data`, `security`)
- **Dependencies:** WebCrypto, IndexedDB.
- **Acceptance criteria:** the 23 findings in `docs/THREAT_MODEL.md` are fixed, mitigated or accepted with reasons; no Critical or High finding is open.
- **Security requirements:** see `docs/SECURITY_ARCHITECTURE.md`.
- **Testing:** 166 automated checks at the end of Phase 3; manual tests 3, 8.
- **Complexity:** High. **Status:** Implemented. **Blockers:** none.

## Phase 4: Release verification

- **Objective:** prove the security release is safe and reliable before new features.
- **Features:** [x] repository reconciliation · [x] independent-style security review (found and fixed F24–F27 and a notification status leak) · [x] media held back until the call is verified · [x] monitoring states: Monitoring interrupted, Sound unavailable, Camera unavailable, Video frozen, Can't hear the nursery, Weak connection, Not connected · [x] Connection details panel (measured values) · [x] endurance suite (real durations reported in `docs/PERFORMANCE_REPORT.md`) · [x] CI hardening · [x] isolated preview support (`/preview/` folder, own storage) · [x] accessibility (axe-core WCAG 2.1 AA) and mobile layout fixes · [x] notification status per phone, tests through the nursery · [ ] **physical-device testing (owner)** · [ ] **branch protection and repository settings (owner)** · [x] released by the owner (7 December 2026)
- **Dependencies:** Phase 3.
- **Acceptance criteria:** all automated tests pass in both Chromium builds and in CI; no open Critical or High finding; manual device checklist completed by the owner with results recorded.
- **Security requirements:** no regression in any security test; media confidentiality against a hostile signalling server.
- **Testing:** full suite, `network` and `outage` groups, `endurance`, live PeerJS test.
- **Complexity:** High. **Status:** Implemented; released 7 Dec 2026 (`2026.12.06-4`), not Verified. **Blockers:** owner device testing; owner GitHub settings (branch protection, F15).

## Phase 5: Complete UI/UX overhaul

- **Objective:** a calm, premium experience that is easy at 3 a.m.
- **Features:** [x] design system and refreshed visual design keeping the plum, lavender and peach identity (`docs/DESIGN_SYSTEM.md`) · [x] landing page · [x] guided nursery set-up (4 steps) and nursery dashboard · [x] caregiver app with Home, Monitor, Soothe, Care, Settings (bottom navigation on phones, sidebar on computers) · [x] Lullo Nightstand (5 layouts, dimming, warnings never hidden) · [x] customizable Home (order and visibility) · [x] Light, Dark and Night themes, text size, density, reduced motion · [x] one-handed controls (bottom navigation, Talk always within reach) · [x] live connection status in every section · [x] care timeline lanes, filters, Log earlier, Edit · [x] help centre and redacted diagnostic summary · [x] accessibility beyond Phase 4 (`docs/ACCESSIBILITY.md`) · [ ] timeline you can tap to zoom (lanes and filters only for now) · [ ] **owner usability sign-off on iPhone and iPad**
- **Dependencies:** Phase 4 (released first, the same day).
- **Acceptance criteria:** owner usability sign-off on iPhone and iPad; automated accessibility checks pass; no security test changes.
- **Security requirements:** keep the hash-based CSP (no inline styles or scripts); no new outside services.
- **Testing:** visual screenshots per viewport, accessibility checks, full regression.
- **Complexity:** High. **Status:** Implemented; released 7 Dec 2026 (`2026.12.06-8`), not Verified. Report: `docs/PHASE_5_REPORT.md`. **Blockers:** owner device tests (`docs/MANUAL_DEVICE_TESTING.md`, test 11).

## Phase 6: Advanced baby care

- **Objective:** a useful, private care diary shared between caregivers.
- **Features:** [x] breastfeeding timers · [x] last feeding side · [x] bottle tracking · [x] pumping tracker · [x] breast milk inventory · [x] diaper tracking · [x] sleep tracking (logged only) · [x] growth measurements (no percentiles) · [x] tummy time and activities · [x] caregiver handoffs · [x] appointments, vaccinations and reminders · [x] local care-report export (CSV, printable report; nothing uploaded) · [x] IndexedDB storage, offline queue, sync, retention, backup and restore
- **Dependencies:** Phase 5 layout. Done.
- **Acceptance criteria:** entries sync to every permitted phone; export works offline; data deletion removes everything. Met in automated tests (`care` group); see `docs/PHASE_6_TEST_RESULTS.md`.
- **Security requirements:** new message types each need a schema, a permission (`NEED`) and a test; history permission respected; message size under 16 KB. Met: `docs/THREAT_MODEL.md` (Phase 6).
- **Testing:** schema and permission tests for every new message; data deletion tests; offline, conflict, migration and storage-failure tests.
- **Complexity:** Medium–High. **Status:** Implemented; released 8 Dec 2026 (`2026.12.08-6`), not Verified. Report: `docs/PHASE_6_REPORT.md`. **Blockers:** owner device tests (`docs/MANUAL_DEVICE_TESTING.md`, test 12).
- **Not verified:** real iPhone/iPad behaviour (Safari storage limits, printing to PDF, the share sheet, timers after the phone sleeps). See `docs/MANUAL_DEVICE_TESTING.md`.

## Phase 7: Lullo Intelligence

- **Objective:** helpful observations from the family's own data, computed on the device.
- **Features:** [x] personalized noise detection (room profile, experimental) · [x] cry and fuss classification (experimental labels beside the unchanged detector, off by default) · [x] false-positive feedback ("What happened?", affects labels only) · [x] care-history context while crying is detected · [x] estimated nap windows (ranges, confidence, sources, adjustable, can be turned off) · [x] sleep pattern summaries (recorded sleep only) · [x] soothing summaries (correlation only, never changes playback) · [x] Insights dashboard · [x] weekly report (CSV, print) · [x] routines and suggested routines (applied only after review) · [x] Settings › Intelligence (switches, reset, clear)
- **Dependencies:** Phase 6 data. Done.
- **Acceptance criteria:** every result is labelled as recorded, detected or estimated; the user can correct it; nothing is sent off the device. Met in automated tests (`intel` group); see `docs/PHASE_7_TEST_RESULTS.md`.
- **Security requirements:** on-device processing only; no audio leaves the nursery for analysis. Met: three new messages (`sai`, `cfb`, `sactl`) with schemas, permissions and tests; `docs/THREAT_MODEL.md` (Phase 7).
- **Testing:** labelled test recordings, false-positive rates published: synthetic only so far (`docs/INTELLIGENCE_ACCURACY.md`). **Not met for real crying:** no consented real recordings were available, so sound analysis stays experimental and off by default.
- **Phase 7A stabilization (11 Dec 2026):** the intermittent connection failure before the nursery's challenge was traced to two Chromium WebRTC behaviours and fixed in the nursery (F32; Phase 6 `2026.12.08-6` had the same problem and got the fix with this release); qrcode-generator 1.5.2 merged; full regression 520/520.
- **Complexity:** High. **Status:** Implemented; released 11 Dec 2026 (`2026.12.11-2`, jaimeew7675-boop/lullo#9, `ffdc327`; release check and live test 7/7 on the live site), not Verified. Report: `docs/PHASE_7_REPORT.md`. **Blockers:** owner device tests (`docs/MANUAL_DEVICE_TESTING.md`, tests 12 and 13, including 13.13 for the connection fix; tests 1–11 also outstanding); a consented, licensed set of real infant recordings before sound analysis could leave experimental status.

## Phase 8: Advanced monitoring

- **Objective:** better pictures and sound in more situations, several nurseries, several babies.
- **Features:**
  - [x] multiple nursery devices (camera slots, each with its own pairing and alerts)
  - [x] All cameras: grid, split, focus, full screen
  - [x] multi-camera Nightstand (Night view)
  - [x] digital zoom, pinch and pan
  - [x] brightness, contrast, gamma and low-light boost (software brightening only; it is **not** infrared night vision)
  - [x] picture-in-picture and on-picture zoom controls
  - [x] streaming quality Automatic/Low/Standard/High with adaptive steps
  - [x] user-selectable audio-only monitoring
  - [x] expanded per-camera diagnostics from measurements
  - [x] possible obstruction warning
  - [x] multiple baby profiles with isolated care, timers, insights and permissions
  - [x] Midnight blue, mobile-first restyle
- **Dependencies:** Phase 4 diagnostics, Phase 6 care sync.
- **Acceptance criteria:**
  - Each camera keeps its own health reporting and alarms, so a failure is never shown as normal.
  - Audio only never hides crying alerts or warnings.
  - One baby's records never reach a phone on another baby's profile.
- **Security requirements:**
  - Each stream is bound to the session and held back until verified, as before (audio only re-attaches only on a verified call).
  - Profile permissions are enforced on the nursery.
  - The CSP is loosened only to `frame-src 'self'`, for Lullo's own tiles (F33).
- **Testing:** `monitor` and `profiles` groups, plus the full regression, cross-browser and endurance runs; results in `docs/PHASE_8_TEST_RESULTS.md`; manual test 14.
- **Complexity:** High.
- **Status:** Released 16 Dec 2026 (`2026.12.16-4`), not Verified.
- **Blockers:**
  - The owner has to apply branch protection (`docs/BRANCH_PROTECTION.md`).
  - Real-device checks (test 14).

## Phase 9: Independent infrastructure

- **Objective:** remove reliance on free shared services, without interrupting the live monitor.
- **Features:**
  - [x] private signalling (PeerJS-compatible, signed token per connection, room address bound to the nursery key, rate limits, graceful shutdown)
  - [x] relay (TURN) with short-lived server-issued credentials, renewed automatically; coturn config that refuses private addresses; Cloudflare TURN option
  - [x] Web Push (VAPID) alerts with receipts, revocation, expiry and deduplication; server-side ntfy relay (fixes F36); crying, fussing, lost-nursery, reminder and test alerts
  - [x] HTTP security headers for a host that can send them (`_headers`, Caddy)
  - [x] cost model, configurable limits, budget alerts (`docs/INFRASTRUCTURE_COST_MODEL.md`)
  - [x] health, status page and metrics (`docs/SERVICE_MONITORING.md`)
  - [x] Docker, Compose, CI deploy workflow, rollback (`docs/INFRASTRUCTURE_DEPLOYMENT.md`)
  - [x] migration plan with backup, restore and re-pairing (`docs/MIGRATION_GUIDE.md`)
  - [ ] deployed staging and production (owner decisions D1–D6)
  - [ ] repository settings: branch protection, Dependabot alerts, private vulnerability reporting (owner)
- **Dependencies:** owner approval for hosting, a domain and any spending.
- **Acceptance criteria:** everything testable locally without accounts; production unchanged until the new setup is verified and approved; no server receives decrypted media.
- **Security requirements:** no server ever sees decrypted media; credentials short-lived; logs minimal; nursery-side authorisation unchanged.
- **Testing:** `tests/run.sh infra` (services unit tests and 7 browser groups), local load tests up to 10,002 connections, full regression; results in `docs/PHASE_9_TEST_RESULTS.md`; manual test 15.
- **Complexity:** High.
- **Status:** Implemented and tested locally; not deployed; not Verified.
- **Blockers:** owner decisions (hosting, domain, spending), repository settings, real-device checks (test 15).

## Phase 10: Native applications

- **Objective:** reliable locked-screen alerts and background behaviour the web can't provide.
- **Features:** [x] shared core, checked against the web app · [x] Android app (phone and nursery) · [x] iPhone and iPad app (phone and nursery) · [x] background monitoring where the system allows it · [x] reconnection and connection-loss alarms · [x] widgets, Live Activity, picture-in-picture · [x] Apple Watch companion · [x] native push through the services (APNs, FCM), with receipts · [x] keys in the Secure Enclave or Keystore, encrypted storage · [x] native diagnostics and permissions · [ ] **signing, stores and real push (owner's accounts)** · [ ] **physical-device testing (owner)**
- **Dependencies:** Phase 9 services deployed (for alerts while the app is closed); Apple Developer and Google Play accounts.
- **Acceptance criteria:** same security protocol as the web app (met in automated tests); alerts arrive on a locked phone in tests on real devices (**not met yet: not tested**).
- **Security requirements:** same pairing and media hold-back; keys in the platform keystore.
- **Testing:** `docs/PHASE_10_TEST_RESULTS.md`; manual tests 16 to 19.
- **Complexity:** Very high. **Status:** Implemented, pull request, not released, not Verified. **Blockers:** owner accounts, device tests, services hosting.

## Phase 11: Commercial release

- **Objective:** a product other families can rely on.
- **Features:** [ ] limited beta · [ ] production security review (independent) · [ ] privacy and legal review · [ ] accessibility review · [ ] customer support · [ ] App Store submission · [ ] Google Play submission · [ ] sustainable pricing · [ ] release management
- **Dependencies:** Phases 4, 9, 10.
- **Acceptance criteria:** independent review with no open Critical or High findings; support and incident processes in place.
- **Security requirements:** coordinated disclosure policy (SECURITY.md), incident response (docs/INCIDENT_RESPONSE.md) staffed.
- **Testing:** beta feedback, external penetration test.
- **Complexity:** Very high. **Status:** Planned. **Blockers:** earlier phases.

## Earlier ideas kept for later

- Cry translator (likely reason from the care log) → Phase 7 deliberately does **not** do this: it shows care context while crying is detected, labelled as not the reason. Lullo doesn't claim to translate crying.
- Sleep forecast → Phase 7 (estimated nap windows, as ranges from recorded sleep; never a schedule).
