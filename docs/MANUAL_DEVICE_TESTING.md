# Manual device testing

A step-by-step checklist for testing Lullo on your own devices. Automated tests run in a desktop browser with a fake camera and microphone; they can't show how a real iPad, iPhone, webcam, Wi-Fi network or locked screen behaves. Only these tests can.

**Status, 23 December 2026:**
- **Implemented and released:** production is `2026.12.16-5` (Phases 4 to 8, and the web app part of Phase 9 without its services), released 23 December 2026 by the owner's decision before any of these tests were run.
- **Verified on real devices:** nothing yet. Every step below is NOT VERIFIED until you test it on a real iPhone, iPad, Android phone or computer.
- Tests 1 to 14 all apply to the live version; test 15 needs Lullo's own services, which are not deployed; tests 16 to 19 are for the native apps (Phase 10, not released): test 11 covers the Phase 5 interface, test 12 the Phase 6 care diary, test 13 Phase 7 (13.13 is the connection fix) and test 14 Phase 8 (14.16 is the F35 fix).

Use a played crying sound, never a real baby, and keep normal supervision in place.

**Before you start**

- **Keep normal supervision in place.** Use a test setup, not the monitor you rely on for your baby. Lullo is not a medical device and does not monitor breathing, and the version under test is unverified.
- Use the **preview** (test) version if one is set up (see `docs/DEPLOYMENT_GUIDE.md`); it shows a **TEST VERSION** label and keeps its own pairings, so your real setup is untouched. If you test the live site instead, use a spare device or test after "Remove all phones".
- Keep the nursery device and its cable **at least 1 m (3 ft) from any crib**, out of reach.
- For crying tests, play a crying sound from another device (search "baby crying sound" on a laptop) near the nursery microphone. Don't use a real baby for testing.
- Fill in the **Actual result**, **Status** (PASS / FAIL / NOT VERIFIED), **Device and browser version** and **Date** for each step. Find versions in Settings › General › About (iOS), or the browser's About page. Lullo's own version is at the bottom of the phone's Settings tab and in Connection details.

Send the filled-in tables back (a photo or copy-paste is fine). Nothing is marked verified until you confirm the results.

---

## Test 1: iPad as the nursery

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 1.1 | Open Lullo in Safari on the iPad, tap **Nursery** | Asks for camera and microphone | | NOT VERIFIED | | |
| 1.2 | Tap **Allow** for both | Preview shows the camera; no camera/microphone pickers on iPad | | NOT VERIFIED | | |
| 1.3 | Look at the invite area | A QR code, a 12-character room code and a 10-character invite code (`XXXX-XXXX-XX`) | | NOT VERIFIED | | |
| 1.4 | Pair a phone (Test 2.1–2.2), then tap **Accept** on the iPad | The phone's name and a device number appear; after Accept the phone shows video | | NOT VERIFIED | | |
| 1.5 | Tap **Start monitoring** | Screen goes black (night screen); "Lullo is watching" | | NOT VERIFIED | | |
| 1.6 | Watch on the phone for 10 minutes | Video and sound continue; phone shows Connected | | NOT VERIFIED | | |
| 1.7 | Tap the night screen, then **Turn off nursery** | The phone shows the connection was lost and chimes | | NOT VERIFIED | | |
| 1.8 | Repeat 1.1–1.6 from the Home Screen app (Share › Add to Home Screen) | Same results; it pairs separately from Safari | | NOT VERIFIED | | |
| 1.9 | Leave the Home Screen app monitoring for 1 hour, plugged in, Auto-Lock set to Never | Screen stays on (black night screen); phone stays Connected | | NOT VERIFIED | | |
| 1.10 | On the phone, Settings › **Data saver** on; watch for 1 minute, then Settings › Connection details | Video keeps moving (no Video frozen warning); data received about 250–300 kbit/s or less. If the video freezes for a few seconds and then recovers, note it (the nursery has fallen back to keeping the full resolution) | | NOT VERIFIED | | |

## Test 2: iPhone as the parent phone

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 2.1 | Scan the nursery's QR code with the iPhone camera, open the link | Lullo opens and says it is waiting for approval; the address bar no longer shows the invite | | NOT VERIFIED | | |
| 2.2 | Before tapping Accept on the nursery, look at the phone | No video, no sound, "Waiting for approval" | | NOT VERIFIED | | |
| 2.3 | Tap **Accept** on the nursery | Live video within a few seconds; status Connected | | NOT VERIFIED | | |
| 2.4 | Tap **Listen** (tap the "Tap for sound" prompt if shown) | You hear the nursery | | NOT VERIFIED | | |
| 2.5 | Hold **Talk** and speak, then let go | Your voice plays in the nursery only while held; stops on release | | NOT VERIFIED | | |
| 2.6 | Soothe tab › **White noise**, then **Stop** | Plays in the nursery, then stops | | NOT VERIFIED | | |
| 2.7 | Change the night light colour and brightness | Nursery screen glow changes | | NOT VERIFIED | | |
| 2.8 | Tonight tab › log a **Feed** and a **Diaper** | Both appear in the history and on the timeline | | NOT VERIFIED | | |
| 2.9 | Play a crying sound near the nursery for 5 s | Phone chimes and shows Crying | | NOT VERIFIED | | |
| 2.10 | Settings › **Connection details** | Shows Direct or Relayed, video size and frames per second, round trip in ms, both versions; no IP addresses | | NOT VERIFIED | | |
| 2.11 | Close Safari completely and reopen Lullo | Shows **Watch the nursery** (a tap is needed so iPhone allows sound); one tap reconnects without a new invite and video returns | | NOT VERIFIED | | |
| 2.12 | Repeat 2.1–2.11 from the Home Screen app | Must pair again (separate storage); then same results | | NOT VERIFIED | | |
| 2.13 | Turn the iPhone sideways while watching | Video, the Talk toolbar and the tabs are all reachable; nothing is cut off | | NOT VERIFIED | | |
| 2.14 | Turn on VoiceOver (Settings › Accessibility) and swipe through the phone screen | Buttons are read with sensible names; a warning such as "Lost connection" is announced | | NOT VERIFIED | | |
| 2.15 | With VoiceOver on, leave the phone on the Soothe tab and make a crying sound near the nursery for 5 s, then let it go quiet | VoiceOver says "Nursery: Crying" without you touching anything, then "Nursery: Quiet" | | NOT VERIFIED | | |
| 2.16 | Settings › Accessibility › Display & Text Size › Larger Text (bigger), then open Lullo | Text is larger or unchanged; nothing is cut off or overlapping (Lullo uses fixed text sizes, so it may not grow) | | NOT VERIFIED | | |

## Test 3: Several caregivers

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 3.1 | Pair a second phone with role **Parent**, a third with **Viewer** | All three show video | | NOT VERIFIED | | |
| 3.2 | On the Viewer phone, look for Talk, Soothe and history | Not shown; only watch and listen | | NOT VERIFIED | | |
| 3.3 | On the Owner phone, Settings › Phones and access | Lists the other phones; can invite and remove | | NOT VERIFIED | | |
| 3.4 | Remove the Viewer from the Owner phone (or the nursery) | The Viewer is cut off at once and told it was removed; others keep watching | | NOT VERIFIED | | |
| 3.5 | On the removed phone, reload Lullo | It can't reconnect without a new invite | | NOT VERIFIED | | |
| 3.6 | Invite a **Babysitter** | Shows an end time 12 hours later | | NOT VERIFIED | | |

## Test 4: Network interruption

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 4.1 | Turn off Wi-Fi on the nursery device for 30 s | Within about 10 s the phone shows Reconnecting, "Not connected", and chimes every 15 s | | NOT VERIFIED | | |
| 4.2 | Turn Wi-Fi back on | Phone reconnects without a new invite; video returns within about a minute | | NOT VERIFIED | | |
| 4.3 | While watching, walk out of Wi-Fi range on the phone (switches to mobile data) | Brief Reconnecting, then video returns on mobile data | | NOT VERIFIED | | |
| 4.4 | Restart your router | Both sides recover within a few minutes without a new invite | | NOT VERIFIED | | |

## Test 5: Locked-phone alerts

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 5.1 | Install the **ntfy** app; in Lullo Settings turn on **Locked-phone alerts** and subscribe to the topic in ntfy (see `docs/NOTIFICATIONS.md`) | Topic shown; status says alerts are set up | | NOT VERIFIED | | |
| 5.2 | Tap **Send a test** | A test notification arrives in ntfy; Lullo says it was handed to ntfy (delivery not confirmed by Lullo). The automated `ntfy` test proves the nursery's alert reaches ntfy.sh; only this step proves it reaches your phone | | NOT VERIFIED | | |
| 5.3 | Lock the iPhone; play a crying sound near the nursery for 5 s | A "Crying in the nursery" notification arrives on the locked phone | | NOT VERIFIED | | |
| 5.4 | Note how long it took | (write the delay in seconds) | | NOT VERIFIED | | |
| 5.5 | Unlock the phone and open Lullo | Video recovers (it may show Reconnecting first) | | NOT VERIFIED | | |

| 5.6 | Turn off the nursery's Wi-Fi, play a crying sound for 5 s, turn Wi-Fi back on after 1 minute, then look at the status under Locked-phone alerts | It says the last alert didn’t reach ntfy, even after a retry, and to keep the phone unlocked | | NOT VERIFIED | | |

While the iPhone is locked, Lullo's own sound and chimes stop (iOS pauses web pages). Only the ntfy notification can reach you.

## Test 6: Camera and microphone failures

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 6.1 | On the nursery iPad, switch to another app for 30 s | Phone shows **Monitoring interrupted** and chimes | | NOT VERIFIED | | |
| 6.2 | On a computer nursery, block the camera in the browser's site settings while monitoring | Phone shows **Camera unavailable** | | NOT VERIFIED | | |
| 6.3 | Block the microphone the same way | Phone shows **Sound unavailable** (never "Quiet") | | NOT VERIFIED | | |
| 6.4 | Allow them again and reload the nursery page | Monitoring recovers; phone shows Connected | | NOT VERIFIED | | |

## Test 7: Windows computer as the nursery

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 7.1 | Open Lullo in **Chrome**, Nursery | Camera and microphone pickers are shown | | NOT VERIFIED | | |
| 7.2 | Pick a different webcam and microphone | Preview switches; the phone's video follows | | NOT VERIFIED | | |
| 7.3 | On the phone, tap the Camera button (if more than one camera) | Nursery switches camera | | NOT VERIFIED | | |
| 7.4 | Unplug the USB webcam while monitoring | Phone shows Camera unavailable or Video frozen within about 10 s and chimes | | NOT VERIFIED | | |
| 7.5 | Start with no webcam plugged in | Sound-only mode; phone says there is no camera | | NOT VERIFIED | | |
| 7.6 | Repeat 7.1–7.4 in **Edge** | Same results | | NOT VERIFIED | | |

## Test 8: Upgrading from the old version

Use a spare device or the preview, never the monitor you rely on.

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 8.1 | On a phone that was paired with version `2026.12.04-1` or earlier, open Lullo after the update | It says it needs a new invite; it does not connect with the old code | | NOT VERIFIED | | |
| 8.2 | Open an old `?room=` link | It does not pair | | NOT VERIFIED | | |
| 8.3 | Check Settings | Your name and alert sound settings are kept | | NOT VERIFIED | | |
| 8.4 | Pair again with a new invite | Works normally | | NOT VERIFIED | | |
| 8.5 | Leave one device on the previous version (`2026.12.04-3`) and update the other | The older one is told to update (it does not get a broken or silent stream); after reloading it pairs | | NOT VERIFIED | | |

## Test 9: Overnight run (synthetic)

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 9.1 | Run the nursery (plugged in) and a phone overnight in an empty room, with a sound playing on a loop or a radio for noise | In the morning both are still Connected; the Tonight tab shows the night | | NOT VERIFIED | | |
| 9.2 | Check the nursery device's temperature by hand | Warm is fine; too hot to hold is a FAIL | | NOT VERIFIED | | |
| 9.3 | Note the phone's battery drop overnight (if unplugged) | (write the %) | | NOT VERIFIED | | |
| 9.4 | During the night, turn the nursery Wi-Fi off and on once | The phone alarmed and then recovered | | NOT VERIFIED | | |
| 9.5 | Play a crying sound in the morning | Alert still works after many hours | | NOT VERIFIED | | |

## Test 10: Volume

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 10.1 | Nursery volume at 100% in Lullo, white noise, standing 1 m away | Not uncomfortably loud at the device volume you normally use | | NOT VERIFIED | | |

## Test 11: Phase 5 interface (`2026.12.06-8`)

Phase 5 has been on the live site since 7 December 2026 (`2026.12.06-8`, now part of `2026.12.11-2`), so test there or on a preview copy (see "Before you start").

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 11.1 | iPad: Set up nursery, follow the 4 steps | Camera prompt appears once on step 1; picture on step 2; QR code on step 4; dashboard after Finish | | NOT VERIFIED | | |
| 11.2 | iPad: turn between portrait and landscape on the dashboard and night screen | Nothing cut off; night screen stays black | | NOT VERIFIED | | |
| 11.3 | iPhone: pair, then open Home, Monitor, Soothe, Care, Settings | Video and sound never stop; a small live picture with Talk stays on Soothe, Care and Settings | | NOT VERIFIED | | |
| 11.4 | iPhone: hold Talk from Care | Your voice plays on the iPad; cry detection pauses | | NOT VERIFIED | | |
| 11.5 | iPhone: Monitor › Nightstand for 30 minutes, screen on, each layout | Clock and state readable; dims after 30 s; battery use noted | | NOT VERIFIED | | |
| 11.6 | Nightstand on: make a crying sound near the iPad; then turn off the iPad's Wi-Fi | "Crying in the nursery", then "Not connected", shown above the dimming, screen brightens, chime | | NOT VERIFIED | | |
| 11.7 | Settings › Appearance: Light, Dark, Night in a dark room | Night is the dimmest and still readable; warnings stay clear | | NOT VERIFIED | | |
| 11.8 | iOS Settings › Display › Text Size at its largest, plus Lullo's Larger text | Nothing overlaps or is cut off; buttons still work | | NOT VERIFIED | | |
| 11.9 | VoiceOver on iPhone: move through Home and Care; let the nursery go to Crying | Every button has a sensible name; "Nursery: Crying" is announced | | NOT VERIFIED | | |
| 11.10 | Care › Log earlier, then Edit and Delete the entry | Appears at the chosen time on every phone; Delete asks first | | NOT VERIFIED | | |
| 11.11 | Android Chrome: repeat 11.3, 11.5 and 11.6 | Same results; Full screen works | | NOT VERIFIED | | |
| 11.12 | Computer browser 1440 px wide | Sidebar on the left, picture in the middle, section on the right | | NOT VERIFIED | | |
| 11.13 | iPhone SE or another small phone, with the iPad (two cameras) as the nursery: Home | Toolbar shows two rows (4 + 3 buttons, including Switch camera); nothing scrolls sideways; Talk is on screen | | NOT VERIFIED | | |

## Test 12: Phase 6 care diary (`2026.12.08-6`)

Phase 6 has been on the live site since 8 December 2026 (`2026.12.08-6`, now part of `2026.12.11-2`), so test there or on a preview copy (see "Before you start"). Use made-up entries, then Clear care history afterwards if you want a clean diary.

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 12.1 | iPhone: Care › Left, wait 2 min, Right, lock the phone for 5 min, unlock | Timer still running with the right total; the right side counted while locked | | NOT VERIFIED | | |
| 12.2 | iPhone and a second phone: start a feed on one | The other shows the same running timer within a few seconds | | NOT VERIFIED | | |
| 12.3 | iPhone: turn on Airplane mode, log a diaper and a bottle, turn it off | Entries say "Not sent yet", then appear on the other phone once, without duplicates | | NOT VERIFIED | | |
| 12.4 | iPhone: Reports › Spreadsheet, then Print or save | The share sheet offers Files/Numbers; the report prints or saves as PDF and shows the entries | | NOT VERIFIED | | |
| 12.5 | iPad (nursery): Back up, then Restore the same file | Backup saves a file in Files; Restore says entries are already there | | NOT VERIFIED | | |
| 12.6 | iPhone: Settings › Care › oz and lb; add a bottle and a growth entry | Shown in oz and lb; the other phone (ml/kg) shows the same amounts converted | | NOT VERIFIED | | |
| 12.7 | iPhone in Night theme in a dark room: the Care quick-log bar and a running timer | Readable, dim, no bright blocks; buttons easy to reach with one thumb | | NOT VERIFIED | | |
| 12.8 | VoiceOver: Care › Today, a chart, the entry form | Buttons and fields have sensible names; the chart reads its summary | | NOT VERIFIED | | |
| 12.9 | Remove a test phone on the nursery while it has the diary open | Its Care section empties; the diary is gone from it | | NOT VERIFIED | | |
| 12.10 | While logging care on the phone, make a crying sound near the iPad | Crying alarm still sounds at once; video keeps playing | | NOT VERIFIED | | |
| 12.11 | A reminder 2 minutes ahead, marked for locked phones, with ntfy on | The ntfy app shows "Care reminder from Lullo" with no details; an open phone shows the reminder | | NOT VERIFIED | | |

## Test 13: Phase 7 Lullo Intelligence (`2026.12.11-2`, live)

Phase 7 has been on the live site since 11 December 2026, so test there or on a preview copy (see "Before you start"). Sound analysis stays off unless an owner turns it on (13.2). Use a played crying sound from another device, never a real baby. Lullo is not a medical device and does not monitor breathing; keep normal supervision in place.

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 13.1 | iPad (nursery) and iPhone: with sound analysis **off** (the default), play a crying sound near the iPad | Crying alarm on the iPhone exactly as before; Home shows the context card (last feed, diaper, awake time) and "not the reason for crying" | | NOT VERIFIED | | |
| 13.2 | Owner iPhone: Settings › Intelligence › Sound analysis › Turn on, then Learn the room in a quiet room | The iPad's dashboard and the iPhone's Monitor say it is on; learning finishes after about 30 s with a note | | NOT VERIFIED | | |
| 13.3 | With analysis on: play a crying sound, then speech or a TV show, then music near the iPad | Crying alarm still sounds for the crying sound. Note which label Monitor shows for each sound (cry-like, talking or TV, music, noise) and whether any alarm sounded for speech, TV or music | | NOT VERIFIED | | |
| 13.4 | When the crying ends, answer "What happened?" on the iPhone with "Talking or TV" (under "Not crying") | The answer is saved; play the crying sound again: the alarm still sounds | | NOT VERIFIED | | |
| 13.5 | Leave the iPad monitoring for an hour with analysis on, plugged in | No warnings about analysis being paused; the iPad doesn't get noticeably warm or slow; Monitor never says the analysis was paused (if it does, note it: that is the slow-device guard) | | NOT VERIFIED | | |
| 13.6 | iPhone: log about a week of made-up sleep entries (or use a test diary), then Care › Insights | Nap window shows as a range with "estimate", how many records it used, and "Learning your routine" before there are enough | | NOT VERIFIED | | |
| 13.7 | Care › Insights › Weekly report › Spreadsheet, then Print | The share sheet offers Files/Numbers; the printout shows the week's counts with no judgements | | NOT VERIFIED | | |
| 13.8 | Care › Routines: add a routine 2 minutes ahead with "locked-phone alert" on and ntfy set up; lock the iPhone | The ntfy app shows "Routine reminder from Lullo" with no details; on an open phone the routine appears with Snooze and Dismiss | | NOT VERIFIED | | |
| 13.9 | Settings › Intelligence: turn off Insights on one phone | Insights disappear on that phone only; the other phone still shows them | | NOT VERIFIED | | |
| 13.10 | Owner iPhone: Clear intelligence history | Detected crying and soothing history are gone on every phone; feeds, diapers and sleep entries stay | | NOT VERIFIED | | |
| 13.11 | iPhone in Night theme in a dark room: Home with the context card, Care › Insights, Nightstand | Readable and dim; crying and connection warnings stay on top | | NOT VERIFIED | | |
| 13.12 | VoiceOver: Care › Insights and the "What happened?" dialog | Labels such as Recorded, Detected and Estimated are read; buttons have sensible names | | NOT VERIFIED | | |
| 13.13 | Connection (F32, `2026.12.11-2`): with the iPad monitoring, close and reopen Lullo on the iPhone 10 times, and once switch the iPhone between Wi-Fi and mobile data | Each time the iPhone shows live video within a few seconds; it never sits on "Authenticating" for 10 s or more. Note any slow attempt and how long it took | | NOT VERIFIED | | |

## Test 14: Phase 8 Advanced monitoring (`2026.12.16-4`, live)

On the live site since 16 December 2026. Needs two nursery devices (for example the iPad and a computer with a webcam) for 14.1–14.6.

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 14.1 | iPhone paired with the iPad: scan the invite QR code of a second nursery (computer) | "Add this nursery as another camera?"; after Add and Accept, Monitor › Cameras lists two cameras | | NOT VERIFIED | | |
| 14.2 | Monitor › Cameras › Watch all cameras; tap the page once when asked | Both pictures live; Grid, Split and Focus work held upright and sideways; Full screen fills the screen | | NOT VERIFIED | | |
| 14.3 | In All cameras, play a crying sound near the second nursery | Alarm sounds on the iPhone; only that camera's tile turns red and says Crying; VoiceOver reads the camera's name | | NOT VERIFIED | | |
| 14.4 | Close Lullo on the iPad | Its tile shows Not connected with the warning and the alarm repeats; the other camera stays live | | NOT VERIFIED | | |
| 14.5 | Night view for 30 minutes, iPhone plugged in | Dark and readable; the iPhone stays awake, doesn't get hot; warnings still show | | NOT VERIFIED | | |
| 14.6 | Leave All cameras open with 2 cameras for an hour | No freezes, no reloads; note battery use and warmth | | NOT VERIFIED | | |
| 14.7 | Pinch, drag and double-tap the picture; open Picture and try Low-light boost in a dark room | Smooth zoom to 4×, Reset returns; boost brightens (on iPhone the Shadows control is hidden) | | NOT VERIFIED | | |
| 14.8 | Tap Float, then go to the Home Screen | The picture keeps playing in a floating window | | NOT VERIFIED | | |
| 14.9 | Settings › Monitoring › Streaming quality › Audio only for 5 minutes, play a crying sound | Sound continues, no video, no "Video frozen" warning; crying alarm sounds | | NOT VERIFIED | | |
| 14.10 | Streaming quality › Automatic on mobile data, walk to a weak-signal spot | The picture gets softer instead of freezing; Monitor › Connection details shows the reason | | NOT VERIFIED | | |
| 14.11 | Cover the iPad's camera with a hand for 15 s, then a cloth in a dark room for 40 s | "Camera may be covered" warning on the iPhone, no alarm; it clears soon after uncovering. Note any false warning in the normal dark nursery at night | | NOT VERIFIED | | |
| 14.12 | Owner iPhone: Settings › Family › Babies, add a second baby; give a second phone access to one baby only | Care shows a baby switcher on the owner phone; the second phone sees only its baby's entries | | NOT VERIFIED | | |
| 14.13 | Look through Home, Care, Settings and Nightstand on the iPhone in the new Midnight blue look, light and night themes | Easy to read, buttons easy to tap with a thumb; dialogs open as sheets from the bottom and the keyboard doesn't cover their buttons | | NOT VERIFIED | | |
| 14.14 | If you have an Android phone with Firefox: pair it with the iPad nursery and leave Monitor open for 30 minutes; change Streaming quality twice | The picture keeps moving the whole time. (In automated tests, Playwright's Linux WebKit stops sending video to Firefox at random; this checks whether a real iPad does.) If it freezes, the phone must say "Video frozen", not Quiet | | NOT VERIFIED | | |
| 14.15 | Several nurseries: on the second camera, tap Talk and Listen; open Monitor › Connection details on each camera | Talk and sound go to the right nursery; each camera shows its own measurements | | NOT VERIFIED | | |
| 14.16 | F35 (`2026.12.16-4`): make a steady noise near the iPad until it shows Fussing or Crying, then close Lullo on the iPhone and open it again; repeat 5 times, once on mobile data | Each time, as soon as the picture is back, the iPhone shows the same state as the iPad (not Quiet) | | NOT VERIFIED | | |

## Test 15: Phase 9 private infrastructure (`2026.12.16-5`, not released)

Only once a staging copy with Lullo's own services is running (`docs/INFRASTRUCTURE_DEPLOYMENT.md`). The live site is not affected by these tests. Use a test nursery, not the nursery in use at night.

| # | Do this | Expected result | Actual result | Status | Device / browser | Date |
|---|---|---|---|---|---|---|
| 15.1 | Staging: set up the iPad as the nursery and pair the iPhone | Pairs as before; Monitor › Connection details shows Lullo's signalling server, not 0.peerjs.com | | NOT VERIFIED | | |
| 15.2 | iPhone on mobile data, iPad on Wi-Fi | Picture and sound live; Connection details shows direct or relay (both are fine) | | NOT VERIFIED | | |
| 15.3 | iPhone on a restrictive network (office or hotel Wi-Fi, or a VPN that blocks UDP) | Connects through the relay; Connection details says relay | | NOT VERIFIED | | |
| 15.4 | iPhone: Add to Home Screen from staging, open it, pair, Settings › Locked-phone alerts › Lullo notifications on, Send a test, lock the iPhone | The test notification appears on the lock screen; the status says "shown on this phone" only after it appeared | | NOT VERIFIED | | |
| 15.5 | With the iPhone locked, make the iPad hear crying for 10 s | A "Crying in the nursery" notification arrives. Note the delay. (Not guaranteed: iOS decides delivery) | | NOT VERIFIED | | |
| 15.6 | With the iPhone locked, close Lullo on the iPad (or turn off its Wi-Fi) | Within about 3–4 minutes a "Lullo stopped hearing from the nursery" notification arrives, once | | NOT VERIFIED | | |
| 15.7 | Turn Lullo notifications off on the iPhone, make the iPad hear crying | No notification | | NOT VERIFIED | | |
| 15.8 | Restart the staging services while both devices are open | Both reconnect by themselves within about a minute; the live picture comes back | | NOT VERIFIED | | |
| 15.9 | Move: Back up on the old address, set up and Restore on staging, invite the iPhone again | Every care entry and baby is back; nothing was sent anywhere but the file you chose | | NOT VERIFIED | | |
| 15.10 | Old address with a `moved` notice configured | "Lullo has a new address" shows once, never redirects, and doesn't interrupt monitoring | | NOT VERIFIED | | |

# Native apps (Phase 10, not released)

The apps are not in any store. Install test builds as described in `docs/STORE_SUBMISSION.md` (Android: a debug APK; iPhone and iPad: Xcode on a Mac, or TestFlight with a developer account). The test build is called **Lullo TEST** and keeps its own data, so it doesn't touch the web app or its pairings. Automated tests ran on emulators, simulators and a desktop only; **none of these steps has been done on a real device.**

Keep the monitor you rely on running during every test. Use a played crying sound, never a real baby. Nursery device and cable at least 1 m (3 ft) from any crib.

## Test 16: Native app, first use and everyday features

Do it once with the iPhone app and once with the Android app. The nursery can be the web app on the iPad or another native app.

| # | Do this | Expected result | Actual result | Status | Device / system | Date |
|---|---|---|---|---|---|---|
| 16.1 | Open the app, tap **Join a nursery**, scan the invite on the nursery | It asks before joining. Camera permission is asked only now. The number on the phone matches the one on the nursery; after Accept the picture is live | | NOT VERIFIED | | |
| 16.2 | Scan the invite with the phone's own camera app instead | Opens Lullo (or the web page, which works too) and asks before joining | | NOT VERIFIED | | |
| 16.3 | Hold **Talk** and speak | Microphone permission is asked the first time. Your voice plays in the nursery only while held; note echo or low volume | | NOT VERIFIED | | |
| 16.4 | Listen for 2 minutes with the phone's silent switch or Do Not Disturb on | The nursery's sound still plays. Note it if it doesn't | | NOT VERIFIED | | |
| 16.5 | Soothe › **White noise**, change the volume, stop; change the night light | The nursery follows | | NOT VERIFIED | | |
| 16.6 | Care: log a bottle and a diaper, start and stop a sleep timer | They appear on the nursery's web phone too, with the same times | | NOT VERIFIED | | |
| 16.7 | Log an entry in flight mode, then turn it off | It says the change is waiting, then sends it once | | NOT VERIFIED | | |
| 16.8 | Float the picture (picture-in-picture), use another app for 5 minutes | The small picture keeps moving; sound carries on | | NOT VERIFIED | | |
| 16.9 | Turn the phone sideways; on a tablet, use split screen | Everything is reachable; nothing is cut off | | NOT VERIFIED | | |
| 16.10 | Set the system text size to the largest, look through every tab | Text grows and nothing important is cut off or overlaps | | NOT VERIFIED | | |
| 16.11 | Turn on VoiceOver or TalkBack and go through Home, Care and Settings | Every control has a sensible name; crying and a lost connection are read out | | NOT VERIFIED | | |
| 16.12 | Add the Lullo widget to the home screen; on iPhone also to the lock screen | Shows the last state with its time; it never says it is live | | NOT VERIFIED | | |
| 16.13 | iPhone: start watching, lock it, look at the lock screen and Dynamic Island | The state is shown with a time. Swipe Lullo away: within about 90 seconds it says there is no recent news (the Dynamic Island says "Check"), never still "Quiet" | | NOT VERIFIED | | |
| 16.14 | Settings › Help › Diagnostic summary | No names, codes or care entries in it | | NOT VERIFIED | | |
| 16.15 | iPad: Care › **Bottle**, type an amount on the keyboard on the screen, tap **Mixed**, then **Save**. Repeat with a hardware keyboard if you have one | Save works at the first tap. Note whether Mixed needed a second tap | | NOT VERIFIED | | |
| 16.16 | iPhone and iPad: close and open the app 10 times, once during a phone call and once while another app plays music | It opens every time. If it can't play sound it says so, and sound returns afterwards | | NOT VERIFIED | | |
| 16.17 | iPad and iPhone, while watching: Care, then tap **Insights**, **Feeding**, **Sleep** and **Today** in turn, 10 rounds; once more after adding a bottle and turning the device | Every tap opens its page. Write down any tap that only makes the button flash | | NOT VERIFIED | | |

## Test 17: Native app at night, locked

The most important test. Phone on its charger, volume up. Do it with the iPhone app and the Android app.

| # | Do this | Expected result | Actual result | Status | Device / system | Date |
|---|---|---|---|---|---|---|
| 17.1 | Start watching, lock the phone, wait 10 minutes, play crying near the nursery for 10 s | The phone sounds its alarm and shows a notification. Write down the delay | | NOT VERIFIED | | |
| 17.2 | Leave it locked for a whole night (8 hours); play crying at the start, the middle and the end | All three alarms arrive. Write down the battery used without a charger if you try that too | | NOT VERIFIED | | |
| 17.3 | With the phone locked, turn off the nursery's Wi-Fi | Within about 15 s the lost-connection alarm sounds and repeats; it stops when the nursery is back, without a new invite | | NOT VERIFIED | | |
| 17.4 | With the phone locked, move from Wi-Fi to mobile data (walk away) | It reconnects by itself; note how long the alarm sounded | | NOT VERIFIED | | |
| 17.5 | Take a phone call for 2 minutes while watching | Note what happens. Lullo should carry on after the call; if it stopped, it should say so | | NOT VERIFIED | | |
| 17.6 | Play music in another app while watching | Note which sound wins, and whether crying still alarms | | NOT VERIFIED | | |
| 17.7 | Swipe Lullo away from the recent apps | Android: monitoring carries on (notification stays). iPhone: iOS ends the app, **"Lullo stopped" appears within about a minute**, and no crying alarm can sound unless push alerts are set up. Write down the delay. Then open Lullo, use **Stop watching**, swipe it away: no notice may appear | | NOT VERIFIED | | |
| 17.8 | Android: turn on Battery Saver, lock the phone for 1 hour, play crying | The alarm sounds. If it doesn't, note the phone's maker and model | | NOT VERIFIED | | |
| 17.9 | Silent switch or Do Not Disturb on, locked, play crying | Note exactly what sounded. Lullo doesn't have Apple's Critical Alerts permission, so a Focus may silence the notification | | NOT VERIFIED | | |
| 17.10 | Turn Bluetooth headphones on and off while watching | Sound moves over and back; the alarm is heard somewhere you'd notice | | NOT VERIFIED | | |

## Test 18: Native app as the nursery

iPad app and an Android device as the nursery. Watch it with a web phone and a native phone at the same time.

| # | Do this | Expected result | Actual result | Status | Device / system | Date |
|---|---|---|---|---|---|---|
| 18.1 | Go through the 4 set-up steps, place the device, start the night screen | Black screen; a tap shows controls for 20 s | | NOT VERIFIED | | |
| 18.2 | Play crying at normal loudness from the crib's place (1 to 2 m) | Crying after about 3 s on every phone. Native microphones differ from the web app's: note false or missed alarms and try the sensitivity | | NOT VERIFIED | | |
| 18.3 | Play talking, TV and white noise for 10 minutes each | Note any false crying alarms | | NOT VERIFIED | | |
| 18.4 | Play Shush at 40%, then play crying | Crying is still heard over the sound | | NOT VERIFIED | | |
| 18.5 | Hold Talk on a phone | The voice is clear in the room; no false alarm right after | | NOT VERIFIED | | |
| 18.6 | Lock the iPad, or switch to another app | Phones warn that the nursery isn't on screen; the picture stops. The iPad must stay in Lullo | | NOT VERIFIED | | |
| 18.7 | Android: lock the nursery device | Picture and sound carry on | | NOT VERIFIED | | |
| 18.8 | Leave it for 8 hours on a charger | Still live; not hot; note the temperature and battery level | | NOT VERIFIED | | |
| 18.9 | Save a backup, delete a care entry, restore the backup | The entry is back; nothing is doubled | | NOT VERIFIED | | |
| 18.10 | Restore a backup made by the web nursery | All entries and babies appear | | NOT VERIFIED | | |

## Test 19: Apple Watch, and alerts through Apple and Google

The watch needs a paired iPhone. The push steps need Lullo's own service deployed and the owner's Apple and Firebase keys (`docs/INFRASTRUCTURE_DEPLOYMENT.md`).

| # | Do this | Expected result | Actual result | Status | Device / system | Date |
|---|---|---|---|---|---|---|
| 19.1 | Install the watch app, start watching on the iPhone | The watch shows the same state and its time | | NOT VERIFIED | | |
| 19.2 | Tap **Play shush** on the watch, then **Stop sound** | The nursery follows | | NOT VERIFIED | | |
| 19.3 | Walk away from the iPhone | The watch says the iPhone isn't in reach; after 2 minutes it says there is no recent news | | NOT VERIFIED | | |
| 19.4 | With the iPhone locked and the watch on your wrist, play crying | The iPhone's notification is mirrored to the watch. Note the delay | | NOT VERIFIED | | |
| 19.5 | Push: close Lullo completely, play crying near the nursery | A notification arrives; Settings then says it was received by this phone. Note the delay. Not guaranteed | | NOT VERIFIED | | |
| 19.6 | Push: close Lullo, turn off the nursery | Within about 3 to 4 minutes one “can’t reach the nursery” notification arrives | | NOT VERIFIED | | |
| 19.7 | Push: remove this phone on the nursery, play crying | No notification | | NOT VERIFIED | | |
| 19.8 | ntfy: subscribe to the topic in the ntfy app, close Lullo, play crying near a **native** nursery | The ntfy app shows the alert. (Web nurseries can't do this at the moment, F36) | | NOT VERIFIED | | |
