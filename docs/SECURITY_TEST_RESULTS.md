# Security test results

Automated results for version `2026.12.06-4` on the release-candidate branch `phase-4-rc`, 6 December 2026. These are browser tests in Chromium on Linux with a fake camera and microphone, local PeerJS and static servers, and synthetic data. **They are not real-device tests**: see `docs/MANUAL_DEVICE_TESTING.md`, where every physical device is still NOT VERIFIED. Mobile viewport checks are Chromium emulation, not phones.

**Result: 255 of 255 checks passed, 0 failed** in Playwright's Chromium; **255 of 255 passed** in the Chromium headless shell that CI uses.

Run with `npm test` (or `CHROME=/opt/pw-browsers/chromium bash tests/run.sh`). Each group can be run alone: `python3 tests/e2e.py <group>` with the servers from `tests/run.sh` running.

## Required regression tests (audit pass 13)

| # | Requirement | Covered by |
|---|---|---|
| 1 | Unauthorized devices cannot receive nursery media | attacks: no media call is made to an unauthenticated device; a valid invite still needs approval |
| 2 | Unauthorized devices cannot access care logs | attacks: room code alone gets only a challenge; viewer gets no history |
| 3 | Unauthorized devices cannot control nursery settings | attacks: a command before authentication is refused; viewer cannot change the nursery |
| 4 | Expired invitations are rejected | attacks: an expired invitation is rejected |
| 5 | Used invitations cannot be reused | attacks: an invite works only once |
| 6 | Revoked caregivers cannot reconnect | attacks: a removed phone cannot reconnect with its old key; Remove all phones |
| 7 | Caregiver identity spoofing is rejected | attacks: claiming a paired phone's public key without its private key fails |
| 8 | Viewer permissions cannot be bypassed | attacks: viewer cannot change the nursery, register alerts or remove phones (raw messages); viewer's talk-back call is refused |
| 9 | Malformed messages are safely rejected | attacks: malformed, oversized and unknown messages are ignored; JSON-only connections |
| 10 | Oversized payloads are safely rejected | attacks: 5000-character message ignored |
| 11 | Excessive commands do not crash monitoring | attacks: bursts are rate-limited; a flooding phone is disconnected; other phones keep monitoring |
| 12 | Replayed authentication messages are rejected | attacks: a replayed authentication message is rejected; signature bound to another session rejected |
| 13 | Malicious URL parameters are rejected | data: hostile links ignored (4 cases); security: ?peer= ignored off localhost |
| 14 | HTML injection is safely handled | attacks: a device name containing HTML is refused and never rendered; security: injected inline scripts, handlers and styles blocked by the CSP |
| 15 | Prototype pollution attempts are rejected | attacks: prototype pollution through a message has no effect |
| 16 | Production test hooks remain disabled | security: test hooks are absent on the real site |
| 17 | Tampered dependencies fail integrity verification | security: a tampered library is blocked by its integrity hash |
| 18 | Talk-back stops when disconnected | health: talk-back stops when the talking phone disconnects; attacks: 60 s cap |
| 19 | Camera and microphone failures are detected | health: Sound unavailable, camera stopped; camera: failure modes |
| 20 | Frozen video is detected | health: frozen video is detected and the picture is marked |
| 21 | Stale monitoring states are not displayed as live | pairing: the last picture is marked Not live; health: Sound unavailable instead of Quiet |
| 22 | Notification secrets are not exposed | extras: one phone's alert topic is never sent to another phone; data: console check |
| 23 | Connection recovery requires valid authorization | fake: phone refuses a nursery that can't prove its key; attacks: re-authentication after a dropped call |
| 24 | Automatic updates do not interrupt active monitoring | update: monitoring nursery and watching phone don't reload |
| 25 | Existing legitimate caregiver connections continue working | attacks: other phones keep monitoring during a flood; all feature groups |
| 26 | Revocation immediately terminates active access | attacks: removed phone is cut off at once; its video stops |
| 27 | Sensitive information is not written to console logs | data: no pairing code, invite secret or alert topic in the console |
| 28 | Temporary caregiver access expires correctly | attacks: babysitter access is time-limited; removed when it expires |
| 29 | Repeated connection failures are handled safely | attacks: repeated bad invites lock pairing for a minute; silent connections closed; connection cap; oldest unauthenticated connection evicted so a newcomer gets in |
| 30 | Browser storage migration keeps settings, drops obsolete credentials | data: old bearer code and phone id removed; name, alert sound and data saver kept |
| 31 | No camera or microphone media before the call is verified (F25, Phase 4) | attacks: an attacker answering the video call receives 0 media bytes before verification; forged binding never gets media; talk-back mic held back the same way |
| 32 | Old-protocol devices are refused with an update message (Phase 4) | attacks: protocol 1 auth refused without counting towards the lockout; phone refuses a protocol 1 nursery |
| 33 | Talk-back stops when a talking phone vanishes (F24, Phase 4) | health: talk-back stops within seconds of a silent disconnect |
| 34 | Live sessions survive a signalling-server outage (F26, Phase 4) | outage: PeerJS server killed for 40 s, phone keeps live video; new pairing works afterwards |
| 35 | Alert status is per phone; tests go through the nursery (Phase 4) | extras: no cross-phone status, test through the nursery, 30 s limit, failure shown and retried once; attacks: viewer cannot send tests |
| 36 | Accessibility and mobile layout (Phase 4) | a11y: axe-core WCAG 2.1 AA on every screen, names, keyboard, announcements; mobile: 8 viewports (emulated) |
| 37 | Preview copy is isolated from the live app (Phase 4) | preview: own storage keys and key database; Delete all leaves the live app alone |
| 38 | A stalled first connection is retried (F27, Phase 4) | stall: first attempt hangs on purpose; the phone retries, is accepted and gets video |
| 39 | Data saver never leaves a frozen picture (F28, Phase 4) | saver: falls back to bitrate and frame-rate caps when scaling stops the video; compat: WebKit is never asked to scale |
| 40 | Works across browser engines (Phase 4) | compat: nursery and phone in every pair of Chromium, Firefox and WebKit, axe-core in each; full suite in Microsoft Edge |
| 41 | A real alert reaches ntfy.sh and carries only the alert text (Phase 4) | ntfy: Send a test and a crying alert read back from a fresh random topic; no room code or phone name |

## Full results

### Nursery on an iPad (5/5)

- PASS: iPad home suggests Add to Home Screen
- PASS: iPad hides the camera and microphone pickers
- PASS: iPad nursery still shows video
- PASS: iPad nursery is ready to pair
- PASS: iPad nursery: no script errors

### Pairing, controls and connection loss (28/28)

- PASS: nursery makes a 12-character code
- PASS: QR code is drawn
- PASS: nursery is ready to pair
- PASS: camera picker lists a camera
- PASS: computer shows the camera and microphone pickers
- PASS: invite link keeps the secret in the fragment
- PASS: invite secret is removed from the address bar
- PASS: nursery asks before a new phone can watch
- PASS: phone waits for approval and has no video
- PASS: phone connects
- PASS: phone receives video
- PASS: nursery sees the phone
- PASS: phone starts white noise on the nursery
- PASS: phone stops the sound
- PASS: night light colour reaches the nursery
- PASS: hold-to-talk audio reaches the nursery
- PASS: talking overlay shows while holding
- PASS: talking stops on release
- PASS: tab 'night' opens
- PASS: tab 'set' opens
- PASS: tab 'soothe' opens
- PASS: night screen opens
- PASS: tapping the night screen shows controls
- PASS: phone raises the lost-connection banner
- PASS: the last picture is marked Not live, not shown as live
- PASS: phone status says it is reconnecting
- PASS: the status strip says Not connected instead of the last state
- PASS: no script errors

### Camera failure modes (10/10)

- PASS: blocked camera: nursery explains and keeps sound
- PASS: blocked camera: phone says sound only
- PASS: blocked camera: no script errors
- PASS: webcam rejects strict settings: falls back to a plain request and shows video
- PASS: webcam rejects strict settings: no script errors
- PASS: no microphone: video still works
- PASS: no microphone: warns that cry detection is off
- PASS: no microphone: no script errors
- PASS: permission refused: explains and offers Try again
- PASS: permission refused: no script errors

### Auto-update (6/6)

- PASS: idle device reloads into the newer version
- PASS: monitoring nursery does not reload
- PASS: monitoring nursery shows the update banner
- PASS: watching phone keeps its video
- PASS: watching phone shows the update banner
- PASS: phone updates after Disconnect

### Security and recovery (13/13)

- PASS: Try again after refusal: nursery becomes ready to pair
- PASS: Try again after refusal: phone gets video
- PASS: Try again after refusal: sound levels reach the phone (cry detection running)
- PASS: Try again after refusal: no script errors
- PASS: a tampered library is blocked by its integrity hash
- PASS: injected inline scripts and event handlers are blocked by the CSP
- PASS: injected inline styles and style elements are blocked by the CSP (no style-src 'unsafe-inline')
- PASS: the page's own styles still apply
- PASS: the app loads nothing from third-party hosts (fonts and libraries are self-hosted)
- PASS: Lullo refuses to run inside another site's frame
- PASS: test hooks are absent on the real site
- PASS: ?peer= in a link is ignored outside a local test page
- PASS: pairing QR link carries no ?peer=

### Home Screen, movement, duty, care log, summary, alerts, data saver, relay (28/28)

- PASS: Home Screen manifest and icons are served
- PASS: computer does not show the Add to Home Screen hint
- PASS: typed invite code has 10 characters
- PASS: a phone pairs with the typed room and invite codes
- PASS: two phones connected
- PASS: movement reaches the phones
- PASS: phone A shows it is on duty
- PASS: phone B sees Sam on duty
- PASS: feed logged on A shows on B with who logged it
- PASS: summary counts the feed
- PASS: summary timeline marks the feed
- PASS: summary timeline marks movement
- PASS: removing a log entry removes it for everyone
- PASS: locked-phone alerts show a private topic
- PASS: Send a test goes through the nursery to ntfy, like a real alert
- PASS: the phone says the test was handed to ntfy and that delivery isn't confirmed
- PASS: test alerts are rate-limited (one per 30 s per phone)
- PASS: the test-alert limit holds across reconnections (kept per device)
- PASS: at most 6 test alerts an hour for the whole nursery
- PASS: one phone's alert topic is never sent to another phone
- PASS: one phone never sees another phone's alert status
- PASS: crying sends a locked-phone alert to the phone on duty
- PASS: data saver lowers frame rate and data use
- PASS: video keeps playing with data saver on
- PASS: night screen shows a clear hint at first
- PASS: relay server is added to the connection settings
- PASS: phone still connects with a relay configured
- PASS: no script errors

### Security regression: pairing, identity, permissions, validation, media binding (53/53)

- PASS: room code alone gets only a challenge: no history, status, levels or info
- PASS: a command before authentication is refused and the connection closed
- PASS: no media call is made to an unauthenticated device
- PASS: an unknown device without an invite is denied
- PASS: a phone running the old protocol (no media hold-back) is told to update
- PASS: old-version refusals don't count towards the pairing lockout
- PASS: a wrong invite code is denied
- PASS: connections that don't use the JSON protocol are closed
- PASS: a signature bound to another session (relay/man-in-the-middle) is rejected
- PASS: a failed attempt does not use up the invite
- PASS: a valid invite still needs approval: no media or history while waiting
- PASS: the nursery shows who is asking
- PASS: rejecting a request denies the device
- PASS: a replayed authentication message is rejected
- PASS: an invite works only once
- PASS: an expired invitation is rejected
- PASS: a device name containing HTML is refused and never rendered
- PASS: the nursery sends no camera or microphone data until the phone confirms the call's fingerprints
- PASS: media starts once the fingerprints are confirmed over the authenticated channel
- PASS: first phone is paired as owner
- PASS: claiming a paired phone's public key without its private key fails
- PASS: viewer gets video
- PASS: viewer gets no history (only live status from when it joined)
- PASS: viewer has no talk or soothe controls
- PASS: viewer cannot change the nursery, register alerts or remove phones
- PASS: viewer cannot trigger test alerts
- PASS: viewer's talk-back call is refused
- PASS: malformed, oversized and unknown messages are ignored
- PASS: prototype pollution through a message has no effect
- PASS: a phone sending a few bad messages stays connected
- PASS: bursts of commands are rate-limited
- PASS: a flooding phone is disconnected
- PASS: other phones keep monitoring during a flood
- PASS: phone drops a video call that doesn't match the authenticated nursery
- PASS: phone reconnects and re-authenticates afterwards
- PASS: owner's talk-back plays in the nursery
- PASS: talk-back stops after 60 s even if the button is held
- PASS: a talk-back call that doesn't match the session is dropped
- PASS: the phone sends no microphone audio until the nursery confirms the talk-back call
- PASS: owner phone lists paired phones
- PASS: owner phone can create an invite
- PASS: owner phone can reject a request
- PASS: removed phone is cut off at once
- PASS: removed phone's video stops
- PASS: a removed phone cannot reconnect with its old key
- PASS: babysitter access is time-limited
- PASS: temporary access is removed when it expires
- PASS: repeated bad invites lock pairing for a minute
- PASS: at most 4 unauthenticated connections at a time
- PASS: a newcomer still gets in while junk connections fill the slots (oldest is evicted)
- PASS: silent unauthenticated connections are closed after 10 s
- PASS: Remove all phones forgets every phone and changes the room code
- PASS: no script errors

### Security regression: a fake nursery (9/9)

- PASS: phone reconnects to whoever has the nursery's id
- PASS: phone refuses a nursery that can't prove its key
- PASS: phone sends no name, alert topic or settings to a fake nursery
- PASS: phone does not show a fake nursery's status as connected
- PASS: an impostor can't silence the lost-connection alarm or make the phone forget its pairing
- PASS: phone sends nothing to a nursery on the old protocol and says it needs updating
- PASS: a deny from an unverified nursery keeps the alarm and the pairing
- PASS: phone refuses a nursery with a different key and sends nothing
- PASS: a phone stops waiting for approval after 2.5 minutes

### Monitoring health: microphone, camera, frozen video (13/13)

- PASS: healthy nursery shows no warning
- PASS: Connection details show the measured path, resolution, frame rate, round trip and versions
- PASS: Connection details show no IP addresses
- PASS: a hidden nursery page shows Monitoring interrupted
- PASS: the warning clears when the nursery is back on screen
- PASS: sound that stops arriving is reported as Can’t hear the nursery, not as a quiet room
- PASS: the warning clears when sound arrives again
- PASS: talk-back stops within 5 s when the talking phone disconnects, and cry detection resumes
- PASS: a stopped microphone shows Sound unavailable, not Quiet or a stale state
- PASS: the phone explains crying can't be detected
- PASS: the phone status shows Sound unavailable
- PASS: frozen video is detected and the picture is marked
- PASS: a stopped camera is reported

### Stored data, alerts topics, clearing and deleting (20/20)

- PASS: a hostile link is ignored: &room=%3Cimg%20src%3Dx%20one
- PASS: a hostile link is ignored: #r=%3Cscript%3Ewindow.__x=1%
- PASS: a hostile link is ignored: #r=ABCDABCDABCD&i=%22onmouse
- PASS: a hostile link is ignored: &room=AAAAAAAAAAAAAAAAAAAAAA
- PASS: old bearer pairing code and phone id are removed on upgrade
- PASS: upgrade keeps the phone's own settings (name, alert sound, data saver)
- PASS: new nursery volume starts low (40%)
- PASS: the phone does not store the invite secret
- PASS: no pairing secret in the address bar
- PASS: the phone's private key is stored non-extractable
- PASS: alert topic has 26 random characters (about 129 bits)
- PASS: New topic replaces the old one on the nursery
- PASS: crying alert goes to the new topic only, with generic text
- PASS: phone says the alert was handed to ntfy, not that it was delivered
- PASS: a failed alert is reported on the phone (Keep this phone unlocked) and retried once
- PASS: Clear care history empties the log and history on nursery and phone
- PASS: no pairing code, invite secret or alert topic is written to the console
- PASS: Delete all data on the phone removes its pairing, key and settings
- PASS: Delete all data on the nursery removes phones, history and keys
- PASS: no script errors

### Accessibility (axe-core, WCAG 2.1 A/AA) and keyboard use (18/18)

- PASS: accessibility (home screen): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (nursery screen): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone join form): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, Soothe tab): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, Tonight tab): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, Settings tab): no serious or critical WCAG 2.1 AA problems
- PASS: every visible control has an accessible name
- PASS: visible controls are reachable with the keyboard
- PASS: keyboard focus is visible
- PASS: crying is announced in words, not by colour alone
- PASS: warnings are announced to screen readers (role=alert or aria-live)
- PASS: a change of state is announced to screen readers without moving focus
- PASS: the return to quiet is announced too
- PASS: text spacing (phone): no sideways scrolling and no cut-off text
- PASS: text spacing (nursery): no sideways scrolling and no cut-off text
- PASS: reflow at 320 px (phone): no sideways scrolling
- PASS: reflow at 320 px (nursery): no sideways scrolling
- PASS: with Reduce Motion on, nothing animates

### Mobile and tablet viewports (Chromium emulation, not real devices) (28/28)

- PASS: iPhone SE 375×667: no sideways scrolling
- PASS: iPhone SE: touch targets at least 44 px
- PASS: iPhone SE: video and Talk are on screen without scrolling
- PASS: iPhone 15 393×852: no sideways scrolling
- PASS: iPhone 15: touch targets at least 44 px
- PASS: iPhone 15: video and Talk are on screen without scrolling
- PASS: iPhone 15 landscape 852×393: no sideways scrolling
- PASS: iPhone 15 landscape: touch targets at least 44 px
- PASS: iPhone 15 landscape: video and Talk are on screen without scrolling
- PASS: Android Pixel 7 412×915: no sideways scrolling
- PASS: Android Pixel 7: touch targets at least 44 px
- PASS: Android Pixel 7: video and Talk are on screen without scrolling
- PASS: small phone 320 320×640: no sideways scrolling
- PASS: small phone 320: touch targets at least 44 px
- PASS: small phone 320: video and Talk are on screen without scrolling
- PASS: iPad portrait 820×1180: no sideways scrolling
- PASS: iPad portrait: touch targets at least 44 px
- PASS: iPad portrait: video and Talk are on screen without scrolling
- PASS: iPad landscape 1180×820: no sideways scrolling
- PASS: iPad landscape: touch targets at least 44 px
- PASS: iPad landscape: video and Talk are on screen without scrolling
- PASS: Windows laptop 1366×768: no sideways scrolling
- PASS: Windows laptop: touch targets at least 44 px
- PASS: Windows laptop: video and Talk are on screen without scrolling
- PASS: nursery on iPad portrait: no sideways scrolling
- PASS: nursery on iPad landscape: no sideways scrolling
- PASS: the page extends under notches and home bars (viewport-fit=cover) and pads for them (safe-area insets)
- PASS: no service worker: devices can't be held on an old version

### Signalling outage: the PeerJS server stops and comes back (9/9)

- PASS: live monitoring continues while the signalling server is down (media and data are peer to peer)
- PASS: a cry alert still reaches the phone during the outage
- PASS: Talk during the outage explains it isn't available, instead of failing silently
- PASS: with no video call during the outage, the phone shows Video frozen and Not live
- PASS: the nursery registers again when the signalling server returns
- PASS: the nursery places the video call again when the server is back; video is live
- PASS: a new phone can pair after the outage
- PASS: the first phone stayed connected through the whole outage
- PASS: no uncaught script errors during the outage

### Isolated preview (test version in a /preview/ folder) (8/8)

- PASS: the live app shows no TEST VERSION label
- PASS: the preview shows a TEST VERSION label
- PASS: the preview's page title says TEST
- PASS: the preview nursery has its own room code, not the live one
- PASS: the preview stores only under lullo-preview- and leaves the live app's data as it was
- PASS: the preview's device key is in its own database (lullo-preview)
- PASS: Delete all data in the preview leaves the live app's pairings and key alone
- PASS: the preview's Home Screen name says TEST

### First connection attempt stalls (3/3)

- PASS: the stalled first attempt shows Connecting (not connected, not an error)
- PASS: the phone tries again by itself and reaches the nursery (request shown)
- PASS: after Accept the phone gets video

### Data saver falls back when scaling stops the video (4/4)

- PASS: when no frames go out, Data saver drops the scaling and keeps the bitrate and frame-rate limits
- PASS: turning Data saver off restores full quality
- PASS: in an engine that scales normally, Data saver halves the resolution and stays that way
- PASS: an iPad nursery caps bitrate and frame rate for Data saver without scaling the resolution

## Live services

`python3 tests/e2e.py live` against the local copy of the release candidate, using the real PeerJS cloud (0.peerjs.com). Production was not touched:

- PASS: live: libraries load and pass their integrity check
- PASS: live: nursery registers with the PeerJS cloud
- PASS: live: nursery asks to accept the phone
- PASS: live: phone connects
- PASS: live: phone receives video
- PASS: live: phone starts a sound on the nursery
- PASS: live: no script or security-policy errors

## Real ntfy.sh delivery

`python3 tests/e2e.py ntfy` (internet needed): two messages to a fresh random topic, read back from ntfy.sh. Delivery from ntfy.sh to a phone (the ntfy app, Apple or Google push) is not something a browser test can see: manual test 5.

- PASS: phone makes a random alert topic
- PASS: Send a test: the nursery's alert reaches ntfy.sh and can be read back from the topic
- PASS: the phone says the test was handed to ntfy (and that delivery to the phone can't be confirmed)
- PASS: crying: the alert reaches ntfy.sh
- PASS: only the alert text, title and tag leave the house (no room code or phone name)
- PASS: crying alerts use high priority
- PASS: no script errors

## Other checks

- `npm audit`: 0 vulnerabilities (test tooling only; none of it ships to users). `tools/verify-vendor.py`: vendored files byte-identical to npm and SRI hashes match. `tools/secret-scan.py --history`: nothing found.
- **Microsoft Edge** (`CHROME=/opt/microsoft/msedge/msedge bash tests/run.sh`): 254 of 255. The failure, "an expired invitation is rejected", was a timeout while the same machine was running the 4-hour and 8-hour endurance runs (5 browser pages streaming video); the same check passes in both Chromium builds above and in CI's Edge job on `4bd34d8` (which runs `pairing security attacks fake a11y` in Edge).
- **Cross-browser** (`bash tests/run.sh compat`): a nursery and a phone in every pair of Chromium, Firefox and WebKit. Locally 152 checks passed and 1 failed before the run hung: the WebKit-nursery + Firefox-phone pair under the same load ("video keeps playing with Data saver on"). All 8 pairs pass in CI's `browsers` job. Playwright's WebKit is not Safari on iOS.
- CI (GitHub Actions, headless Chromium shell) green on the final commit, including the `network` group with `tc netem` (delay, loss, total outage), which can't run in the local container.
- Shipped third-party code: `vendor/peerjs.min.js` (peerjs 1.5.5, MIT) and `vendor/qrcode.js` (qrcode-generator 1.4.4, MIT), byte-identical to the npm packages (`cmp`), SRI sha384 hashes verified by the browser on every load. Fonts: Young Serif and Nunito Sans (SIL OFL 1.1, licences in `fonts/`).
- Licences of test tooling: 106 MIT, 7 ISC, 2 BSD-3-Clause. SBOM: `docs/sbom.cdx.json` (CycloneDX, from `npm sbom`).
- Secret scan of tracked files and full git history (patterns for private keys, GitHub/AWS/Slack tokens, ntfy topics): nothing found except the synthetic test topic.
- Static review of every `innerHTML` sink: interpolated values are escaped with `esc()`, come from constants, or are validated numbers.

## Not covered by automated tests

- Real Safari/iOS behaviour: autoplay, screen lock, Home Screen app storage, camera permission prompts, Wake Lock, background suspension.
- Real cameras and microphones being unplugged or taken by another app (simulated by stopping tracks).
- Real mobile networks, Wi-Fi to cellular hand-over, TURN relays.
- Delivery from ntfy.sh to a locked phone (ntfy app, Apple or Google push). Delivery to ntfy.sh itself is tested above.
- Real loudness of the nursery speaker.
- A hostile PeerJS signalling server (the binding and media hold-back are tested with an attacker page that answers calls and forges fingerprints, not by running a malicious server).
- Network impairment (`network` group): `tc netem` is not available in the test container's kernel, so latency, loss and bandwidth tests were skipped here; CI runs them with sudo.
- Real overnight use on an iPad and iPhone; endurance beyond the durations recorded in `docs/PERFORMANCE_REPORT.md`.

