# Phase 9 report: independent infrastructure

16 December 2026. Version `2026.12.16-5`, branch `phase-9-infrastructure`.

- **Released:** the web app part, on 23 December 2026 (jaimeew7675-boop/lullo#12, `f9721d6`; details in `CHANGELOG.md`). **The services are not deployed**, no hosting changed, nothing bought or registered. The rest of this report is as written for the pull request.
- **Verified on devices:** no. Device test 15 is NOT VERIFIED (`docs/MANUAL_DEVICE_TESTING.md`).
- **Production** serves `2026.12.16-5` from GitHub Pages, with the public PeerJS server and ntfy.sh.

Lullo is not a medical device and does not monitor breathing. Nothing in this phase changes that, and no server receives video or sound.

## Executive summary

Lullo can now run on its own servers instead of free shared ones. Everything is built and tested locally with no accounts. Moving the live site needs owner decisions (D1–D6 below).

- **Private signalling** replaces the public PeerJS server. A device can't connect without a fresh token signed with its own key, and no one else can take a nursery's room address.
- **Relay (TURN)** with short-lived credentials from the server, renewed automatically. Direct connections first; the relay is the fallback. The production relay config refuses to reach private networks.
- **Alerts:**
  - Web Push (no extra app; on iPhone only from a Home Screen app).
  - A server-side ntfy relay.
  - A "can't reach the nursery" alert when the nursery goes silent.
  - The phone tells "accepted by the push service" apart from "shown on this phone".
- **Security headers** for a host that can send them; GitHub Pages can't.
- **Deployment:**
  - Docker, Compose, Caddy and coturn configs.
  - A manual Cloudflare Pages workflow that does nothing until configured.
  - Deploy checks, rollback, backup and secret rotation.
- **Cost model** for 10 to 10,000 families, with measured signalling figures kept apart from estimates.
- **Migration plan:** care history moves by backup file; devices pair again; the old site keeps working.

**One urgent finding for the live site (F36): ntfy.sh now refuses alerts sent from web pages.**
- Locked-phone alerts on the live site don't arrive (checked with `curl`: 403 with a browser `Origin`, 200 without).
- Families relying on them get nothing. The in-app alarm still works while Lullo is open.
- This pull request adds a note on the phone saying so.
- The real fix is the server-side relay built here, once it is deployed.

## By device

| Device | What changes if this is merged as it is (GitHub Pages, no services) | What changes once Lullo's services are deployed |
|---|---|---|
| **Phone (iPhone, Android)** | Settings › Locked-phone alerts shows "ntfy alerts may not arrive" | Lullo notifications (Web Push; on iPhone only from a Home Screen app), status per channel, Send a test; connects through Lullo's own servers |
| **Nursery (iPad, computer)** | Reconnects to the signalling server at most every 2.5 s | Signs each connection with its key; sends alerts through Lullo's service; renews a 3-minute watch while monitoring |
| **Every device** | Reads `lullo-config.json` (names nothing here); can show "Lullo has a new address" if the config says so (never redirects) | Uses the servers the config names |

## Outstanding work from Phase 8 (§1)

| Item | Status | Evidence |
|---|---|---|
| Phase 8 release docs (PR jaimeew7675-boop/lullo#11) | **Done.** Merged as `9580e67`; `tests`, release check and Pages deploy green on it; recorded in `CHANGELOG.md`, `docs/PHASE_8_REPORT.md`, `docs/PHASE_8_TEST_RESULTS.md`, `docs/ROADMAP.md` | GitHub API |
| Intermittent PeerJS SDP fingerprint error | **Investigated, not reproduced, still open.** Stress probe: 3 phones, 150 cycles of drops, reloads and double drops, 0 errors. Not filtered out of the tests | `docs/PHASE_8_TEST_RESULTS.md` |
| F34 WebKit → Firefox stalls | **Recovery kept** (`rv` unchanged); probe re-run on `2026.12.16-5`: 6 of 6 trials ended with live video, 3 after an automatic rebuild (8–28 s without video) | `docs/PHASE_9_TEST_RESULTS.md` |
| F32 and F35 fixes | **Kept.** Their tests (`pairing`, `attacks`, `fake`) pass in the full regression | `docs/PHASE_9_TEST_RESULTS.md` |
| Branch protection | **BLOCKED: owner action.** `main` still unprotected. The ruleset file now requires 4 checks (the new `services` job too) | `tools/check-protection.py`: 6 PASS, 10 FAIL, 4 UNKNOWN |
| Dependabot alerts and security updates | **BLOCKED: owner action.** Both off. The Dependabot config now also covers `services/`, Docker and Compose | same |
| Private vulnerability reporting | **BLOCKED: owner action.** Off | same |
| Actions permissions, Pages and environment settings | **UNKNOWN.** Not readable from this session (HTTP 403 from the proxy). Owner checks by eye | same |

Changing repository settings from this session is refused, so those items are not marked done. Steps: `docs/BRANCH_PROTECTION.md` (1–8). After the owner applies them, `python3 tools/check-protection.py` verifies them.

## Architecture (§2)

`docs/INFRASTRUCTURE_ARCHITECTURE.md`. Separate pieces, each seeing as little as possible:

| Piece | Built as | Sees |
|---|---|---|
| Site hosting | Static files; Cloudflare Pages preferred (Caddy also works) | Page requests |
| Signalling | `services/src/signal.js` (PeerJS protocol) | Device ids, addresses, connection set-up data. Never media |
| STUN/TURN | coturn (REST credentials) or Cloudflare Realtime TURN | Addresses, traffic volume; encrypted media it can't read |
| Device auth to services | Signed requests with the existing device key | Public key, purpose |
| Notifications | `services/src/push.js` (Web Push, ntfy relay) | Subscriptions, alert kind and time. Texts are the server's own |
| Health | `/healthz`, `/readyz`, `/status.json`, `/metrics` | No family data |
| Environments | `development`, `staging` (preview storage), `production` | — |

Options evaluated (pricing checked 16 December 2026 against official pages; sources in `docs/INFRASTRUCTURE_COST_MODEL.md`):
- Cloudflare Pages for the site.
- Self-hosted signalling, not Durable Objects, which would need a rewrite and is billed per message.
- coturn first, with Cloudflare TURN as a fallback: free for the first 1,000 GB, then $0.05 per GB.

## Security (§4, §5, §7, §8)

New findings, all in `docs/THREAT_MODEL.md`:

| Finding | Severity | Status |
|---|---|---|
| F36 ntfy.sh refuses alerts from web pages | High (alerting) | Open on the live site; fix built, not deployed |
| F37 reconnection attempts multiplied; the private server refused them all | Medium (reliability) | Fixed in `2026.12.16-5` |
| F38 the lockout after bad tokens never engaged | Medium | Fixed (services) |
| F39 alert subscriptions expired while in use | Low | Fixed (services) |
| F40 about 1 VAPID key in 256 was generated too short, so the services refused to start | Low (availability) | Fixed (services) |
| ntfy.sh anonymous daily limit shared by all families | Operational | Capped at 240 a day by default; documented |

Controls:
- Origin checks, per-address and global limits, a lockout, replay protection and body-size limits.
- Containers are read-only and drop every capability (Caddy keeps only the one for ports 80 and 443). The services and coturn run as uid 1000. Images are pinned by digest.
- Secrets live in files, never in the environment or the repository. Logs hold no ids, tokens, keys, topics, subscriptions or bodies, and addresses are cut to a network prefix.
- The nursery still decides every permission.

Headers:
- `_headers` from `tools/build-site.py` and Caddy: CSP with `frame-ancestors 'self'`, HSTS, nosniff, Referrer-Policy, Permissions-Policy, COOP and CORP.
- The All cameras tiles (same origin) still work under these headers (`tests/infra.py cameras`).
- Production (GitHub Pages) was checked read-only: HSTS present; it can't send the other headers (`docs/evidence/phase-9/production-headers-github-pages.txt`).
- Staging can't be checked until there is one.

## Cost (§9)

`docs/INFRASTRUCTURE_COST_MODEL.md`. These figures are **estimates**, except the signalling rows marked as measured:
- About €5.50 a month for 10 or 100 families.
- About €6–24 for 1,000 families.
- About €35–70 for 10,000 families with coturn. With Cloudflare TURN at Typical usage, about $4,000 or more.

Measured locally: one signalling process held **10,002 connections for 5 minutes** with relay p95 1 ms, 7.3% of one core and 154 MB, and none lost or refused. That isn't a capacity guarantee. Load tests ran only against a local copy, never a third-party service.

Limits are configurable:
- `TURN_RELAY=off` is a kill switch for the relay.
- `TURN_MAX_PER_DAY`, `NTFY_MAX_PER_DAY`, `SIGNAL_MAX_CLIENTS` and the coturn quotas cap usage.
- Budget alerts are in `docs/SERVICE_MONITORING.md`.

## Owner decisions and actions

1. **Repository settings** (`docs/BRANCH_PROTECTION.md` steps 1–7): ruleset (4 checks), Dependabot alerts and security updates, private vulnerability reporting; check Actions and Pages.
2. **D1–D6** (`docs/INFRASTRUCTURE_DEPLOYMENT.md`):
   - a domain;
   - where the site runs (Cloudflare Pages recommended);
   - a small server (about €5.49 a month);
   - the relay (coturn recommended);
   - ntfy through the server (anonymous to start);
   - when to move families.

   Nothing is bought or registered without your approval.
3. **F36 now:** tell anyone using locked-phone alerts that they don't arrive at the moment. Optionally, a small fix to the live site could be released sooner: only the phone note from this branch, without the services.
4. **After deployment:** device test 15 on staging before any family moves.

## Tests (§13)

Full figures: `docs/PHASE_9_TEST_RESULTS.md`.
- Services unit tests: 27/27, 10 runs in a row.
- `tests/infra.py`: 83/83 in 7 groups. It uses real local services and coturn: signalling, relay with expiry and rotation, outages and restarts, alerts with receipts and revocation, several cameras and caregivers, migration with two babies, and a real 3-minute lost-nursery window.
- Local load tests: 150, 3,000 and 10,002 connections.
- Docker dev stack tested end to end, including a **60.1-minute real-time endurance run** through it: 12/12, no leaks, every cry reached the phone.
- Full regression, cross-browser, F34 probe and endurance: see the results file.

Not covered:
- Real devices: test 15.
- Real push services (Apple, Google, Mozilla). Tests use a local stand-in with real VAPID and RFC 8291 encryption, and Chrome's own push delivery for the receipt.
- Real restricted networks and mobile networks. The relay was forced with relay-only ICE on loopback. `tc netem` tests need root.
- A real domain, certificates and Cloudflare.

## Phase 10 groundwork (§14)

`docs/PHASE_10_HANDOFF.md`:
- versioned API `/v1`;
- signed device registration;
- APNs and FCM provider interfaces (they answer 501);
- mobile session auth without accounts;
- cross-platform WebRTC notes;
- native configuration to prepare.

No native app work was started.
