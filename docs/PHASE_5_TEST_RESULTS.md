# Phase 5 test results

Final regression on `ca55f52` (version `2026.12.06-8`), branch `phase-5-ui`, 7 December 2026. Automated browser tests on Linux with fake cameras and microphones, local PeerJS and static servers and synthetic data. **They are not real-device tests**: no iPhone, iPad or Android device has run this version (see `docs/MANUAL_DEVICE_TESTING.md`, test 11). Phone and tablet sizes are Chromium emulation. Lullo is not a medical device and does not monitor breathing.

The machine also ran the Phase 4 8-hour endurance run (3 phones streaming) during this regression, and the Phase 5 3-hour run during the headless-shell rerun, so it was heavily loaded (load average about 20 when measured during the reruns). Every failure and what happened on its rerun is listed under "Reruns"; none was dropped.

## Summary

| Run | Command | Result |
|---|---|---|
| Playwright Chromium | `CHROME=/opt/pw-browsers/chromium bash tests/run.sh` | **330/331**; failed: "the preview stores only under lullo-preview- and leaves the live app's data as it was" |
| Chromium headless shell (CI's browser); full rerun on `4fb65a0`, same app (see Reruns) | `CHROME=…/chromium_headless_shell bash tests/run.sh` | **330/331**; failed: "a wrong invite code is denied" |
| Microsoft Edge | `CHROME=/opt/microsoft/msedge/msedge bash tests/run.sh` | **331/331** |
| Cross-browser pairs (Chromium, Firefox, WebKit) | `bash tests/run.sh compat` | **156/157**; failed: "WebKit nursery + Firefox phone: video keeps playing with Data saver on" |
| Real services (ntfy.sh, PeerJS cloud) | `bash tests/run.sh ntfy live` | **14/14** |
| Vendored libraries byte-identical to npm, SRI hashes | `python3 tools/verify-vendor.py` | pass: vendored libraries and integrity hashes verified |
| Secret scan, tracked files and full history | `python3 tools/secret-scan.py --history` | pass: no secrets found (tracked files and history) |
| `npm audit` | `npm audit` | pass: found 0 vulnerabilities |

## CI (GitHub Actions)

On `4fb65a0` (the app tested above plus the preview test fix), all three jobs passed ([run 47726270878](https://github.com/jaimeew7675-boop/lullo/actions/runs/47726270878)):

- **End-to-end, security, accessibility and mobile tests:** the full `npm test` suite in the Chromium headless shell, plus the `network` group (delay, loss and an outage with `tc netem`).
- **Cross-browser (Firefox, WebKit, Edge):** all 8 engine pairs in `compat`, then `pairing security attacks fake a11y` in Microsoft Edge.
- **Supply chain, secrets and CSP:** vendored libraries, SRI, secret scan with history, `npm audit`, CSP hashes.

## Reruns

The final regression is run 3. Runs 1 and 2 were stopped once they had found problems, so the fixes could go in; their failures are recorded here, not hidden.

**Run 1 (`5409662`), stopped after 255 checks in Playwright Chromium, 12 failed.**
- Real app bugs, fixed in `2710082`: the toolbar scrolled sideways at 320 px with seven buttons; the Privacy notice and Security links were 18 px tall (8 viewports).
- Tests out of date, fixed in `2710082`: "?peer= in a link is ignored outside a local test page" and "pairing QR link carries no ?peer=" started the nursery without the new set-up guide's Allow button.
- "data saver lowers frame rate and data use" [15 fps 420 kbit/s → 16 fps 251 kbit/s]: the bitrate fell as expected, the frame-rate reading was one frame over the limit while the machine was loaded. Unchanged; it passed in run 2, run 3, the headless-shell rerun, Edge and CI.

**Run 2 (`2710082`), stopped after 330 checks in Playwright Chromium (3 failed) and 78 in the headless shell (0 failed).**
- "the return to quiet is announced too" [Nursery: Fussing]: the simulated quiet came straight after a simulated cry, and the detector's counters from before turned it into Fussing. Fixed in the tests (simulated states start with fresh counters, as a real change does); the cry detector itself is unchanged.
- "Try again after refusal: phone gets video" and "…sound levels reach the phone": both passed in run 3, the headless-shell rerun, Edge and CI. Not changed.

**Run 3 (`ca55f52`, version `2026.12.06-8`): the final regression.** Results in the Summary table, with these notes:
- Playwright Chromium, "the preview stores only under lullo-preview-…" [`lullo-mv` appeared]: a race in the test. The live app's page, opened just before, was still saving movement history when the test read the keys. A probe confirmed the preview writes only `lullo-preview-*` keys. Fixed in `4fb65a0` (keys are read after the live page has closed); the `preview` group then passed 8/8.
- Headless shell, first run: "a valid invite still needs approval…" [the attacker's connection had closed] and "the nursery shows who is asking", then the run stopped when the next step couldn't find the request. The Phase 4 8-hour endurance run was streaming to three phones at the time. The full suite was rerun in the headless shell on `4fb65a0` (same app): **330/331**; those two checks passed and one other attack check failed, "a wrong invite code is denied" (no refusal arrived within the wait). The load average was about 20 during this rerun (both endurance runs going).
- The `attacks` group was then run on its own on `9494f1f` (same app) in both the headless shell and Playwright Chromium, with the two endurance runs still going: **57/57 in each**. All three attack checks that failed under load passed. No check was changed.
- Cross-browser pairs: 7 of 8 pairs passed every check. In the WebKit nursery + Firefox phone pair, "video keeps playing with Data saver on" [40 → 40 frames] failed and the next step hung until the 45-minute watchdog stopped the run. This pair failed the same way in Phase 4 on this machine and passes in CI (all 8 pairs passed on `4fb65a0`). Playwright's WebKit is not Safari, so this says nothing either way about an iPad nursery; it is listed as a known limitation.

## Found and fixed by the final regression and CI

Each was fixed in the app or the test and the affected groups were rerun; no check was removed or loosened.

| Found by | Problem | Kind | Fix |
|---|---|---|---|
| `a11y` (reflow at 320 px) | The phone's toolbar scrolled sideways on phones narrower than about 410 px when the nursery has two cameras (7 buttons) | App bug (phone) | Toolbar wraps, 4 + 3 on narrow screens; new test at every phone size |
| `mobile` (44 px targets) | Privacy notice and Security links 18 px tall (Settings › Privacy, landing page) | App bug (phone, landing) | 44 px link rows |
| CI `a11y` (contrast, landing and join form) | Light and Night pages faded in from the dark colours on load; axe measured mid-fade | App bug (everyone using Light or Night) | Transitions off until the saved theme is applied |
| Screenshot review of a CI failure | With a warning showing, the Nightstand's settings panel opened under the warning | App bug (phone, Nightstand) | Panel opens below the warning; new test |
| `security`, `preview` | Three tests still started the nursery the Phase 4 way (no Allow or Skip in the new set-up guide); one of them, "loads nothing from third-party hosts", passed without the nursery ever pairing | Test out of date | Tests tap Allow (and Skip where needed); the third-party check covers real pairing traffic again |
| CI `compat` (mixed-engine pairs) | The phone now opens on Home, so the sound checks couldn't find the Soothe buttons | Test out of date | Open Soothe first |
| CI `ui`, local `a11y` | A simulated cry fell back to Fussing at once in a noisy test room (the detector counted the earlier fussing) | Test simulation | Simulated states start with fresh detector counters, as a real state change does |
| WebKit axe (Settings) | axe measured a section during its opening animation | Test timing | axe waits for finite animations to end (at most 3 s) |

## New Phase 5 checks

- `ui` group (set-up guide, sections, preferences, Nightstand, care log, layouts, themes): every check listed below under "Interface".
- `attacks`: care entries with a time in the future, more than 7 days back or malformed are refused; editing an unknown entry does nothing; Log earlier stores the chosen time; an edit with an extra key is refused; a viewer can't add or edit entries; a parent can.
- `mobile`: the seven-button toolbar fits at every phone size with Talk on screen.
- `security`: with injected styles blocked, the page's own stylesheet still applies (the CSP hash covers the new stylesheet).

## Full results (Playwright Chromium)

### Nursery on an iPad (5/5)

- PASS: iPad home suggests Add to Home Screen
- PASS: iPad hides the camera and microphone pickers
- PASS: iPad nursery still shows video
- PASS: iPad nursery is ready to pair
- PASS: iPad nursery: no script errors

### Pairing, controls and connection loss (30/30)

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
- PASS: tab 'home' opens
- PASS: tab 'monitor' opens
- PASS: tab 'soothe' opens
- PASS: tab 'care' opens
- PASS: tab 'set' opens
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

### Security regression: pairing, identity, permissions, validation, media binding (57/57)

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
- PASS: a care entry dated in the future, over 7 days ago or with a bad time is refused; editing an unknown entry does nothing
- PASS: a phone can log an entry earlier in the day (it is stored at that time)
- PASS: an edit with an extra key is refused, and a viewer cannot add or edit care entries
- PASS: a parent can change a care entry's kind and time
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

### Accessibility (axe-core, WCAG 2.1 A/AA) and keyboard use (21/21)

- PASS: accessibility (home screen): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (nursery screen): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone join form): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, Soothe tab): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, home section): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, monitor section): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, soothe section): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, care section): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, set section): no serious or critical WCAG 2.1 AA problems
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

### Mobile and tablet viewports (Chromium emulation, not real devices) (36/36)

- PASS: iPhone SE 375×667: no sideways scrolling
- PASS: iPhone SE: touch targets at least 44 px
- PASS: iPhone SE: video and Talk are on screen without scrolling
- PASS: iPhone SE: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: iPhone 15 393×852: no sideways scrolling
- PASS: iPhone 15: touch targets at least 44 px
- PASS: iPhone 15: video and Talk are on screen without scrolling
- PASS: iPhone 15: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: iPhone 15 landscape 852×393: no sideways scrolling
- PASS: iPhone 15 landscape: touch targets at least 44 px
- PASS: iPhone 15 landscape: video and Talk are on screen without scrolling
- PASS: iPhone 15 landscape: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: Android Pixel 7 412×915: no sideways scrolling
- PASS: Android Pixel 7: touch targets at least 44 px
- PASS: Android Pixel 7: video and Talk are on screen without scrolling
- PASS: Android Pixel 7: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: small phone 320 320×640: no sideways scrolling
- PASS: small phone 320: touch targets at least 44 px
- PASS: small phone 320: video and Talk are on screen without scrolling
- PASS: small phone 320: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: iPad portrait 820×1180: no sideways scrolling
- PASS: iPad portrait: touch targets at least 44 px
- PASS: iPad portrait: video and Talk are on screen without scrolling
- PASS: iPad portrait: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: iPad landscape 1180×820: no sideways scrolling
- PASS: iPad landscape: touch targets at least 44 px
- PASS: iPad landscape: video and Talk are on screen without scrolling
- PASS: iPad landscape: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
- PASS: Windows laptop 1366×768: no sideways scrolling
- PASS: Windows laptop: touch targets at least 44 px
- PASS: Windows laptop: video and Talk are on screen without scrolling
- PASS: Windows laptop: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen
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

### Isolated preview (test version in a /preview/ folder) (7/8)

- PASS: the live app shows no TEST VERSION label
- PASS: the preview shows a TEST VERSION label
- PASS: the preview's page title says TEST
- PASS: the preview nursery has its own room code, not the live one
- **FAIL**: the preview stores only under lullo-preview- and leaves the live app's data as it was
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

### Interface: set-up guide, sections, preferences, Nightstand, care log (59/59)

- PASS: the nursery guide starts at step 1 and asks for the camera first
- PASS: step 2 shows the live picture and what this device can do
- PASS: step 3 is safe placement, with the not-a-medical-device note
- PASS: Back returns to the previous step
- PASS: step 4 shows the invite QR code
- PASS: Finish opens the nursery dashboard
- PASS: Home shows the welcome, quick actions and nursery health
- PASS: section monitor opens and is marked current
- PASS: section soothe opens and is marked current
- PASS: section care opens and is marked current
- PASS: section set opens and is marked current
- PASS: section home opens and is marked current
- PASS: switching sections keeps the same live connection and video
- PASS: the Monitor section lists connection health
- PASS: no button or chip label is cut off
- PASS: keyboard focus is never hidden under the live view or the navigation (WCAG 2.4.11)
- PASS: theme and text size apply at once
- PASS: preferences are kept after a reload
- PASS: damaged or hostile preferences fall back to safe values
- PASS: cleaned preferences keep every card once, only known favourites, and a valid Nightstand
- PASS: Customise hides a card and moves another
- PASS: Customise › Reset shows every card again
- PASS: favourites start empty, with a hint
- PASS: a starred sound appears under Favourites
- PASS: Log earlier stores the entry at the chosen time
- PASS: the Feeding filter hides other entries
- PASS: history says logged sleep is logged, and movement is not breathing
- PASS: Edit changes the entry for everyone
- PASS: Delete asks first
- PASS: Cancel keeps the entry
- PASS: confirmed Delete removes it
- PASS: with an older nursery, Log earlier is not offered
- PASS: with this nursery version, Log earlier is offered
- PASS: the diagnostic summary has versions and link state  [Lullo diagnostic summary (no codes, keys, names, alert topics or care history)
- PASS: the diagnostic summary leaves out the room code, device id and names
- PASS: Nightstand opens with a clock and the nursery state
- PASS: crying shows on the Nightstand and brightens it
- PASS: the open Nightstand settings sit below the warning, so no control is hidden under it
- PASS: with brightening off, the crying warning still shows
- PASS: the Video layout shows the live picture
- PASS: Escape closes the Nightstand
- PASS: a lost connection shows on the Nightstand
- PASS: the sound meter says when no sound data is arriving
- PASS: the picture keeps its size, marked Not live, when the connection drops
- PASS: no script errors
- PASS: 320×640: no sideways scrolling in any section, navigation at the bottom
- PASS: 768×1024: no sideways scrolling in any section, navigation at the bottom
- PASS: 1024×768: no sideways scrolling in any section, navigation in a sidebar
- PASS: 1440×900: no sideways scrolling in any section, navigation in a sidebar
- PASS: 1920×1080: no sideways scrolling in any section, navigation in a sidebar
- PASS: 2560×1440: no sideways scrolling in any section, navigation in a sidebar
- PASS: accessibility (phone, light theme, home): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, light theme, set): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, dark theme, home): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, dark theme, set): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, night theme, home): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (phone, night theme, set): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (nursery dashboard, light theme): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (nursery dashboard, dark theme): no serious or critical WCAG 2.1 AA problems

## Cross-browser pairs

- WebKit nursery + WebKit phone: 25/25
- Chromium nursery + WebKit phone: 19/19
- WebKit nursery + Chromium phone: 19/19
- Firefox nursery + Firefox phone: 25/25
- Chromium nursery + Firefox phone: 19/19
- Firefox nursery + Chromium phone: 19/19
- Firefox nursery + WebKit phone: 19/19
- WebKit nursery + Firefox phone: 11/12 (failed: WebKit nursery + Firefox phone: video keeps playing with Data saver on)

## Not covered

- Physical iPhone, iPad and Android devices: Safari autoplay, screen lock, Home Screen apps, the wake lock, real cameras in a dark room, iOS Dynamic Type, VoiceOver and TalkBack (`docs/MANUAL_DEVICE_TESTING.md`, test 11).
- Playwright's WebKit is not Safari on iOS.
- Network impairment (`network` group, `tc netem`) was not run on this machine; CI runs it.
- Endurance: see `docs/PHASE_5_REPORT.md`.

