# Moving Lullo to a new address (Phase 9)

16 December 2026. **Not started.** Families keep using `https://jaimeew7675-boop.github.io/lullo/` until the new setup has been verified on real devices and the owner approves the move. The old address keeps working throughout and for at least 30 days afterwards.

Lullo is not a medical device and does not monitor breathing. During a move, keep the usual supervision: a device being set up again is not monitoring.

## Why a new address means setting devices up again

Browsers keep each site's data separately, by address (origin). A page at a new address can't read anything the old address stored, and Lullo is built so that nothing secret ever leaves the device. So:

| What | Where it lives | Moves? | How |
|---|---|---|---|
| Device keys (ECDSA, private key non-extractable) | IndexedDB of each device | **No, by design** | The new address makes new keys. Private keys are never exported, not even to a file |
| Pairings (paired phones, roles, expiries), invitations, duty | Nursery `localStorage` | No | Invite each phone again from the new nursery |
| Room code | Nursery | No | The new nursery gets a new one |
| **Care history** (feeds, sleep, diapers, growth, milk, timers, reminders, routines, detected episodes) | Nursery IndexedDB (authoritative) | **Yes** | Nursery dashboard › **Back up** (a JSON file) on the old address, then **Restore** on the new one. Tested: every entry comes back, each under its own baby |
| Baby profiles | Nursery | **Yes, with the backup** | The backup names the babies; Restore adds them (up to 6, never one deleted on the new nursery) |
| A phone's copy of care history, offline queue, conflicts | Phone IndexedDB | Not needed | The phone gets its copy from the new nursery after pairing. **Sync any queued entries first**: open the phone on the old address while connected, until nothing is waiting |
| Sound analysis room profile and feedback examples | Nursery `localStorage` (`lullo-sa`) | No | It is relearned. Detected episodes themselves are in the care backup |
| Preferences (theme, text size, cards, favourites, Nightstand) | Each phone | No | Set them again (a minute) |
| ntfy topic | Phone | No | The new address makes a new topic: subscribe to it in the ntfy app, and unsubscribe from the old one |
| Web Push permission and subscription | Each browser, per address | No | Turn on Lullo notifications on the new address (on iPhone and iPad: in the new Home Screen app) |
| Home Screen app | Per address | No | Add the new address to the Home Screen and remove the old icon. On iOS, a Home Screen app has its own storage, so it is paired as its own device |
| Several cameras (slots) | Phone | No | Add each nursery again |

Nothing is deleted from the old address by the move. Care history stays there until someone clears it.

## What the owner does

1. **Verify the new address first**: staging and production checks (`docs/INFRASTRUCTURE_DEPLOYMENT.md`), plus device tests 1–15 in `docs/MANUAL_DEVICE_TESTING.md` on a real iPad and iPhone at the new address.
2. **Announce it on the old address.** Add `"moved": "https://<new address>/"` to the old site's `lullo-config.json` (through a pull request to `main`). Each device then shows "Lullo has a new address" with the steps below, at most once a day. **It never redirects**: a monitoring session is never interrupted. Only an `https` address on another origin is accepted (tested).
3. Keep the old address working for at least 30 days. Then decide whether to leave it with the notice, or replace it with a page that only explains the move.

## What each family does (the notice shows these steps)

1. **On the nursery, at the old address:** open the dashboard and tap **Back up**. Keep the file private: it is the baby's care history, unencrypted. Don't send it by email or chat.
2. **On each phone, at the old address:** make sure nothing is waiting to sync (Care shows no "waiting" count).
3. **On the nursery:** open the new address, set it up (Allow camera and microphone…), then dashboard › **Restore** and pick the file.
4. **Invite each phone again** from the new nursery (QR code or typed code), Accept each request, and set roles and babies again.
5. **On each phone:** turn on Lullo notifications or ntfy alerts again, and send a test.
6. When everything works: Remove all phones and Delete all Lullo data on the **old** address, if you want the old copies gone.

## What is not done for you, on purpose

- **No key or pairing transfer.** Moving a private key through a file, a link or a server would weaken the whole security design (`docs/SECURITY_ARCHITECTURE.md`). Setting devices up again takes a few minutes.
- **No silent copy of care history.** It moves only through the backup file, which the family chooses to make and restore. It is never uploaded anywhere.
- **No automatic redirect.** A redirect could interrupt monitoring at night. The notice waits until someone is looking.

## Tested (local, `tests/infra.py migrate`)

- A nursery at an "old" address (another port, so another origin) holding entries for two babies makes a backup.
- The backup holds no keys, no pairing data and no device ids.
- A nursery at the "new" address restores every entry, with each baby's entries under that baby.
- The new address has its own device key and no paired phones.
- A `moved` value that isn't https is ignored. A valid one shows the notice with a `noopener noreferrer` link, never redirects, and "Not now" hides it for a day.

Not tested on real devices. `docs/MANUAL_DEVICE_TESTING.md` test 15 covers the move on an iPad and an iPhone.
