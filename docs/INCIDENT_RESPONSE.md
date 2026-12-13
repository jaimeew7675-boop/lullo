# What to do if you suspect unauthorized access

## Signs

- The nursery screen says more phones are watching than you expect, or the **Paired phones** list has a phone you don't recognise.
- Someone is **asking to join** that you didn't invite.
- Sounds, the night light or talk-back happen that nobody in the house started.
- A phone shows "This isn't the nursery this phone paired with" or "couldn't prove who it is". Something answered as your nursery and the phone refused it; this can also mean the nursery's data was deleted.

## Right away (nursery device)

1. Tap **Remove all phones**. Every phone is cut off, every alert topic is dropped, unused invites stop working, and the room code changes. Old links and QR photos stop working.
2. If you only distrust one phone, tap **Remove** next to it instead. It is cut off at once.
3. Tap **New invite** and pair your own phones again. Accept only devices whose number (shown on the phone while it waits) you can match.

If you can't reach the nursery screen, an owner's phone can remove phones under Settings → Phones and access.

## Then

- On each of your phones: Settings → Locked-phone alerts → **New topic**, and subscribe to the new topic in ntfy. Unsubscribe from the old one.
- If a phone was lost or stolen: remove it on the nursery. Its key stops working at once.
- If you set up your own relay (TURN) server, change its password.
- If you think the nursery device itself is compromised: on it, **Delete all Lullo data**, update the operating system and browser, then start again. Every phone needs a new invite.

## To stop monitoring safely

- Nursery: **Turn off nursery** stops the camera and microphone and disconnects every phone. Closing the tab does the same.
- Phone: Settings → **Disconnect**.
- To leave no data behind, use **Delete all Lullo data** on each device. A removed phone must also be removed from the nursery's list.

Have another way of hearing the baby while you sort it out.

## For the maintainer: a vulnerability in Lullo itself

1. Confirm it in a local test (`tests/run.sh`, attacker page `tests/attacker.html`). Don't test against real families.
2. Fix it on a branch, add a regression test, run the full suite, bump `VER`, run `tools/csp-hash.py`, and open a pull request. Wait for the required checks to pass (`docs/RELEASE_CHECKLIST.md`).
3. Release by merging the pull request into `main` (no direct pushes; `docs/BRANCH_PROTECTION.md`). Idle devices update within 10 minutes. Devices that are monitoring update when the session ends (they show an update banner).
4. If pairing must be invalidated for everyone, raise the storage version in `index.html` (`sv`). Devices then discard old pairings when they update.
5. If the GitHub account or repository may be compromised: change the password, check 2FA and active sessions, review recent commits to `main` and the Pages settings, and redeploy a known-good commit.
6. Record the issue, fix and affected versions in `docs/THREAT_MODEL.md` and `CHANGELOG.md`.
7. If the PeerJS cloud may be compromised: Lullo's handshake and media hold-back (protocol 2) keep a hostile signalling server from watching, but it can block connections. Consider a self-hosted signalling server (`docs/INFRASTRUCTURE_OPTIONS.md`), with the owner's approval.
8. If an ntfy topic may be exposed: tell parents to tap **New topic** on their phones and subscribe again.
