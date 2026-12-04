# Security test results

Automated results for version `2026.12.04-3` on the security branch, 4 December 2026. These are browser tests in Chromium on Linux with a fake camera and microphone, local PeerJS and static servers, and synthetic data. **They are not real-device tests**: see the manual checklist in `docs/RELEASE_CHECKLIST.md`, where every physical device is still NOT VERIFIED.

**Result: 165 of 165 checks passed, 0 failed.**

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

## Full results

### Nursery on an iPad (5/5)

- PASS: iPad home suggests Add to Home Screen
- PASS: iPad hides the camera and microphone pickers
- PASS: iPad nursery still shows video
- PASS: iPad nursery is ready to pair
- PASS: iPad nursery: no script errors

### Pairing, controls and connection loss (27/27)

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

### Home Screen, movement, duty, care log, summary, alerts, data saver, relay (23/23)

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
- PASS: Send a test posts to ntfy
- PASS: one phone's alert topic is never sent to another phone
- PASS: crying sends a locked-phone alert to the phone on duty
- PASS: data saver lowers frame rate and data use
- PASS: video keeps playing with data saver on
- PASS: night screen shows a clear hint at first
- PASS: relay server is added to the connection settings
- PASS: phone still connects with a relay configured
- PASS: no script errors

### Security regression: pairing, identity, permissions, validation, media binding (47/47)

- PASS: room code alone gets only a challenge: no history, status, levels or info
- PASS: a command before authentication is refused and the connection closed
- PASS: no media call is made to an unauthenticated device
- PASS: an unknown device without an invite is denied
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
- PASS: first phone is paired as owner
- PASS: claiming a paired phone's public key without its private key fails
- PASS: viewer gets video
- PASS: viewer gets no history (only live status from when it joined)
- PASS: viewer has no talk or soothe controls
- PASS: viewer cannot change the nursery, register alerts or remove phones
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

### Security regression: a fake nursery (8/8)

- PASS: phone reconnects to whoever has the nursery's id
- PASS: phone refuses a nursery that can't prove its key
- PASS: phone sends no name, alert topic or settings to a fake nursery
- PASS: phone does not show a fake nursery's status as connected
- PASS: an impostor can't silence the lost-connection alarm or make the phone forget its pairing
- PASS: a deny from an unverified nursery keeps the alarm and the pairing
- PASS: phone refuses a nursery with a different key and sends nothing
- PASS: a phone stops waiting for approval after 2.5 minutes

### Monitoring health: microphone, camera, frozen video (7/7)

- PASS: healthy nursery shows no warning
- PASS: talk-back stops when the talking phone disconnects
- PASS: a stopped microphone shows Sound unavailable, not Quiet or a stale state
- PASS: the phone explains crying can't be detected
- PASS: the phone status shows Degraded
- PASS: frozen video is detected and the picture is marked
- PASS: a stopped camera is reported

### Stored data, alerts topics, clearing and deleting (19/19)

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
- PASS: Clear care history empties the log and history on nursery and phone
- PASS: no pairing code, invite secret or alert topic is written to the console
- PASS: Delete all data on the phone removes its pairing, key and settings
- PASS: Delete all data on the nursery removes phones, history and keys
- PASS: no script errors

## Live services

`python3 tests/e2e.py live` against the local copy, using the real PeerJS cloud (0.peerjs.com):

- PASS: live: libraries load and pass their integrity check
- PASS: live: nursery registers with the PeerJS cloud
- PASS: live: nursery asks to accept the phone
- PASS: live: phone connects
- PASS: live: phone receives video
- PASS: live: phone starts a sound on the nursery
- PASS: live: no script or security-policy errors

## Other checks

- `npm audit`: 0 vulnerabilities (115 packages, all test tooling; none of them ship to users).
- Shipped third-party code: `vendor/peerjs.min.js` (peerjs 1.5.5, MIT) and `vendor/qrcode.js` (qrcode-generator 1.4.4, MIT), byte-identical to the npm packages (`cmp`), SRI sha384 hashes verified by the browser on every load. Fonts: Young Serif and Nunito Sans (SIL OFL 1.1, licences in `fonts/`).
- Licences of test tooling: 106 MIT, 7 ISC, 2 BSD-3-Clause. SBOM: `docs/sbom.cdx.json` (CycloneDX, from `npm sbom`).
- Secret scan of tracked files and full git history (patterns for private keys, GitHub/AWS/Slack tokens, ntfy topics): nothing found except the synthetic test topic.
- Static review of every `innerHTML` sink: interpolated values are escaped with `esc()`, come from constants, or are validated numbers.

## Not covered by automated tests

- Real Safari/iOS behaviour: autoplay, screen lock, Home Screen app storage, camera permission prompts, Wake Lock, background suspension.
- Real cameras and microphones being unplugged or taken by another app (simulated by stopping tracks).
- Real mobile networks, Wi-Fi to cellular hand-over, TURN relays.
- Actual ntfy delivery (ntfy.sh is mocked).
- Real loudness of the nursery speaker.
- A hostile PeerJS signalling server (the binding is tested by forging fingerprints and session data, not by running a malicious server).

