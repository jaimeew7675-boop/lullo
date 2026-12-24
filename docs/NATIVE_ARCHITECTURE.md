# Native apps: architecture (Phase 10)

23 December 2026, app version 10.0.0, bundle and application id `app.lullo.monitor`. **Not released, not signed, not in any store, and not yet run on a physical phone, tablet or watch.** What was tested, and where, is in `docs/PHASE_10_TEST_RESULTS.md`.

Lullo is not a medical device and does not monitor breathing. It does not prevent SIDS or replace adult supervision. Both apps say so wherever monitoring is described, and keep the placement advice (at least 1 m (3 ft) from the crib, cables out of reach).

## In one paragraph

There are two native apps: SwiftUI for iPhone and iPad (with widgets, a Live Activity and an Apple Watch companion), and Jetpack Compose for Android phones and tablets. Neither contains a web view. Both can be the parent's phone or the nursery. Both use one shared Kotlin core (`native/core`) for everything that must be identical everywhere: pairing, the signed handshake, permissions, care sync, cry detection, insights and wording. They speak the web app's protocol (`v:2`), so a native phone can watch a web nursery and the other way round, and nobody has to switch at once.

## Layout

| Path | What |
|---|---|
| `native/core` | Kotlin Multiplatform, no platform calls. `Client` (a phone) and `Nursery` decide; the app carries out. Built for Android/JVM and as `LulloCore.framework` for iOS |
| `native/android` | Android app, minSdk 29 (Android 10), targetSdk 37 |
| `native/apple` | iOS/iPadOS 17+ app, widget extension, notification service extension, watchOS 10+ app. `project.yml` is the source; `xcodegen` makes the Xcode project (not committed) |
| `native/vectors` | The web app's own answers to thousands of messages, records and wordings, made by `tools/native-vectors.py`. The core must give the same ones |

### Why a shared core

Three separate copies of the security rules would drift apart. The core has no clock, network, storage or WebRTC of its own: a platform implements `Host` (or `NurseryHost`) and passes events in on the main thread. That also makes it testable on a desktop JVM with real WebRTC against the real web app (`tests/native.py`).

## Security (nothing relaxed)

| Rule | How the apps keep it |
|---|---|
| Device identity | ECDSA P-256. iOS: Secure Enclave, or a this-device-only Keychain key where there is none. Android: Android Keystore, in secure hardware where the phone has it. The private key can't be read out, and is never exported or backed up |
| Handshake, invitations, roles | The same messages, transcript and checks as `docs/SECURITY_ARCHITECTURE.md`. The nursery enforces every permission |
| F25: no media before verification | Tracks are attached only after the core says so, and that happens only after both sides' DTLS fingerprints match over the authenticated channel. Incoming tracks start switched off |
| Data at rest | Settings, pairings and the care diary are encrypted (AES-256-GCM) with a key held by the Keychain or Keystore. Files are excluded from iCloud, Google and device-to-device backups |
| Invitation links | The app asks before joining and says to continue only if you got the invitation from someone you know |
| Strings from other devices | Shown as text only; there is no HTML or web view. Messages pass the same schemas and size and rate limits as on the web |
| Network | Lullo's own requests are HTTPS or WSS only. No analytics, crash reporting, ads or tracking in either app; Firebase is messaging only |

A web nursery's key and care diary can't be moved into the app by copying keys. A family moves with a backup file (care diary only) and new invitations.

## Monitoring in the background

This is the main reason for native apps, and the part where honest limits matter most.

| | iPhone and iPad | Android |
|---|---|---|
| Phone locked while watching | Lullo keeps playing the nursery's sound (background mode `audio`), and stays connected and alerts while it does | A foreground service with a permanent notification keeps the connection, with a wake lock and Wi-Fi lock |
| What can stop it | A phone call, another app taking over the sound, low memory, swiping Lullo away, or iOS deciding to. iOS then shows "Lullo stopped" within about a minute: a notice Lullo sets one minute ahead and keeps moving on while it runs (`Alerts.lease`; needs notifications allowed) | Low memory, a manufacturer's battery rules, Force stop. Lullo then says monitoring stopped |
| Alarm sound | Own chime, plays with the silent switch on while Lullo runs. Notifications are *time-sensitive*; **Critical Alerts need Apple's approval** and are not used | Own chime on the alarm stream |
| Lost connection | Alarm after 8 s without data, then every 15 s, while the app reconnects by itself every 12 s | Same |
| App closed | Alerts through Apple (APNs) if Lullo's own service is deployed, or through the ntfy app | Same, through Google (FCM) or ntfy |
| Nursery with the screen locked | **Not possible: iOS stops the camera.** Phones are warned. Keep Lullo open; the night screen is black | Camera and microphone carry on in the foreground service |

**No alert is guaranteed.** The apps say "sent" and "received by this phone" separately, and only the phone's own receipt counts as received.

## Battery, data and memory

- The picture stops 10 s after nobody can see it (locked, another app, another camera): the phone asks the nursery for sound only. Sound, state and alarms carry on. It comes back when the app is opened.
- Picture-in-picture keeps the picture, because then somebody can see it.
- Quality modes are the web's (Automatic, Low, Standard, High, Audio only), with hardware encoding and decoding where the phone has it.
- The microphone is open only while Talk is held.
- Widgets update on changes and every 5 minutes. The Live Activity is also renewed every half minute, so that it goes out of date within 90 seconds if Lullo ends.

## Differences from the web app

| Feature | iPhone/iPad | Android | Note |
|---|---|---|---|
| Watch, listen, talk, soothe, night light, quality, care diary, insights, routines, handoff, reports, babies, family, invites, alerts, up to 4 nurseries, All cameras, Nightstand | Yes | Yes | Same words and rules, from the shared core |
| Be the nursery (setup guide, dashboard, night screen, cry detection, movement, sound analysis, auto-soothe, backup) | Yes, with Lullo open | Yes, also locked | |
| Picture-in-picture | Yes | Yes | |
| Brightness, contrast | Yes | Yes | |
| Lift dark areas (gamma) | Yes | No | Android's video view has no such control |
| Home-screen widget | Yes | Yes | Shows the last state and its time, never "live" |
| Lock-screen widget, Live Activity, Dynamic Island | Yes | — | Android shows the monitoring notification |
| Apple Watch | State, last feed, Play shush, Stop | — | Shows what the iPhone knows; it does not monitor by itself. Alerts come from the iPhone's notifications |
| Photo | Saved to Photos (asks for add-only access) | Saved to Pictures | |
| Web Push | — | — | Replaced by APNs and FCM |
| Quick look at care from other apps, Siri, Wear OS, Android TV, CarPlay | No | No | Not built |

Differences inside the nursery, on purpose: a phone with a working alert capability counts for "on duty" while it is disconnected; a verified call that closes by itself is placed again after 3 s; and sound analysis always runs in full (the web nursery slows it down on slow computers).

## Versions and updates

The protocol did not change, so any mix of web and native devices since Phase 6 works; older web versions fall back as they do today. The web app is untouched by this phase apart from the F41 fix (`2026.12.23-1`). Store updates replace the web app's auto-update; a native app never reloads by itself.

## Decisions worth knowing

- **WebRTC:** `stream-webrtc-android` and `stasel/WebRTC`, both plain builds of Google's libwebrtc. Pinned versions.
- **iOS sound:** one audio engine plays WebRTC, the soothing sounds and the chimes, and feeds the cry detector. Two would fight over the audio session.
- **ntfy from a native nursery:** ntfy.sh refuses requests with a browser `Origin` (F36). A native app sends none, so these alerts should work again. Not tested against the real ntfy.sh.
- **Site and services:** the apps read `lullo-config.json` from the same site as the web app, so one deployment moves everyone.
