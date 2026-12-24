# Phase 10 test results

Apps 10.0.0 and web app `2026.12.23-1`, 24 December 2026, branch `claude/hopeful-fermat-mfir96`. **Not released. Not verified on physical devices.**

These are automated tests: a Linux machine (4 vCPU, 16 GB), GitHub's Linux machines with Android emulators, and GitHub's Macs with the iPhone and iPad simulators. Rooms, cries, babies and care entries are made up. **No real iPhone, iPad, Apple Watch or Android device has run these apps** (`docs/MANUAL_DEVICE_TESTING.md`, tests 16 to 19). Apple's and Google's real push services, real mobile networks, battery life, real microphones and store review were not tested.

## Summary

| Test | Command | Result |
|---|---|---|
| Shared core against the web app's own answers | `./gradlew :core:jvmTest` | **10/10** tests over more than 3,300 recorded cases (messages, records, timers, milk, permissions, signatures) and 10 care histories |
| Shared core against the real web app, real WebRTC | `python3 tests/native.py` | **133/133** (CI, commits `8cc7934` and `89ce332`) |
| Native cry detector against the web app's | `python3 tests/native_sound.py` | Same decisions on 51 synthetic clips. This is not accuracy on real babies |
| Native apps with Lullo's own services | `python3 tests/infra.py native` | **11/11** |
| Android screens and rules | `./gradlew :android:testDebugUnitTest` | **34/34**; `lintDebug` passes |
| Android in emulators, versions 10, 14 and 16 | `native/android/emulator-tests.sh <api>` | **8/8** on each |
| iPhone simulator | `.github/workflows/native.yml` | **22/22** unit tests, **9/9** screen tests (commit `b27238d`) |
| iPad simulator | the same | **9/9** screen tests (commit `b27238d`) |
| Apple Watch | the same | **Builds. Not tested**: no automated test runs on the watch |
| One hour of native monitoring | `python3 tests/native_endurance.py --minutes 60` | **5/5** over **60.5 minutes of real time** (`docs/evidence/phase-10/native-endurance-60min.txt`): 12 cries, controls and care entries all arrived; nothing alarmed, froze or dropped in 338 looks in between; the native phone was killed and restarted every 15 minutes. Nursery memory in use stayed at 5 MB of heap; the whole process moved between 159 and 226 MB and was level at 214 MB at the end. Native nursery, native phone and web phone on one Linux computer, not on phones |
| Services unit tests | `cd services && npm test` | **33/33** |
| Web app, every existing group | `python3 tests/e2e.py <group>` | all pass (below) |

## Shared core against the real web app

| Group | Checks | What it proves |
|---|---|---|
| `pair` | 14 | A native phone pairs with the web nursery by link and typed code, sees live video, and resumes after a restart |
| `control` | 17 | Every control, quality mode and talk-back |
| `care` | 15 | Care sync, offline queue and conflicts |
| `loss` | 7 | Alarms and recovery when the nursery or connection goes |
| `attack` | 5 | A hostile nursery page can't crash or mislead the native phone |
| `nweb` | 24 | A web phone uses the native nursery fully |
| `ncare` | 23 | The native nursery's diary, babies and permissions with web and native phones |
| `nnative` | 10 | Native phone with native nursery, including talk-back ending when the phone vanishes |
| `nattack` | 18 | The attack tests of the web nursery, against the native one |

## Android emulators

Emulated camera and microphone; real Android service, notifications, Keystore, database and WebRTC.

- Live picture and sound. The home screen shows Quiet, and the service runs in the foreground.
- **With the screen off and Android forced to doze:** still connected after 15 s, alarms for crying, and alarms when the nursery vanishes.
- Audio only stops the video. A removed phone is cut off. A care entry reaches the nursery's encrypted database.
- The device key can't be read out. In an emulator it is kept in software; a real phone's secure chip is untested.

| Nursery and phone together in one app | Android 10 | Android 14 | Android 16 |
|---|---|---|---|
| Picture and sound, 30 s | 40% of one processor, 142 MB | 13%, 135 MB | 16%, 139 MB |
| In the background, sound only, 30 s | 33%, 146 MB | 12%, 138 MB | 15%, 142 MB |
| After 6 reconnections | 38%, 126 MB | 12%, 122 MB | 14%, 125 MB |

These figures compare versions of the app; they say nothing about battery life. The nursery's camera keeps running in the same app during the background test, so the phone's own saving can't be read from them.

App size: debug APK 84.8 MB, unsigned release APK 47.8 MB for all processor types together. A phone downloads less from Google Play, which sends only its own part.

## iPhone and iPad simulators

A nursery and a phone in one app, over real WebRTC, with a drawn picture and made-up sound. The camera, the microphone, sound while locked, widgets and push can't be shown there.

- **Pairing and media:** invitations from links, live picture and health, Audio only stops the video, viewer limits, a removed phone is cut off.
- **Alarms:** crying raises the alarm and calms; losing the nursery raises the alarm.
- **Data:** a care entry reaches the nursery's database; the device key stays the same and signs; files are encrypted, refuse changes and can be wiped; Forget deletes the phone's copy.
- **Screens, on both:** start and join, watching and every section, a bottle entry (turning the device with the form half filled), crying, lost connection, the nursery's set-up and night screen, the largest text, and the device on its side. Apple's accessibility check runs 17 times across them.
- **Sound failure:** setting up the sound is made to fail the way Apple's engine does; the app stays open, says so and recovers, and an alarm tries again at once.
- **Colours:** every pair of text and ground reaches 4.5 to 1 in the three themes, and over a white picture.
- Turning and adjusting one 640×360 picture takes 2 ms on that Mac. This says nothing about a phone.

## Web app regression (`2026.12.23-1`)

Run locally, by group: ipad 5, pairing 30, camera 10, update 6, extras 28, health 14, data 20, mobile 38, security 13, attacks 79, fake 10, a11y 21, stall 3, saver 4, ui 58, care 88, profiles 64, intel 84, monitor 67, preview 8, and outage: all pass.

`extras` failed one check ("data saver lowers frame rate") when four groups ran at once on this machine; the picture was already down to 9 frames a second before the test began. It passed when run alone. The test was not changed.

## Bugs found by looking at the screens

The tests passed while these were wrong; the screenshots showed them. Each is fixed; the last column says how that was checked.

| Bug | Apps | Test |
|---|---|---|
| A phone held sideways lost the live picture | iPhone; Android phones up to 839 dp wide | `testLandscape`, `smallPhoneOnItsSide` |
| With very large text the live picture shrank to a sliver | both | `testLargestText`, `largestText` |
| In the light theme the nursery's night controls were white and lit the room | both | `nightScreenStaysDarkInTheLightTheme` (Android); by screenshot on iPhone and iPad |
| Icons were black on blue buttons | iPhone, iPad | by screenshot |
| Large text broke words apart in the iPad's side menu, cut "Hold to talk" and the section names | both | `testLargestText`, `largestText` |
| Turning the phone, resizing the iPad window or changing the text size closed an open form and lost what was typed. Found because Apple's accessibility check changes the text size while it runs | both | `testCareEntry` turns the device with a half-filled form; `aFormSurvivesTurningThePhoneAndLargerText` fails without the fix |

## The lost tap on Save, and one crash

**Save on iPad.** With the keyboard on the screen, the first tap on Save only put the keyboard away. An earlier version of `testCareEntry` tapped twice when the button moved, which hid this; it now allows one tap. In a comparison on a Mac, a form with none of Lullo's code lost the tap too once it could scroll, and saved without the scrolling part. The trace shows iPadOS putting the keyboard away at the touch, so the form moves from under the finger. On iPad, Close and Save now stay outside the scrolling part, and the test passes. Buttons inside it (such as Formula or Mixed) can still need a second tap while the keyboard is open in the simulator. Whether a real iPad does this is unknown: device test 16.15.

**A crash while setting up sound, twice.** The app ended in `Sound.build()` in one of ten experimental starts, and again in `testCrying` on iPad at commit `b2fba0a`.

- **First guess, wrong.** Apple's sound engine reports some failures by raising an exception, which Swift can't catch. That was handled (`Guarded.m`), and the app stays open through such failures. It wasn't this crash.
- **The cause,** from the crash report of the second one: the request to Apple's sound service took too long, and Apple's own code then ends the app (`_ReportRPCTimeout`, `abort`). In the simulator that service runs inside the app; it was still reading its own files on a slow Mac.
- **On a real device** the service is a separate part of iOS. The same thing can happen there if it hangs. No app can prevent it. How often is unknown.
- **What changed for a parent.** Until now nothing said so when the iPhone or iPad app ended. While Lullo monitors, iOS now holds a notice, "Lullo stopped", due in one minute, which Lullo keeps moving on. If the app ends or is suspended for any reason, the notice appears. `testStoppedAppIsAnnounced` ends the app from outside and waits for the notice, then checks that there is none after Stop watching.
- **Found by that test's screenshot.** Next to "Lullo stopped", the Dynamic Island still said "Quiet", and would have for up to 10 minutes. The Live Activity now goes out of date within 90 seconds of the app ending, and a new start carries on with it instead of adding a second. The Apple Watch app says "No recent news" after 2 minutes instead of 10. Tests: `testLiveActivityGoesOutOfDateSoon`, and `testStoppedAppIsAnnounced` checks the island's colours a minute later.
- **What changed for the tests.** The test nursery now reads those files before it uses the sound, which makes this crash less likely in the simulator only. It proves nothing about a real device. The Mac tests keep crash reports and fail if there is one.

What was tried before the cause was known, all with the first change in place: 120 starts in a row, none ended; 3 starts with the Mac's sound service frozen for 5, 20 and 45 seconds, all stayed open; 40 starts in which the sound failed, all stayed open and tried again once a second.

Screenshots, with a drawn room and made-up entries: [docs/screenshots/phase-10](screenshots/phase-10).

## Tests changed during this phase, and why

| Test | What happened | Change |
|---|---|---|
| "Audio only never reads as frozen video", "malformed messages change nothing" (`tests/native.py`) | Each failed once in CI. They expected the word Quiet, but Chrome's test microphone beeps, and at that sensitivity the nursery itself said Fussing | They now require the phone's word to equal the nursery's real state, and no frozen or other warning |
| "the crying episode is recorded" (`tests/native.py`) | Failed when the cry ended at the moment it was detected, so the episode had no length | The test cries 3 s longer and checks the length is right (1.5 to 12 s), which is stricter |
| Every pairing group, once, locally | My own outage test had stopped the local pairing server | None: server restarted, all groups passed |
| Every accessibility check on iPad | The check measured the wrong window, one without a size, and so set aside text that was on the screen. Those iPad passes proved nothing | It measures the app's real window and fails if that window has no size. All iPad results above are from after this |
| Accessibility findings, both | Apple's check reported text that was half off the screen, and called "Live" hard to read when its measured contrast is 16 to 1 | A finding is set aside only for a reason that is written in the log and in the test: partly off the screen; measured at 4.5 or more; the five section names, which stop growing where they still fit; text behind an open form; or naming nothing on the page while the check enlarges the text. The last kind is covered by the largest-text test and by a test of every colour pair |
| `testCareEntry` on iPad | It tapped Save again when the button moved, and so hid a lost tap | One tap only, typed on the keyboard on the screen; it fails if the form is still open |
| `testCareEntry` on iPhone | Once, Apple's check ran out of time and gave no answer | It runs again, at most three times, only when it gave no answer. The simulator build is now optimised, which made the picture work about 25 times lighter |
| "afterwards the phone asks what happened" (web app, `intel` group) | Failed once in CI at `b27238d`; no web code had changed. The test sets the nursery to Quiet by hand. If Chrome's test microphone had just beeped, the detector went back to Fussing, which rightly hides the question. A real nursery can't: Quiet needs 20 silent seconds first. Reproduced on purpose: 7 of 7 times when the beeps had counted as fussing | The test first waits until the detector has heard two silent seconds: 0 of 11 in the same situation. The check itself is unchanged |
| "with 'Also for fussing' on, fussing sends a gentler alert" (`infra`, `alerts` group) | Failed once in CI on `e66020b`, for the same reason: the detector had already called the beeps fussing, so no new alert was due. Reproduced on purpose, with the same empty result | The microphone is silenced first, and the test also checks that the nursery knows the phone wants these alerts |

**Open: WebKit on Linux can hang when a watching phone page is reloaded.** In CI on `e66020b` the pair "Firefox nursery + WebKit phone" stopped at the reload, once in two runs. Reloaded over and over on the test machine, the WebKit page hung 7 times in 431 reloads. A bare page playing the same kind of call, without Lullo's code, did not hang in 664, so something in how Lullo plays the call makes it likelier; what, is not known. A stack of one hung process shows a deadlock inside GStreamer (`gst_pad_set_active` in the player, waiting for a thread that waits for the first picture). GStreamer plays media in WebKit on Linux. Safari on iPhone, iPad and Mac uses Apple's own media system, so this deadlock can't happen there; whether Safari has trouble of its own on reload needs a real device. The check is unchanged: when WebKit hangs, the pair fails.
**Open: a rare connection error on the nursery in Chrome and Edge.** "Failed to set local answer sdp … Fingerprint provided but no identity available" came back once in CI on `75d3d45`, in Edge, right after the test that sends many bad invites; the same run in the twin job passed. It was first seen on 16 December (`docs/PHASE_8_TEST_RESULTS.md`). One incoming connection isn't answered; every other check in that run passed, and a phone in that position tries again by itself after at most 15 s. The cause is not known: about 10,000 answers in a bare Chromium page on a busy machine, without Lullo or PeerJS, gave none. The test still fails on it.

**Open: one tap that did nothing, in the iPad simulator.** On `b05dbbe`, `testCareEntry` tapped Sleep on the Care page and the page didn't change. The recording shows the button light up at the touch and fade again, with nothing moving, so the app or iPadOS dropped the tap; the test had aimed well. The Care page is rebuilt with every sound level, about three times a second, and that was the suspect. It was measured on a Mac with short taps on the same buttons (`f8e48f3`, code removed again): 0 of 200 lost as the app is, 0 of 120 with 60 rebuilds a second, 0 of 120 with the buttons kept out of the rebuilds, 0 of 40 straight after an accessibility check. So the rebuilds aren't the cause, nothing was changed in the app, and the cause is not known. The measurement had no open form, keyboard or turned device before the taps, as the failed test had. The test still allows one tap only. On a real iPad: device test 16.17.

CI also failed five times for reasons outside the code: downloads from Maven Central and the Gradle plugin portal that broke or were refused, and no free Mac at GitHub. Gradle reports a refusal as "not found", so one refused machine failed four tries in a row. Now the downloads are kept between runs, `native/ci-gradle.sh` shows what the servers really answer and tries again after a failed download only, never after a failed test, and pushes to a branch no longer build the apps a second time next to the pull request.

## Not tested

- Any physical device, and so: sound while an iPhone is locked, phone calls and other apps interrupting, widgets and Live Activities on a real lock screen, the Apple Watch, battery and heat, secure chips.
- Real push delivery (needs the owner's accounts and the service).
- A night-long run. The native endurance run is one hour.
