# Changelog

Versions are the app's `VER` (date and a counter). Lullo is not a medical device and does not monitor breathing.

## Phase 10 Native applications: apps 10.0.0, web `2026.12.23-1` (pull request, not released)

- **New: native apps for iPhone, iPad, Apple Watch and Android** (`native/`), not web wrappers. Each phone or tablet can be the parent's phone or the nursery, and works with web devices and existing babies, care history and backups. Nothing is signed or in a store.
- **Android** keeps watching with the screen off. **iPhone** keeps playing the nursery's sound in the background, which keeps it connected. Lost-connection and crying alarms, picture-in-picture, widgets, diagnostics and permission help on both; Live Activity and a watch app for Apple.
- **iPhone and iPad say when they stop.** If iOS ends the app, it crashes or it is swiped away while monitoring, "Lullo stopped" appears within about a minute (needs notifications allowed). The lock screen and Dynamic Island stop saying "Quiet" within 90 seconds, the Apple Watch within 2 minutes.
- **Push for closed apps** through Apple and Google, with receipts. It needs Lullo's own service and the owner's accounts, so it is off.
- **Web app (every device):** one fix. Sending a message while a connection closes no longer logs an error (F41).
- An independent review of the native code found 14 problems, 3 of them serious; all are fixed (`docs/PHASE_10_REPORT.md`).
- Results: `docs/PHASE_10_TEST_RESULTS.md`. **Not verified on physical devices.** Store requirements: `docs/STORE_SUBMISSION.md`.

## 2026.12.16-5: Phase 9 Independent infrastructure

**Released 23 December 2026** with the owner's approval: pull request [jaimeew7675-boop/lullo#12](https://github.com/jaimeew7675-boop/lullo/pull/12), squash-merged as `f9721d6` at 14:25:56 UTC (final branch commit `6201c5a`, all 8 check runs green).
- The live site served `2026.12.16-5` within 45 seconds. `index.html`, `sw.js`, `lullo-config.json` and `vendor/peerjs.min.js` on the live site are byte-identical to the merged commit.
- **What went live is the web app only. Lullo's own services are not deployed**: production keeps GitHub Pages, the public PeerJS server and ntfy.sh until the owner approves hosting (`docs/INFRASTRUCTURE_DEPLOYMENT.md`).
- Live test against the live site (`LULLO_LIVE=… python3 tests/e2e.py live`): all passed. Release check workflow on `f9721d6`: green.
- `tests` workflow on `main` after the merge: supply chain, end-to-end and services green; **cross-browser failed one check**. Cause: the test read the frame counter before the first frame had been decoded. The app was not at fault; the test now waits up to 10 s (in the next release's pull request).
- **Still open: F36.** Locked-phone alerts through ntfy still don't arrive from the live web nursery; the phone says so. That needs the services deployed.
- **Verified on devices: no** (device test 15).

What changed on the live site (GitHub Pages, no services):
- **Phone, Settings › Locked-phone alerts:** a note says ntfy alerts may not arrive and to keep the phone unlocked with Lullo open. Found this phase (F36): since December 2026 ntfy.sh refuses messages sent from web pages (HTTP 403 for any browser `Origin`), so locked-phone alerts from the live nursery have stopped arriving. The fix needs a server, which this phase builds.
- **Every device:** reconnection attempts to the signalling server are spaced at least 2.5 s apart. Each failed attempt fired two retries, so a refusing server saw attempts multiply.
- **Every device:** reads `lullo-config.json` (no services named in the GitHub Pages copy: nothing else changes). A config may also name a new address (`moved`): the page then shows "Lullo has a new address" with the steps, at most once a day, never a redirect.

What a deployment with Lullo's own services adds (all opt-in by config, `docs/INFRASTRUCTURE_ARCHITECTURE.md`):
- **Private signalling** (`services/`): PeerJS-compatible, a one-use signed token per connection (same device key as pairing), the nursery's room address bound to its key (another key can't take it), origin checks, per-address and per-connection limits, lockout after repeated bad tokens, idle cleanup, graceful shutdown. Live sessions keep running peer to peer while it restarts.
- **Relay (TURN):** short-lived credentials from the service (coturn REST or Cloudflare TURN), renewed at half their life; direct first, relay as fallback; production coturn config refuses private and loopback addresses and caps each relay at 1.5 Mbit/s.
- **Alerts:** Web Push (VAPID, RFC 8291) and ntfy topics published by the server. Crying, fussing (opt-in), "can't reach the nursery" (fires once if the nursery's 3-minute watch isn't renewed), care and routine reminders, test. The nursery names only the kind of alert; the server owns the texts. New messages: phone → nursery `wcap {ch,c,f}` (`NEED` push), nursery → phone `nst {at,nt,wp,rcv,test}`. The phone shows "accepted by the push service" separately from "shown on this phone" (a receipt from `sw.js`). Subscriptions are revoked when turned off or when the phone is removed, expire 90 days after last use, and are deduplicated per event.
- **Headers** for a host that can send them (`_headers` from `tools/build-site.py`, Caddy): CSP with `frame-ancestors 'self'`, HSTS, nosniff, Referrer-Policy, Permissions-Policy, COOP, CORP.
- **Tools:** `tools/build-site.py`, `tools/serve-site.py`, `tools/check-deploy.py`, `services/bin/lullo-keys.js`, `services/tools/load.js`; `deploy/` (Docker Compose for production and local development, Caddy, coturn); `.github/workflows/deploy-site.yml` (manual, Cloudflare Pages, skipped until configured); Dependabot config.

Bugs found and fixed while testing (none on the live site):
- After the private services restarted, a nursery never got back: PeerJS clears its id while disconnected, so the token was signed for "null", and the doubled retries grew to about 60 attempts a second. Fixed (`reconn`), tested in `outage`.
- The per-address lockout after bad tokens never engaged. Fixed, unit-tested.
- Alert subscriptions expired 90 days after creation even while in use. Now 90 days after last use.
- About 1 VAPID key in 256 was generated 31 bytes long, and the services then refused to start (F40). Keys are padded now; a saved short key still works.
- The server could exceed ntfy.sh's anonymous limit (about 250 messages a day per sending address, and the server is one address for everyone): capped at 240 a day by default (`NTFY_MAX_PER_DAY`).

Tests: `bash tests/run.sh infra` (27 services unit tests, then 7 browser groups against real local services and coturn); local load test with 10,002 signalling connections; full results in `docs/PHASE_9_TEST_RESULTS.md`.

## 2026.12.16-4: Phase 8 Advanced monitoring, release version

Everything in `2026.12.13-2` below, plus the changes in this section (`2026.12.16-1` to `-3` were intermediate builds on the branch).

**Released 16 December 2026** with the owner's approval: pull request [jaimeew7675-boop/lullo#10](https://github.com/jaimeew7675-boop/lullo/pull/10), squash-merged as `b90dd21` (final branch commit `67b8574`, all three required checks green in both CI runs).
- The live site served `2026.12.16-4` within a minute of the merge (`curl`, 09:26 UTC).
- Release check workflow on `b90dd21`: green. `tests` workflow on `main`: supply chain and cross-browser green; end-to-end failed one check (an intermittent PeerJS console error on the nursery in the `care` group, not reproduced locally; open issue in `docs/PHASE_8_TEST_RESULTS.md`), then passed on a re-run of that job.
- Live test against the live site (`LULLO_LIVE=… python3 tests/e2e.py live`): **7/7**.
- Before the merge, on `2026.12.16-4`: full regression 656/656, cross-browser 230/230, endurance 60.1 min with 3 phones 13/13, All cameras endurance 30.1 min with 3 cameras 17/17, performance unchanged (`docs/PERFORMANCE_REPORT.md`).
- **Verified on devices: no.** Device test 14 (14.1–14.16) and tests 1–13 are NOT VERIFIED.
- Still open: branch protection for `main` is blocked on the owner (`docs/BRANCH_PROTECTION.md`); F34 is an engine issue in Playwright's WebKit, mitigated by `rv`.
- Release record: pull request [jaimeew7675-boop/lullo#11](https://github.com/jaimeew7675-boop/lullo/pull/11), merged as `9580e67`; `tests`, release check and Pages deploy on `9580e67` all green.

- **Fixed: a phone could show "Quiet" while the nursery was fussing or crying (phones, all versions before this one; F35).**
  - The nursery sends its current state right after accepting the phone. If it arrived while the phone was still checking the nursery's signature, the phone dropped it and showed Quiet until the state next changed.
  - It could happen after any reconnection, more often on slower phones.
  - The phone now holds those messages and handles them once the nursery has proved its key. Nothing is handled before that.
- **A frozen picture repairs itself (phone and nursery).** If the phone's picture stops for 6 s while sound still arrives and the nursery's camera works, the phone asks the nursery for a new video call (new message `rv`).
  - The "Video frozen" warning stays up until frames move again.
  - The nursery places the new call through the same verification as every call.
  - Limits: at most once per 20 s and 6 times an hour per phone, never within 15 s of a call, and never in Audio only.
  - Found because Playwright's WebKit sending video to Firefox stalls by itself (F34).
- **Automatic quality no longer drops right after connecting (nursery).**
  - A new call's encoder reports "bandwidth" while it ramps up, so Automatic went to Standard about 6 s after every pairing, after Audio only and after a rebuilt call, for at least 20 s. The phone said the bandwidth was limited.
  - It now waits 20 s after a new call or a re-attached camera before judging.
  - At full quality, "bandwidth" now counts only when the browser's own estimate of the network is below about 2.25 Mbit/s and not still climbing. After Audio only, the encoder kept saying "bandwidth" because the browser's own 2.5 Mbit/s ceiling held it, while the network estimate was 5.9 Mbit/s (measured), so Automatic dropped to Standard about 26 s after the camera came back. Packet loss, delay and a busy processor still step down at once.
- **Home Screen icons and the link preview** are now Midnight blue (sky-blue moon on navy), drawn by `tools/make-icons.py` from the in-app logo and the self-hosted fonts.
- Tests:
  - `monitor` checks that Automatic stays at full quality after pairing, after Audio only and after a rebuild, and that a stalled video is detected, rebuilt on a verified call and cleared, and that repeated or malformed `rv` messages are refused.
  - `tests/stall-probe.py recover` measures whether a real stall recovers.
  - Cross-browser output reports each pair's rebuilds.
  - The cross-browser All cameras check now requires the tile to show the nursery's actual state instead of "Quiet": WebKit's built-in fake microphone is loud enough for the cry detector to hear crying, so a WebKit nursery is often, rightly, Crying.

## 2026.12.13-2: Phase 8 Advanced monitoring (review version, superseded by 2026.12.16-4)

**Status:**
- Implemented and tested in browsers on branch `claude/hopeful-fermat-mfir96`. Not merged and not on the live site.
- Not verified on real devices. Results: `docs/PHASE_8_TEST_RESULTS.md`.

Lullo is not a medical device and does not monitor breathing.

**Caregiver phone**
- **Watch up to 4 nurseries.** Opening an invite from another nursery asks "Add as another camera?".
  - Each camera has its own pairing, permissions, alerts, warnings and reconnection.
  - Monitor › Cameras lists them, renames this one and switches between them.
- **All cameras:** every camera live on one screen.
  - Layouts: Grid, Split or Focus, plus full screen.
  - Night view: a dark page with a big clock, each camera's state and warnings in large type, pictures dimmed.
  - Crying and lost-connection alarms sound for every camera, with the camera's name announced.
- **Zoom and pan:** pinch, double-tap, drag, Ctrl+scroll or the +/− buttons, up to 4×.
- **Picture:** brightness, contrast, shadows (gamma) and a Low-light boost, saved per camera on this phone. On iPhone and iPad the shadows control is hidden; the others work.
- **Float (picture-in-picture),** where the browser supports it.
- **Streaming quality:** Automatic (new default), Low (Data saver), Standard, High, or Audio only.
  - Automatic starts at full quality and lowers itself on packet loss, delay or limited bandwidth, saying why.
  - Audio only stops the video completely. Sound, crying alerts and every warning carry on.
- **Connection details** now also show measured jitter, playback delay, dropped frames, freezes, decoding time and filled-in sound.
- **Babies:** one nursery can keep up to 6 babies' care apart: history, timers, milk, reminders, routines and insights.
  - Owners add, rename and remove babies and choose which phones see which baby.
  - Care, Home, Nightstand and exports show the baby's name when there is more than one.
- **New look: Midnight blue.**
  - Deep navy, sky-blue buttons and mint for calm. Alarms stay clearly red, and fussing is amber.
  - Larger touch targets (48 px) on phones and tablets, and bottom-sheet dialogs on phones.
  - A sideways layout for phones on Home and Monitor.
  - The nursery's night screen stays black.

**Nursery (iPad, tablet or computer)**
- Sends each phone the quality it chose, and adjusts Automatic from its own measurements.
- **Possible obstruction:** warns the phones (and shows "Picture" on the dashboard) when the picture is very dark or has almost no detail for a while, for example a covered lens or a camera facing a wall. This is a warning, never an alarm, and it doesn't change crying alerts.
- Keeps each baby's care separate and enforces which phones may see which baby.

**Security and repository**
- CSP `frame-src 'none'` → `'self'` for All cameras. The page still refuses to run in any frame except its own tile (F33 in `docs/THREAT_MODEL.md`).
- New messages, each with a schema, a permission and tests:
  - `qm`, `qi`, `ob` (monitoring);
  - `prof`, `pedit`, `pacc`, `profs`, `pacl` (babies).
- Branch protection for `main`:
  - an importable ruleset (`docs/github/main-ruleset.json`), owner steps (`docs/BRANCH_PROTECTION.md`) and a read-only checker (`tools/check-protection.py`).
  - **Not active yet:** the owner has to apply it.
- Phase 7 and 7A release records reconciled across all documents.
- Tests: new `monitor` and `profiles` groups; a check in the `network` group that Automatic quality steps down on real packet loss (tc netem); `tests/endurance-grid.py`, a wall-clock endurance test with 2–4 nurseries streaming into one phone's All cameras page; `tools/screenshots-p8.py`.

**Fixed before review (found in the Phase 8 screenshots)**
- On phones, the live view's toolbar put up to nine buttons in one row, and labels ran together ("Listening Brighten"). It now uses rows of four.
- In All cameras, a tile's frame is short and wide, so the phone-landscape layout applied inside it: the picture took half the tile with the buttons beside it. Tiles now keep one column, so the picture fills the tile.

**Test fixes (no app change)**
- The Routines Snooze/Dismiss check no longer fails between 23:00 and 24:00 UTC, when another routine in the same test is also due.
- `tests/endurance-grid.py` tracks every camera in Audio only (and checks that no video reaches them), and clears the detector's counters before forcing a cry.

## 2026.12.11-2: Phase 7 Lullo Intelligence and Phase 7A stabilization (production, released 11 December 2026)

Released on 11 December 2026 with the owner's approval: pull request [jaimeew7675-boop/lullo#9](https://github.com/jaimeew7675-boop/lullo/pull/9), squash-merged into `main` as `ffdc327`. GitHub Pages served it about a minute later. On `ffdc327` the `tests` workflow and the release check workflow (live test against the site) were green, and a live test run by hand against the live site passed 7/7 through the real PeerJS cloud.

- **Implemented and released:** everything in `2026.12.10-4` below, plus the changes here.
- **Verified on real devices:** no. Tests 1–13 in `docs/MANUAL_DEVICE_TESTING.md` are all NOT VERIFIED (13 is Phase 7, 13.13 the connection fix).
- Sound analysis stays experimental and off by default; its accuracy is measured on synthetic recordings only.

Lullo is not a medical device and does not monitor breathing.

**Nursery (iPad, tablet or computer)**
- **Fixed: a phone could sometimes wait 12–15 seconds to connect (F32).** Now and then the nursery's first message to a newly connected phone, the pairing challenge, never arrived, and the phone waited in silence until it rebuilt the connection. On a busy computer this happened to about 3–5 % of connections; the previous version (`2026.12.08-6`) did the same (7 of 200 connections under CPU load). There were two causes in Chrome's WebRTC: a message sent at the very moment the connection opens can be silently lost, and the "connection open" event can fire twice, which the nursery took for a second connection and closed. The nursery now waits 100 ms before sending the challenge, sends the same challenge again (at about 0.8, 2.3 and 5.3 s) until the phone answers, and treats a repeated "open" as the same connection. An old entry is replaced only if its connection is already closed. Under the same load: 0 of 300 connections missed. Pairing, keys, invites and every check after the challenge are unchanged; nothing new is sent before a phone proves its key. Phones need no change (they have ignored repeated challenges since protocol 2), but get the update like every other device.
- `2026.12.11-1` was an intermediate build with only the challenge timing.

**Repository**
- `qrcode-generator` 1.4.4 → 1.5.2 (the 9 December maintenance below) was merged into Phase 7 from branch `deps-qrcode-1.5.2` and released with it. The vendored file and its integrity hash are unchanged (its `qrcode.js` is byte-identical to 1.4.4). Dependabot then closed its own pull request [jaimeew7675-boop/lullo#7](https://github.com/jaimeew7675-boop/lullo/pull/7) as no longer needed.
- Tests: two new `attacks` checks reproduce each cause on purpose (a lost first challenge; a channel that opens twice). The test helper no longer reconnects when a challenge is missing: a missing challenge now fails the test.
- Open (tests only, not the app): CI's cross-browser job stalled twice in pull-request runs (Firefox nursery + WebKit phone) and once timed out reloading a WebKit page; none of this was reproduced locally. `tests/compat.py` now limits every page call to 20 s, so a stall fails fast and names the engine. Carried into Phase 8 (`docs/PHASE_7_TEST_RESULTS.md`, "CI cross-browser stalls").

## 2026.12.10-4: Phase 7 Lullo Intelligence (released as part of 2026.12.11-2)

`2026.12.10-1` to `-3` were intermediate builds of this list. Fixed in `-2` to `-4`: the Settings › Intelligence switches are named like the other switches; a night waking no longer shows a nap window (on Insights and the Nightstand), it says nap windows are estimated for the daytime; a typical wake-up no longer comes out as an afternoon time when one night ended before 4 am; a range whose ends are equal shows one time; the nursery's sound analysis card reads as a sentence.

Never on production by itself: released as part of `2026.12.11-2`. Not verified on real devices (`docs/MANUAL_DEVICE_TESTING.md`, test 13). Lullo is not a medical device and does not monitor breathing. Nothing here diagnoses, detects emergencies or explains why a baby cries. Everything is worked out on the family's own devices: there is no AI service, account, cloud processing or subscription.

**Caregiver phone**
- **Care › Insights:** nap window (an estimated range from recorded awake times, with confidence and the records it used; "Learning your routine" until there are enough; shift it by 15 or 30 minutes or turn it off), typical bedtime and waking, sleep compared across yesterday, the last 7 days, the 7 before and the last 30 days (recorded sleep only, averaged over days with sleep recorded), soothing sounds used (with a note that settling after a sound doesn't mean the sound caused it), detected crying and fussing with "What happened?", and a weekly report (this week, the week before, the 4-week average) to save as a spreadsheet or print. Each item says whether it was recorded, detected or estimated.
- **While crying is detected:** Home shows the care context (last feed and side, last diaper, how long awake, the usual awake window, what is playing), labelled "not the reason for crying". When it ends, a short "What happened?" question (fed, changed, soothed, and so on) can be answered or dismissed.
- **Care › Routines:** morning, bedtime, feeding, pumping, tummy time, bath, handoff or your own, on chosen days; reminders on open phones with Snooze and Dismiss (per phone) and, if you choose, a detail-free locked-phone alert. Suggestions from your records are added only after you review and save them.
- **Home:** an Insights card (can be hidden with Customise). **Soothe:** recent soothing sessions. **Monitor:** the sound analysis status. **Nightstand:** the nap window estimate. Crying, connection and health warnings still come first everywhere.
- **Settings › Intelligence:** switch insights, nap estimate, soothing summaries, the crying context card and routine reminders on or off for this phone; review what is used; owners turn sound analysis on or off, learn the room, reset what it learned, or clear intelligence history.
- Accessibility fix: on screens narrower than 380 px the live toolbar buttons kept their visible icons but lost their names for screen readers; they now keep them.

**Nursery**
- Records detected crying and fussing episodes (from the existing detector's own states) and soothing sounds that played for 10 seconds or more; kept at most 90 days.
- **Sound analysis (experimental, off by default):** labels sounds as cry-like, talking or TV, music, steady noise or unclear, learns the room's usual background, and learns from "not crying" answers. Tested only on synthetic recordings (`docs/INTELLIGENCE_ACCURACY.md`). It never changes alerts: crying alerts, the lost-connection alarm and locked-phone alerts work exactly as before, with it on or off. It switches itself to a lighter mode or pauses on a slow device.
- Fixed before release: a crash on reload with sound analysis on and the room learned (a date helper used before it was defined).

**Security:** three new messages (`sai`, `cfb`, `sactl`) and three new record kinds (`epi`, `sth`, `rtn`), each with a schema, a permission and tests; viewers get no insights or episodes; phones can't create or rewrite detected records. See `docs/THREAT_MODEL.md` (Phase 7) and `docs/INTELLIGENCE_ARCHITECTURE.md`.

**Older versions:** a Phase 6 phone keeps working with this nursery and ignores the new records. A Phase 7 phone with a Phase 6 nursery hides sound analysis and Routines and says the nursery needs updating.

## Repository maintenance, 9 December 2026 (no change to the app)

Made on branch `deps-qrcode-1.5.2`; reached `main` with Phase 7 in `2026.12.11-2` (above).

- `qrcode-generator` 1.4.4 → 1.5.2 (Dependabot pull request [jaimeew7675-boop/lullo#7](https://github.com/jaimeew7675-boop/lullo/pull/7), done by hand so the vendored copy stays checked). The library's `qrcode.js` in 1.5.2 is byte-identical to 1.4.4, so `vendor/qrcode.js` and its integrity hash are unchanged and devices download nothing new; `VER` stays `2026.12.08-6`. Updated: `package.json`, `package-lock.json`, the pin in `tools/verify-vendor.py`, and `docs/sbom.cdx.json` (regenerated; it now also lists `axe-core`, the test-only accessibility checker added in Phase 4).

## 2026.12.08-6: Phase 6 care diary (released 8 December 2026; replaced by 2026.12.11-2)

Released on 8 December 2026 with the owner's approval (pull request [jaimeew7675-boop/lullo#8](https://github.com/jaimeew7675-boop/lullo/pull/8)). Served by GitHub Pages within a minute of the merge (`52f9e15`); on the live site the live test passed 7/7 through the real PeerJS cloud and the release check workflow was green. Not verified on real devices: test 12 in `docs/MANUAL_DEVICE_TESTING.md` is still to be run. On first load the nursery moves the old care log into the new diary; after the update, take a care backup on the nursery (dashboard, Care history, Back up).

Care becomes a care diary shared between caregivers, stored on the nursery and copied to every phone allowed to see history. Lullo is not a medical device and does not monitor breathing; the diary records what caregivers enter and never diagnoses.

**Caregiver phone (Care)**
- Views: Today, Feeding, Sleep, Diapers, Pumping, Milk, Growth, Activities, Handoff, History and Reports, with a quick-log bar (Left, Right, Bottle, Diaper, Sleep, More) within thumb reach.
- Breastfeeding timers for each side: switch, pause, resume, finish; last side, time per side and in total, time since the last feed. Timers are stored as timestamps on the nursery, so they keep running through reloads, lost connections and a closed app, and every phone sees them.
- Bottles (breast milk, formula or mixed; offered and taken; ml or oz), pumping (left, right or both, with a timer, optionally straight into stored milk), a milk inventory (room, fridge, freezer, thawed; oldest first; use, thaw, move, discard; never below zero; the CDC's storage guideline shown for reference with a note that Lullo can't tell whether milk is safe).
- Diapers (wet, dirty, both, dry; optional colour and texture), sleep (timer or manual, nap or night; sessions across midnight split correctly by day), growth (weight, length, head; metric or imperial; a chart, no percentiles), tummy time and other activities with timers, appointments and vaccinations you enter, reminders, notes and a caregiver handoff with acknowledgement.
- Every entry can be added later, edited and deleted (with confirmation). Charts for days, weeks and months; tap for details; date navigation and timeline zoom.
- Reports: 7, 30 or 90 days or a chosen range, spreadsheet (CSV, metric and imperial columns), printable report (print or save as PDF) for a paediatrician, made on the phone.
- Offline: entries are kept on the phone (marked Not sent yet) and sent when it reconnects, once. If two caregivers change the same entry, the later change is kept under History to apply or discard.
- Settings › Care: units, how long care data is kept (owners), and the copy on this phone.
- Home and Nightstand show the last feed (with side), last diaper, sleep or awake window and running timers.

**Nursery**
- Keeps the care diary in IndexedDB (the shared copy), moves the old 7-day care log into it once, and adds Back up and Restore (a file on the nursery) and a retention choice. Clear care history clears it everywhere.
- Due reminders marked for locked phones send "Care reminder from Lullo. Open Lullo to see it." through ntfy (no details).

**Older versions:** phones that haven't updated still log feeds, diapers and sleep with this nursery; this phone says when the nursery needs updating and keeps the basic log working.

**Security:** seven new phone → nursery messages and three nursery → phone messages, each with a schema, a permission and tests; viewers get no care data; a babysitter whose access has ended is removed at its next message; a removed phone deletes its copy. See `docs/THREAT_MODEL.md` (Phase 6) and `docs/CARE_DATA_ARCHITECTURE.md`.

## 2026.12.06-8: Phase 5 interface overhaul (released 7 December 2026; replaced by 2026.12.08-6)

2026.12.06-5 to -7 were intermediate builds of this list. The final regression and CI found, and -6 to -8 fix:

- **Phone:** the toolbar wraps onto two rows (4 + 3) when the nursery has two cameras; on phones narrower than about 410 px the seven buttons scrolled sideways.
- **Phone and landing page:** the Privacy notice and Security links are 44 px touch targets (they were 18 px).
- **Everyone using Light or Night:** the page no longer fades in from the dark colours when it opens.
- **Phone, Nightstand:** with a warning showing, the settings panel opens below it instead of under it.

Released on 7 December 2026 with the owner's approval, straight after Phase 4 (2026.12.06-4), and it includes everything below. Not verified on real devices: the owner's device checklist (`docs/MANUAL_DEVICE_TESTING.md`) is still to be run. Devices update themselves; a phone or nursery that is monitoring finishes its session first. Pairing, keys, invites, permissions, alarms, the CSP and the libraries are unchanged.

**Everyone**
- New look from one design system: tokens, components and icons shared by every screen (`docs/DESIGN_SYSTEM.md`). Light, Dark and Night themes (System follows the device), larger text, compact spacing and reduced motion, set per device.
- New landing page: what Lullo does, three set-up steps, what works with it, privacy, questions, help and the safety note. Link previews (Open Graph image and text) and a fuller Home Screen manifest.

**Nursery (iPad, tablet or computer)**
- Guided set-up in four steps: allow camera and microphone, check the picture (and what this device can do), place it safely, invite a caregiver. Then a dashboard with Start monitoring, invites, paired phones (with Connected, On duty and temporary badges), nursery health with per-phone connection details, the sound playing and the night light. Resume goes straight to the dashboard.
- Removing phones, clearing history, turning off and deleting data now ask in Lullo's own dialog.
- The night screen says when the microphone or camera stops, or when the pairing service can't be reached.

**Caregiver phone**
- Five sections: Home, Monitor, Soothe, Care, Settings. Bottom navigation on phones; a sidebar on tablets in landscape and computers. Moving between sections never interrupts the video, sound or alarms, and on Soothe, Care and Settings a small live picture with Talk stays on screen.
- Home: welcome card for a new phone, quick actions, last feed/diaper/sleep, recent alerts, what's playing, nursery health and who is on duty. Customise reorders and hides cards.
- The status says Quiet only when the connection, the nursery's microphone and its screen are all fine; otherwise it says what is wrong. The meter says "No sound data" when levels stop arriving instead of drawing a flat line.
- **Nightstand** (Monitor › Nightstand): a dim bedside clock with the nursery's state, last feed and diaper, who's on duty and what's playing. Five layouts, brightness and auto-dim. Crying, a lost connection and nursery problems always show, above the dimming, and brighten the screen unless you turn that off. It only works while Lullo is open and the phone unlocked.
- Soothe: sound categories, favourites, now playing with time left.
- Care: 12-hour lanes for sound, movement, logged sleep, care and connection; filters; Log earlier; Edit and Delete (with confirmation). Sleep is only what someone logged; Lullo doesn't guess sleep.
- Settings in groups (Monitoring, Sound and alerts, Locked-phone alerts, Appearance, Family and access, Privacy, Help). Owners see each phone's role and status and can share a new invite as a QR code from the phone. Help has troubleshooting and a diagnostic summary to copy, without codes, ids, names, topics or care history.
- Waiting for approval shows three steps and lets you set your name first.

**Protocol (nursery and phone must both be on this version for the new care-log features)**
- `log` takes an optional time (Log earlier); new `edlog` changes an entry's kind and time. Both are checked on the nursery (permission `log`, no more than 60 s ahead or 7 days back) and covered by the attack tests. An older nursery ignores them; nothing else changes.

**Testing**
- New `ui` test group (set-up guide, sections, preferences and hostile values, Customise, favourites, care log editing, diagnostic redaction, Nightstand warnings, keyboard focus not hidden, layouts from 320 to 2560 px, axe in every theme); attack tests for `log` times and `edlog`; existing tests updated for the new screens without weakening any check. `tools/screenshots.py` captures every screen.

## 2026.12.06-4: Phase 4 release, cross-browser update (released 7 December 2026, followed the same day by 2026.12.06-8)

Includes everything in 2026.12.06-2 below (2026.12.06-3 was an intermediate build of this list). Released on 7 December 2026 with the owner's approval (live test 7/7 and the release check passed on the production site). Not verified on real devices: the owner's device checklist (`docs/MANUAL_DEVICE_TESTING.md`) is still to be run.

- **Nursery (Safari on iPad, any browser on iPad or iPhone, Safari on Mac):** Data saver no longer asks the browser to halve the video resolution, which stalled the video in WebKit, the engine behind Safari (F28). It caps the bitrate (250 kbit/s) and frame rate (15 fps) only. **Other browsers** still halve the resolution, and if no video goes out within 3 s afterwards they fall back to the caps alone. Before, a phone with Data saver on could be left with a frozen picture.
- **Phone:** screen readers announce changes of state ("Nursery: Crying", "Nursery: Quiet") without moving focus; the "for 5 min · on duty" line wraps instead of being cut off with wider text spacing.
- **Testing:** `tests/compat.py` runs a nursery and a phone in every pair of Chromium, Firefox and WebKit (pairing, video, sound, Crying, sounds, talk-back, Data saver, Connection details, reopening, night screen, lost connection) with axe-core in each engine; the full suite also passes in Microsoft Edge; new groups `saver` and `ntfy` (a real alert delivered to ntfy.sh and read back); text spacing (WCAG 1.4.12) and 320 px reflow (1.4.10) checks; CI job for Firefox, WebKit and Edge.

## 2026.12.06-2: Phase 4 release candidate (never on production by itself; released as part of 2026.12.06-4)

**Security**
- Camera and microphone are held back on every call until the call is verified against the authenticated session, in both directions (nursery video and phone talk-back). Before, the first media packets could flow before verification (F25). Protocol version 2: a nursery and phone must both be on this version; no re-pairing is needed. An updated phone tells you when the nursery is still on the old version. A phone still on the old version can't understand the new nursery: it shows Not connected and chimes until it updates (its update banner appears within 10 minutes; tap it). **Update both devices together**: reload the nursery, then reload each phone.
- Talk-back stops within 3.5 s if a talking phone vanishes (F24). Before, a phone that dropped while holding Talk could keep the nursery's cry detection paused until the connection timed out.
- New message `ptest` (Send a test) with schema, permission (`push`), a limit of one per 30 s per device (kept across reconnections) and at most 6 an hour per nursery.
- During a pairing-server outage, a call that can't be placed is retried when the server is back; the phone shows Video frozen rather than an old picture, and Talk says it isn't available.
- When the nursery stops talk-back on its own, it tells the phone (`talkoff`).

**Monitoring reliability**
- A phone whose first connection attempt stalls tries again by itself after 15 s, instead of showing Connecting forever (F27).
- A drop in the PeerJS signalling server no longer ends live sessions: the nursery and phones keep watching and reconnect to the server in the background (F26).
- Clearer connection states on the phone: Not connected, Monitoring interrupted, Can't hear the nursery, Video frozen.
- Settings › Connection details: link, direct or relayed path, round trip, frames, packet loss, nursery version.

**Notifications**
- Send a test now goes from the nursery to ntfy, the same path as a real alert.
- Each phone sees only its own alert status: off, set up, no alert yet, handed to ntfy (delivery not confirmed), or failed. A failed alert is retried once after 15 s.
- Guide: `docs/NOTIFICATIONS.md`.

**Phones, tablets and accessibility**
- iPhone landscape: the video no longer covers the tabs and controls.
- Touch targets at least 44 px (tabs, timer buttons, switches, home button); warning banners are announced by screen readers; the version text meets contrast guidelines.

**Testing and release**
- Preview builds: `tools/make-preview.sh` makes a test copy that keeps its pairings, keys and history under separate names and shows TEST VERSION (`tools/preview.sh` serves it locally). On the same web address it is separated by name only, so it is as trusted as the live app.
- New test groups: `a11y` (axe-core WCAG 2.1 AA), `mobile` (8 viewports, emulated), `outage`, `preview`, `network` (needs `tc netem`).
- Endurance (`tests/endurance.py`) and performance (`tests/perf.py`) harnesses.
- CI: supply-chain job (npm audit, vendored library check, CSP check, secret scan of the whole history); a post-release workflow tests the live site through the real PeerJS cloud.

## 2026.12.04-3 (production 6 to 7 December 2026)

Closed the remaining findings from the security audit (F20, F21, F23).

## 2026.12.04-2

Security audit: device keys (ECDSA P-256, non-extractable), single-use invitations with approval on the nursery, roles (owner, parent, viewer, babysitter), signed handshake bound to the WebRTC session, message schemas and permissions, hash-based CSP, self-hosted libraries and fonts with integrity hashes, frame protection, data controls, attacker test suite. Phones paired with older versions need a new invite.

## 2026.12.04-1

Home Screen app, movement alerts, parent on duty, care log, night summary, locked-phone alerts (ntfy), data saver, relay (TURN) setting.

## 2026.12.03-2

Camera and microphone pickers hidden on iPads and phones.

## 2026.12.03-1

Security hardening and two monitoring fixes.

## 2026.12.02

First versions: iPad nursery camera and phone parent view, computer webcams, camera fallbacks, automatic updates, interface clean-up.
