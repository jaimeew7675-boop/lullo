# Phase 6 test results

Final regression on `b5fd414` (version `2026.12.08-6`), branch `phase-6-care`, 8 December 2026. These are automated browser tests on Linux:
- fake cameras and microphones
- local PeerJS and static servers
- synthetic care data

**They are not real-device tests.** No iPhone, iPad or Android device has run this version (see `docs/MANUAL_DEVICE_TESTING.md`, test 12). Phone and tablet sizes are Chromium emulation. Lullo is not a medical device and does not monitor breathing.

## Summary

| Run | Command | Result |
|---|---|---|
| Playwright Chromium, every group (includes the new `care` group) | `CHROME=/opt/pw-browsers/chromium bash tests/run.sh` | **418/418**: `care` 88, other groups 330 (331 in Phase 5: the `ui` group's care-log checks were rewritten for the diary, 59 → 58) |
| Cross-browser pairs (Chromium, Firefox, WebKit), with a care check in every pair | `bash tests/run.sh compat` | **172/172**, all 8 engine pairs; the care diary saves on the nursery and copies to the phone in each |
| Vendored libraries byte-identical to npm, SRI hashes | `python3 tools/verify-vendor.py` | pass: vendored libraries and integrity hashes verified |
| Secret scan, tracked files and full history | `python3 tools/secret-scan.py --history` | pass: no secrets found (tracked files and history) |
| `npm audit` | `npm audit` | pass: found 0 vulnerabilities |
| CSP hashes | `python3 tools/csp-hash.py --check` | pass: CSP hashes are up to date |
| Endurance, real time (1 hour, not a night), on `a58566c` (`index.html` identical to `523a398`) | `python3 tests/endurance.py --minutes 60 --phones 2` | **PASS**, all 11 checks: 60.1 minutes wall-clock, 2 phones, live at all 60 samples, 12 care entries logged through the diary, no heap, DOM, connection or timer growth, no console errors. Details: `docs/PERFORMANCE_REPORT.md`, run 6 |
| Lint of the inline script (ESLint 9, recommended rules, browser globals) | (not in the repository) | 0 problems apart from the `peerjs` global the vendored library defines |

Not run for Phase 6:
- **Microsoft Edge here:** not installed in this session. CI's cross-browser job ran it on `b5fd414` and passed.
- **Real services** (`ntfy`, `live`): Phase 6 didn't change what is sent to ntfy.sh or PeerJS, apart from the new fixed reminder text. The `care` group checks that text against a mocked ntfy.sh.
- **`network`:** needs `tc netem`.
- **Longer endurance runs:** only a 1-hour run was made for Phase 6 (above). The 3-, 4- and 8-hour runs in `docs/PERFORMANCE_REPORT.md` were made on earlier versions.

CI on the pull request (GitHub Actions, `b5fd414`) passed: end-to-end, security, accessibility and mobile tests (Chromium headless shell); cross-browser (Firefox, WebKit, Microsoft Edge); supply chain, secrets and CSP. Earlier CI runs on `92be583` and `a58566c` failed in the `care` group; both causes were app bugs, listed below and fixed.

The performance comparison and the 1-hour endurance run were made on `2026.12.08-4`. Versions `-5` and `-6` change only two things on the phone: the wipe of a removed phone's copy, and when the older-nursery notice is drawn (a check once a second).

## Bugs found by the tests and fixed

Each was fixed in the app or the test, and the affected groups were rerun. No check was removed or loosened.

| Found by | Problem | Kind | Fix |
|---|---|---|---|
| `attacks` (existing) | An old phone's `log` with a time more than 60 s ahead was stored as "now" instead of being refused (F30) | App bug (nursery, compatibility path) | Refused again, as in Phase 5 |
| `extras` (existing) | The deletion check looked for the old care list | Test out of date | Checks the new History rows |
| `care` | A handoff acknowledgement sent an extra key, which the nursery's schema refused. The phone's queue then waited for an answer forever, blocking later changes | App bug (phone) | The key was removed. A change unanswered after 4 tries is now set aside under History instead of blocking the queue |
| `care` | New entries without a time field (Add milk) were refused by the form | App bug (phone) | The form gives every new entry its time |
| `care` | After the nursery's storage failed, the phone kept the entry but sent it again only when something else happened | App bug (phone) | It retries on its own once the 30 s pause is over |
| `care` | An acknowledged handoff note disappeared after the nursery reloaded. The field recording which devices acknowledged it failed the load check; the entry stayed in storage but wasn't shown | App bug (nursery) | That field is checked on its own. Entries that can't be read are counted on the nursery's Care card and left in storage |
| `care` | The compatibility checks read `main:index.html`, which in this checkout was a stale early copy without `VER`, so they were skipped silently | Test bug | A copy of production `2026.12.06-8` is kept in `tests/fixtures/`. It is served from a second local server (Chrome's local network rules block an injected page from reaching PeerJS), and a missing copy is a failure |
| `care` | Synthetic bottles in the 5,000-entry test had no milk type; the restore rightly skipped them as invalid | Test data | Bottles carry a milk type |
| `care` | Several expectations were wrong: the daylight-saving sum (8 h, not 9), the action name, the CSV range and print completion | Test bugs | Corrected to what the app should do |
| Screenshot review | "Awake since" used the sleep that started last, not the one that ended last; Today said "No sleep yet" when there was sleep | App bug (phone) | Fixed |
| Screenshot review | A running timer filled the first screen of every Care view on phones | Design | One-line timer outside Today and its own view |
| `care` in CI (GitHub runner, not seen locally) | A phone removed less than half a second after its last change kept a small note on the phone: the room code and its sync position, no care entries. The phone's delayed save of its copy ran after the wipe | App bug (phone, `2026.12.08-4`) | The wipe cancels any pending save (`2026.12.08-5`). The test now sends a change just before the removal, so it hits this case every time: it failed on `-4` locally and passes from `-5` |
| `care` in CI (once in two runs), then locally | With a nursery that hasn't updated, the phone switched to the older care log 5 s after pairing but didn't redraw, so the "nursery is running an older Lullo" notice (and the Home quick-action labels) appeared only when something else redrew the screen. Logging worked. The check first failed without saying which step; once it reported each step (paired, notice shown, entry logged) it showed the notice missing | App bug (phone, `2026.12.08-5`) | The phone's once-a-second tick redraws Care and Home when the fallback starts or ends (`2026.12.08-6`). The check also allows 30 s to pair on a slow runner, like the other pairing steps |
| `attacks` in CI on `main` after the release (once; passed in the 3 CI runs before and 3 times locally) | "Phone drops a video call that doesn't match the authenticated nursery" sent its fake fingerprint while the phone was still receiving the video call ("Connecting the video…"). The phone ignores fingerprints for a call it doesn't hold, so nothing was dropped; no video is shown before a matching fingerprint either way | Test timing (no app change) | The check waits up to 20 s until the phone holds the verified call, then sends the fake fingerprint, and reports how long that took. If the call never arrives it still fails |

## Earlier runs

- **First full regression, on version `2026.12.08-1`** (all groups except `ui`, `data` and `care`, which were still being rewritten): 250 passed, 2 failed. The failures were F30 (an app bug) and the outdated deletion check (a test bug), both listed above.
- **`care` group, development runs on `2026.12.08-1` to `-3`:** failures as listed above, each fixed. One run was stopped and restarted because `index.html` was edited while it was running.
- **Regression on `523a398` (`2026.12.08-4`):** every group, 418/418. CI on GitHub's runner then failed in `care` (two app bugs, above).
- **Regression on `1244332` (`2026.12.08-5`):** 417/418; the older-nursery check failed, now with details that showed the missing redraw.
- **Final regression on `b5fd414` (`2026.12.08-6`):** every group, 418/418.
- **Cross-browser:** 164/164 on `523a398`. That run showed `compat` checked the Care tab only with axe, so a functional care check was added to every pair (`5d3cfa6`). After a fix to the check itself, it passed in WebKit + WebKit and Firefox + Firefox, then 172/172 in the full run. On `2026.12.08-6`: a first attempt couldn't start Chromium (the browser path wasn't set in this session; the 4 pairs using Chromium didn't run). With it set, 172/172.

## New Phase 6 checks

- **`care` (new group, 88 checks):**
  - feeding timers, bottles, pumping and milk
  - diapers, sleep (including midnight and daylight saving), growth, activities, appointments and reminders
  - handoff
  - offline queue, duplicates, conflicts, deletions, clock skew
  - roles, malformed messages, prototype pollution, rate limit
  - CSV, printing, no network during export
  - monitoring while logging; retention; storage failure; backup and reload
  - removed and expired phones
  - 5,000 entries; clear history
  - 320 px and 44 px targets; axe in three themes and on the form
  - both directions of version mixing; migration
- **`ui`, `extras`, `attacks` and `data`:** care checks updated for the new diary (entry details, Edit and Delete, History filters, deletion markers, clearing). The `attacks` checks of the old `log`, `edlog` and `unlog` messages from older phones are unchanged.

## Full results (Playwright Chromium, `b5fd414`, version `2026.12.08-6`)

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
- PASS: a diaper logged on A shows on B with who logged it
- PASS: Today counts the diaper
- PASS: the timeline marks the diaper
- PASS: the timeline marks movement
- PASS: removing an entry removes it for everyone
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
- PASS: an older phone can still change a plain entry's kind and time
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
- PASS: Clear care history empties care entries and history on nursery and phone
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

### Interface: set-up guide, sections, preferences, Nightstand, care log (58/58)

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
- PASS: a diaper logged with details is stored at the chosen time
- PASS: the Feeding filter hides other entries
- PASS: Care says sleep comes only from what caregivers log
- PASS: Edit changes the entry for everyone
- PASS: Delete asks first
- PASS: Cancel keeps the entry
- PASS: confirmed Delete removes it
- PASS: a deletion is kept as a marker, so offline phones learn of it
- PASS: the diagnostic summary has versions and link state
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

### care (88/88)

- PASS: phones with history permission download the care data
- PASS: the nursery keeps care data in IndexedDB as the shared source
- PASS: Left starts a breastfeeding timer on the nursery
- PASS: Right switches sides: the left segment closes and a right one opens
- PASS: the running timer shows on the other phone
- PASS: a second caregiver can't start another breastfeeding timer at the same time
- PASS: Pause closes the open side
- PASS: after a reload the paused timer is still there
- PASS: Finish ends the feed; durations come from timestamps
- PASS: the timer counts from timestamps, not from a counter in the page
- PASS: a bottle entered in ounces is stored in millilitres (3 oz = 88.7 ml)
- PASS: switching to millilitres shows the same bottle as 89 ml
- PASS: a negative bottle amount is refused
- PASS: pumping 60 + 50 ml and adding it to the fridge makes one 110 ml container
- PASS: using 30 ml leaves 80 ml
- PASS: taking more than is left is refused, never negative
- PASS: the same deduction sent three times (a retry) counts once
- PASS: Thaw moves frozen milk to the fridge and records when
- PASS: thawed milk can't go back in the freezer
- PASS: discarded milk is empty and can't be used
- PASS: the milk view lists the oldest first and cites the CDC guideline without promising safety
- PASS: a dirty diaper with a colour is stored
- PASS: the diaper view counts without judging hydration or health
- PASS: Sleep starts a sleep timer and Woke up ends it
- PASS: a sleep from 11 pm to 2 am counts 1 hour before midnight and 2 after
- PASS: days follow the local clock through daylight saving (25-hour and 23-hour days)
- PASS: growth in pounds, ounces and inches is stored in grams and millimetres
- PASS: growth says it doesn't calculate percentiles or judge growth
- PASS: one tummy-time timer at a time, but a bath can run alongside
- PASS: appointments may be in the future; a diaper can't be
- PASS: a note is stored
- PASS: a reminder is stored
- PASS: a due reminder shows on the open phone
- PASS: a reminder marked for locked phones goes through ntfy, saying only that a reminder is due
- PASS: the handoff view shows the last feed, sleep, running timers and the note
- PASS: acknowledging a handoff records the caregiver once
- PASS: the nursery never sends which device acknowledged
- PASS: offline, entries are kept on the phone and marked Not sent yet
- PASS: after a reload and reconnect they reach the nursery exactly once
- PASS: the same new entry sent again (same or new operation id) is stored once
- PASS: an edit made on stale data isn't saved over someone else's; it waits under History
- PASS: Apply mine saves it on top
- PASS: a deletion made while a phone was offline reaches it when it reconnects
- PASS: a phone whose clock runs 11 minutes fast still logs at the right time
- PASS: a viewer receives no care data and is refused when it asks or writes
- PASS: a parent can't change how long care data is kept
- PASS: malformed, oversized and unknown care messages change nothing
- PASS: prototype pollution through a care message has no effect
- PASS: the phone stays connected after bad care messages
- PASS: bursts of care writes are rate-limited
- PASS: the CSV has metric and imperial columns with the stored values
- PASS: CSV cells that would run as spreadsheet formulas are neutralised
- PASS: Reports › Spreadsheet saves a CSV of the report's dates on this phone
- PASS: after printing the app returns to normal
- PASS: the printable report is made from the recorded data and says it isn't medical
- PASS: no request leaves the phone while exporting (everything is local)
- PASS: crying still reaches the phone at once while a care form is open
- PASS: the live picture keeps playing while logging care
- PASS: sound levels keep arriving while logging care
- PASS: an owner can keep care data for 7 days; older entries go from the nursery and phones
- PASS: when the nursery can't save, the phone keeps the entry and says so
- PASS: once storage works again the entry is sent again and saved
- PASS: the nursery's backup holds every entry, without device ids
- PASS: a reloaded nursery keeps all care data
- PASS: a removed phone deletes its copy of the care history
- PASS: a babysitter whose access has ended can't add care data and is removed
- PASS: …and its copy is deleted
- PASS: 5,000 restored entries reach the phone
- PASS: with 5,000 entries every Care view renders in under half a second
- PASS: monitoring is unaffected by a large history
- PASS: Clear care history empties the nursery and the phones' copies
- PASS: 320 px wide: no Care view scrolls sideways
- PASS: 320 px wide: every Care control is at least 44 px
- PASS: the quick-log bar sits above the navigation, within thumb reach
- PASS: accessibility (Care, light): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (Care, dark): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (Care, night): no serious or critical WCAG 2.1 AA problems
- PASS: accessibility (Care entry form): no serious or critical WCAG 2.1 AA problems
- PASS: the pre-Phase 6 version (2026.12.06-8) is available for the compatibility tests
- PASS: the old version (2026.12.06-8) runs as the nursery
- PASS: with a nursery that hasn't updated, the phone says so and still logs feeds, diapers and sleep
- PASS: the old version (2026.12.06-8) runs as the phone
- PASS: a phone that hasn't updated can still log, and sees the log, with this nursery
- PASS: the old care log is moved into the new store (sleep and awake become one sleep)
- PASS: an open 'asleep' from the old log becomes a running sleep timer
- PASS: the old copy is removed only after the move is saved
- PASS: migration runs once (no duplicates after a reload)
- PASS: no script errors in the care tests

## Cross-browser results (`b5fd414`, version `2026.12.08-6`)

### WebKit nursery + WebKit phone (26/26)

- PASS: WebKit nursery + WebKit phone: nursery starts camera and microphone
- PASS: WebKit nursery + WebKit phone: device key is non-extractable
- PASS: WebKit nursery + WebKit phone: nursery asks before the phone can watch
- PASS: WebKit nursery + WebKit phone: phone connects and gets video
- PASS: WebKit nursery + WebKit phone: video frames keep arriving
- PASS: WebKit nursery screen: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit phone, home tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit phone, monitor tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit phone, soothe tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit phone, care tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit phone, set tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: WebKit nursery + WebKit phone: nursery sound arrives
- PASS: WebKit nursery + WebKit phone: sound level messages arrive
- PASS: WebKit nursery + WebKit phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: WebKit nursery + WebKit phone: phone shows Crying
- PASS: WebKit nursery + WebKit phone: phone starts white noise on the nursery
- PASS: WebKit nursery + WebKit phone: hold-to-talk plays in the nursery
- PASS: WebKit nursery + WebKit phone: talk-back stops on release
- PASS: WebKit nursery + WebKit phone: video keeps playing with Data saver on
- PASS: WebKit nursery + WebKit phone: Data saver asks WebKit for 250 kbit/s and 15 fps without scaling the resolution
- PASS: WebKit nursery + WebKit phone: Connection details shows the path and frames
- PASS: WebKit nursery + WebKit phone: no false Video frozen or lost-connection warning over 15 s
- PASS: WebKit nursery + WebKit phone: phone reopens and reconnects without pairing again
- PASS: WebKit nursery + WebKit phone: night screen opens and streaming continues
- PASS: WebKit nursery + WebKit phone: phone raises the lost-connection banner when the nursery closes
- PASS: WebKit nursery + WebKit phone: no script errors

### Chromium nursery + WebKit phone (20/20)

- PASS: Chromium nursery + WebKit phone: nursery starts camera and microphone
- PASS: Chromium nursery + WebKit phone: device key is non-extractable
- PASS: Chromium nursery + WebKit phone: nursery asks before the phone can watch
- PASS: Chromium nursery + WebKit phone: phone connects and gets video
- PASS: Chromium nursery + WebKit phone: video frames keep arriving
- PASS: Chromium nursery + WebKit phone: nursery sound arrives
- PASS: Chromium nursery + WebKit phone: sound level messages arrive
- PASS: Chromium nursery + WebKit phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: Chromium nursery + WebKit phone: phone shows Crying
- PASS: Chromium nursery + WebKit phone: phone starts white noise on the nursery
- PASS: Chromium nursery + WebKit phone: hold-to-talk plays in the nursery
- PASS: Chromium nursery + WebKit phone: talk-back stops on release
- PASS: Chromium nursery + WebKit phone: video keeps playing with Data saver on
- PASS: Chromium nursery + WebKit phone: Data saver keeps video near 250 kbit/s
- PASS: Chromium nursery + WebKit phone: Connection details shows the path and frames
- PASS: Chromium nursery + WebKit phone: no false Video frozen or lost-connection warning over 15 s
- PASS: Chromium nursery + WebKit phone: phone reopens and reconnects without pairing again
- PASS: Chromium nursery + WebKit phone: night screen opens and streaming continues
- PASS: Chromium nursery + WebKit phone: phone raises the lost-connection banner when the nursery closes
- PASS: Chromium nursery + WebKit phone: no script errors

### WebKit nursery + Chromium phone (20/20)

- PASS: WebKit nursery + Chromium phone: nursery starts camera and microphone
- PASS: WebKit nursery + Chromium phone: device key is non-extractable
- PASS: WebKit nursery + Chromium phone: nursery asks before the phone can watch
- PASS: WebKit nursery + Chromium phone: phone connects and gets video
- PASS: WebKit nursery + Chromium phone: video frames keep arriving
- PASS: WebKit nursery + Chromium phone: nursery sound arrives
- PASS: WebKit nursery + Chromium phone: sound level messages arrive
- PASS: WebKit nursery + Chromium phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: WebKit nursery + Chromium phone: phone shows Crying
- PASS: WebKit nursery + Chromium phone: phone starts white noise on the nursery
- PASS: WebKit nursery + Chromium phone: hold-to-talk plays in the nursery
- PASS: WebKit nursery + Chromium phone: talk-back stops on release
- PASS: WebKit nursery + Chromium phone: video keeps playing with Data saver on
- PASS: WebKit nursery + Chromium phone: Data saver asks WebKit for 250 kbit/s and 15 fps without scaling the resolution
- PASS: WebKit nursery + Chromium phone: Connection details shows the path and frames
- PASS: WebKit nursery + Chromium phone: no false Video frozen or lost-connection warning over 15 s
- PASS: WebKit nursery + Chromium phone: phone reopens and reconnects without pairing again
- PASS: WebKit nursery + Chromium phone: night screen opens and streaming continues
- PASS: WebKit nursery + Chromium phone: phone raises the lost-connection banner when the nursery closes
- PASS: WebKit nursery + Chromium phone: no script errors

### Firefox nursery + Firefox phone (26/26)

- PASS: Firefox nursery + Firefox phone: nursery starts camera and microphone
- PASS: Firefox nursery + Firefox phone: device key is non-extractable
- PASS: Firefox nursery + Firefox phone: nursery asks before the phone can watch
- PASS: Firefox nursery + Firefox phone: phone connects and gets video
- PASS: Firefox nursery + Firefox phone: video frames keep arriving
- PASS: Firefox nursery screen: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox phone, home tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox phone, monitor tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox phone, soothe tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox phone, care tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox phone, set tab: no serious or critical WCAG 2.1 AA problems (axe-core)
- PASS: Firefox nursery + Firefox phone: nursery sound arrives
- PASS: Firefox nursery + Firefox phone: sound level messages arrive
- PASS: Firefox nursery + Firefox phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: Firefox nursery + Firefox phone: phone shows Crying
- PASS: Firefox nursery + Firefox phone: phone starts white noise on the nursery
- PASS: Firefox nursery + Firefox phone: hold-to-talk plays in the nursery
- PASS: Firefox nursery + Firefox phone: talk-back stops on release
- PASS: Firefox nursery + Firefox phone: video keeps playing with Data saver on
- PASS: Firefox nursery + Firefox phone: Data saver keeps video near 250 kbit/s
- PASS: Firefox nursery + Firefox phone: Connection details shows the path and frames
- PASS: Firefox nursery + Firefox phone: no false Video frozen or lost-connection warning over 15 s
- PASS: Firefox nursery + Firefox phone: phone reopens and reconnects without pairing again
- PASS: Firefox nursery + Firefox phone: night screen opens and streaming continues
- PASS: Firefox nursery + Firefox phone: phone raises the lost-connection banner when the nursery closes
- PASS: Firefox nursery + Firefox phone: no script errors

### Chromium nursery + Firefox phone (20/20)

- PASS: Chromium nursery + Firefox phone: nursery starts camera and microphone
- PASS: Chromium nursery + Firefox phone: device key is non-extractable
- PASS: Chromium nursery + Firefox phone: nursery asks before the phone can watch
- PASS: Chromium nursery + Firefox phone: phone connects and gets video
- PASS: Chromium nursery + Firefox phone: video frames keep arriving
- PASS: Chromium nursery + Firefox phone: nursery sound arrives
- PASS: Chromium nursery + Firefox phone: sound level messages arrive
- PASS: Chromium nursery + Firefox phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: Chromium nursery + Firefox phone: phone shows Crying
- PASS: Chromium nursery + Firefox phone: phone starts white noise on the nursery
- PASS: Chromium nursery + Firefox phone: hold-to-talk plays in the nursery
- PASS: Chromium nursery + Firefox phone: talk-back stops on release
- PASS: Chromium nursery + Firefox phone: video keeps playing with Data saver on
- PASS: Chromium nursery + Firefox phone: Data saver keeps video near 250 kbit/s
- PASS: Chromium nursery + Firefox phone: Connection details shows the path and frames
- PASS: Chromium nursery + Firefox phone: no false Video frozen or lost-connection warning over 15 s
- PASS: Chromium nursery + Firefox phone: phone reopens and reconnects without pairing again
- PASS: Chromium nursery + Firefox phone: night screen opens and streaming continues
- PASS: Chromium nursery + Firefox phone: phone raises the lost-connection banner when the nursery closes
- PASS: Chromium nursery + Firefox phone: no script errors

### Firefox nursery + Chromium phone (20/20)

- PASS: Firefox nursery + Chromium phone: nursery starts camera and microphone
- PASS: Firefox nursery + Chromium phone: device key is non-extractable
- PASS: Firefox nursery + Chromium phone: nursery asks before the phone can watch
- PASS: Firefox nursery + Chromium phone: phone connects and gets video
- PASS: Firefox nursery + Chromium phone: video frames keep arriving
- PASS: Firefox nursery + Chromium phone: nursery sound arrives
- PASS: Firefox nursery + Chromium phone: sound level messages arrive
- PASS: Firefox nursery + Chromium phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: Firefox nursery + Chromium phone: phone shows Crying
- PASS: Firefox nursery + Chromium phone: phone starts white noise on the nursery
- PASS: Firefox nursery + Chromium phone: hold-to-talk plays in the nursery
- PASS: Firefox nursery + Chromium phone: talk-back stops on release
- PASS: Firefox nursery + Chromium phone: video keeps playing with Data saver on
- PASS: Firefox nursery + Chromium phone: Data saver keeps video near 250 kbit/s
- PASS: Firefox nursery + Chromium phone: Connection details shows the path and frames
- PASS: Firefox nursery + Chromium phone: no false Video frozen or lost-connection warning over 15 s
- PASS: Firefox nursery + Chromium phone: phone reopens and reconnects without pairing again
- PASS: Firefox nursery + Chromium phone: night screen opens and streaming continues
- PASS: Firefox nursery + Chromium phone: phone raises the lost-connection banner when the nursery closes
- PASS: Firefox nursery + Chromium phone: no script errors

### Firefox nursery + WebKit phone (20/20)

- PASS: Firefox nursery + WebKit phone: nursery starts camera and microphone
- PASS: Firefox nursery + WebKit phone: device key is non-extractable
- PASS: Firefox nursery + WebKit phone: nursery asks before the phone can watch
- PASS: Firefox nursery + WebKit phone: phone connects and gets video
- PASS: Firefox nursery + WebKit phone: video frames keep arriving
- PASS: Firefox nursery + WebKit phone: nursery sound arrives
- PASS: Firefox nursery + WebKit phone: sound level messages arrive
- PASS: Firefox nursery + WebKit phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: Firefox nursery + WebKit phone: phone shows Crying
- PASS: Firefox nursery + WebKit phone: phone starts white noise on the nursery
- PASS: Firefox nursery + WebKit phone: hold-to-talk plays in the nursery
- PASS: Firefox nursery + WebKit phone: talk-back stops on release
- PASS: Firefox nursery + WebKit phone: video keeps playing with Data saver on
- PASS: Firefox nursery + WebKit phone: Data saver keeps video near 250 kbit/s
- PASS: Firefox nursery + WebKit phone: Connection details shows the path and frames
- PASS: Firefox nursery + WebKit phone: no false Video frozen or lost-connection warning over 15 s
- PASS: Firefox nursery + WebKit phone: phone reopens and reconnects without pairing again
- PASS: Firefox nursery + WebKit phone: night screen opens and streaming continues
- PASS: Firefox nursery + WebKit phone: phone raises the lost-connection banner when the nursery closes
- PASS: Firefox nursery + WebKit phone: no script errors

### WebKit nursery + Firefox phone (20/20)

- PASS: WebKit nursery + Firefox phone: nursery starts camera and microphone
- PASS: WebKit nursery + Firefox phone: device key is non-extractable
- PASS: WebKit nursery + Firefox phone: nursery asks before the phone can watch
- PASS: WebKit nursery + Firefox phone: phone connects and gets video
- PASS: WebKit nursery + Firefox phone: video frames keep arriving
- PASS: WebKit nursery + Firefox phone: nursery sound arrives
- PASS: WebKit nursery + Firefox phone: sound level messages arrive
- PASS: WebKit nursery + Firefox phone: care diary: a diaper and a timed feed are saved on the nursery and copied to the phone
- PASS: WebKit nursery + Firefox phone: phone shows Crying
- PASS: WebKit nursery + Firefox phone: phone starts white noise on the nursery
- PASS: WebKit nursery + Firefox phone: hold-to-talk plays in the nursery
- PASS: WebKit nursery + Firefox phone: talk-back stops on release
- PASS: WebKit nursery + Firefox phone: video keeps playing with Data saver on
- PASS: WebKit nursery + Firefox phone: Data saver asks WebKit for 250 kbit/s and 15 fps without scaling the resolution
- PASS: WebKit nursery + Firefox phone: Connection details shows the path and frames
- PASS: WebKit nursery + Firefox phone: no false Video frozen or lost-connection warning over 15 s
- PASS: WebKit nursery + Firefox phone: phone reopens and reconnects without pairing again
- PASS: WebKit nursery + Firefox phone: night screen opens and streaming continues
- PASS: WebKit nursery + Firefox phone: phone raises the lost-connection banner when the nursery closes
- PASS: WebKit nursery + Firefox phone: no script errors
