# Phase 10 test results

Apps 10.0.0 and web app `2026.12.23-1`, 23 December 2026, branch `claude/hopeful-fermat-mfir96`. **Not released. Not verified on physical devices.**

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
| iPhone and iPad simulators | `.github/workflows/native.yml` | **Not finished.** See below |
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

**Not finished.** The last completed build (`8cc7934`) stopped on 2 Swift type errors, fixed in `89ce332`. That fix is waiting for a free Mac at GitHub, so the Apple apps have not yet been shown to build, and none of their 26 simulator tests has run.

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

## Tests changed during this phase, and why

| Test | What happened | Change |
|---|---|---|
| "Audio only never reads as frozen video", "malformed messages change nothing" (`tests/native.py`) | Each failed once in CI. They expected the word Quiet, but Chrome's test microphone beeps, and at that sensitivity the nursery itself said Fussing | They now require the phone's word to equal the nursery's real state, and no frozen or other warning |
| "the crying episode is recorded" (`tests/native.py`) | Failed when the cry ended at the moment it was detected, so the episode had no length | The test cries 3 s longer and checks the length is right (1.5 to 12 s), which is stricter |
| Every pairing group, once, locally | My own outage test had stopped the local pairing server | None: server restarted, all groups passed |

CI also failed twice for reasons outside the code: a broken download from Maven Central, and no free Mac at GitHub. Both jobs were run again.

## Not tested

- Any physical device, and so: sound while an iPhone is locked, phone calls and other apps interrupting, widgets and Live Activities on a real lock screen, the Apple Watch, battery and heat, secure chips.
- Real push delivery (needs the owner's accounts and the service).
- A night-long run. The native endurance run is one hour.
