# Lullo privacy notice

Lullo is a baby monitor that runs in the browser. It has no accounts, no analytics, no advertising and no tracking, and it never stores or relays video or sound on a server.

Lullo is not a medical device and does not monitor breathing. It does not prevent SIDS and does not replace an adult checking on the baby.

## What stays on your devices

| Data | Where | How long |
|---|---|---|
| Live video and sound | Sent directly between the nursery and your phones, encrypted (WebRTC DTLS-SRTP). Not recorded. | Only while you watch. Photos you take with the Photo button are saved on your phone. |
| Cry, fuss and movement times | Nursery device (`localStorage`) | 24 hours |
| Care diary: feeds and sides, bottles, pumping, stored milk, diapers, sleep, growth, activities, appointments and vaccinations you enter, reminders, notes, handoffs, and the names of who logged them | Nursery device (IndexedDB), the shared copy | 1 year by default; an owner can choose 7 days to 2 years or until deleted |
| A copy of the care diary, and changes not yet sent | Phones allowed to see history (owner, parent, babysitter), so Care works offline. Viewer phones get none. | Follows the nursery: deleted when the phone is removed, when babysitter access ends, when history is cleared, or with Delete the copy on this phone |
| Detected crying and fussing episodes (start, end, peak, sounds playing, and the sound analysis label if on), soothing sounds played for 10 s or more (sound, time, volume, who started it), notes added to episodes, routines | Nursery device (IndexedDB) and the copies on phones allowed to see history. Viewer phones get none. | Episodes and soothing at most 90 days (less if care data is kept for less); routines until deleted |
| Baby profiles (Phase 8, if you add more than one baby): each baby's name, and which babies each paired phone may see | Nursery device (localStorage); names also on phones allowed to see that baby. Never sent to ntfy or any other service | Until an owner renames or deletes the baby, or Delete all data |
| Sound analysis learning (experimental, off unless an owner turns it on): the room's usual background as 24 numbers, and a 5-number sound summary for up to 60 recent episodes and 60 answers. **No audio is recorded or stored.** | Nursery device (`localStorage`) | Until reset, cleared, or the episode it came from is deleted or expires |
| Insights (nap windows, sleep summaries, weekly report) | Worked out on each phone from the care diary each time; not stored | — |
| Intelligence switches, snoozed or dismissed routine reminders and questions | That phone only | Until you change them or delete the phone's data |
| Paired phones (public key, name, role, expiry, last seen) | Nursery device | Until removed, expired or "Remove all phones" |
| Device key pair | Each device, IndexedDB, private key non-extractable | Until "Delete all Lullo data" or the browser's site data is cleared |
| Room code | Nursery and paired phones | Until "Remove all phones" changes it |
| Phone settings: your name, alert sound, data saver, movement alerts, ntfy topic, relay server address/user/password | That phone only | Until you change or delete them |
| Appearance and layout (theme, text size, Home cards, favourite sounds, Nightstand), connection losses this phone saw | That phone only | Preferences until you change or delete them; connection losses 24 hours |
| Cameras (Phase 8, if a phone watches more than one nursery): each nursery's room code and the name you gave it; for each camera its own device key, pairing, settings and care copy, kept apart from the others. Streaming quality and picture settings (brightness, contrast, shadows) per camera | That phone only. Nothing about one nursery is sent to another | Until you remove the camera, the nursery removes the phone, or Delete all data |

Lullo's insights and sound analysis run only on your own devices. No audio, care data or insight is sent to any AI service or server for analysis. Insights are estimates from what was recorded, not medical advice.

Lullo does not encrypt `localStorage` or IndexedDB itself. They are protected by your device's lock screen and your browser profile. Anyone who can use your unlocked device can open Lullo as you.

## What leaves your devices

| Service | Why | What it sees |
|---|---|---|
| **GitHub Pages** (jaimeew7675-boop.github.io) | Serves the app. | Your IP address and browser when you open or update Lullo. No pairing codes: invite secrets stay in the part of the link after `#`, which browsers never send. |
| **PeerJS cloud** (0.peerjs.com) | Lets the two devices find each other. | Device ids (including the room code), IP addresses, connection times and connection set-up data (network addresses and encryption fingerprints). Never video, sound, history or settings. |
| **STUN** (Google) and **TURN relay** (PeerJS, or your own if you set one) | Helps devices connect through home routers and mobile networks. | IP addresses and traffic volume. A relay forwards encrypted media it cannot read. |
| **ntfy.sh** (only if you turn on Locked-phone alerts) | Sends a notification to your locked phone. | The nursery's IP address, your random topic and the text "Crying in the nursery" (or "Still crying after 3 minutes", a test message when you tap Send a test, or "Care reminder from Lullo. Open Lullo to see it." / "Routine reminder from Lullo. Open Lullo to see it." for a reminder or routine you marked for locked phones; never its name or any care details). Anyone who knows your topic can read those alerts, so keep it private. Use **New topic** to replace it. ntfy accepting an alert doesn't prove it reached your phone. |

Since December 2026 ntfy.sh refuses alerts sent straight from a web page, so on the current site ntfy alerts may not arrive (the phone says so). See below.

### Only if Lullo moves to its own services (Phase 9, not in use yet)

The live site uses none of these today. If the owner deploys them, the site's `lullo-config.json` names them and this table applies instead of the PeerJS and ntfy rows above (`docs/INFRASTRUCTURE_ARCHITECTURE.md`):

| Service | Why | What it sees |
|---|---|---|
| **Site host** (for example Cloudflare Pages) | Serves the app, as GitHub Pages does now. | Your IP address and browser. Access logs off where the host allows. |
| **Lullo's signalling server** | Lets the two devices find each other, instead of the PeerJS cloud. | The same as the PeerJS cloud: device ids (including the room address), IP addresses, connection times and set-up data. It also keeps, for 45 days, a keyed hash linking a nursery's room address to its public key, so no one else can take the address. Never video, sound, care data, names or invite secrets. Connection logs keep at most a network prefix, not your full address. |
| **Lullo's relay (TURN) server** (coturn or Cloudflare TURN) | Connects devices that can't reach each other directly. | IP addresses, traffic volume and a short-lived username that includes the device id. It forwards encrypted media it cannot read. |
| **Lullo's alert service** (only if you turn on Lullo notifications or ntfy alerts) | Sends locked-phone alerts. | Your phone's push subscription (an address at Apple, Google, Mozilla or Microsoft and its encryption keys) or your ntfy topic, the kind of alert (crying, fussing, nursery not reachable, reminder, test) and when. The nursery sends only the kind; the service writes the text. No names, care details, video or sound. Subscriptions are deleted when you turn alerts off or the phone is removed, and expire 90 days after last use. |
| **Your phone's push service** (Apple, Google, Mozilla or Microsoft; Web Push) | Delivers the notification. | The encrypted notification (it can't read the text), when it was sent, and your phone. "Accepted by the push service" doesn't mean it appeared: the phone says "shown on this phone" only when it did. |

### Only in the iPhone and Android apps (Phase 10, not released)

The native apps speak to the same nursery with the same protection as the web app. Differences:

| What | Detail |
|---|---|
| Where data is kept | In the app's private storage, encrypted with a key held by the phone's Keychain or Android Keystore, and left out of iCloud and Google backups. The device key is made in secure hardware where the phone has it and can't be copied. |
| Alerts while the app is closed | Only if Lullo has its own alert service: the app registers with **Apple** (APNs) or **Google** (Firebase Cloud Messaging), which then know this phone uses Lullo. Unlike browser notifications, Apple and Google can read these alerts: the kind of alert, its fixed text and random ids. Never a name, a room code or a care detail. Without that service neither company is contacted for alerts. |
| Widgets, lock screen, Dynamic Island, Apple Watch | Show the last state ("Quiet"), its time, the camera's name and the time of the last feed. Anyone who can see the lock screen can see them. They stay on your phone and watch. |
| Permissions | Camera: scanning an invite, or being the nursery. Microphone: holding Talk, or being the nursery. Notifications: alerts. Local network (iPhone): a direct connection at home. |
| Not in the apps | No analytics, crash reporting, advertising id or third-party tracking. Firebase is used for messaging only, with its analytics left out. |

Moving to a new address doesn't copy anything by itself: care history moves only in a backup file you make and restore (`docs/MIGRATION_GUIDE.md`).

Fonts and libraries are served with the app. No CDN, font service or analytics service is contacted.

## Who can watch

Only phones that were invited and then accepted on the nursery (or by an owner's phone). Each phone has a role:

- **Owner:** everything, including accepting and removing phones.
- **Parent:** watch, listen, talk, soothe, log, alerts.
- **Babysitter:** like Parent, for 12 hours.
- **Viewer:** watch and listen only; no history.

The nursery screen lists every paired phone and shows which are connected.

## Removing access and deleting data

- **Remove one phone:** nursery screen → Paired phones → Remove (or an owner's phone → Settings → Phones and access). It is cut off at once and its alerts stop.
- **Remove everyone:** nursery screen → Remove all phones. This also changes the room code.
- **Clear care history:** nursery screen → Clear care history. This empties the care diary on the nursery and every phone's copy.
- **Keep less:** an owner's phone → Settings → Care → Keep care entries for (7 days to 2 years).
- **Clear intelligence history:** an owner's phone → Settings › Intelligence → Clear intelligence history. Deletes detected episodes, soothing history and everything sound analysis learned, on the nursery and every phone. Deleting a single episode also deletes what was learned from it. Clear care history and Delete all data remove these too.
- **Delete one phone's copy:** that phone → Settings → Care → Delete copy.
- **Exports and backups:** spreadsheets (CSV), printed or saved reports (PDF) and nursery backups are made on the device and saved or shared only when you tap them. Lullo uploads none of them. Once a file is saved, printed, shared or copied, Lullo can't delete it from other devices or apps: delete it there yourself.
- **Delete everything on a device:** "Delete all Lullo data on this device / phone" under Delete data. Removing a phone's data doesn't remove it from the nursery's list; remove it there too.

## Children's data

Lullo is used by parents and caregivers. It has no accounts and collects no personal data on any server. Data about the baby (cry times, the care diary) stays on the nursery device and on phones you have accepted. Lullo shows totals and charts of what caregivers record; it doesn't diagnose, calculate growth percentiles or judge whether stored milk is safe.

## Changes

Phase 9 (`2026.12.16-5`, not released) adds the optional services above; the GitHub Pages copy keeps working as before, apart from the ntfy note. This notice otherwise describes version `2026.12.11-2` (Phase 7, Lullo Intelligence, with the care diary from Phase 6; live since 11 December 2026). Phase 7 sends nothing new off the device apart from the optional, detail-free routine alert above; insights are worked out on each phone and sound analysis on the nursery. Phase 6 sends nothing new off the device apart from the optional, detail-free reminder alert above; care data travels only between the nursery and your phones over the same encrypted connection as the video. Versions since `2026.12.04-3` send nothing new off the device: the Connection details panel and the diagnostic summary are computed on the phone, the nursery's version is sent only to paired phones, and preferences stay on the device that set them. When someone shares a Lullo link in a messaging app, that app may fetch the page's preview image and title from GitHub Pages; the part of an invite link after `#` (room and invite) is never sent to any server, including GitHub. A test copy in a `/preview/` folder keeps its data separate from the live app. Changes are recorded in `CHANGELOG.md` and the repository history.
