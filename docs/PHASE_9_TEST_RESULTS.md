# Phase 9 test results

Version `2026.12.16-5`, 16 December 2026, branch `phase-9-infrastructure`. **Released 23 December 2026 (web app only; services not deployed). Not verified on physical devices.**

These are automated tests on one Linux machine (4 vCPU, 16 GB):
- Playwright Chromium, Firefox and WebKit;
- Chrome's fake camera and microphone;
- local PeerJS, static, Lullo services, coturn and a stand-in push service;
- made-up care entries.

**They are not real-device tests.** No iPhone, iPad or Android device has run this version (`docs/MANUAL_DEVICE_TESTING.md`, test 15). No real push service (Apple, Google, Mozilla, Microsoft), real restricted network, mobile network, domain or certificate was involved. No test touched a third-party service except where noted (a read-only check of the live site, and the earlier ntfy.sh check of two messages to a fresh topic). Lullo is not a medical device and does not monitor breathing.

## After the release (23 December 2026)

| Check | Result |
|---|---|
| 8 check runs on the final commit `6201c5a` | all green |
| Live site serves `2026.12.16-5`, files identical to the merge | yes |
| `tests/e2e.py live` against the live site | all passed |
| Release check on `f9721d6` | green |
| `tests` on `main` (`f9721d6`) | 3 of 4 jobs green; cross-browser: 1 check failed because the test sampled the frame counter before the first frame (test fixed, app unchanged) |

## Summary

| Test | Command | Result |
|---|---|---|
| Services unit tests | `cd services && npm test` | **27/27**, 10 runs in a row (after the F40 fix and the test-harness fix below) |
| Infrastructure browser tests, 7 groups | `bash tests/run.sh infra` | **83/83** (log: `docs/evidence/phase-9/infra-full-run.txt`, test topics redacted) |
| Full end-to-end regression (every existing group) | `CHROME=… python3 tests/e2e.py` | **655 PASS, 1 FAIL** of 656; the failure is the old source check "no `serviceWorker` in index.html", which Phase 9 deliberately changes (below). With its three replacement checks the `mobile` group is **38/38**, so the suite is now 658 checks, all passing |
| Local load test, 50 / 1,000 / 3,334 families | `node services/tools/load.js` | 150, 3,000 and **10,002** connections for 1, 5 and 5 minutes: 0 refused, 0 lost (below) |
| Docker development stack | `deploy/compose.dev.yml`, then `INFRA_EXTERNAL=1 … tests/infra.py signal relay` | all PASS; `status.json` all up; headers served by Caddy |
| Service image | `docker build services`, `docker run … id -u` | builds; runs as uid **1000**; refuses a production config without `PUBLIC_ORIGIN` |
| Deployment check, local build + services | `tools/check-deploy.py --site http://127.0.0.1:8090/ --api http://127.0.0.1:8787` | all PASS |
| Deployment check, live site (read-only) | `tools/check-deploy.py --site https://jaimeew7675-boop.github.io/lullo/` | page, meta CSP and HSTS PASS; the other headers can't be sent by GitHub Pages (INFO); certificate 29 days left (GitHub renews it) (`docs/evidence/phase-9/production-headers-github-pages.txt`) |
| ntfy.sh from a web page (F36) | `python3 tests/e2e.py ntfy` (2 messages to a fresh random topic), `curl` | **1 PASS, 4 FAIL**: ntfy.sh answers 403 to a browser `Origin`, 200 without one |
| Repository settings | `python3 tools/check-protection.py` | 6 PASS, 10 FAIL, 4 UNKNOWN (owner action) |
| SDP fingerprint error (Phase 8 CI) | stress probe: 3 phones, 150 cycles of drops, reloads, double drops | 0 errors (not reproduced; still open) |
| F34 recovery probe (WebKit nursery → Firefox phone) | `python3 tests/stall-probe.py recover 4 firefox webkit`, then `recover 6` with the longer watch | First run: 3 of 4 trials **never stalled in 120 s**; 1 had **no video within 20 s of Accept** (the probe stopped there). Follow-up: **6 of 6 had live video at the end**. 3 never stalled; 3 stalled and the phone's `rv` rebuild brought video back in 28, 8 and 24 s |
| Cross-browser, every pair of Chromium, Firefox and WebKit, with axe-core in each | `python3 tests/compat.py` | **230/230**, all 8 pairs; video rebuilds needed: 0 in every pair |
| Endurance through Lullo's own services (Docker development stack: services, coturn, Caddy) | `LULLO_URL=http://127.0.0.1:8090/ LULLO_PEER=config python3 tests/endurance.py --minutes 60 --phones 2` | **12/12** over **60.1 minutes of real time** (nothing sped up) |
| CI on the branch | `tests` workflow | see "CI" below |

## Infrastructure groups (`tests/infra.py`)

The stack is real and local:
- the site built by `tools/build-site.py` and served with its real headers;
- `services/` on 8787;
- coturn with two secrets, one of them "old";
- a stand-in push service that checks VAPID signatures and decrypts RFC 8291 payloads.

| Group | Checks | What it proves |
|---|---|---|
| `signal` | 11 | Pairing and live video through Lullo's own signalling; nothing contacts `0.peerjs.com` or ntfy.sh; a reloaded nursery is back in about 1 s with its address; another key can't take a bound room address; unsigned, replayed and foreign-origin connections are refused |
| `relay` | 13 | A relay-only call goes through coturn and plays; the relay port is one coturn handed out; expired and forged credentials get no relay; credentials signed with the previous secret still work during a rotation; credentials renew while a call keeps playing; **the production coturn config refuses to relay to loopback** while the test config allows it |
| `outage` | 13 | SIGTERM exits cleanly; with signalling down the live video carries on and the phone doesn't alarm; after a restart and after a crash, nursery and phone reconnect with fresh tokens, a new phone can pair, the nursery keeps its address; status shows the relay down when coturn stops; **no reconnection attempt was refused** (F37) |
| `alerts` | 25 | The ntfy warning hides where the service publishes; ntfy topics go to the service, the nursery gets only a capability; the service publishes with no browser `Origin`; Web Push subscribes with the service's VAPID key; the worker has no fetch handler; "accepted by the push service" is not shown as delivered; the receipt turns it into "shown on this phone"; crying sends one alert per channel, urgent, short-lived, fixed text only; fussing only when asked; viewer refused; malformed `wcap` refused; turning off and Remove revoke at the service |
| `cameras` | 7 | A second nursery as camera 2 through the private stack; All cameras tiles live; crying only on its tile; a second caregiver |
| `migrate` | 11 | The `moved` notice: non-https ignored, link with `noopener noreferrer`, "Not now" for a day; backup on an old origin (25 entries, 2 babies) holds no keys or ids; restore on a new origin brings back every entry under the right baby; new key, no paired phones |
| `watch` | 3 | Real time, not accelerated: a nursery that vanishes → one "can't reach the nursery" alert **176 s** later; turning the nursery off → none in 236 s |

## Services unit tests (27)

They cover:
- **ICE:** coturn credentials are short-lived, HMAC-signed and only for signed requests. The relay-off switch and the daily cap hand out STUN only. Cloudflare TURN goes through a local stand-in, and its token stays on the server.
- **Web Push:** subscribe, send fixed texts, receipts, dedupe and revoke. A 410 from the push service deletes the subscription. Only real push-service endpoints are accepted (no SSRF). Per-device and hourly limits.
- **Watch:** a stopped watch sends one "lost" alert.
- **ntfy relay:** expiry counts from last use, and the daily cap holds (240 by default on anonymous ntfy.sh).
- **Batched watch:** at most 12 per request.
- **Health and status:** health, readiness and public status with no counts; metrics need the token.
- **Device registration** (Phase 10).
- **Config:** unsafe production settings are refused.
- **Tokens:** purpose, audience, subject, time, tamper, malformed and replay; the replay cache refuses when full.
- **Signalling:** relaying, refusals, key binding, the hold queue and EXPIRE, flood, per-address and global limits, idle drop, oversized and binary messages, graceful shutdown, random ids with no peer listing, and the lockout after 10 failed handshakes (F38).
- **Logs:** they hold no capability, endpoint or key.
- **VAPID keys:** always 32 bytes; an older short key still works (F40).

## Load (local only)

`services/tools/load.js` starts its own copy of the services with a temporary data folder and raised connection limits, because every simulated device is on 127.0.0.1. Each family is 1 nursery and 2 phones. Heartbeats run every 5 s, and each phone sends an offer plus 10 candidates every 60 s, far more than real use. **No third-party service was load-tested.**

| Families (connections) | Duration | Connect p50 / p95 / p99 | Relay p50 / p95 / p99 | Server CPU (one core) avg / max | RSS | Refused / lost |
|---|---|---|---|---|---|---|
| 50 (150) | 1 min | 1.8 / 4.7 ms | 1 / 1 / 2 ms | 0.5% | 62 MB | 0 / 0 |
| 1,000 (3,000) | 5 min | 1.3 / 2.6 ms | 0 / 1 / 2 ms (16,000 relayed) | 2.2% / 2.7% | 115 MB | 0 / 0 |
| 3,334 (10,002) | 5 min | 1.3 / 2.2 / 5.1 ms | 0 / 1 / 4 ms (53,344 relayed) | 7.3% / 9% | 154 MB | 0 / 0 |

Logs: `docs/evidence/phase-9/load-*.log`. Measured on this machine with simulated devices; not a capacity guarantee.

## Endurance through Lullo's own services

`tests/endurance.py --minutes 60 --phones 2` ran against the Docker development stack (`deploy/compose.dev.yml`): the site from Caddy with its real headers, the services container, and coturn. It ran for 60.1 minutes of wall-clock time, with nothing accelerated. It is a 60-minute run, not an overnight one.

What the run did:
- a sound changing every 5 minutes;
- soothing commands every minute;
- cry, fuss and quiet episodes every 3 minutes;
- care entries every 5 minutes;
- the main phone hidden every 7 minutes;
- the second phone disconnecting and reconnecting every 10 minutes.

Results:
- Monitoring was live at all 60 samples, and every phone stayed connected.
- Every simulated cry reached the main phone as Crying.
- No script or console errors.
- Heap: nursery 3.48 → 3.64 MB, phones 3.32 → 3.52 and 4.33 → 4.22 MB.
- DOM nodes 4,417 → 4,454; at most 4 peer connections; 1 AudioContext; 11–12 intervals.
- Nursery main thread about 10.8% of one core.

Services afterwards (`/metrics`, counting the 1-minute smoke run too):
- 12 signalling connections and 12 relay credentials, all signed;
- 100 messages relayed;
- RSS about 78 MB.

Containers (`docker stats`): services 18 MiB, coturn 6 MiB, Caddy 12 MiB.

Result file: `docs/evidence/phase-9/endurance-60m-private-stack.json`.

## F34 and F35 (kept from Phase 8)

- **F35** (hold messages until `ok` is verified): unchanged. Its checks in `attacks` and `fake` pass in the full regression.
- **F32** (repeated challenge, idempotent `open`): unchanged; `pairing` and `stall` pass.
- **F34** (Playwright's Linux WebKit stops sending video to Firefox): the phone's `rv` rebuild is unchanged.
  - In the cross-browser run, no pair needed a rebuild.
  - In the probe, 3 of 4 trials never stalled in 120 s.
  - In the fourth, video didn't start within 20 s of Accept. The probe stopped at that point, so it didn't show whether `rv` would have recovered it.
  - The probe now keeps watching for 60 s more in that case. A follow-up run of 6 trials (`recover 6 firefox webkit`, local PeerJS server):
    - 3 never stalled in 120 s.
    - 3 stalled (after 3, 96 and 3 s). In each, the phone asked for a rebuild (2, 1 and 2 requests; 1 call placed each time), video came back after 28, 8 and 24 s, and it wasn't frozen at the end.
  - So F34 still happens in this engine pairing, and the automatic recovery still clears it. A gap of 8 to 28 s without video is visible to the parent; sound, crying alerts and the connection carry on during it. Playwright's WebKit isn't Safari on iOS, so this says nothing certain about real iPads.

## Changed check (not weakened)

**`mobile` › "no service worker: devices can't be held on an old version".**
- **Old check:** the text `serviceWorker` must not appear in `index.html`.
- **Why it changed:** Phase 9 adds a service worker on purpose, for Web Push only. It is registered only when the site's config names Lullo's alert service.
- **Replacement:** three checks of what the old one protected:
  - **(1)** on a copy without the alert service (GitHub Pages today), **no service worker is registered** (checked in the running page);
  - **(2)** `sw.js` has no fetch handler, no `caches` use and no `importScripts`, so it can't serve or cache the app;
  - **(3)** `index.html` registers a worker in exactly one place, with `updateViaCache: 'none'`.
- **Result:** the full run failed the old check (and CI did too), and the replacement passes (38/38).

## Bugs found by these tests, and fixed

| Bug | Found by | Fix | Now |
|---|---|---|---|
| F37: after a services restart the nursery never reconnected (token signed for peer id `null`, retries doubling to about 60 a second) | `outage` | `reconn`: sign for `options.lid`, at most one attempt per 2.5 s | `outage` 13/13, 0 refused |
| F38: the lockout after bad tokens never engaged | unit test written for it | check what is left in the bucket | unit test passes |
| F39: subscriptions expired 90 days after creation even in use | review | expiry from last use | unit test |
| ntfy.sh anonymous daily limit shared by every family | review of ntfy's limits | `NTFY_MAX_PER_DAY` 240 by default | unit test |
| The alert receipt check failed in CI's headless shell | CI | the infra tests use full Chromium, as real devices do; the check reports registration and shown notifications | passes in CI and locally |
| **F40:** about 1 VAPID key in 256 was generated with a 31-byte private key (Node drops leading zero bytes), and the services then refused to start with it. `lullo-keys.js` makes production keys the same way | repeated unit-test runs (1 failure in 8) | keys padded to 32 bytes; a saved short key is accepted and padded | new unit test over 3,000 keys; 10/10 runs |
| A unit test that failed during setup left its stand-in server open, so the test process hung (30 minutes, until stopped) instead of failing | the same runs | stand-in servers no longer hold the process open; `npm test` has a 120 s per-test limit, so a hang fails | 10/10 runs |
| A test ntfy topic was copied into an evidence log; the secret scan caught it | CI supply chain | evidence redacted; topics kept out of test output | see "CI" |
| Docker Hub refused a token for the `docker/dockerfile` syntax image in CI | CI | directive removed (not needed), build retried up to 3 times | see "CI" |

## CI

`tests` workflow on the branch, run 49910792005, commit `59e7170`:

| Job | Result |
|---|---|
| End-to-end, security, accessibility and mobile tests | **success** |
| Cross-browser (Firefox, WebKit, Edge) | **success** |
| Private infrastructure (signalling, relay, alerts, outages, migration) | **success** (including the Docker image as uid 1000) |
| Supply chain, secrets and CSP | **failure**: `secret-scan.py --history` finds the test ntfy topic in commit `f6c22a8`'s evidence log |

About the supply-chain failure:
- The topic was generated by the local test and sent only to the local stand-in. It was never registered at ntfy.sh.
- The file is redacted in later commits, so the tracked-file scan passes.
- The history scan still finds it. Rewriting this branch's history (one squashed commit) clears it, and that needs the owner's go-ahead.
- The scanner was not changed to let it through.

Earlier runs on this branch:
- **`76ec2d9`:** infrastructure job failed on the alert receipt (headless shell). Fixed.
- **`f6c22a8`:**
  - end-to-end failed the old service-worker source check (replaced);
  - the infrastructure job's browser checks all passed, then the Docker build hit Docker Hub's 401 (fixed);
  - supply chain caught the topic.
- **`d6781aa`:** infrastructure job failed one unit test, the 1-in-64 forged capability (fixed).

## Not covered

- Real devices: test 15.
- Real push services:
  - Delivery to Apple, Google, Mozilla or Microsoft wasn't tested.
  - The stand-in checks the same VAPID and RFC 8291 encryption.
  - Chrome's own push delivery (CDP `deliverPushMessage`) drove the receipt.
- Real restricted and mobile networks. The relay was forced with relay-only ICE on loopback; `tc netem` needs root.
- A real domain, TLS certificates, Cloudflare Pages and Cloudflare TURN. Cloudflare TURN was tested only through a local stand-in.
- Load at 10,000 families for longer than 5 minutes, and watch renewals at scale.
- Deployment rollback:
  - Documented (`docs/INFRASTRUCTURE_DEPLOYMENT.md`): the previous Cloudflare Pages deployment, or the previous image tag.
  - Not exercised, since nothing is deployed.
  - Locally, the services restart cleanly from their data folder (`outage`), which is what a rollback does.
- Rotation:
  - TURN secret rotation is tested (`relay`).
  - VAPID key rotation and admin token rotation are documented, not tested. A VAPID change means every phone subscribes again.
