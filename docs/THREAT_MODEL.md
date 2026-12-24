# Lullo threat model

Lullo turns a browser device into a nursery camera and streams it to caregivers' phones over WebRTC. This document lists what can go wrong, how likely it is, and what was done about it. Each finding is marked **Confirmed** (reproduced against the code) or **Hypothetical** (a plausible risk that was not reproduced), and has a verification method. Status values are kept up to date at the end of each security pass.

Baseline audited: `main` at `f0ca3a3` (version `2026.12.04-1`), 4 December 2026.

## Assets

1. Live nursery video and audio.
2. The ability to act inside the nursery: talk-back audio, sounds, volume, night light, camera switching.
3. Alerts reaching the right caregiver (crying, connection loss). Suppressing or redirecting alerts is a safety harm, not only a privacy one.
4. Care history: cry/fuss timeline, movement times, feeds, diapers, sleep, caregiver names.
5. Credentials on devices: pairing secrets, device keys, ntfy topics, TURN passwords.
6. The integrity of the app itself (the code served from GitHub Pages and the libraries it loads).

## Actors

- **Owner household:** the nursery device and the caregivers it has approved.
- **Ex-caregiver:** someone who was once given access (babysitter, relative) and still has an old link, QR photo or device.
- **Opportunist:** someone who sees a QR code or link (photo, screenshot, shared chat, browser history, shoulder surfing).
- **Remote attacker:** knows the public source code and the public PeerJS signalling server, can run a modified browser client, but has no secret.
- **Infrastructure operator or attacker:** controls or compromises the PeerJS signalling server, a TURN relay, ntfy.sh, jsDelivr, Google Fonts or the GitHub account.

## Trust boundaries and data flows

| Flow | Who can see it |
|---|---|
| Video and audio (WebRTC, DTLS-SRTP) | Only the two endpoints. A TURN relay forwards encrypted packets and sees IP addresses, timing and volume. |
| Signalling (PeerJS cloud `0.peerjs.com`, WebSocket over TLS) | The PeerJS operator sees peer ids, IP addresses, connection times, and SDP offers/answers (which contain the DTLS certificate fingerprints and ICE candidates, i.e. local and public IPs). It does not see media. A malicious operator can try to swap fingerprints (man-in-the-middle) unless the application authenticates the peers. |
| STUN (`stun.l.google.com`) and PeerJS TURN | Public IP addresses. |
| Locked-phone alerts (ntfy.sh) | ntfy.sh sees the topic, the alert text and the nursery's IP. Anyone who knows a topic can read and publish to it. |
| App code | GitHub Pages serves `index.html`; libraries come from jsDelivr (before this work) with SRI; fonts from Google Fonts (IP exposure). |
| Device storage | `localStorage` / IndexedDB on each device, readable by anyone with access to the unlocked device or browser profile. Not encrypted by Lullo. |

## Findings

Severity scale: **Critical** (an outsider can watch, listen to or control the nursery, or silently stop alerts), **High**, **Medium**, **Low**, **Informational**.

### F1. The pairing code is the only credential, and media is sent before any check — Critical, Confirmed

- **Component:** nursery `onParent` / `callParent` (`index.html`, baseline lines 532–533).
- **Conditions:** the attacker knows the 12-character code. It is printed on the nursery screen, encoded in the QR code, in the shared link (`?room=`), in the phone's address bar and browser history, and known to every past caregiver.
- **Consequences:** live video and audio of the nursery, immediately, with no approval and no notice beyond a "1 phone watching" counter. Revoking one person is impossible; "New code" disconnects everyone.
- **Evidence:** a raw PeerJS client given only the code received `hello` (care history), `info`, level readings and a media call with 2 streams (baseline attack script, F1).
- **Remediation:** separate the routing id from authentication. Per-device key pairs; short-lived, single-use invitations; nursery-side approval of new devices; no media or history until authentication succeeds; individual revocation.
- **Verification:** automated test "unauthorized device gets no media, history or controls".

### F2. Any connected device can control the nursery — Critical (with F1), Confirmed

- **Component:** nursery `cmd()` (baseline lines 535–548).
- **Conditions:** as F1, or a legitimate but limited caregiver using a modified client.
- **Consequences:** play sounds at any volume, change the night light, switch cameras, change cry sensitivity, turn auto-soothe on or off, add or delete care-log entries, change who is on duty, register ntfy topics, start talk-back.
- **Evidence:** attacker set the night light to rose at 100% (baseline F2).
- **Remediation:** authenticate first; enforce per-device permissions on the nursery (owner, parent, viewer, temporary); rate-limit commands.
- **Verification:** tests for unauthorized control, viewer bypass attempts, and command flooding.

### F3. Caregiver identity is self-asserted, so a device can take over another's alerts — High, Confirmed

- **Component:** `hi {id}` handling (baseline line 536) and `info.duty` broadcast (line 503).
- **Conditions:** any connected device. The on-duty phone's id is broadcast to every phone in `info.duty`.
- **Consequences:** the attacker claims the on-duty phone's id and replaces its ntfy topic, so crying alerts for the on-duty parent go to the attacker instead (alert suppression), or turns duty off for them.
- **Evidence:** attacker read the duty id from `info` and replaced the duty phone's topic with its own (baseline F3).
- **Remediation:** device identity = a public key proven by signature over a fresh challenge; never accept ids from message bodies; do not broadcast device credentials.
- **Verification:** test "caregiver identity spoofing is rejected".

### F4. Phones do not authenticate the nursery — High, Confirmed

- **Component:** phone `openPeer` (baseline lines 607–611) and `helloNursery` (line 603).
- **Conditions:** the attacker knows the code and the nursery is offline (or the attacker controls the signalling server).
- **Consequences:** the phone connects to the fake nursery, shows the attacker's video and "Quiet" status (a parent is falsely reassured), sends its device id, name and ntfy topic, and would send talk-back audio.
- **Evidence:** a fake nursery registered under the nursery's peer id received `hi` and the phone's ntfy topic (baseline F4).
- **Remediation:** pin the nursery's public key at pairing; phone verifies a nursery signature bound to the DTLS fingerprints before trusting anything; no secrets are sent before that.
- **Verification:** test "fake nursery gets nothing and the phone refuses it".

### F5. A stopped microphone reads as a quiet nursery; frozen video looks live — High, Confirmed

- **Component:** `measure()` / `nSecond()` (baseline lines 498, 564) and the phone video element.
- **Conditions:** microphone unplugged, permission revoked, the OS takes the mic, or the browser suspends the page; video track ends or freezes.
- **Consequences:** the phone keeps showing "Quiet" and a still image while nothing is being monitored.
- **Evidence:** after stopping the nursery's audio track the phone still showed "Quiet" with no warning (baseline F5).
- **Remediation:** nursery reports track health in a heartbeat; phone shows "Sound unavailable", "Camera unavailable" or "Video frozen" and alarms; detect frozen video from frame counters.
- **Verification:** tests for mic loss, camera loss and frozen video.

### F6. Talk-back is accepted from any connected device and has no time limit — Medium, Confirmed (code review)

- **Component:** nursery `pr.on('call')` (baseline line 529).
- **Consequences:** a connected device can play audio into the nursery without the talk button, for as long as it wants; detection is not paused for it.
- **Remediation:** accept talk-back only from authenticated devices with talk permission, bind the call to the authenticated session, play it only while that device reports talking, cap a talk at 60 s.
- **Verification:** tests for unsolicited talk-back calls and talk-back stopping on disconnect.

### F7. Media calls are not bound to the authenticated session — Medium, Hypothetical (needs a malicious signalling server)

- **Component:** WebRTC calls are separate peer connections; only the PeerJS peer id is checked.
- **Conditions:** control of the signalling server (operator or compromise).
- **Consequences:** a man-in-the-middle could substitute video or capture talk-back even if the data channel were authenticated.
- **Remediation:** after each call connects, both sides compare the DTLS fingerprints of that call over the authenticated data channel and drop the call on mismatch.
- **Verification:** test that a call whose fingerprints don't match the authenticated channel is dropped.

### F8. No message validation limits, rate limits or connection limits — Medium, Confirmed (code review)

- **Component:** `cmd()`; phone `onData()`.
- **Consequences:** command floods (sound restarts, rapid night-light changes that could flash), log spam up to 500 stored entries, unbounded `C.events` growth on phones, many open connections.
- **Remediation:** strict per-type schemas with size limits; per-connection token buckets; cap pending/unauthenticated connections; drop and close abusive peers without stopping monitoring.
- **Verification:** tests for malformed, oversized and flooded messages, and prototype-pollution keys.

### F9. Pairing secret in the URL and on screen — Medium, Confirmed

- **Component:** `?room=<CODE>` in the QR link and the phone's address bar (`connect()` writes it back).
- **Consequences:** leaks through browser history, screenshots, shared tabs, and sync.
- **Remediation:** invitations travel in the URL fragment (`#`, never sent to servers), are removed from the address bar immediately, expire in 10 minutes and work once.
- **Verification:** test that the address bar holds no secret after pairing.

### F10. Inline script allowed by CSP; third-party script and font hosts — Low, Confirmed

- **Component:** CSP `script-src 'unsafe-inline' https://cdn.jsdelivr.net`; Google Fonts.
- **Consequences:** any future HTML-injection bug becomes script execution; jsDelivr and Google learn device IPs; jsDelivr outage breaks the app (SRI prevents tampering).
- **Remediation:** hash-based CSP for the one inline script; self-host libraries with SRI; system fonts or self-hosted fonts.
- **Verification:** tests for injected inline scripts being blocked and tampered libraries being refused.

### F11. No clickjacking protection — Low, Hypothetical

- GitHub Pages cannot send `X-Frame-Options` or CSP `frame-ancestors` (meta CSP cannot set it). A hostile page could frame Lullo and trick clicks.
- **Remediation:** refuse to run when framed (JavaScript check), document the header limitation.

### F12. Alerts and duty state leak to other devices; ntfy topics are bearer secrets — Medium, Confirmed

- ntfy topics are public-by-knowledge: anyone with a topic can read or publish alerts. Topics were sent to whoever answered as the nursery (F4) and stored on the nursery forever, even for phones never seen again.
- **Remediation:** only authenticated devices with alert permission can register topics; topics removed when a device is revoked or expires; topic rotation; 128+ bit topics; alert text stays generic.

### F13. Local data has no clear-down controls; retention partly unbounded — Low, Confirmed

- Nursery keeps 24 h of events, 7 days of log; phones keep pairing code, topic, TURN password, name. No "delete everything" control; old duty/push entries never expire.
- **Remediation:** delete-all on each device, clear care history (owner), retention limits, migration that drops the obsolete bearer code from phones.

### F14. Volume and light have no software safety limits — Low, Confirmed

- Volume 100% sets master gain 1.0; repeated commands restart sounds; no limit on light changes.
- **Remediation:** cap gain, rate-limit sound and light commands, keep fades. Software percentages do not guarantee a safe decibel level.

### F15. Deployment: `main` is unprotected; anyone with push access deploys instantly — Medium, Confirmed

- GitHub API: `main` has no branch protection or rulesets. Secret scanning and push protection are enabled; Dependabot security updates are disabled. Pages and Actions settings could not be read from this environment.
- **Remediation (owner decision):** protect `main` (pull request + passing checks), enable Dependabot alerts, use 2FA. A CI workflow is added in this branch. Still open on 13 December 2026; the steps are in `docs/BRANCH_PROTECTION.md`.

### F16. Metadata exposure to infrastructure — Informational

- PeerJS, STUN/TURN and ntfy operators see IP addresses and timing. This cannot be removed without running own infrastructure. Documented in PRIVACY.md.

### F17. Device storage is not encrypted by Lullo — Informational

- `localStorage` and IndexedDB are protected only by the device's own lock and the browser profile. Lullo does not claim otherwise. Private keys are created non-extractable where the browser supports storing them.

## Out of scope

Physical access to an unlocked, paired device; compromise of the operating system or browser; attacks on Apple/Google push services; legal interception.

## Findings from the adversarial re-review (pass 15)

### F18. An unverified "deny" could stop a watching phone and silence its alarm — High, Confirmed, Fixed

- **Found:** during re-review. A fake nursery (room code known, real nursery offline) could answer a reconnecting phone with `deny`. The phone stopped retrying, the lost-connection chime stopped (`pSecond` skipped halted phones), and it forgot its pairing.
- **Fix:** refusals from a nursery that hasn't proved its key (`deny`, wrong key, bad signature) never clear the pairing. A phone that was watching stays in the lost state, keeps chiming and keeps trying. Only an authenticated `deny` ends access.
- **Verification:** `fake` tests "an impostor can't silence the lost-connection alarm…" and "a deny from an unverified nursery keeps the alarm and the pairing".

### F19. Junk data-channel input crashed the connection library's JSON parser — Low, Confirmed, Fixed

- A bare `null` message made PeerJS 1.5.5 throw inside its message handler (uncaught error; the message was dropped).
- **Fix:** each connection's handler is wrapped (`guardConn`) and such messages are dropped quietly. **Verification:** `attacks` test sends `null`, arrays and strings; no script errors.

### F20. Someone who knows the room code can deny service — Low, Confirmed (by design), Mitigated

- Holding the 4 unauthenticated slots, or failing invites to trigger the 1-minute pairing pause, can delay new pairings or reconnections. While the nursery is offline, they can also take its PeerJS id so phones can't reach it (phones refuse it and keep alarming). None of this exposes media, history or controls.
- **Mitigation:** when the 4 unauthenticated slots are full, the **oldest unauthenticated connection is dropped** to let a newcomer in (2026.12.04-3), so junk connections can no longer keep a paired phone out; slots also time out in 10 s; the pause applies only to invite pairing, not known phones; **Remove all phones** changes the room code. Remaining: taking the nursery's PeerJS id while it is offline needs a signalling server Lullo controls. **Verification:** `attacks`: "a newcomer still gets in while junk connections fill the slots".

### F21. A fake nursery could try to brute-force a typed invite offline — Low, Hypothetical, Mitigated

- Applies only to typed invites, only while the real nursery is offline or the signalling server is hostile, and only within the 2-minute waiting window. About 8.5 × 10¹¹ HMAC guesses would be needed. QR invites pin the nursery's key and are not affected.
- **Mitigation (2026.12.04-3):** typed codes are now **10 characters (about 49.5 bits, about 8.2 × 10¹⁴ guesses)**, about 1,000 times harder; the phone itself **stops waiting for approval after 2.5 minutes**, so a fake nursery can't hold it open longer; prefer the QR code (the UI leads with it); invites expire in 10 minutes and work once. **Verification:** `extras` (typed pairing, 10 characters), `fake` (phone stops waiting).

### F22. The app page itself is not integrity-checked — Medium, Hypothetical, Open (infrastructure)

- SRI protects the libraries, but `index.html` is trusted as served. Whoever controls the GitHub account or Pages could change the app. **Mitigation (owner):** 2FA, branch protection, review of changes to `main`.

### F23. `style-src 'unsafe-inline'` remained — Low, Fixed

- **Fix (2026.12.04-3):** every `style="…"` attribute was replaced by CSS classes or set from script through the CSSOM (allowed by CSP). The policy is now `style-src 'self' 'sha256-…'`: only the page's own `<style>` block applies. **Verification:** `security`: injected style attributes and `<style>` elements are blocked; the page's own styles still apply.

## Findings from Phase 4 (release candidate 2026.12.06-2)

### F24. Talk-back stayed on after a talking phone vanished — Low/Medium, Confirmed, Fixed

- **Issue:** if a phone dropped off the network while holding Talk, the nursery kept talk-back routed and cry detection paused until the phone's data connection timed out (up to 15 s), and the headless CI browser showed it could last longer. Found because CI failed on every run of the `health` talk-back test.
- **Fix:** the phone pings every second while talking; the nursery stops talk-back after 3.5 s without a message from that phone and resumes cry detection 3 s later. **Verification:** `health`: talk-back stops on disconnect (condition-based, both browsers).

### F25. Camera and microphone media flowed before the call was verified — High (against a hostile signalling server), Confirmed, Fixed

- **Issue:** the session binding (`mfp`, F7) dropped a mismatched call, but only after it connected, so the first media packets (camera and microphone, or talk-back) could reach whoever answered the call. Exploiting it needs control of the signalling server (or the PeerJS cloud being compromised) and the room code, but the cost of being wrong is nursery audio and video.
- **Fix:** calls are placed with tracks detached and the real tracks are attached only after the other side confirms the fingerprints (protocol version 2). **Verification:** `attacks`: an answering attacker receives 0 media bytes before verification; a forged binding never gets media; talk-back holds the phone's microphone back the same way; old-protocol devices are refused with an update message.

### F26. A signalling-server outage ended live monitoring sessions — High (reliability), Confirmed, Fixed

- **Issue:** when the PeerJS server dropped, the nursery's and phone's error handlers destroyed their peers, closing working peer-to-peer video. A parent would see the connection lost alarm although the network between the devices was fine.
- **Fix:** both sides keep existing connections and reconnect to the server in the background. **Verification:** `outage`: the PeerJS server is killed for 40 s; the phone stays connected with live video throughout, and a new phone can pair once it is back.

### Notification status shared across phones — Low, Confirmed, Fixed

- **Issue:** the nursery kept one "last alert" status and sent it to any phone with alerts on, so one phone could see that another phone's alert went out (or failed), and a phone could read "handed to ntfy" for an alert that was not its own. The phone's Send a test also went from the phone, so it did not prove the nursery could reach ntfy.
- **Fix:** status per device; tests sent by the nursery (`ptest`). **Verification:** `extras`: no cross-phone status, test through the nursery, rate limit, failure shown and retried once; `attacks`: viewer can't send tests.

### F27. A phone whose first connection attempt stalled stayed on "Connecting" forever — Medium (reliability), Confirmed, Fixed

- **Issue:** the phone retried only after it had been connected once, or when a first attempt closed. If the first attempt simply never answered (a lost signalling message, a slow phone, a network hiccup), it showed "Connecting to the nursery…" with no retry. Found when two final-regression runs on a heavily loaded machine each had a phone stuck there.
- **Fix:** a first attempt with no progress for 15 s is rebuilt, with "Still trying to reach the nursery". **Verification:** `stall`: the phone's first connection is made to hang on purpose; it recovers by itself, is accepted and gets video. Without the fix the same test fails.

### F28. Data saver could freeze the video in WebKit (the engine of Safari) — Medium (reliability), Confirmed in WebKit, Fixed

- **Issue:** found by the new cross-browser test (`tests/compat.py`). Data saver asks the nursery's browser to halve the video resolution (`scaleResolutionDownBy: 2`). In Playwright's WebKit the video encoder sometimes stopped sending frames after that request, so a phone with Data saver on kept the last picture (after 8 s it showed Video frozen). Whether Safari on an iPad does the same is NOT VERIFIED; the iPad is the usual nursery.
- **Fix:** a nursery running WebKit (Safari, any browser on iPad/iPhone) is never asked to scale the resolution; Data saver caps bitrate and frame rate only. Other engines still scale, and if no frames go out to that phone within 3 s the nursery drops the scaling and keeps the caps. A first fix (fallback only) still stalled WebKit for 3 s and, in the loaded test machine, coincided with WebKit page freezes, so it was replaced. **Verification:** `saver` (an iPad nursery is never asked to scale; an engine that stalls on scaling falls back; a normal engine keeps scaling), `compat` (video keeps playing with Data saver on in every engine pair; the WebKit nursery requests 250 kbit/s and 15 fps). Playwright's Linux WebKit does not enforce the bitrate cap, so the real saving on an iPad is manual test 1.10.

### Independent review of the release candidate (6 December 2026)

A separate reviewer read the Phase 4 changes without the author's reasoning. It found no Critical, High or Medium issue; the media hold-back, call binding and outage handling held up. Its Low and Info findings, all fixed on the release candidate:

- **R1 (Low):** the Send a test limit was kept per connection, so a paired phone reconnecting in a loop could make the nursery post many tests and use up ntfy.sh's per-IP allowance, which real alerts also need. Now one per 30 s per device across reconnections and at most 6 an hour per nursery (`extras`).
- **R2 (Low, rollout):** a phone still on protocol 1 drops the new nursery's challenge silently, so it alarms "Not connected" instead of saying it needs an update. Old code can't be changed; the release notes and deployment guide say to update both devices together.
- **R3 (Low):** during a signalling outage a new call (camera change, talk-back) threw an error: video could stop with the last picture still looking live, and Talk failed silently. Calls are now only placed while the server is connected, re-placed when it returns; the phone shows Video frozen after 8 s without verified video; Talk explains it isn't available (`outage`).
- **R4 (Low/Info):** the preview's separation is by storage names on a shared origin, and was decided from the address. It is now a build-time flag set by `tools/make-preview.sh`; the deployment guide states that a preview is as trusted as the live app.
- **R5, R6 (Info):** the nursery now tells the phone when it ends talk-back by itself; stale per-device alert status is cleared on topic change, removal and Remove all phones.

## Phase 5 (interface overhaul, 2026.12.06-8)

Phase 5 changed how Lullo looks and is organised. Pairing, keys, invites, the handshake, permissions, media hold-back, the CSP (apart from the two hashes) and the libraries are unchanged. What it added to the attack surface, and how each part is held:

- **`edlog {id,k,at}` and `log.at` (Log earlier, Edit):** new message with a schema (`TO_N`), permission (`NEED`: `log`) and tests (`attacks`): times more than 60 s ahead or 7 days back and malformed times are refused, an edit with an extra key is refused, an unknown id changes nothing, a viewer can't add or edit entries. A parent can edit any entry, as it could already delete one (`unlog`); entries are not signed per author. A nursery older than this version silently refuses both, so the phone hides them (`edOk`, tested).
- **Preferences (`lullo-prefs`):** device-local appearance settings, read through `cleanPrefs()`; hostile or damaged values (markup, unknown keys, `__proto__`, wrong types) fall back to defaults and the cleaned copy is saved back (`ui`). Nothing from preferences is sent to the nursery or another phone.
- **Diagnostic summary (Settings › Help):** built by `diagText()` only from versions, browser, link and media measurements and on/off settings, so it has no field for a code, key, id, name, alert topic or care entry. `ui` copies it and checks that the room code, the device id, names and IP addresses are absent.
- **New markup:** every new `innerHTML` was reviewed; interpolated values are constants, escaped with `esc()`, or validated numbers. No `style` attributes; two values are set through the CSSOM from script (`--nsw`, the `ready` class), which the CSP allows.
- **Landing page metadata:** an Open Graph image (`og-image.png`) for link previews. Messaging apps fetch it from the site when a link is shared; the app itself requests nothing new (`security`: no third-party requests during pairing).
- **Nightstand:** warnings (crying, lost connection, device problems) can't be hidden by preferences, auto-dim or layout (`ui`).

### F29. The live picture collapsed when the video went stale — Low (reliability), Confirmed, Fixed

- **Issue (pre-existing, Phase 4):** the picture's container and the "Not live" label both used the class name `stale`, so when the video went stale (a lost connection or frozen video) the picture shrank to a small box. The Not live label and the lost-connection warning still showed. Found during the Phase 5 review (commit 5409662).
- **Fix:** the container's state class is `is-stale`. **Verification:** `ui`: with the connection lost, the picture keeps its size and shows Not live. When found, the live site (`2026.12.04-3`) and the Phase 4 candidate still had it. The fix was released with Phase 5 (`2026.12.06-8`, 7 December 2026).

## Phase 6 (care tracker, 2026.12.08-6)

Phase 6 turns the care log into a care diary shared between caregivers: feeds with timers, bottles, pumping, a milk inventory, diapers, sleep, growth, activities, appointments, reminders, notes and handoffs. Design: `docs/CARE_DATA_ARCHITECTURE.md`. Pairing, keys, the handshake, media hold-back, the CSP (apart from the two hashes) and the libraries are unchanged. What it added, and how each part is held:

- **Seven new phone → nursery messages** (`csync`, `cput`, `cdel`, `ctmr`, `cmilk`, `chack`, `cret`): each has a strict schema in `TO_N` (unknown keys refused, every field typed and bounded, record fields validated per kind by `vRec`), a permission in `NEED` (`hist` to receive, `log` to write, `manage` for retention), the 1,200-character limit, and a separate rate limit for care writes (20, then 4 per second). Nursery-managed fields (`rev`, `u`, `by`, `ub`, `ak`, `lf`, `hs`, `x`, `th`, `inv`, `sent`) are refused in messages, so a phone can't set who logged an entry, the milk left, or the sequence number. Tests: `care` (malformed, oversized, unknown fields, `__proto__`, bad times, bursts, viewer, parent retention).
- **Three new nursery → phone messages** (`care`, `cok`, `cno`), validated on the phone (`FROM_N`) and each record again with `vRec`. Care data is sent only to authenticated phones with `hist`; viewers get none (`care`: a viewer receives no `care` message and is refused when it asks).
- **Authorship:** `by` / `ub` come from the device's name stored on the nursery, never from the message (`care`: `by: 'Mallory'` refused). Entries are not signed per author; any phone with `log` can edit or delete any entry, as before Phase 6.
- **Revoked and expired devices:** permission is checked on every message, and a babysitter whose 12 hours have passed is removed at its next message instead of keeping a live session (`care`). A removed phone deletes its copy of the care history when the nursery refuses it after authentication, and a phone deletes its own copy once its saved expiry passes (`care`). A copy on a removed phone that never reconnects stays until that phone opens Lullo; and files already exported or shared can't be erased remotely (documented in PRIVACY.md and in the app).
- **Integrity of shared data:** operation ids make retries idempotent; stale edits become conflicts the caregiver resolves instead of silent overwrites; milk amounts are applied on the nursery so they never go negative or get deducted twice (`care`).
- **Reminders through ntfy:** only for reminders marked for locked phones; the text is fixed ("Care reminder from Lullo. Open Lullo to see it."), never the reminder's name; at most 12 an hour (`care`).
- **Exports:** CSV, printable report and nursery backup are made on the device and saved or shared only when a caregiver taps them. CSV cells starting with `=`, `+`, `-` or `@` are prefixed with `'` (formula injection; `care`). The backup leaves out which devices acknowledged handoffs.
- **Storage:** care data sits in IndexedDB on the nursery and (for phones with history permission) on phones, not encrypted by Lullo, like the rest of Lullo's data (F17). Storage failures are reported and never acknowledged as saved (`care`).
- **New markup:** every care view escapes recorded text with `esc()`; numbers are formatted from validated values; no `style` attributes (positions are set through the CSSOM).
- **Older versions:** old phones keep working through the old `log` / `edlog` / `unlog` messages with the old checks (`attacks`); new data travels only in new message types, which old phones ignore.

### F30. An older phone's "log" with a future time was stored as now — Low, Confirmed, Fixed

- **Issue:** during Phase 6, the compatibility path for old phones clamped a `log` time more than 60 s ahead to "now" instead of refusing it as Phase 5 did. Found by the existing `attacks` test.
- **Fix:** refused again. **Verification:** `attacks`.

## Phase 7 (Lullo Intelligence 2026.12.10-4 and Phase 7A, released as 2026.12.11-2)

Phase 7 adds insights worked out on each phone from the care diary, detected crying episodes and soothing sessions recorded by the nursery, routines, and an experimental sound analysis on the nursery. Design: `docs/INTELLIGENCE_ARCHITECTURE.md`. Pairing, keys, the handshake, media hold-back, the CSP (apart from the two hashes) and the libraries are unchanged. No new outside service; no audio is stored or sent anywhere for analysis.

- **Alerts can't be suppressed by the new code.** Crying, fussing, chimes, the lost-connection alarm and locked-phone alerts still come only from the unchanged detector. Sound analysis and feedback change only a label; there is no code path from them into `detStep` or `setSt`. Tests: `intel` (crying reaches every phone with analysis on and with "not crying" feedback learned) and the unchanged `extras`, `health`, `fake` groups.
- **Three new messages.** `sai` (nursery → phones) is validated on the phone with enumerated values only; it carries the live label, the same class of information as `st`, so viewers receive it too. `cfb` (phone → nursery, `NEED` log, care rate limit, idempotent op) accepts only known outcome keys and a known "not crying" value, and only for an existing `epi` record. `sactl` (`NEED` manage, owners) accepts five fixed actions. Tests: `intel` (malformed, unknown keys, `__proto__`, wrong target kind, burst of 60 refused after 20, parent and viewer refused for `sactl`, viewer refused for `cfb`).
- **Nursery-managed records.** `epi` and `sth` are created only by the nursery; `cput` with those kinds is refused (`kind`), so a phone can't forge detected crying or soothing history. A phone with `log` can delete them, as it can any care entry. `rtn` uses the existing `cput` path with its own validated schema (`CF.rtn`). Tests: `intel`.
- **Viewers and revoked devices.** Episodes, soothing sessions and routines are care records: sent only with `hist` (viewers get none) and subject to the existing removal, expiry and copy-deletion rules. Insights are computed from that copy, so a phone without care data has no insights. Tests: `intel` (viewer gets no care records and is refused), `care` (removed and expired phones).
- **Deletion and hidden copies.** Learning from an episode is deleted with the episode, on retention, on Clear intelligence history, Clear care history and Delete all data (`saPrune`). Insights are never stored; the phone keeps only switch settings and snoozed or dismissed ids (`lullo-rtnS`, `lullo-fbX`), cleared with the phone's copy. Tests: `intel` (deleting an episode removes its learning; clear leaves no `epi`/`sth` and no learning; no care text in phone `localStorage`).
- **Routine alerts through ntfy:** fixed text "Routine reminder from Lullo. Open Lullo to see it.", never the routine's name, under the existing 12-an-hour reminder limit.
- **Compatibility as a security boundary.** A Phase 6 nursery counts unknown messages and drops a phone after 20; a Phase 7 phone therefore sends `sactl`, `cfb` and routine writes only after the nursery has announced `sai`. A Phase 6 phone ignores `sai` and skips the new record kinds. Tests: `intel` (Phase 6 phone against this nursery, using the released page as a fixture).
- **Denial of service by load.** Sound analysis times itself and drops to a lighter mode over 3 ms per frame and pauses over 6 ms, so a slow device keeps the detector's timing. Episodes are capped at 150 a day and soothing sessions at 300 a day; the learning store at 60 + 60 entries.
- **New markup** escapes every recorded value with `esc()`; no `style` attributes.

### F31. A reload with sound analysis on and a learned room would stop the nursery page — Medium (reliability), Confirmed in review, Fixed

- **Issue (found during Phase 7 development, never released):** the nursery's sound analysis card used a date helper before it was defined, so with analysis on and a room profile saved, the script stopped on reload.
- **Fix:** the card formats the date itself. **Verification:** `intel` (reload with analysis on).

### F32. A new connection could stall before the nursery's challenge — Medium (reliability), Confirmed, Fixed in `2026.12.11-2` (released 11 December 2026); also present in `2026.12.08-6`, production until then

- **Issue:** now and then a phone's new data connection got no challenge (`chal`) from the nursery, so it waited in silence until its own rebuild (12–15 s). Seen first as an intermittent failure in the `attacks` test group. Measured on a loaded 4-core machine: about 3–5 % of connections (P7 9/250, 9/200, 6/200; released Phase 6 7/200); none in 300 cycles on an idle machine. Two causes in Chromium (158), both shown with `getStats` and a wrapped `RTCPeerConnection`:
  - **A, the first message is lost.** The challenge was sent in the same moment the channel reported "open". Chromium accepted it without an error and never sent it (`messagesSent` stayed 0); a probe sent seconds later on the same channel arrived.
  - **B, "open" fires twice.** Chromium sometimes fires `open` twice on one data channel; PeerJS passes both on. The nursery's handler took the repeat for a second connection from the same phone and closed the connection.
- **Fix:** the challenge goes out 100 ms after "open" and again at about 0.8, 2.3 and 5.3 s until the phone answers, with the same nonce and key (phones have answered only the first challenge they see since protocol 2, so a repeat changes nothing in the handshake). The nursery ignores a repeated "open" on the same connection. A new connection from a peer id whose earlier connection is already closed replaces that stale entry; one whose earlier connection is still open is still refused.
- **Security:** nothing new is sent before authentication (only the same `chal`); repeats stop once the phone answers, when the connection closes or is replaced; the unauthenticated-connection limits and 10 s watchdog are unchanged. Replacing an entry needs that entry's own connection to be closed already, so a second connection can't push out a live phone (and the PeerJS server lets only one peer hold an id).
- **Verification:** `attacks`: "A lost first challenge" (drops the first challenge on every channel: repeat within a second, identical repeats, stops after the answer, a real phone reaches Accept in seconds and pairs) and "A data channel that opens twice" (fires `open` twice on every channel: fails on the previous code, passes now, a real phone pairs). The `fresh()` test helper no longer reconnects after a missing challenge: a missing challenge is a failure. Load stress results: `docs/PHASE_7_TEST_RESULTS.md`.

### Live toolbar lost its accessible names on narrow screens — Low (accessibility), Confirmed, Fixed

- **Issue (pre-existing since Phase 5):** below 380 px the toolbar labels were hidden with `display:none`, which also removed them from screen readers. Found by axe in the Phase 7 320 px test.
- **Fix:** visually hidden instead. **Verification:** `intel` and `a11y` axe runs.

## Phase 8 (baby profiles)

One nursery can keep up to 6 babies' care histories apart (twins, or two children in one room). Design: `docs/CARE_DATA_ARCHITECTURE.md` (Baby profiles). Pairing, keys, the handshake, media and the CSP (apart from the two hashes) are unchanged. No new outside service.

- **Cross-profile isolation is enforced on the nursery.** Each connection has one active profile (`p.bp`), chosen only from the profiles that device may see (`bpFor`: owners all, parents their allowed list or all, viewers none). `csync` and every broadcast send only that profile's records plus the room-level episodes and soothing sessions. `cput` stamps new records with the connection's profile and refuses an edit of another profile's record; `cdel`, `ctmr`, `cmilk`, `chack` and the older `log`/`edlog`/`unlog` refuse another profile's record with `gone`, even when the phone sends its correct id, and the refusal carries no copy of the record. One running timer per kind and the milk inventory are per profile. Refusals are noted in the security log. Tests: `profiles` (ids from another baby refused, records unchanged, phone copies in IndexedDB checked).
- **The profile field never leaves the nursery.** Records keep it as `bp`, which `cPub` strips from everything sent (care batches, refusals) and from backups (a backup keeps it in a separate `bps` map). `vRec` refuses it in anything a phone sends. Tests: `profiles` (no `bp` in any message received, in the phone's copy or its IndexedDB; a `cput` carrying `bp` is refused).
- **New messages.** `prof {id}` (`NEED` hist), `pedit {a,id?,n?}` and `pacc {id,pr}` (`NEED` manage), with strict schemas (profile ids `^[a-z0-9]{1,8}$`, names with `vName`, at most 6 ids) and the controls rate limit. A forbidden profile is refused and answered with the unchanged list; nothing of that profile is sent. Owners' own access can't be restricted. Nursery → phone: `profs {list,cur,why?}` lists only the profiles that device may see; `pacl {list}` (owners) carries other phones' allowed lists, so `devs` gains no keys. Tests: `profiles` (viewer refused, parent refused for `pedit`/`pacc`, malformed and `__proto__` messages change nothing).
- **Deleted profiles stay deleted.** Deleting one turns its records into deletion markers (kept 30 days, sent only to that profile's phones), moves its phones to another profile with a full copy, and keeps its id in `gone` so it is never handed out again; selecting or renaming it is refused. Records left under a profile that no longer exists are dropped by `cPurge`. A restore maps a baby that isn't on this nursery to the first one, and never re-creates a deleted one. A profile can't be deleted while a phone may see only that profile.
- **Phones don't mix copies.** A phone's copy is labelled with its profile in `lullo-cmeta`; if the nursery gives it another profile (after a reload, a switch, a change of access or a deletion), the copy is wiped before the other baby's records arrive, and changes not yet sent are set aside under History, never applied to the other baby. Switching by hand is refused while changes are waiting.
- **Compatibility as a security boundary.** A phone sends `prof`, `pedit` and `pacc` only after this nursery has sent `profs` in the session (an older nursery would count them against the phone). Older phones ignore `profs` and are given the device's remembered profile, else the first allowed one. Tests: `profiles` (a Phase 6 phone gets only the first baby).
- **Names stay in the house.** Baby names are kept on the nursery and on phones that may see them; ntfy reminders keep their fixed, detail-free text and go only to phones allowed that baby.

## Phase 8 (advanced monitoring)

Design: `docs/MONITORING_ARCHITECTURE.md`. Pairing, the handshake, permissions and media binding are unchanged; these are the new surfaces.

- **Several nurseries on one phone (camera slots).**
  - Each slot has its own storage prefix and key database, so its own device key, pairing, pinned nursery key, role and care copy. One nursery's refusal, removal or expiry can't affect another camera.
  - The shared list of cameras holds only room codes and names typed on the phone. It is never trusted for authentication: each slot still pins its own nursery key.
  - An invite for a second nursery asks before adding or replacing. It never silently replaces a pairing.
- **F33 (design decision): framing for All cameras.**
  - The CSP was `frame-src 'none'`; it is now `frame-src 'self'`, so only Lullo's own pages can be framed, by Lullo.
  - The frame guard still refuses to run in any frame, except a `?tile=1` page whose parent is the top-level window with the same origin and path.
  - A tile framed by another page refuses to run (`monitor` test), so clickjacking protection is unchanged for other sites.
  - Residual: other pages on the same GitHub Pages origin (`jaimeew7675-boop.github.io`, the owner's own repositories) could already read Lullo's storage, so this adds nothing new for them.
  - Tiles and the page exchange only state words, warnings and measurement summaries, over `postMessage`, with the origin and the exact window checked on both sides.
- **Alarms in All cameras.** Each tile keeps its own alarm logic and hands the alarm to the page, which chimes and repeats every 15 s while any camera cries or is lost. A paired tile that stops reporting for 12 s is treated as lost. Nothing in the grid can silence a camera's alarm.
- **Streaming quality and audio only.**
  - `qm {m}` has a strict schema, `NEED` view, and is refused when malformed (tested).
  - Audio only detaches the camera with `replaceTrack(null)`. Leaving audio only re-attaches it only on a call whose fingerprints were already verified (F25 unchanged), and `release` skips video when audio only is on.
  - A Phase 8 phone sends `qm` only after the nursery has sent `qi`, so an older nursery never counts it against the phone.
- **F34 (reliability, test engine; investigated in Phase 8): video from a WebKit nursery to a Firefox phone can stop.**
  - In Playwright's Linux WebKit, video sent to Firefox stopped by itself in 5 of 8 untouched trials (WebKit → Chromium 0 of 4, Firefox → WebKit 0 of 4). The released `2026.12.11-2` fails the same cross-browser check, so it isn't a Phase 8 change.
  - Monitoring stays safe: the nursery keeps running, sound and states keep flowing, and the phone shows "Video frozen". If a quality change then blocks the WebKit page, the phone's lost-connection alarm fires.
  - **Mitigated in `2026.12.16-1`: the phone asks for a new video call (`rv`).**
    - When: its decoded frames stop for 6 s while sound still arrives and the nursery's camera works.
    - The new call is verified like every call before media is attached.
    - Nursery limits (`NEED` view): ignored before verification, in Audio only, within 15 s of a call, more than once per 20 s or 6 times an hour per connection. A phone can't use it to make the nursery churn calls.
    - The "Video frozen" warning stays up until frames move again.
    - In a real stall (`tests/stall-probe.py recover`), the video came back by itself 32 s later after two rebuilds.
  - Still unknown on a real iPad (device check 14.14). Details: `docs/PHASE_8_TEST_RESULTS.md`.
- **F35 (reliability with a safety effect, found 16 December 2026, fixed in `2026.12.16-4`): a phone could show Quiet while the nursery was fussing or crying.**
  - **Cause.** The nursery sends `hello` (its current state and history), `info`, `qi` and the other opening messages right after `ok`. The phone checks `ok`'s signature asynchronously, and dropped every message that arrived during the check, because it wasn't authenticated yet. The phone then kept its default state, Quiet, until the nursery's state next changed; a crying spell already under way when the phone (re)connected would show as Quiet until it ended or turned to fussing.
  - **Older versions are affected too:** the phone's handling was the same before Phase 8. How often depends on how fast the phone checks the signature. In the cross-browser runs the mismatch appeared with Firefox and WebKit phones; Chromium usually finished first.
  - **Found by** the cross-browser All cameras check once it compared the tile with the nursery's state: the nursery was Fussing for 30 s while the tile showed Quiet, with a timestamp the nursery never sent.
  - **Fix.** While the phone checks `ok`, messages on that same connection are held, at most 60, and handled in order once the nursery has proved its key. If the check fails, they are dropped. Nothing is handled before authentication, so the rule "never trust anything before the nursery proves its key" is unchanged. The hold is per connection, so a slow check on an old connection can't block a new one.
  - **Tests.** `attacks` › "Messages right after ok, on a phone that checks signatures slowly (F35)": the phone's signature check is delayed by 1.5 s. It failed on `2026.12.16-3` (phone Quiet, nursery Fussing, no `qi`) and passes on `2026.12.16-4`. `fake`: a fake nursery's `hello` sent right behind a bad `ok` is never shown.
- **Obstruction warning.** Computed on the nursery from the existing 48×27 movement frames; no image leaves the device. It is a warning only: it never suppresses or delays crying alerts, and it never raises the lost-connection alarm.
- **Picture controls** (zoom, brightness, contrast, gamma, picture-in-picture) act on this phone's own video element. Nothing is sent to the nursery.

## Phase 9 (independent infrastructure, `2026.12.16-5`, not deployed)

Design: `docs/INFRASTRUCTURE_ARCHITECTURE.md`. Pairing, the handshake, permissions and media binding are unchanged: the nursery still decides who may see, hear or control it. The services are new surfaces, and none of them receives media, care data, names or pairing secrets.

- **Signalling server (own).** Threats: a stranger takes a nursery's room address (F20's id squatting); replayed or forged connection tokens; floods; a hostile operator.
  - Every connection needs a one-use token signed with the device key (`lullo-svc-1|signal|origin|peer id|time`, ±120 s, replay cache). The first key to use a room address owns it for 45 days (stored as an HMAC with a per-installation salt); another key gets `lullo-bound`. This closes F20's id squatting on Lullo's own server.
  - Limits: origin check, connections per address and in total, messages per second, queued messages, lockout after 10 bad tokens per address. Peer listing is never offered.
  - A hostile operator is still contained by Phase 3 and F25: it can deny service and see metadata, but it can't pass the signed handshake or get media before verification (`fake`, `attacks`).
- **Relay (TURN).** Threats: an open relay used to reach the operator's private network or other hosts; credential theft; bandwidth abuse.
  - Credentials are issued only to a signed request, last 1 minute to 48 hours (default 6 hours, renewed at half their life), and are never in the page or the repository. Per-key and per-address issue limits and a daily cap.
  - Production coturn config: `denied-peer-ip` for every private, loopback, link-local and reserved range; per-user and total quotas; 1.5 Mbit/s per relay. Tested: the test config relays to loopback, the production config refuses (`tests/infra.py relay`).
  - The relay forwards DTLS-SRTP it can't decrypt.
- **Alert service.** Threats: someone sends alerts to a family's phone; a stolen subscription; alert text used to leak data; delivery overstated.
  - A phone registers its own subscription with a signed request and gets a capability (`sid.sk`: a 96-bit id and a 192-bit secret, stored on the server only as a hash). It hands that only to its nursery, over the authenticated data channel (`wcap`, `NEED` push; viewers refused). The nursery stores it per device id, never sends it to another phone, and revokes it when the phone is removed.
  - The nursery sends only a kind (`cry`, `fuss`, `lost`, `rem`, `rtn`, `test`) and an event id. The server owns every text, so a compromised nursery page can't put care details or names in a notification, and Web Push payloads are encrypted to the phone (RFC 8291).
  - Rate limits per capability and per kind; one alert per event id.
  - "Accepted by the push service" is never shown as delivery; only the phone's own receipt says "shown on this phone".
- **`lullo-config.json`.** Served from the same origin as `index.html`, so it is exactly as trusted as the page (F22). It is validated (`vInfra`): https origins only (http only for localhost on a localhost page), bounded lengths, known fields. A `moved` address is shown as a link, never followed automatically.
- **Service worker (`sw.js`)** is registered only when the config turns Web Push on, with `updateViaCache: 'none'`. It shows notifications and posts receipts; it doesn't cache the app, so auto-update is unchanged.
- **Logs.** No tokens, keys, room codes, peer ids, subscriptions, topics, capabilities or message bodies; addresses cut to a network prefix (`docs/SERVICE_MONITORING.md`). Checked in `services/test/api.test.js`.

### F36. ntfy.sh refuses alerts sent from web pages — High (alerting), Confirmed, Open on the live site (fix built, not deployed)

- **Found 16 December 2026.** ntfy.sh answers 403 to a publish from any browser `Origin` and 200 to the same request without one (checked with `curl`; `tests/e2e.py ntfy` fails 4 of 5). The nursery is a web page, so locked-phone alerts on the live site don't arrive.
- **Effect:** parents relying on locked-phone alerts get none. The in-app chime and alarm still work while the phone's Lullo page is open.
- **Fix built:** Lullo's alert service publishes to ntfy for the nursery (`services/src/push.js`), and Web Push is added. The phone also shows a note on the GitHub Pages copy (no services) that ntfy alerts may not arrive.
- **Residual:** ntfy.sh's anonymous limit is about 250 messages a day per sending address, and the service is one address for all families, so it caps itself at 240 a day (`NTFY_MAX_PER_DAY`); beyond that, a paid ntfy plan or Web Push.
- **Status:** open on production until the services are deployed and verified (owner decisions in `docs/INFRASTRUCTURE_DEPLOYMENT.md`).

### F37. Reconnection attempts multiplied after a signalling outage — Medium (reliability), Confirmed in testing, Fixed in `2026.12.16-5`

- Each failed PeerJS reconnect fires both `error` and `disconnected`, and Lullo retried on both, so attempts doubled. With the private server, the retry also signed its token for the peer id `null` (PeerJS clears `id` while disconnected), so every attempt was refused: about 60 attempts a second, growing, and the nursery never got back.
- **Fix:** one attempt per 2.5 s per peer (all devices, also on the public PeerJS server), and the token is signed for the id the peer was created with.
- **Test:** `tests/infra.py outage`: after a restart and after a crash, nursery and phone reconnect, and no attempt is refused.

### F38. The per-address lockout after bad tokens never engaged — Medium, Confirmed in testing, Fixed (services only)

- The check took a tiny fraction of a token from the bucket, which never ran out. Now it checks what is left. Unit test: after 10 bad tokens, a valid one is refused until the lockout ends.

### F39. Alert subscriptions expired 90 days after creation, even in use — Low (alerting), Confirmed in review, Fixed (services only)

- Expiry now counts from the last accepted alert. Unit test.

### F40. About 1 VAPID key in 256 was generated too short, so the services refused to start — Low (availability), Confirmed in testing, Fixed (services only)

- Node's `getPrivateKey()` drops leading zero bytes, so about 1 generated key in 256 was 31 bytes. The services then refused it at start ("must be 32 bytes"). `lullo-keys.js` made production keys the same way.
- **Fix:** generated keys are padded to 32 bytes, and a saved short key is accepted and padded (it is the same key). Unit test over 3,000 generated keys.
- **Found** by running the unit tests repeatedly (1 failure in 8 runs). The same runs found a test-harness hang, also fixed.

### F41. A message sent while a channel is closing logged a PeerJS error — Low (reliability), Confirmed in testing, Fixed in `2026.12.23-1` (not released)

- PeerJS reported an error when Lullo sent something in the moment between a channel starting to close and its "close" event. Nothing was lost or leaked, but it filled the console and failed a test run now and then.
- **Fix:** the send is dropped when the channel is no longer open (`guardConn`). **Test:** `tests/e2e.py health`.

## Native apps (Phase 10, not released)

The threats are the web app's, and the same shared rules answer them (`docs/NATIVE_ARCHITECTURE.md`). What is new:

| # | Threat | Severity | Answer | Evidence |
|---|---|---|---|---|
| N1 | The app's copy of the security rules differs from the web's | High | One core for both apps, checked against the web app's own answers and against the real web app, including the attacker page | `VectorsTest`, `tests/native.py` (`attack`, `nattack`) |
| N2 | Someone with the phone's files or a backup reads pairings or care history | Medium | Encrypted with a key held by the Keychain or Keystore; left out of backups; the device key can't be exported | `StorageTests` (iOS), `StorageTest`, `CareTest` (Android) |
| N3 | A crafted link or QR code makes the app join someone else's nursery | Medium | Only Lullo invitation links are read, and the app asks before anything is sent | `PairingTest`, `testInvitationsFromLinks` |
| N4 | Another app opens Lullo's internal parts | Medium | Services and providers are not exported; the widget only reads; invitation links go through N3 | Android manifest, lint |
| N5 | Apple or Google learn about the family from alerts | Low | Alerts carry the kind, a fixed text and random ids only. Accepted and written in PRIVACY.md | `tests/infra.py native` |
| N6 | A push token is used by someone else, or stays after removal | Low | Registered with a signed request; deleted when the phone is removed or turns alerts off | `tests/infra.py native`, `services/test/api.test.js` |
| N7 | The lock screen shows private details | Low | Only the state word, camera name, time and last feed time; no baby names or entries. The widget and Live Activity are optional | Review |
| N8 | The operating system stops the app and nobody notices | High (safety) | iPhone and iPad show "Lullo stopped" within about a minute (needs notifications allowed); widgets and the Live Activity say when they were true, and the Live Activity goes stale within 90 seconds; Android posts "Monitoring stopped"; the nursery's own service can alert when it vanishes. **Remains a real limit on iPhone:** if iOS ends the app, no crying alarm can sound on that phone unless push is set up | `docs/MANUAL_DEVICE_TESTING.md` test 17 |
| N9 | A library contains tracking or a vulnerability | Medium | Few, pinned libraries; Firebase messaging only, with analytics and advertising id removed | manifest check, `docs/PHASE_10_TEST_RESULTS.md` |

An independent review of the native code found 14 problems (R10-1 to R10-14: 3 high, 5 medium, 6 low). All are fixed before any release: `docs/PHASE_10_REPORT.md`.

### Intermittent PeerJS "SDP fingerprint" console error (CI, 16 and 24 December) — not reproduced

- Seen again on 24 December in Edge (`docs/PHASE_10_TEST_RESULTS.md`). Still open.
- Seen once on `main` CI after the Phase 8 merge; the re-run passed. A stress probe of 150 connect/disconnect cycles on this branch produced none. No change made; the CI log is kept as evidence, and the test still fails on any console error (not relaxed).

### F34 and F35 (from Phase 8) — kept

- F34: the `rv` recovery is unchanged; Playwright's WebKit → Firefox stall still happens and still recovers (`docs/PHASE_9_TEST_RESULTS.md`). F35: the hold-until-verified fix is unchanged; its tests still pass.

## Status after the security passes (version 2026.12.04-3)

| Finding | Severity | Status | Evidence |
|---|---|---|---|
| F1 Pairing code was the only credential; media before any check | Critical | **Fixed** | `attacks`: room code alone gets only `chal`; no media call; invite + approval required; replay, expired and reused invites rejected |
| F2 Any connected device could control the nursery | Critical | **Fixed** | `attacks`: commands before auth refused; viewer can't control, register alerts or remove phones; rate limits |
| F3 Self-asserted identity let a device take over alerts | High | **Fixed** | `attacks`: spoofed public key fails; ids derived from keys; `data`/`extras`: topics never sent to other phones |
| F4 Phones didn't authenticate the nursery | High | **Fixed** | `fake`: phone sends nothing to a fake nursery, refuses forged `ok`, keeps alarming |
| F5 Stopped mic read as Quiet; frozen video looked live | High | **Fixed** (automated); real devices not verified | `health`: Sound unavailable, Camera unavailable, Video frozen, Not live |
| F6 Talk-back from any device, unlimited | Medium | **Fixed** | `attacks`: viewer call refused, 60 s cap, mismatched call dropped; `health`: stops on disconnect |
| F7 Calls not bound to the session | Medium | **Fixed** | `attacks`: forged fingerprints drop video and talk-back calls |
| F8 No validation, rate or connection limits | Medium | **Fixed** | `attacks`: malformed, oversized, prototype pollution, flood, burst, connection cap, unauth timeout |
| F9 Secret in the URL | Medium | **Fixed** | `pairing`/`data`: fragment only, removed from the address bar, not stored, hostile links ignored |
| F10 Inline script allowed; third-party hosts | Low | **Fixed** | `security`: injected script blocked, no third-party requests, tampered library blocked |
| F11 Clickjacking | Low | **Mitigated** (script check; headers impossible on Pages) | `security`: refuses to run in a frame |
| F12 Alert topics leaked / bearer topics | Medium | **Fixed** (topics remain bearer secrets by ntfy's design) | `data`: 129-bit topics, rotation, removal; `extras`: not shared |
| F13 No clear-down; unbounded retention | Low | **Fixed** | `data`: clear history, delete all, migration |
| F14 No volume/light limits | Low | **Mitigated** | Gain cap 0.7, default 40%, light rate limit; real loudness not verified |
| F15 `main` unprotected | Medium | **Open** (owner decision) | Branch protection not enabled (checked through the GitHub API on 13 December 2026 and again on 16 December 2026, `tools/check-protection.py`: 6 pass, 10 fail, 4 unknown); changing repository settings from a Claude session was refused, so the owner must do it in GitHub settings: steps in `docs/BRANCH_PROTECTION.md`. CI workflow and Dependabot config are in place |
| F16 Metadata to infrastructure | Info | **Accepted**, documented in PRIVACY.md | |
| F17 Storage not encrypted by Lullo | Info | **Accepted**, documented; private keys non-extractable | `data`: key non-extractable |
| F18 Unverified deny silenced alarm | High | **Fixed** | `fake` |
| F19 Library parser crash on junk | Low | **Fixed** | `attacks` |
| F20 Denial of service with the room code | Low | **Mitigated** (oldest unauthenticated connection evicted; id squatting closed on Lullo's own signalling server, Phase 9, not deployed) | `attacks`: newcomer still gets in; `tests/infra.py signal`: another key can't take a bound address |
| F21 Offline guessing of typed invites by a fake nursery | Low | **Mitigated** (10-character codes, 2.5 min wait limit) | `extras`, `fake` |
| F22 Page integrity depends on the GitHub account | Medium | **Open** (infrastructure) | |
| F23 `style-src 'unsafe-inline'` | Low | **Fixed** | `security`: injected styles blocked |
| F24 Talk-back held after the phone vanished | Low/Medium | **Fixed** (RC) | `health` |
| F25 Media before call verification | High | **Fixed** (RC) | `attacks`: 0 media bytes before verification |
| F26 Signalling outage ended sessions | High (reliability) | **Fixed** (RC) | `outage` |
| Alert status shared across phones | Low | **Fixed** (RC) | `extras`, `attacks` |
| R1–R6 from the independent review | Low/Info | **Fixed** (RC; R2 documented) | `extras`, `outage`, `preview` |
| F27 First connection attempt could stall forever | Medium (reliability) | **Fixed** (RC) | `stall` |
| F28 Data saver could freeze video in WebKit | Medium (reliability) | **Fixed** (RC); Safari on iPad not verified | `saver`, `compat` |
| F36 ntfy.sh refuses alerts from web pages | High (alerting) | **Open on the live site**; fix built (Phase 9), not deployed | `curl`; `tests/infra.py alerts` |
| F37 Reconnection attempts multiplied | Medium (reliability) | **Fixed** in `2026.12.16-5` (released 23 December 2026) | `tests/infra.py outage` |
| F38 Lockout never engaged | Medium | **Fixed** (services) | `services/test/signal.test.js` |
| F39 Subscriptions expired while in use | Low | **Fixed** (services) | `services/test/api.test.js` |
| F41 Error when sending on a closing channel | Low (reliability) | **Fixed** in `2026.12.23-1` (not released) | `health` |
| F40 VAPID keys sometimes generated too short | Low (availability) | **Fixed** (services) | `services/test/api.test.js` |

Findings F24–F28 were fixed on the release candidate (`phase-4-rc`) and released in `2026.12.06-4` on 7 December 2026. Later findings F29 (Phase 5), F30 (Phase 6), F31 and F32 (Phase 7) are fixed, and the fixes are on the live site; see their sections above. F35 (Phase 8) and F37 (Phase 9) are fixed and live too. The live site runs `2026.12.16-5` (released 23 December 2026). F15 and F22 are still open. None of this is verified on real devices (`docs/MANUAL_DEVICE_TESTING.md`).
