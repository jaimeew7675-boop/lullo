# Infrastructure cost model (Phase 9)

16 December 2026. **Every money figure here is an estimate**, built from the providers' published prices (checked on 16 December 2026; sources at the end) and from assumptions about how families use Lullo. Only the figures marked **Measured** come from tests, and those were run on one 4-core test machine with simulated devices (`services/tools/load.js`). Nothing has been bought. Prices change: check the sources before deciding.

## What costs money

| Piece | What drives cost | Cheapest sensible choice |
|---|---|---|
| Hosting the site | Requests and bandwidth. Each open Lullo page checks for updates every 10 minutes by fetching `index.html` (about 495 KB, about 164 KB compressed) | Cloudflare Pages: static requests are "free and unlimited" on every plan |
| Signalling | Open WebSockets (one per open device) and their heartbeats (every 5 s) | One small VPS. **Measured:** 10,000 connections fit in a fraction of one core (below) |
| Relay (TURN) | **Bandwidth** of the relayed share of video. By far the biggest cost driver | coturn on a VPS with a large traffic allowance; Cloudflare Realtime TURN as an option |
| Alerts | Web Push: no published price from Apple, Google or Mozilla. ntfy.sh: daily message limits | Web Push; ntfy through the server with a paid plan or your own ntfy past a few dozen families |
| Domain | Registration | Not priced here (registrar prices vary; needs the owner's choice) |

## Assumptions (estimates, change them as real data arrives)

| Assumption | Low | Typical | High | Why |
|---|---|---|---|---|
| Devices per family | 1 nursery + 2 phones | | | Phase 8 tests use 1–3 phones |
| Share of video sessions that need the relay | 5% | 15% | 30% | Depends on networks (mobile carriers, corporate and hotel Wi-Fi need relays more). **Not measured for Lullo**: the app's Connection details show direct or relayed, and `/metrics` counts relay credentials, so measure on staging before trusting any figure |
| Hours of video watched per family per day | 2 | 4 | 8 | Not every hour of monitoring is video someone watches; Audio only and Data saver use far less |
| Video bitrate | 0.9 Mbit/s (Standard) | 1.0 Mbit/s | 2.5 Mbit/s (High at the browser's ceiling) | Data saver uses 0.25 Mbit/s, Audio only about 0.04 Mbit/s |
| Devices connected to signalling, on average / at peak | 1 / 2.5 per family | | | Nursery while monitoring, phones while open |
| Alerts per family per day | 6 | | | Crying, fussing (opt-in), reminders, tests |
| "Can't reach the nursery" watch renewals | 1 request per nursery per minute while monitoring, 12 h a day | | | Batched since `2026.12.16-5`: one request covers all the nursery's phones |

Relay traffic counted once per relayed stream: the relay receives the nursery's packets and sends them to the phone. Providers bill the sending side (egress). If both ends use their own relay allocation, the traffic can be counted twice.

## Relay (TURN) bandwidth

Relayed GB per month = families × relay share × hours/day × 30 × bitrate × 0.45 GB per Mbit/s-hour.

| Families | Low (5%, 2 h, 0.9 Mbit/s) | Typical (15%, 4 h, 1.0 Mbit/s) | High (30%, 8 h, 2.5 Mbit/s) |
|---|---|---|---|
| 10 | 12 GB | 81 GB | 810 GB |
| 100 | 122 GB | 810 GB | 8.1 TB |
| 1,000 | 1.2 TB | 8.1 TB | 81 TB |
| 10,000 | 12 TB | 81 TB | 810 TB |

**Cost of that traffic (estimate):**

| Families | Cloudflare Realtime TURN (1,000 GB/month free, then $0.05/GB), Low / Typical / High | coturn on Hetzner (20 TB included per server in the EU), Typical |
|---|---|---|
| 10 | $0 / $0 / $0 | within one €5.49 server |
| 100 | $0 / $0 / $355 | within one server |
| 1,000 | $11 / $355 / $4,000 | within one server (8.1 TB; about 25 Mbit/s on average) |
| 10,000 | $558 / $4,000 / $40,450 | 81 TB: about 5 servers' allowances (or overage; Hetzner's page says "€ 1.00" per additional TB, worded "per hour", which looks like a typo), and about 250 Mbit/s on average, more at night. A small shared-CPU server's real relay throughput is **not measured**: test before relying on it |

**What keeps the high case away:**
- `max-bps` in `deploy/coturn/turnserver.conf` limits each relayed session to 1.5 Mbit/s. That is enough for Standard quality. High quality over a relay isn't needed for a baby monitor.
- Lullo's Automatic quality already steps down on measured loss and bandwidth.
- `TURN_RELAY=off` (STUN only) is a budget kill switch that needs no restart of coturn. `TURN_MAX_PER_DAY` caps credentials. `bps-capacity` caps the whole coturn server.

## Signalling

| Families | Connections, average / peak (estimate) | Heartbeats a month (estimate) | Self-hosted cost (estimate) |
|---|---|---|---|
| 10 | 10 / 25 | 5.2 million | one €5.49 server (shared with coturn) |
| 100 | 100 / 250 | 52 million | same |
| 1,000 | 1,000 / 2,500 | 518 million | same |
| 10,000 | 10,000 / 25,000 | 5.2 billion | one or two small servers for signalling (raise `SIGNAL_MAX_CLIENTS` from 5,000; see the measured figures) |

**Measured** (`node services/tools/load.js`, 16 December 2026, this test machine: 4 vCPU, 16 GB; every simulated device on 127.0.0.1; one offer and answer with 10 candidates per phone per minute, much more than real use):

| Connections | Duration | Connect time p50 / p95 | Relay latency p50 / p95 / p99 | Server CPU (one core) | Server memory (RSS) | Lost / refused |
|---|---|---|---|---|---|---|
| 150 (50 families) | 1 min | 1.8 / 4.7 ms | 1 / 1 / 2 ms | 0.5% | 62 MB | 0 / 0 |
| 3,000 (1,000 families) | 5 min | 1.3 / 2.6 ms | 0 / 1 / 2 ms | 2.2% average, 2.7% peak | 115 MB | 0 / 0 |
| 10,002 (3,334 families) | 5 min | 1.3 / 2.2 ms (p99 5.1) | 0 / 1 / 4 ms (53,344 relayed) | 7.3% average, 9% peak | 154 MB | 0 / 0 |

Logs: `docs/evidence/phase-9/load-*.log` (the limits `SIGNAL_MAX_CLIENTS` and `SIGNAL_MAX_PER_IP` were raised for the test, since every simulated device shares one address). These are not capacity guarantees. A real server also has TLS (Caddy), real networks and clients on many addresses.

**Cloudflare Durable Objects instead (estimate, not built):** incoming WebSocket messages are billed 20 to 1, and heartbeats every 5 s from 10,000 average connections make about 5.2 billion messages a month, or about 259 million billable requests (about $39 a month at $0.15 per million past the first million), plus the $5 Workers Paid minimum. Duration charges depend on hibernation. The free plan's 100,000 requests a day covers roughly 100–200 families. It would need a rewrite of `signal.js`.

## Alerts

| Families | Alerts a day (estimate) | Web Push | ntfy through the server |
|---|---|---|---|
| 10 | 60 | no published price | anonymous ntfy.sh is fine (about 250 a day per address) |
| 100 | 600 | no published price | over the anonymous limit: ntfy Supporter ($6/month, 2,500 a day) or your own ntfy |
| 1,000 | 6,000 | no published price | ntfy Pro ($12/month, 20,000 a day) or your own ntfy |
| 10,000 | 60,000 | no published price | over ntfy Business (50,000 a day): your own ntfy server, or Web Push only |

Lullo's server is **one sending address for every family**. On anonymous ntfy.sh it stops at 240 ntfy alerts a day by default (`NTFY_MAX_PER_DAY`), rather than be blocked; the phone's status then shows the alert as not sent (`limited`). Setting `NTFY_TOKEN` (a paid plan) or your own `NTFY_BASE` lifts that default.

Watch renewals: about 720 requests per monitoring nursery a day, so about 83 requests a second at 10,000 families. Not load-tested yet. Each one rewrites the watch record; the store batches writes to at most two a second.

## Hosting

Each open page fetches `index.html` every 10 minutes to check for updates: about 144 fetches a day per always-open device, about 24 MB a day compressed. On Cloudflare Pages these are static requests ("free and unlimited"). On a self-hosted server, 10,000 families would be several TB a month of update checks. That is a reason to keep the site on Cloudflare Pages, and possibly to check a small version file instead in a later phase.

## Monthly totals (estimate, Typical usage)

| Families | Hosting | Services + coturn | TURN overage | Alerts | **Estimated total** |
|---|---|---|---|---|---|
| 10 | $0 (Cloudflare Pages) | €5.49 (Hetzner CPX02, Helsinki; the page showed "currently unavailable" text, so stock is unconfirmed; DigitalOcean's $4 plan is the fallback) | none | $0 | **about €5.50** |
| 100 | $0 | €5.49 | none | $0, or $6 for ntfy Supporter | **about €5.50–€11** |
| 1,000 | $0 | €5.49–€11.99 (1–2 GB RAM) | none | $0, or $12 for ntfy Pro | **about €6–€24** |
| 10,000 | $0 | about €30–€60 (signalling + about 5 coturn servers' traffic) | per above | $0 + your own ntfy (€5.49) | **about €35–€70** with coturn; **about $4,000+** with Cloudflare TURN |

Plus a domain. At the High usage figures the relay dominates everything: control it with the limits above before growing.

## Budget alerts and resource monitoring

- `/metrics` (admin token) counts relay credentials issued (`lullo_ice_issued`), the daily cap (`lullo_ice_daily_cap`), alerts by channel (`lullo_push_accepted_webpush`, `lullo_push_accepted_ntfy`), the ntfy daily cap (`lullo_push_ntfy_daily_cap`), connections, memory and the coturn probe. `docs/SERVICE_MONITORING.md` lists alert rules: credentials per day above 80% of `TURN_MAX_PER_DAY`, any `ntfy_daily_cap`, RSS above 75% of the container limit, coturn down.
- coturn's traffic: read the server's network counters (`vnstat`, or the provider's traffic graph). Hetzner and DigitalOcean both show traffic per server. Set the provider's own billing alert where it has one.
- Cloudflare: Realtime TURN usage is shown in the dashboard. A billing notification can be set in the Cloudflare dashboard (not configured; needs the owner's account).

## Sources (checked 16 December 2026)

- Cloudflare Pages limits and pricing: https://developers.cloudflare.com/pages/platform/limits/ , https://developers.cloudflare.com/pages/functions/pricing/ , https://developers.cloudflare.com/pages/configuration/headers/ , https://developers.cloudflare.com/pages/configuration/rollbacks/
- Workers and Durable Objects: https://developers.cloudflare.com/workers/platform/pricing/ , https://developers.cloudflare.com/durable-objects/platform/pricing/
- Cloudflare Realtime TURN: https://developers.cloudflare.com/realtime/pricing/ , https://developers.cloudflare.com/realtime/turn/faq/ , https://developers.cloudflare.com/realtime/turn/generate-credentials/
- Hetzner: https://www.hetzner.com/cloud/regular-performance/ , https://docs.hetzner.com/cloud/billing/faq/
- DigitalOcean: https://www.digitalocean.com/pricing/droplets , https://docs.digitalocean.com/platform/billing/bandwidth/
- Fly.io: https://docs.fly.io/about/pricing
- ntfy: https://ntfy.sh/ (plans), https://docs.ntfy.sh/publish/ (limits; "publishing from a website")
- Apple Web Push: https://developer.apple.com/documentation/usernotifications/sending-web-push-notifications-in-web-apps-and-browsers ; RFC 8030, RFC 8291
- coturn: https://github.com/coturn/coturn/blob/master/README.turnserver
- Let's Encrypt lifetimes: https://letsencrypt.org/docs/cert-lifetimes/ , https://letsencrypt.org/2025/12/02/from-90-to-45.html
