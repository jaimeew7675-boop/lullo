# Phase 10 handoff: native apps

**Superseded (23 December 2026):** Phase 10 built the apps. See `docs/NATIVE_ARCHITECTURE.md` for what exists. This page is kept as the plan that Phase 9 handed over; where they differ, the architecture page is right.

16 December 2026. Phase 9 prepared the ground for native iOS and Android apps. **It did not start them.** This page lists what exists, what Phase 10 must build, and the rules that carry over.

Lullo is not a medical device and does not monitor breathing. A native app must say this too, and must keep the safe-placement advice: at least 1 m (3 ft) from the crib, cables out of reach.

## What already exists (in `services/`, version `api: 1`)

| Piece | Where | State |
|---|---|---|
| Versioned API | `/v1/…` (`services/src/server.js`); `GET /v1/` answers `{api:1,ice,push,ntfy}` | Used by the web app in Phase 9 |
| Signed requests | `services/src/auth.js`: token `1.<ms>.<public key>.<signature>`, message `lullo-svc-1|purpose|audience|subject|ts`, ±120 s, used once | Used. A native app signs with the same ECDSA P-256 key it uses for pairing |
| Device registration | `POST /v1/devices` (purpose `register`): `{platform: web|ios|android, app?, push?: {type: apns|fcm, token}}` → `{id, push, api:1}`; `DELETE` removes it | Built and tested (`services/test/api.test.js`). Not used by the web app. Native tokens are stored but answer `stored-not-active` |
| Push providers | `services/src/devices.js` `providers.apns` / `providers.fcm`: `send(target, kind, payload) → {status, accepted, why}` | Interfaces only: answer 501 `not-configured` |
| Alert kinds and texts | `services/src/push.js`: `cry`, `fuss`, `lost`, `rem`, `rtn`, `test`; the server owns every text | Built. A native provider reuses the same kinds and texts |
| Alert capability | Phone subscribes → gets a capability `sid.sk` → sends it to the nursery in `wcap`; nursery sends `{cap,k,e}` | Built for Web Push and the ntfy relay. A native subscription can use the same flow with a new subscription type |
| Private signalling | PeerJS-compatible WebSocket at `/peerjs`, token per connection, room address bound to the nursery key | Built. A native WebRTC stack can speak the PeerJS protocol (JSON over WebSocket: OPEN, OFFER, ANSWER, CANDIDATE, LEAVE, HEARTBEAT, EXPIRE) |
| Short-lived relay credentials | `POST /v1/ice` (purpose `ice`) → `{ice:[…], ttl}` | Built. Native apps fetch them the same way and renew before `ttl` runs out |

## What Phase 10 must build

1. **APNs provider:** token-based auth (`.p8` key, key id, team id) held as a server secret file like `vapid_private`. Use `apns-push-type: alert`, `apns-priority: 10` for `cry` and `lost`, 5 for the rest, `apns-expiration` matching the web `TTL`, a `apns-collapse-id` per nursery and kind. Treat HTTP 200 as **accepted by Apple**, never as delivered. Remove the token on 410 `Unregistered`.
2. **FCM provider:** HTTP v1 API with a service account (OAuth2 access token from a JSON key, server secret). `android.priority: high` for `cry` and `lost`. Remove the token on `UNREGISTERED`.
3. **Critical alerts (iOS):** need Apple's entitlement, granted on request. Ask only if a native app actually needs to sound through Silent mode. Until then, no claim that alerts sound when the phone is silenced.
4. **Native receipts:** a notification service extension (iOS) or `onMessageReceived` (Android) posts the same receipt as `sw.js` (`/v1/push/rcpt`), so "shown on this phone" keeps its meaning.
5. **Key storage:** iOS Secure Enclave (P-256, non-exportable) and Android Keystore (StrongBox where present). The device id stays the first 96 bits of SHA-256 of the raw public key, so the nursery's checks don't change.
6. **Pairing:** scan the same QR (`#r=<room>&i=<secret>&f=<nursery id>`) or type the codes; run the same `chal` → `auth` → `ok` handshake, including the DTLS fingerprints in the transcript (`docs/SECURITY_ARCHITECTURE.md`). The nursery stays the authority for every permission.
7. **WebRTC:** libwebrtc (Google's builds or a maintained package). It must expose the local and remote DTLS fingerprints for the transcript and the `mfp` binding, and must allow `replaceTrack(null)` so the `hold`/`release` order holds.
8. **Background:** iOS doesn't let an app keep listening in the background except during a call (CallKit/PushKit VoIP rules forbid using VoIP pushes for anything but calls). Don't promise background monitoring. Alerts come from the nursery through APNs/FCM. **Correction (Phase 10):** an iOS app may keep running while it is actually playing audio (background mode `audio`), and Lullo's phone app plays the nursery's sound live. That is allowed but never guaranteed: iOS can stop it during calls, under memory pressure, or when the app is swiped away.

## Mobile session auth

There are no accounts and there shouldn't be. A native app authenticates with its device key, as the web app does:
- To the nursery: the pairing handshake (unchanged).
- To the services: signed requests per purpose (unchanged). No sessions, cookies or long-lived bearer tokens.
- If a later need for longer sessions appears (for example many API calls per minute), issue a short-lived (15-minute) token signed by the server after a signed request, bound to the device id, never stored outside the Keychain/Keystore.

## Cross-platform WebRTC notes

- Codecs: H.264 baseline is available everywhere, including iOS hardware. VP8 is the current web default. Let the browser and libwebrtc negotiate; don't force a codec.
- F28: WebKit stalls when asked to scale a sender. A native iOS sender may behave differently: test before allowing Data saver scaling there.
- F34: Playwright's Linux WebKit stops sending video to Firefox at random. The phone's `rv` request rebuilds the call. Keep that recovery in native apps.
- F32/F35: messages can arrive twice or before the `ok` check finishes. Keep `open` idempotent and hold early messages until `ok` is verified.

## Native configuration (to prepare, not done)

| Item | iOS | Android |
|---|---|---|
| Bundle / application id | to choose (needs the owner's Apple Developer account, paid) | to choose (Google Play Console, one-time fee) |
| Push | APNs key (.p8), team id, key id | Firebase project, service-account JSON |
| Permissions | Camera, Microphone, Local Network (if direct LAN paths), Notifications | CAMERA, RECORD_AUDIO, POST_NOTIFICATIONS, FOREGROUND_SERVICE_CAMERA/MICROPHONE for a nursery app |
| Privacy labels | No tracking, no data linked to identity; care data stays on device | Data safety form: same |

Nothing here may be bought or registered without the owner's approval.

## Rules that carry over

- No accounts, ads, analytics or tracking. No server ever sees video or audio.
- The nursery enforces every permission.
- Server acceptance is never reported as delivery.
- No claim of guaranteed locked-screen delivery or background monitoring.
- Sound analysis stays experimental until tested on consented real recordings (`docs/INTELLIGENCE_ACCURACY.md`).
