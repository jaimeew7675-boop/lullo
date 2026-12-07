# Lullo privacy notice

Lullo is a baby monitor that runs in the browser. It has no accounts, no analytics, no advertising and no tracking, and it never stores or relays video or sound on a server.

Lullo is not a medical device and does not monitor breathing. It does not prevent SIDS and does not replace an adult checking on the baby.

## What stays on your devices

| Data | Where | How long |
|---|---|---|
| Live video and sound | Sent directly between the nursery and your phones, encrypted (WebRTC DTLS-SRTP). Not recorded. | Only while you watch. Photos you take with the Photo button are saved on your phone. |
| Cry, fuss and movement times | Nursery device (`localStorage`) | 24 hours |
| Care log (feeds, diapers, sleep, who logged them) | Nursery device | 7 days |
| Paired phones (public key, name, role, expiry, last seen) | Nursery device | Until removed, expired or "Remove all phones" |
| Device key pair | Each device, IndexedDB, private key non-extractable | Until "Delete all Lullo data" or the browser's site data is cleared |
| Room code | Nursery and paired phones | Until "Remove all phones" changes it |
| Phone settings: your name, alert sound, data saver, movement alerts, ntfy topic, relay server address/user/password | That phone only | Until you change or delete them |
| Appearance and layout (theme, text size, Home cards, favourite sounds, Nightstand), connection losses this phone saw | That phone only | Preferences until you change or delete them; connection losses 24 hours |

Lullo does not encrypt `localStorage` or IndexedDB itself. They are protected by your device's lock screen and your browser profile. Anyone who can use your unlocked device can open Lullo as you.

## What leaves your devices

| Service | Why | What it sees |
|---|---|---|
| **GitHub Pages** (jaimeew7675-boop.github.io) | Serves the app. | Your IP address and browser when you open or update Lullo. No pairing codes: invite secrets stay in the part of the link after `#`, which browsers never send. |
| **PeerJS cloud** (0.peerjs.com) | Lets the two devices find each other. | Device ids (including the room code), IP addresses, connection times and connection set-up data (network addresses and encryption fingerprints). Never video, sound, history or settings. |
| **STUN** (Google) and **TURN relay** (PeerJS, or your own if you set one) | Helps devices connect through home routers and mobile networks. | IP addresses and traffic volume. A relay forwards encrypted media it cannot read. |
| **ntfy.sh** (only if you turn on Locked-phone alerts) | Sends a notification to your locked phone. | The nursery's IP address, your random topic and the text "Crying in the nursery" (or "Still crying after 3 minutes", or a test message when you tap Send a test). Anyone who knows your topic can read those alerts, so keep it private. Use **New topic** to replace it. ntfy accepting an alert doesn't prove it reached your phone. |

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
- **Clear care history:** nursery screen → Clear care history.
- **Delete everything on a device:** "Delete all Lullo data on this device / phone" under Delete data. Removing a phone's data doesn't remove it from the nursery's list; remove it there too.

## Children's data

Lullo is used by parents and caregivers. It has no accounts and collects no personal data on any server. Data about the baby (cry times, care log) stays on the nursery device and on phones you have accepted.

## Changes

This notice describes version `2026.12.06-8` (live since 7 December 2026). Versions since `2026.12.04-3` send nothing new off the device: the Connection details panel and the diagnostic summary are computed on the phone, the nursery's version is sent only to paired phones, and preferences stay on the device that set them. When someone shares a Lullo link in a messaging app, that app may fetch the page's preview image and title from GitHub Pages; the part of an invite link after `#` (room and invite) is never sent to any server, including GitHub. A test copy in a `/preview/` folder keeps its data separate from the live app. Changes are recorded in `CHANGELOG.md` and the repository history.
