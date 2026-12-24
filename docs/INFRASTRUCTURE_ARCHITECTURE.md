# Infrastructure architecture (Phase 9)

16 December 2026, app version `2026.12.16-5`, services `1.0.0`. **Nothing here is deployed.** Production is still `https://jaimeew7675-boop.github.io/lullo/` on GitHub Pages, using the public PeerJS server. Moving hosts, buying anything or registering a domain needs the owner's approval (`docs/INFRASTRUCTURE_DEPLOYMENT.md` lists the exact steps and decisions).

Lullo is not a medical device and does not monitor breathing. Nothing in this design changes that, and no service promises delivery or availability.

## In one paragraph

Lullo can now run on its own small set of services instead of the free PeerJS cloud and ntfy.sh, but **only where a deployment asks for it**. A copy of the site that serves a `lullo-config.json` naming the services uses them. Without that file (GitHub Pages today), the app behaves exactly as before. The services handle signalling, short-lived relay (TURN) credentials and alerts. They are one Node.js process (`services/`), plus coturn for the relay, behind HTTPS. **No service ever receives decrypted video or sound, care records, pairing secrets or private keys.** Media stays DTLS-SRTP end to end between the nursery and the phone, whether direct or relayed.

## The pieces and what each sees

| Piece | What it does | Where it runs (proposed) | What it can see | What it never sees |
|---|---|---|---|---|
| **Hosting** | Serves `index.html`, `vendor/`, `fonts/`, icons, `sw.js`, `lullo-config.json`, with real security headers | Cloudflare Pages (preferred) or Caddy on the same server | Visitors' IP addresses, the files they load | Anything inside the app |
| **Signalling** (`services/src/signal.js`) | PeerJS-compatible WebSocket server: relays OFFER/ANSWER/CANDIDATE/LEAVE between devices | Lullo's server (Node.js) | IP addresses, peer ids (`lullo-<room>`, random `p-…`), device public keys, timing, the WebRTC offers/answers (DTLS fingerprints, network candidates) | Media, data-channel messages (pairing, care, alerts), invite secrets |
| **STUN/TURN** (coturn or Cloudflare Realtime TURN) | Helps two devices find a path; relays encrypted packets when no direct path works | coturn on the same server, or Cloudflare | IP addresses, timing, traffic volume, the credential's username (`<expiry>:<device id>`) | Decrypted media |
| **Relay credentials** (`services/src/ice.js`) | Issues TURN credentials that expire (default 6 h) to signed requests | Lullo's server | Device id and IP of the request | Anything else |
| **Alerts** (`services/src/push.js`, `webpush.js`) | Web Push (VAPID, RFC 8291 encryption) and ntfy publishing for phones that turned alerts on; receipts; "can't reach the nursery" watch | Lullo's server | Push endpoints and keys, ntfy topics, which device registered them, alert kinds and times | Care data, names, video, sound. Alert texts are fixed on the server |
| **Native alerts** (`services/src/native-push.js`, Phase 10) | Sends the same alerts to the iPhone and Android apps through Apple (APNs) and Google (FCM). Off until the owner adds their keys | Lullo's server | The app's push token, which device registered it, alert kinds and times | Care data, names, video, sound |
| **Device registration** (`services/src/devices.js`) | Records a device id and platform (Phase 9). The native apps don't need it: they register for alerts at `/v1/push/sub` | Lullo's server | Device id, platform | — |
| **Health and status** | `/healthz`, `/readyz`, `/status.json`, `/status` page, `/metrics` (admin token) | Lullo's server | Counts and timings, no ids | — |
| **Device authentication** | Unchanged: every device's ECDSA P-256 key, pairing invitations, the signed handshake bound to DTLS fingerprints, permissions on the nursery | On the devices | — | — |

Device authentication stays on the devices. The services add **service authentication**: each request is signed with the device's existing key, so the server knows "this is device X" without accounts and without learning anything about the family.

### Trust boundaries

```
 nursery (browser) ──signed WebSocket──► signalling ◄──signed WebSocket── phone (browser)
        │   ▲                              (offers/answers only)                 │  ▲
        │   └────── DTLS-SRTP media and DTLS data channel, end to end ───────────┘  │
        │                (direct, or through TURN as opaque packets)                │
        ├──signed POST──► relay credentials (expire)                                │
        ├──capability──► alerts ──► push service (Apple/Google/Mozilla) or ntfy ───┘ (notification)
        │                      ◄── receipt from the phone's service worker
```

A compromised server can deny service, see who talks to whom and when, and send the fixed alert texts to registered phones. It **cannot** read media or data messages, pass itself off as a paired nursery (phones pin the nursery's key), pair a new phone (that needs an invitation and the nursery's Accept), or read care records. These are the same limits as the public PeerJS server today, with fewer third parties.

## Service authentication: signed tokens

Every request that names a device carries a token made with that device's own key (`services/src/auth.js`, `svcTok` in `index.html`):

```
token   = "1." + ts + "." + base64url(raw public key) + "." + base64url(ECDSA P-256 signature)
message = "lullo-svc-1|" + purpose + "|" + audience + "|" + subject + "|" + ts
```

- **purpose**: `signal`, `ice`, `push-sub`, `push-del` or `register`. A token for one purpose fails for any other.
- **audience**: the service's public origin (`PUBLIC_ORIGIN`). A token for staging fails on production.
- **subject**: the peer id for signalling; the SHA-256 of the body for POSTs (a token can't be moved to another body); the subscription id for `push-del`.
- **ts**: accepted for ±2 minutes, and **each signature only once** (replay cache; when full of live entries it refuses rather than forgets).
- The device id is the app's own: the first 96 bits of SHA-256 of the public key.
- After 10 failed handshakes from one address, the signalling server stops checking tokens from it for a while (one attempt every 5 s). A bug in this lockout was found and fixed during Phase 9 testing (`docs/PHASE_9_TEST_RESULTS.md`).

No accounts, no passwords, no cookies. The private key stays non-extractable in the browser.

## Signalling (`services/src/signal.js`)

PeerJS 1.5.5 speaks to it unchanged: `wss://<api host>/signal/peerjs?key=lullo&id=<id>&token=<signed token>`.

- **Origin check**: only `APP_ORIGINS` may open a socket. Wrong key → `INVALID-KEY`. Bad id → `Invalid id`.
- **Authentication**: the token must be for purpose `signal` and subject = the id. One use only.
- **Room addresses are bound to a device key** (peer-id impersonation fix). The first key to use `lullo-<room>` owns it. The binding is stored as an HMAC of the id under a per-installation salt and renewed on each use; it expires after 45 days unused. Another key gets `ERROR lullo-bound`, **even while the nursery is offline**. On the public PeerJS server, anyone who knew a room code could squat it while the nursery was away (phones refused the squatter and kept alarming, but the nursery couldn't come back until the squatter left). The same key replaces its own stale socket at once (close code 4000), so a reloaded nursery is back in about a second, where the public server made it wait up to a minute (`unavailable-id`).
- **If a nursery's key changed** (storage cleared), its old room address can't be reclaimed. The nursery sees `lullo-bound`, makes a new room code, and needs new invitations. Phones paired with the old key would have had to pair again anyway.
- **Phone ids** are random (`p-` + 20 characters). Another key using a connected phone's id gets `ID-TAKEN`.
- **Relaying**: only OFFER, ANSWER, CANDIDATE and LEAVE. The server sets `src` itself, so a client can't claim to be another peer. Unknown keys are dropped. Server-only types (OPEN, ID-TAKEN, EXPIRE) can't be sent by clients.
- **Absent peers**: messages are held at most 5 s (50 per destination, 20,000 in all), then the sender gets `EXPIRE` (PeerJS's "peer unavailable").
- **Limits**: at most `SIGNAL_MAX_CLIENTS` sockets (5,000 by default) and 20 per IP address. 20 messages/s with bursts of 120 per socket; 50 bad or over-limit messages close the socket. 64 KB per message. Sockets that are silent for 60 s are closed (PeerJS sends a heartbeat every 5 s).
- **Discovery is off**: `GET /signal/lullo/peers` answers 401. `GET /signal/lullo/id` gives a random `p-` id, rate-limited.
- **Graceful shutdown**: SIGTERM stops new sockets, tells every client "restarting" (close 1001) and exits within 10 s. Live calls keep running peer to peer. Clients reconnect with a fresh signed token once the server is back (`reconn`), spaced at least 2.5 s apart.
- **What it keeps**: the bindings file (HMAC of the id, device id, day). Nothing else is written. Logs carry hashed references (`ref()`), never ids or tokens, and IP addresses reduced to /24 (IPv4) or /48 (IPv6).

## Relay (TURN)

- **Direct first.** Every connection tries a direct path (host and STUN candidates) first; the relay is used only when that fails. Nothing in Lullo forces relaying.
- **Credentials come from the service, never from the page's code.** The app asks `POST /v1/ice` (signed, purpose `ice`).  Credentials last `TURN_TTL` (default 6 hours; 1 minute to 48 hours). It caches the answer and renews it at half its life, handing the new list to the live PeerJS instance so new connections use it. A call already in progress keeps its allocation; coturn checks expiry only when an allocation starts.
- **coturn** (`TURN_PROVIDER=coturn`): the TURN REST API. Username `<expiry>:<device id>`, password `base64(HMAC-SHA1(secret, username))`. `TURN_SECRETS` lists the current secret first and older ones after, so a secret can be rotated without breaking anyone (tested). The production config (`deploy/coturn/turnserver.conf`) refuses to relay to private, loopback, link-local and metadata addresses (tested), and has per-credential and total quotas and per-session and server-wide bandwidth caps.
- **Cloudflare Realtime TURN** (`TURN_PROVIDER=cloudflare`): the service calls Cloudflare's `generate-ice-servers` with its own API token (which never reaches a browser) and the TTL. It drops port-53 URLs (blocked by many browsers). If Cloudflare fails, the answer falls back to STUN only (`degraded:true`).
- **Cost controls**: `TURN_RELAY=off` hands out STUN only (a budget kill switch that needs no restart of coturn); `TURN_MAX_PER_DAY` caps credentials per day; 30 per device and 120 per IP per hour.
- **Diagnostics**: the phone's Connection details show "Signalling: Lullo's own server (host)", "Relay credentials: From Lullo's service, renewed …", and whether the live path is direct or relayed (from its own `getStats`). The services probe coturn with a STUN Binding request every 30 s; `/status.json` shows `relay: up/down/off`.
- **A parent's own relay** (Settings › Monitoring › Own relay) still works and is added to the list.

## Alerts (`services/src/push.js`)

**Why this changed now:** ntfy.sh **refuses alerts published from web pages** (HTTP 403, seen in the browser as a CORS error), with or without a token. This was checked on 16 December 2026: a POST to `https://ntfy.sh/` with the production page's `Origin` was refused, the same POST without an `Origin` was accepted, and the `ntfy` test group failed 4 checks with CORS errors. **Locked-phone alerts from the production nursery to ntfy are therefore not being delivered** (finding F36 in `docs/THREAT_MODEL.md`). The fix is to publish from Lullo's own server, which this phase adds. It reaches families only once the services are deployed.

**Capability model.** A phone registers its own subscription with the service (signed with its key) and gets back a **capability** `sid.secret` (16 + 32 base64url characters). It hands the capability to the nursery over the authenticated data channel (new message `wcap`, `NEED` push). The nursery stores capabilities per device id and calls `POST /v1/push/send {cap, k, e}` with only an **alert kind** and an **event id**. The **server owns every text**, so a nursery (or anyone holding a capability) can only send one of these:

| Kind | Text | TTL | Urgency | ntfy priority |
|---|---|---|---|---|
| `cry` | Crying in the nursery | 5 min | high | 5 |
| `fuss` | Fussing in the nursery (only phones that ask for it, at most every 10 min) | 2 min | normal | 3 |
| `lost` | Lullo can't reach the nursery. Check the nursery device. | 15 min | high | 5 |
| `rem` | Care reminder from Lullo. Open Lullo to see it. | 1 h | normal | 3 |
| `rtn` | Routine reminder from Lullo. Open Lullo to see it. | 1 h | normal | 3 |
| `test` | Test alert from your nursery: locked-phone alerts are set up. | 5 min | normal | 4 |

- **Web Push**: VAPID (ES256 JWT, audience = the push service's origin, 12 h), payload encrypted with RFC 8291 `aes128gcm`, `TTL`, `Urgency` and a `Topic` per kind (a newer alert of the same kind replaces an undelivered older one). Endpoints are accepted only on allow-listed push hosts (`fcm.googleapis.com`, `updates.push.services.mozilla.com`, `*.push.apple.com`, `*.notify.windows.com`) over HTTPS: no request to arbitrary URLs. A 404/410 from the push service deletes the subscription.
- **ntfy**: the server POSTs to `NTFY_BASE` (ntfy.sh, or your own ntfy server, with an optional token). No browser `Origin`, so ntfy accepts it. Topics stay random per phone and are stored only on the service and the phone.
- **Server acceptance is not delivery.** The status the phone shows says exactly which: "accepted by the push service, not confirmed on this phone yet", "shown on this phone" (once the phone's service worker reports a **receipt** after displaying it), or "handed to ntfy; ntfy can't confirm delivery". Nothing claims guaranteed delivery on a locked screen.
- **Dedupe**: one alert per (subscription, kind, event id) for 10 minutes; a retry after a failure goes out. **Limits**: 60 per subscription per hour, 5 subscriptions per device, subscriptions expire after 90 days unused.
- **"Lullo can't reach the nursery"**: while monitoring, the nursery renews a 3-minute watch every minute. If renewals stop (power cut, network loss, closed tab, crash) the service sends each watching phone **one** `lost` alert. Turning the nursery off cancels the watch. Tested in real time: the alert arrived 185 s after the nursery vanished, once.
- **Revocation**: turning Lullo notifications off deletes the subscription at the service, unsubscribes in the browser and unregisters the service worker. Remove (one phone) and Remove all phones on the nursery revoke that phone's capabilities at the service. Delete all data does both.
- **`sw.js`** handles only `push` and `notificationclick`. It has no `fetch` handler and no cache, so it can't change how the app loads. It labels an alert that arrives late as an earlier alert.
- **iPhone and iPad**: Web Push works only in a Home Screen app (iOS/iPadOS 16.4 or later), after the parent taps to allow. A Home Screen app has its own storage, so it must be paired. The app says so. **Not tested on a real iPhone or iPad.**
- **The old path is kept**: where no services are configured, the nursery still POSTs to ntfy.sh from the browser as before (now refused by ntfy.sh, see above), and the phone shows a warning that ntfy.sh may refuse these alerts.

## Security headers

`tools/build-site.py` writes `_headers` (Cloudflare Pages and Workers) and `headers.caddy` (self-hosted) with:

| Header | Value | Why |
|---|---|---|
| `Content-Security-Policy` | Same policy as the meta tag, with `connect-src` narrowed to the page and the configured services (no `0.peerjs.com` or `ntfy.sh` when private services are set), `worker-src 'self'` only with push, and **`frame-ancestors 'self'`** | `frame-ancestors` can only be sent as a header. `'self'` keeps the All cameras tiles (`?tile=1`, same origin) working and blocks every other site |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` (`preload` only with `--hsts-preload`, an owner decision) | HTTPS only |
| `X-Content-Type-Options` | `nosniff` | |
| `Referrer-Policy` | `no-referrer` | same as the meta tag |
| `Permissions-Policy` | camera, microphone, fullscreen, picture-in-picture, wake lock, autoplay for the page itself; everything else off | |
| `Cross-Origin-Opener-Policy` | `same-origin` | isolates the window from other sites |
| `Cross-Origin-Resource-Policy` | `same-origin` | other sites can't embed Lullo's files |
| `X-Frame-Options` | `SAMEORIGIN` | for older browsers without `frame-ancestors` |
| `X-Robots-Tag` | `noindex` outside production | staging isn't indexed |
| `Cache-Control` | `no-cache` for the page and `sw.js`, `no-store` for `lullo-config.json` | updates reach phones |

The meta CSP stays in the page as a second layer. `tools/check-deploy.py` checks a real deployment's responses. Against production today (GitHub Pages) it confirms the page, its meta CSP and HSTS, and reports the other headers as missing (GitHub Pages can't send them), which is the main reason to move hosts.

## Environments

| | Development | Staging | Production |
|---|---|---|---|
| Site | `tools/build-site.py … --env development`, served on 127.0.0.1 (`tools/serve-site.py` or `deploy/compose.dev.yml`) | Cloudflare Pages branch `staging` (proposed) built with `--env staging --preview` (TEST VERSION label, separate storage, `noindex`) | Cloudflare Pages production, `--env production` |
| Services | `deploy/compose.dev.yml` or `tests/infra.py` (127.0.0.1 only) | Own server and host names, own secrets | Own server and host names, own secrets |
| Secrets | Generated per run | `deploy/secrets/` on the staging server | `deploy/secrets/` on the production server; never shared with staging |
| Data | Throwaway | Throwaway (test families only) | Families |

A staging token can't be used on production (different `audience`), and staging pages can't call production services (different `APP_ORIGINS`).

## How the app finds the services

`lullo-config.json` next to the page:

```json
{ "v": 1, "env": "production", "api": "https://api.example.org", "signal": "wss://api.example.org/signal/", "ice": true, "push": true, "ntfy": true }
```

- It is fetched with `no-store` and a 4-second limit. Its URLs are validated: https/wss only, except `127.0.0.1`/`localhost` on local test pages. A malformed file is ignored.
- If the fetch fails (offline), the last good copy is used. A 404 clears it.
- `?peer=` (local tests) skips it.
- The repository's own `lullo-config.json` names no services, so GitHub Pages behaves exactly as before.

## Options evaluated

Prices were checked on 16 December 2026 from the providers' own pages. Sources are in `docs/INFRASTRUCTURE_COST_MODEL.md`.

| Need | Option | Verdict |
|---|---|---|
| Hosting | **Cloudflare Pages** (free: static requests free and unlimited, `_headers`, preview URLs, instant rollback, 500 builds a month) | **Preferred.** Deployed by `.github/workflows/deploy-site.yml` with a Pages-only token. Cloudflare now recommends Workers Static Assets for new sites: same `_headers` support and same free static requests; switching later is a small change |
| | GitHub Pages (today) | Keep until the replacement is verified and approved. Can't send security headers |
| | Caddy on the services' server | Works (`deploy/caddy/Caddyfile`), one less provider, but no global CDN |
| Signalling | **Self-hosted Node.js (`services/`)** on a small VPS | **Recommended.** Tested, PeerJS-compatible, no per-message cost |
| | Cloudflare Workers + Durable Objects | Possible later (free tier: 100,000 requests a day; incoming WebSocket messages billed 20:1; hibernation avoids duration charges). Needs a rewrite of `signal.js` for the Durable Object API, and heartbeats every 5 s from each device would use the free daily requests at around 100–200 families. Not built |
| | Self-hosted PeerJS server (`peer` npm) | Rejected: no authentication, so it can't bind room addresses to keys |
| TURN | **coturn on the same VPS** | **Recommended to start.** Fixed price, 20 TB of traffic included on Hetzner's EU plans |
| | Cloudflare Realtime TURN | Supported (`TURN_PROVIDER=cloudflare`). 1,000 GB a month free, then $0.05/GB. Good second option or fallback. Whether it works on a free account without a payment method is not stated by Cloudflare |
| Alerts | **Web Push from the services** + ntfy published by the server | Built. Web Push needs no third-party account; ntfy stays for parents who already use it |
| Server | Hetzner CPX02 (1 vCPU, 1 GB, 20 TB, €5.49/month in Helsinki) or DigitalOcean $4 (512 MiB, 500 GiB) | The load test (`docs/PHASE_9_TEST_RESULTS.md`) fits easily in 1 vCPU and well under 1 GB for 10,000 connections |

## Native apps (Phase 10)

The iPhone and Android apps use the same services as the web app: signalling, relay credentials and alerts, with the same signed requests. New in Phase 10 is `services/src/native-push.js`:

- The app registers its push token at `POST /v1/push/sub` with `{apns}`, `{apnsSandbox}` or `{fcm}` (signed, purpose `push-sub`) and gets a capability. It hands that to the nursery in the existing `wcap` message, so a nursery on any version since Phase 9 can alert a native phone.
- **APNs:** token-based (`.p8` key), `alert` pushes, `time-sensitive` for crying and a lost nursery, collapse id per kind, expiry as for Web Push. A 410, `BadDeviceToken` or `DeviceTokenNotForTopic` forgets the token.
- **FCM:** HTTP v1 with a service account. Data messages only: the app shows the alert itself, with its own alarm sound. `UNREGISTERED` forgets the token.
- **Receipts:** Apple's and Google's answers mean *accepted*. Only the receipt from the app itself (iOS: the notification service extension; Android: the messaging service) is reported as received by the phone.
- **What Apple and Google can read:** unlike Web Push, these alerts are not encrypted to the phone. They carry the kind, the fixed text and random ids; never a name, room code or care detail.
- Tested against fake APNs and FCM servers (`services/test/`, `tests/infra.py native`). **Not tested against Apple or Google**: that needs the owner's developer accounts.

`docs/NATIVE_ARCHITECTURE.md` describes the apps.
