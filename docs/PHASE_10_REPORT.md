# Phase 10 report: native applications

24 December 2026. Apps 10.0.0, web app `2026.12.23-1`, branch `claude/hopeful-fermat-mfir96`.

- **Released:** no. This is a pull request. Nothing was signed, sent to a store or bought, and no developer account was used.
- **Verified on devices:** no. The Android app ran in emulators, the iPhone and iPad app in Apple's simulators, and the shared core on a desktop (`docs/PHASE_10_TEST_RESULTS.md`). The Watch app builds but no test has run it. No real phone, tablet or watch was involved. Device tests 16 to 19 are NOT VERIFIED (`docs/MANUAL_DEVICE_TESTING.md`).
- **Production** keeps serving the web app `2026.12.16-5`. Merging this publishes the small web fix F41 and nothing else: the apps live in `native/` and are not served.

Lullo is not a medical device. It does not monitor breathing, prevent SIDS or replace adult supervision, and no alert is guaranteed. The apps say so.

## Executive summary

There are now real apps for iPhone, iPad, Apple Watch and Android, with no web view inside. Each can be the parent's phone or the nursery (the watch only shows the state and controls Shush). They speak the web app's protocol unchanged, so web and native devices can be mixed.

- **One shared rule book.** Pairing, permissions, care sync, cry detection and wording are one Kotlin library used by both apps. It is checked against the web app's own answers to over 3,300 cases, and against the real web app over real WebRTC, including the attack tests.
- **The phone can be locked.** Android keeps watching in a foreground service. On iPhone Lullo keeps playing the nursery's sound, which lets it stay connected and alarm. This is the main thing the web app can't do. It still needs proof on real phones.
- **Alerts with the app closed** go through Apple or Google once Lullo's own service is deployed (Phase 9), with "sent" and "received by this phone" shown apart.
- **An independent review of the native code found 14 problems, 3 of them serious. All are fixed** (table below).

## By device

| Device | What it gets |
|---|---|
| iPhone, iPad (iOS 17 or later) | Everything in the parity table of `docs/NATIVE_ARCHITECTURE.md`, home- and lock-screen widgets, Live Activity, picture-in-picture |
| Apple Watch (watchOS 10 or later) | State and its time, last feed, Play shush, Stop sound. Needs the iPhone |
| Android phone or tablet (Android 10 or later) | The same, a home-screen widget, picture-in-picture, and a nursery that carries on while locked |
| Web app (every device) | One fix: no error is logged when a message is sent while a connection is closing (F41) |

## What was asked, and where it stands

| Asked | State |
|---|---|
| Phase 9 completion checked first | Done: released 23 December 2026, record in `CHANGELOG.md`. Its services are still not deployed (owner decision), so F36 stays open on the live site |
| Native iPhone, iPad and Android | Built. Android tested in emulators, iPhone and iPad in simulators |
| Reliable locked-screen push | Built (APNs, FCM, receipts, retries), tested against stand-ins for Apple and Google. **Real delivery is untested: it needs the owner's accounts and the service** |
| Background audio monitoring | Built, within what each system allows; limits are written down |
| Reconnection and lost-connection alerts | Built and tested, also with the screen off and Android dozing |
| Camera and microphone | Native on both |
| Widgets | Home screen on both; lock screen, Live Activity and Dynamic Island on iPhone |
| Apple Watch | Companion app. Builds; **not tested** |
| Picture-in-picture | Both |
| Pairing and credential storage | Secure Enclave or Keychain, Android Keystore; storage encrypted |
| Battery, memory, bandwidth | Picture rests 10 s after nobody sees it; figures in the test results. **Battery life is unmeasured: it needs real phones** |
| Diagnostics and permissions | A page in both apps, with what is missing and how to turn it on |
| Sync with existing devices and babies | Yes, both ways, without a protocol change |
| Existing features and data | Kept. The web app has no other change. Native restores web backups, and the other way round |
| Store requirements | `docs/STORE_SUBMISSION.md` |

## Findings of the independent review (all fixed)

A second reviewer read the native code without being told what I thought of it. "Before" is what would have happened.

| # | Severity | Before | Now | Test |
|---|---|---|---|---|
| R10-1 | High | "Babysitter (12 hours)" made in a native app gave permanent parent access | Ends after 12 hours; an unknown role gets the least access | `aBabysitterInviteEndsAfterTwelveHours` |
| R10-2 | High | A baby name with `<` or `>`, or that babysitter button on an owner's phone, crashed the app and ended monitoring | Names are cleaned; an invalid message is dropped, never a crash | `aStrangeBabyNameNeverStopsTheApp` |
| R10-3 | High (only with the services) | An Apple connection that died silently swallowed alerts | Checked before use, replaced, and sent again; "lost" alerts are tried 3 times | `services/test/native-push.test.js` |
| R10-4 | Medium | Fussing alerts, and alerts about a second nursery, were dropped while the app was connected | Dropped only when the app itself raises that alarm | Read; device test 19 |
| R10-5 | Medium | If Talk's line ended early, an iPhone stayed silent | The line lets go of the microphone and the sound comes back | `aTalkLineThatEndsLetsGoOfTheMicrophone` |
| R10-6 | Medium | An Android nursery could give up on its camera without a warning | Keeps trying; phones say Camera unavailable | Read; device test 18 |
| R10-7 | Medium | An iPhone call or another app stopping the sound was never announced | A notification says monitoring may have stopped, and a banner shows in the app | Read; device test 17 |
| R10-8 | Medium | iPhone pairing connections could time out every 8 s | Separate connection settings, with pings | Read; device test 18 |
| R10-9 to 14 | Low | Soothing sound not restarting after an Android sound error; a "watching" notice when storage failed; missing notifications after a background start; an old picture called Live for a moment; a widget without a time; dead Android connections found late | Fixed | `anOldPictureIsNotCalledLive`; others read |

"Read" means the fix was checked by reading and by the existing tests, not by reproducing the fault. Those need a real device.

## Bugs found by looking at the screens

Turning a phone on its side hid the live picture, very large text squeezed it away, the nursery's night controls were bright white in the light theme, and turning the device closed an open form and lost what was typed. The automatic tests had passed. All are fixed in both apps and tested (`docs/PHASE_10_TEST_RESULTS.md`).

## Known limits

- **iPhone:** iOS can end Lullo in the background, and swiping it away always does. The phone then shows "Lullo stopped" within about a minute if notifications are allowed; no crying alarm can sound on it unless push is set up. An iPhone or iPad **nursery** can't use its camera while locked.
- **Focus and silent mode** may silence iPhone notifications. Critical Alerts need Apple's approval.
- **iOS's sound service can end the app** if it hangs. It happened twice in simulators, where that service runs inside the app; how often it happens on real devices is unknown. Nothing in an app can prevent it. The "Lullo stopped" notice tells the parent (`docs/PHASE_10_TEST_RESULTS.md`).
- **iPad forms:** while the keyboard is open, a button inside the scrolling part may need a second tap. Save and Close don't.
- **Cry detection** was compared with the web app on synthetic sounds only. Native microphones differ, so sensitivity needs checking on real devices.
- **App Review** may question background audio when the parent has muted the sound (`docs/STORE_SUBMISSION.md`).
- Not built: Siri, CarPlay, Wear OS, Android TV.

## What only the owner can do

1. Device tests 16 to 18 on real phones and tablets (no account needed on Android; a Mac with Xcode for iPhone).
2. Decide on the Apple (US$99 a year) and Google (US$25 once) accounts, the name and the app id.
3. Decide on hosting for Lullo's services (Phase 9, D1 to D6), then add the APNs key and Firebase project. Test 19.
4. Still open from before: branch protection, Dependabot settings and private vulnerability reporting.

Four Dependabot pull requests wait for a decision: jaimeew7675-boop/lullo#13, jaimeew7675-boop/lullo#14, jaimeew7675-boop/lullo#15 and jaimeew7675-boop/lullo#16. They touch only the services, which are not deployed.
