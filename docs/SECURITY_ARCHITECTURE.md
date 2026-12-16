# Lullo security architecture

This describes how Lullo protects the nursery, as built in version `2026.12.04-3`. It is written to match the code in `index.html`. If they differ, the code is right and this file needs fixing.

Lullo is not a medical device and does not monitor breathing.

## Components

| Part | Where it runs | Trust |
|---|---|---|
| Nursery | The browser on the iPad, tablet or computer in the nursery | Trusted. Whoever can touch it can manage everything. |
| Phones | Caregivers' browsers | Trusted only after they prove a key that the nursery has accepted, and only for their role. |
| PeerJS cloud (`0.peerjs.com`) | Third party | Not trusted. Used only to find the other device and pass connection set-up messages. It can see who connects to whom and when, and could try to swap connection details (a man-in-the-middle). The authentication below defeats that. |
| STUN / TURN relays | Third party (Google STUN, PeerJS TURN, or the parent's own relay) | Not trusted. A relay forwards encrypted media it cannot read. |
| ntfy.sh | Third party, opt-in | Not trusted with anything but the text "Crying in the nursery" and a random topic. |
| GitHub Pages | Serves the app | Trusted to serve the code. Libraries are integrity-checked; the page itself is not (see limitations). |

## Identities and keys

- Every device makes an **ECDSA P-256 key pair** with WebCrypto the first time it is used. The private key is created **non-extractable** and kept in IndexedDB (`lullo` database, `keys` store). Page script can use it to sign, but cannot read or export it. In private browsing, where IndexedDB refuses, the key lasts only for that visit.
- A device's **id** is the first 96 bits of SHA-256 of its public key, written in base64url (16 characters). Ids are never taken from what a device says about itself.
- The nursery keeps a list of accepted devices (`lullo-devs`): public key, name, role, expiry, date added, last seen.
- A phone keeps the nursery's public key, pinned when it paired (`lullo-pair`: room code, nursery key, role, expiry).

No custom cryptography: only WebCrypto ECDSA P-256 with SHA-256, HMAC-SHA-256 and SHA-256, and `crypto.getRandomValues`.

## Room code and invitations

- The **room code** (12 characters from a 31-symbol alphabet, about 59 bits) is only an address: the nursery's PeerJS id is `lullo-<code>`. Knowing it lets someone knock on the door, not come in.
- An **invitation** is made on the nursery (or by an owner's phone). It has:
  - a long secret (26 characters, about 129 bits), carried in the QR code and invite link;
  - a short code (10 characters, about 49.5 bits) to type by hand;
  - a role, an expiry (10 minutes), and a single use.
- The invite link is `https://…/lullo/#r=<room>&i=<secret>&f=<nursery id>`. The part after `#` is never sent to any server. The phone removes it from the address bar as soon as the page opens.
- Random codes use rejection sampling (bytes 248–255 are discarded), so every symbol is equally likely.

## Pairing and reconnection handshake

Every connection, first pairing or reconnection, runs the same handshake over the PeerJS data channel (JSON serialization only):

1. **Nursery → phone:** `chal {v:2, n: 16 random bytes, pk: nursery public key}`. Protocol version 2 (from 2026.12.06) means media is held back until each call is verified (see Media binding). A phone refuses a nursery that offers another version and says the nursery needs updating; the nursery refuses an older phone with `deny {why:'update'}`, which does not count towards the lockout.
2. The phone checks the nursery key:
   - paired before: it must equal the pinned key;
   - QR invite: its id must equal `f` from the link;
   - typed invite: accepted for now, but the nursery must prove it knows the invite in step 4.
   If the check fails, the phone sends nothing at all.
3. **Phone → nursery:** `auth {v:2, n: phone nonce, pk, sig, name, inv?}` where
   `T = "lullo-auth-1|" + room | nursery nonce | phone nonce | nursery key | phone key | nursery DTLS fingerprint | phone DTLS fingerprint`,
   `sig = ECDSA(phone key, "P|" + T)` and, when pairing, `inv = HMAC(invite secret, "INV|" + T)`.
4. The nursery recomputes `T` from its own view of the connection and verifies the signature. Then:
   - **known device, not expired:** admitted;
   - **new device with a valid, unused, unexpired invite:** the invite is used up and the device waits for **Accept** on the nursery (or an owner's phone). At most 3 can wait, each for up to 2 minutes (the phone gives up on its own after 2.5 minutes, so a fake nursery can't keep it waiting);
   - anything else: `deny` and the connection is closed.
   On admission the nursery sends `ok {sig: ECDSA(nursery key, "N|" + T), role, exp, id, pv?}`, with `pv = HMAC(invite secret, "NINV|" + T)` after an invite.
5. The phone verifies the nursery's signature (and `pv` for a typed invite) before it trusts anything. Only then does it send its settings, ntfy topic or name changes, or accept media. Messages that arrive on that connection during the check (the nursery's `hello`, `info`, `qi`…, sent right behind `ok`) are held, at most 60, and handled in order only if the check passes; otherwise they are dropped (F35, since `2026.12.16-4`; before, they were dropped either way and the phone could show Quiet while the nursery cried).

Why this resists the attacks in the threat model:

- **Replay:** both nonces are fresh, so an old `auth` or `ok` doesn't verify.
- **Relay / man-in-the-middle through the signalling server:** `T` includes both DTLS certificate fingerprints of this data channel. A man-in-the-middle has different fingerprints on each side, so the signatures don't verify.
- **Spoofing a caregiver:** the id comes from the key, and the key must sign. Copying a public key is useless.
- **Fake nursery:** it can't sign with the pinned key, so the phone sends nothing beyond its own signed `auth` (which reveals no secret) and keeps the lost-connection alarm going.

Before authentication the nursery sends only `chal`, `wait` and `deny`. Any other message from an unauthenticated device closes the connection. An unauthenticated connection gets one `auth` attempt and 10 seconds. At most 4 can be open; when they are full, the oldest is dropped so a newcomer (such as a paired phone reconnecting) still gets in.

## Media binding

Video and talk-back are separate WebRTC connections (PeerJS calls). After a call connects, the side that placed it sends `mfp {id, l, r}` (its own and the other side's DTLS fingerprint for that call) over the authenticated data channel. The receiver compares them with what it sees and, on a match, echoes `mfp` back with its own view:

- **No media before verification (protocol 2):** the caller places the call with its tracks detached (`RTCRtpSender.replaceTrack(null)`), so the camera, microphone or talk-back microphone sends **no media at all** until the other side has confirmed the fingerprints. Only after the confirming `mfp` echo does the caller attach the real tracks. If the fingerprints don't match, the call is closed and nothing was ever sent. A hostile signalling server that answers a call itself therefore receives no audio or video (`attacks`: 0 media bytes before verification). Before 2026.12.06 the first packets could flow before the check (F25).
- the phone shows the nursery's video only after a match, and drops the call otherwise;
- the nursery plays talk-back only after a match, only from a device with talk permission, only while that device holds Talk, and for at most 60 seconds at a time. The phone pings every second while talking; if those stop for 3.5 s (the phone vanished), the nursery stops talk-back and resumes cry detection after 3 s (F24).

The nursery only places a video call to an authenticated phone. It answers calls only from authenticated phones with talk permission. The phone answers calls only from the nursery's id and only after authentication.

## Roles

Permissions are checked on the nursery for every message. Hiding buttons on the phone is only a convenience.

| Capability | Owner | Parent | Babysitter (Parent for 12 h) | Viewer |
|---|---|---|---|---|
| Video, sound, status, sound level, movement | yes | yes | yes | yes |
| History and care log | yes | yes | yes | no |
| Talk-back | yes | yes | yes | no |
| Sounds, volume, timer, night light, sensitivity, auto-soothe, camera switch | yes | yes | yes | no |
| Log entries (including Log earlier and Edit: `log {k,at}`, `edlog`), on duty, locked-phone alerts | yes | yes | yes | no |
| Accept, reject and remove phones, make invites, clear care history | yes | no | no | no |
| Pick a baby profile (`prof`) | any baby | allowed babies | allowed babies | no |
| Add, rename, delete babies; choose which babies each phone sees (`pedit`, `pacc`) | yes | no | no | no |

Temporary access ends at its expiry: the nursery removes the device and cuts the session. The nursery device itself always has full control.

## Message validation and limits

- Messages must be plain JSON objects with a known `t`, only known keys, typed and bounded values (`valid()` and the `TO_N` / `FROM_N` schemas). Unknown keys, extra keys, wrong types, non-finite numbers and messages over 1200 characters are dropped.
- Care-log times (`log.at`, `edlog.at`, Phase 5) must be within 60 s ahead and 7 days back; `edlog` only changes an existing entry's kind and time, never who logged it.
- Objects with another prototype, arrays and primitives are dropped. `__proto__` from `JSON.parse` stays an ordinary key and is rejected as unknown.
- Rate limits per connection: 20-message burst, 8 per second; controls 6-burst, 2 per second; night-light changes at most every 1.5 s. More than 100 dropped messages disconnects the device; more than 20 invalid ones too.
- Connection limits: 12 connections, 4 unauthenticated, 3 waiting for approval.
- Failed invite or signature attempts: after 8 in 10 minutes, invite pairing pauses for 1 minute. Known devices can still reconnect.
- History messages stay under the 16 KB JSON limit of the connection library (100 events, 100 movements, 120 log entries).

## Baby profiles (Phase 8)

A nursery can keep up to 6 babies' care histories apart. The nursery enforces it; the phone's switcher and its hidden controls are only a convenience. Details: `docs/CARE_DATA_ARCHITECTURE.md`.

- **Which babies a device may see** (`bpFor`): owners every baby; parents and babysitters their allowed list (missing = every baby, including later ones), kept on the nursery per device id and tied to the time the device was paired; viewers none (they get no care data at all).
- **One active profile per connection** (`p.bp`), chosen only from that list. Every care message is checked against it: another baby's record is refused as `gone` even when its correct id is sent, and the refusal carries no copy of it. `csync` and broadcasts carry only that baby's records, plus the room-level detected episodes and soothing sessions. Refusals are noted in the security log.
- **The profile field (`bp`) stays on the nursery.** It is stripped from everything sent to phones and refused in anything a phone sends.

| Message | Direction | Schema | Needs | Rate limit |
|---|---|---|---|---|
| `prof {id}` | phone → nursery | `id`: `^[a-z0-9]{1,8}$` | `hist` | controls (6, then 2 per second) |
| `pedit {a, id?, n?}` | phone → nursery | `a`: add, ren, del; `id` as above; `n`: a name (`vName`) | `manage` | controls |
| `pacc {id, pr}` | phone → nursery | `id`: device id; `pr`: `null` or 1–6 profile ids | `manage` | controls |
| `profs {list, cur, why?}` | nursery → phone | list of `{id,n}` (at most 6), `cur` a profile id, `why` lowercase word | phones with `hist` | |
| `pacl {list}` | nursery → owners | list of `{id,pr}` (at most 50) | owners | |

- A request for a baby the device may not see is refused and answered with the unchanged list (`why: denied`). An owner's own access can't be restricted (`owner`). The default baby can't be deleted (`dflt`); one can't be deleted while a phone may see only that baby (`only`).
- A deleted baby's id is kept and never reused or selectable again; its records become deletion markers sent only to its phones, which are moved to another baby with a fresh copy.
- Unknown keys, `__proto__` and wrong types are refused as for every message. Existing messages (`devs`, `hello`, `care`, …) gain no keys.
- A phone sends `prof`, `pedit` and `pacc` only after the nursery has sent `profs` in that session, so an older nursery never counts them against it.

## Advanced monitoring (Phase 8)

Details: `docs/MONITORING_ARCHITECTURE.md`.

| Message | Direction | Schema | Needs | Rate limit |
|---|---|---|---|---|
| `qm {m}` | phone → nursery | `m`: auto, low, std, high, audio | `view` | controls |
| `rv` (since `2026.12.16-1`) | phone → nursery | no fields | `view` | its own: ignored before verification, in Audio only, within 15 s of a call, more than once per 20 s, over 6 an hour per connection |
| `qi {m, lv, why}` | nursery → that phone | its own mode, Automatic's level and reason word | any paired phone | |
| `ob {v, k}` | nursery → phones | `v` boolean, `k`: dark or flat | any paired phone | |

- **Quality is per connection.** A phone can change only its own stream; nothing in `qm` names another device. The old `q {v}` is still accepted from older phones.
- **Audio only** detaches the camera track from that phone's call (`replaceTrack(null)`). It is re-attached only through the same `release` step, which runs only after the `mfp` fingerprint echo. So switching back to video never sends a frame on an unverified call (F25 still holds).
- **Rebuilding a frozen video call (`rv`)** closes only the asking phone's own call and places a new one through `callParent`, so it goes through `hold`, the `mfp` echo and `release` like the first call. Nothing is sent before verification (F25), and the quality mode is re-applied. The phone asks only when its frames stopped while sound still arrives and the nursery's camera works, so a rebuild never hides a real camera failure; the "Video frozen" warning stays until frames move.
- **Possible obstruction** is computed on the nursery from its own movement frames. It is a warning only. It never changes states, chimes or alerts.
- **Several nurseries on one phone:** each camera slot (`?slot=2..4`) has its own device key database (`lullo-s<k>`), storage prefix and pinned nursery key. So a nursery never sees another nursery's key, pairing or care data, and removing one camera leaves the others untouched. Only preferences, the phone name and a list of room codes and names are shared.
- **All cameras (grid):** each tile is the normal app in a same-origin frame, with its own handshake, alarms and lost-connection detection. The CSP's `frame-src` is `'self'` (it was `'none'`). The frame guard lets a `?tile=1` page run only when its parent is the top-level Lullo page on the same origin and path (F33). Any other framing is still refused. Tiles and the grid talk by `postMessage`, checking the origin and the source window. A tile reports only state words and a flag that a camera is paired, never codes, keys or care data.

## Revocation

- **Remove** (nursery or owner phone): the device is forgotten, its ntfy topic and duty are removed, and its open session is closed at once.
- **Remove all phones**: forgets every device, every topic and every invite, **changes the room code** and restarts the nursery's connection, so old links point nowhere.
- **Expiry**: temporary devices are removed when their time ends.
- A removed device's key is no longer accepted, so it cannot come back without a new invite and approval.

## Browser hardening

- **Content-Security-Policy** (meta tag): `script-src 'self' 'sha256-…'`, so only the page's own inline script (by hash) and same-origin files run. Injected inline scripts and event-handler attributes are blocked. Styles work the same way: `style-src 'self' 'sha256-…'` allows only the page's own `<style>` block, so injected `style` attributes and `<style>` elements are ignored (the app sets dynamic styles through the CSSOM, which CSP allows). `tools/csp-hash.py` updates both hashes and `tests/run.sh` refuses to run with a stale one.
- **Libraries are vendored** in `vendor/` (byte-identical to the npm packages) and loaded with SRI `integrity` hashes. **Fonts are self-hosted** in `fonts/` (SIL Open Font License). The app contacts no CDN or font service.
- **Clickjacking:** the page refuses to run inside another site's frame (body stays hidden and the page is cleared). GitHub Pages can't send `X-Frame-Options` or `frame-ancestors` headers, so this script check is the protection. The only exception is a camera tile of All cameras (see Advanced monitoring).
- **Referrer:** `no-referrer`.
- **Secrets out of URLs:** invite secrets travel in the fragment and are removed at once; the old `?room=` links are stripped and no longer pair.
- **Test hooks** (`window.__lullo`, `?peer=`) exist only on `localhost` / `127.0.0.1` pages.

GitHub Pages can't set response headers, so these are **not available**: `Permissions-Policy`, `frame-ancestors`, `X-Content-Type-Options`, HSTS preload choices, COOP/COEP. To get them, Lullo would have to be served from a host that can set headers (for example Cloudflare Pages or Netlify in front of the same files). That is an owner decision.

## Health and reliability

- The nursery sends `hb {cam, mic, vis, bat, chg}` every 2 seconds. The phone shows **Sound unavailable** instead of "Quiet" when the microphone has stopped, warns when the camera stops, when the nursery page isn't on screen, and when the nursery battery is low (where the browser reports it). It chimes when monitoring becomes degraded.
- The phone watches its decoded frame count: no new frames for 6 seconds, or no verified video call for 8 seconds while connected, shows **Video frozen** and greys the picture with a "Not live" label. The same label shows while reconnecting, so a still image is never presented as live.
- Connection states on the phone: Connecting, Authenticating, Waiting for approval, Connected, Degraded, Reconnecting, Not connected, Monitoring interrupted, Can't hear the nursery. Settings › Connection details shows the link, direct or relayed path, round trip, frames, packet loss and the nursery's version (`info.ver`), all from the phone's own view; nothing extra is collected or sent anywhere.
- **Signalling outages (F26):** the PeerJS server is needed only to set up connections. If it drops, the nursery and phones keep their live peer-to-peer connections and reconnect to the server in the background (every 5 s; 8 s after `unavailable-id`). Before 2026.12.06 a signalling outage destroyed the session (`outage` test group). While the server is unreachable, new calls (a camera change, talk-back) can't be set up: the nursery places video calls again when it reconnects, and the phone's Talk says it isn't available meanwhile.
- Updates never reload a device that is monitoring or watching.

## Locked-phone alerts (ntfy)

- Topics are `lullo-` + 26 random characters (about 129 bits), made on the phone. **New topic** replaces it.
- Only authenticated devices with alert permission can register a topic. A device's topic is deleted when it is removed or expires. Topics are never sent to other phones.
- Alerts are rate-limited (once a minute while crying). The text is fixed: "Crying in the nursery".
- Each phone sees only **its own** alert status (`info.push`: on/off, time, handed to ntfy or failed, test or real); never another phone's. It says plainly that delivery to the phone can't be confirmed. A failed alert is retried once after 15 s.
- **Send a test** asks the nursery (message `ptest`, permission `push`, one per 30 s) to send a test through the same path as real alerts, so a passing test also proves the nursery can reach ntfy.

## Physical safety

- Volume: 100% in the app is 70% of full output gain, and new nurseries start at 40%. This does not guarantee a safe sound level; the speaker and device volume matter.
- Sounds fade in. Sound commands are rate-limited. Night-light brightness fades over 1.5 s, and phones can change the light at most once every 1.5 s, so it can't be made to flash quickly (colour changes themselves are not faded).
- Talk-back stops on release, when the phone disconnects, when the phone leaves the page, and after 60 seconds. The phone releases its microphone 30 seconds after the last talk.
- Safe placement: keep the nursery device and its cables at least 1 m (3 ft) from the crib and out of reach.
