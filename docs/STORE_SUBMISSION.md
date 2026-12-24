# Test builds, App Store and Google Play

23 December 2026. Read from Apple's and Google's own pages on that date (links below). Store rules change: check them again before submitting. **Nothing here has been done.** Every step that costs money, needs an account or publishes something is the owner's to approve and do.

Lullo is not a medical device and does not monitor breathing. Never write in a store listing, screenshot or review note that it detects breathing, prevents SIDS, or guarantees alerts.

## 1. Try the apps on your own devices first

Do tests 16 to 19 in `docs/MANUAL_DEVICE_TESTING.md` before any store work.

**Android (no account, no cost).** Build on a computer with JDK 21 and the Android SDK:

```bash
cd native && ./gradlew :android:assembleDebug
```

The file is `native/android/build/outputs/apk/debug/android-debug.apk`. Copy it to the phone, open it, and allow installing from that source once. It installs as **Lullo TEST**. Remove it afterwards if you stop testing.

**iPhone and iPad (needs a Mac with Xcode 26).**

```bash
brew install xcodegen && cd native/apple && xcodegen && open Lullo.xcodeproj
```

In Xcode choose your team under Signing for every target, choose your iPhone, and press Run. A free Apple Account works for your own devices, but [the app expires after 7 days](https://developer.apple.com/support/compare-memberships/) and must be installed again. Push notifications, App Groups or time-sensitive alerts may need the paid membership; if signing complains, remove that capability for the test. TestFlight needs the paid membership.

## 2. Decisions for the owner

| # | Decision | Why it matters |
|---|---|---|
| S1 | Join the Apple Developer Program: [US$99 a year](https://developer.apple.com/programs/enroll/) | TestFlight, App Store, push. As an individual your legal name is shown as the seller; an organisation needs a D-U-N-S number and a website |
| S2 | Open a Google Play developer account: [US$25 once](https://support.google.com/googleplay/android-developer/answer/6112435) | Needs a government ID and a payment card. A new personal account must first run a [closed test with at least 12 testers for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465) |
| S3 | Name and id | `app.lullo.monitor` and "Lullo" are placeholders until you check that the name is free in both stores and as a trademark. The id can't be changed after the first upload |
| S4 | Deploy Lullo's own services (Phase 9) | Without them there are no alerts while the app is closed, except through ntfy |
| S5 | Ask Apple for Critical Alerts | Lets crying sound through Focus and the silent switch even as a notification. [By request only](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.usernotifications.critical-alerts); Apple may refuse. The app works without it and doesn't claim it |
| S6 | EU trader status | [Apple requires a declaration](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements). A trader's address, phone and email are shown publicly in the EU |
| S7 | Free or paid | Not decided; no payments are built in |

## 3. App Store

| Requirement | State |
|---|---|
| [Built with Xcode 26 and the iOS 26 SDK or later](https://developer.apple.com/news/upcoming-requirements/) | CI builds with Xcode 26 |
| Signing, App Group `group.app.lullo.monitor`, Push Notifications key | **Owner.** Set the team in Xcode; turn on Push Notifications, App Groups and Time Sensitive Notifications for the app id |
| Privacy manifest | `native/apple/PrivacyInfo.xcprivacy`: no tracking; device id for app functionality (used only with Lullo's own alert service); the reason for the one system API that needs it |
| [App privacy answers](https://developer.apple.com/app-store/app-privacy-details/) | Apple counts data as collected when you or a partner can access it for longer than needed to serve the request. Video, sound and care data never reach a server. **If the services are deployed**, they keep a push token and a device id: declare *Identifiers › Device ID*, for app functionality, not linked to identity, not for tracking |
| Privacy policy address | `PRIVACY.md` on GitHub works; a page on the site is nicer. **Owner** to confirm the text (legal review is Phase 11) |
| [Encryption](https://developer.apple.com/help/app-store-connect/manage-app-information/overview-of-export-compliance) | WebRTC brings its own copy of standard encryption (DTLS-SRTP), besides what iOS has. No proprietary encryption. **Owner answers the questions in App Store Connect**; don't assume an exemption. `ITSAppUsesNonExemptEncryption` is left out of the app on purpose, so App Store Connect asks |
| Age rating | Answer the current questions: no user-generated content shared publicly, no web access, no medical claims |
| [Screenshots](https://developer.apple.com/help/app-store-connect/reference/screenshot-specifications/) | iPhone (for example 1206 × 2622), 13-inch iPad (2064 × 2752) and Apple Watch (416 × 496). The simulator tests make them with a drawn nursery; never use a real child |
| Review notes | See below |

**What reviewers may question.** [Guideline 2.5.4](https://developer.apple.com/app-store/review/guidelines/) allows background audio only for its intended purpose. Lullo keeps playing the nursery's live sound with the phone locked. The risk is real if a parent mutes the sound: then the app keeps running for alerts. Explain it openly. If Apple refuses, the fallback is alerts by push only (S4). Guideline 1.4.1 (medical) applies only if the app claims to measure health; keep it that way.

**Suggested review notes**

> Lullo is a two-device baby monitor without accounts. One device is the nursery, another the parent's phone. To review it, install it on two devices: on one tap "Make this the nursery" and allow the camera and microphone; on the other tap "Join a nursery" and scan the code shown; then tap Accept on the first. The background audio mode plays the nursery's live sound while the parent's phone is locked. Video and sound go directly between the devices, encrypted; nothing is recorded or stored on a server. The app is not a medical device and does not monitor breathing.

## 4. Google Play

| Requirement | State |
|---|---|
| [Target Android 16 (API 36) or higher](https://support.google.com/googleplay/android-developer/answer/11926878) | Targets API 37 |
| [16 KB memory pages](https://developer.android.com/guide/practices/page-sizes) (updates are blocked without it from 1 February 2027) | Checked on the built app: all native libraries are aligned |
| [App bundle](https://developer.android.com/guide/app-bundle) and Play App Signing | `./gradlew :android:bundleRelease`. **Owner** creates the upload key and keeps it out of the repository |
| [Foreground services](https://support.google.com/googleplay/android-developer/answer/13392821) | Three types to declare, each with a description, the effect of stopping it and a **video link**. Camera and microphone: the person taps "Make this the nursery" and streaming starts. Media playback: the person starts watching, and the room's sound keeps playing with the phone locked. If stopped: the parent stops hearing the baby |
| [Data safety form](https://support.google.com/googleplay/android-developer/answer/10787469) | End-to-end encrypted data that you can't read doesn't have to be declared, so video, sound and care data are not. **If the services are deployed**, declare *Device or other IDs* for app functionality; encrypted in transit; can be deleted (turn alerts off or remove the phone) |
| [Health apps declaration](https://support.google.com/googleplay/android-developer/answer/14738291) | Every app must answer. Logging feeds and sleep may count as a health feature: read the options and answer truthfully. Not a medical device |
| Target audience | Adults (parents and caregivers), not children |
| [Graphics](https://support.google.com/googleplay/android-developer/answer/9866151) | Icon 512 × 512, feature graphic 1024 × 500, 2 to 8 phone screenshots, tablet screenshots with sides of 1,080 px or more |
| [Developer verification](https://developer.android.com/developer-verification) | Began 30 September 2026 in Brazil, Indonesia, Singapore and Thailand, worldwide in 2027. It can also affect installing the APK outside Play |

## 5. Listing text (draft)

**Name:** Lullo: private baby monitor
**Short description (at most 80 characters):** Turn two devices into a private baby monitor. No account, no ads, no recording.

**Description:**
> Use a tablet or spare phone in the nursery and watch from your phone. Lullo sends video and sound straight between your devices, encrypted. There is no account, no advertising, no tracking and no recording.
>
> • Live picture and sound, hold to talk, soothing sounds and a night light
> • Alerts for crying, movement and a lost connection
> • Feeds, diapers, sleep, milk and more, shared between caregivers and kept in your home
> • Invite a partner, grandparent or babysitter, and remove them at any time
> • Works with Lullo in a web browser
>
> Lullo is not a medical device. It does not monitor breathing, prevent SIDS or replace adult supervision. Alerts depend on your devices, your network and the phone's system, and can't be guaranteed. Keep the nursery device at least 1 m (3 ft) from the crib, with cables out of reach.

## 6. Order of work

1. Device tests 16 to 18 pass. 2. Decide S1 to S3. 3. Deploy the services on staging (Phase 9), then test 19. 4. TestFlight and Google's closed test with a few families. 5. Independent security and legal review (Phase 11). 6. Submit. Releases go through the same pull request and approval as the web app.
