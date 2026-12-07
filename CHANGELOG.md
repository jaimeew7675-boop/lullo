# Changelog

Versions are the app's `VER` (date and a counter). Lullo is not a medical device and does not monitor breathing.

## 2026.12.06-8: Phase 5 interface overhaul (production, released 7 December 2026)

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
