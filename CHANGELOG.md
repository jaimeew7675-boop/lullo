# Changelog

Versions are the app's `VER` (date and a counter). Lullo is not a medical device and does not monitor breathing.

## 2026.12.06-2: Phase 4 release candidate (branch `phase-4-rc`, not released)

Needs the owner's approval and the device tests in `docs/MANUAL_DEVICE_TESTING.md` before it goes to `main`.

**Security**
- Camera and microphone are held back on every call until the call is verified against the authenticated session, in both directions (nursery video and phone talk-back). Before, the first media packets could flow before verification (F25). Protocol version 2: a nursery and phone must both be on this version. Devices on the old version are told to update; no re-pairing is needed.
- Talk-back stops within 3.5 s if a talking phone vanishes (F24). Before, a phone that dropped while holding Talk could keep the nursery's cry detection paused until the connection timed out.
- New message `ptest` (Send a test) with schema, permission (`push`) and a limit of one per 30 s per phone.

**Monitoring reliability**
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
- Isolated preview: a copy in a `/preview/` folder keeps its own pairings, keys and history and shows TEST VERSION (`tools/make-preview.sh`, `tools/preview.sh`).
- New test groups: `a11y` (axe-core WCAG 2.1 AA), `mobile` (8 viewports, emulated), `outage`, `preview`, `network` (needs `tc netem`).
- Endurance (`tests/endurance.py`) and performance (`tests/perf.py`) harnesses.
- CI: supply-chain job (npm audit, vendored library check, CSP check, secret scan of the whole history); a post-release workflow tests the live site through the real PeerJS cloud.

## 2026.12.04-3 (live)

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
