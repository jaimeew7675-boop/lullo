# Service monitoring (Phase 9)

16 December 2026. Covers Lullo's own services (`services/`, coturn, the site host) once they run. **Nothing here runs in production yet**: the live site still uses GitHub Pages, the public PeerJS server and ntfy.sh.

Lullo is not a medical device and does not monitor breathing. No figure on this page is a promise to families. The targets below are internal goals for a small, volunteer-run service. Lullo publishes **no service-level guarantee**, and the app and status page must not suggest one.

## What a family's devices do when a service fails

Monitoring is built so that a failing server never makes a phone say Quiet:

| Failure | What families see | Live sessions |
|---|---|---|
| Signalling down | New pairings and reconnections wait; the app retries every 2.5 s or more | **Keep running** peer to peer (F26, tested in `tests/infra.py outage`) |
| TURN down | Devices that need a relay can't connect; Connection details shows no relay | Direct sessions unaffected |
| Notifications down | Phone status shows "not accepted"; in-app alarms still sound while the app is open | Unaffected |
| Site host down | The page can't be opened or updated | An open page keeps working |

## Endpoints

| Path | Who | What |
|---|---|---|
| `/healthz` | anyone | `{ok:true}` while the process answers. For the container health check |
| `/readyz` | anyone | 503 while shutting down or when storage can't be written. For a load balancer |
| `/status.json` | anyone | `signalling`, `relay`, `notifications`, `storage`: up/down/off/paused/ok/failing, version, environment, last check. **No counts, ids, rooms, addresses or family data** (tested by `tools/check-deploy.py`) |
| `/status` | anyone | A plain page that reads `/status.json`. Its own strict CSP, no outside resources |
| `/metrics` | admin token only (401 otherwise) | Prometheus text: counters and gauges below |

## Metrics (`/metrics`, prefix `lullo_`)

Gauges: `clients` (signalling sockets), `queued` (held messages), `binds` (room addresses bound to a key), `subs`, `watches`, `devices`, `uptime_seconds`, `heap_bytes`, `rss_bytes`, `turn_up` (STUN probe to coturn every 30 s, when `TURN_PROBE` is set).

Counters, by area:
- **Signalling:** `signal_connections_total`, `signal_refused_*` (by reason: origin, token, limit, bound, locked…), `signal_replaced`, `signal_idle_dropped`, `signal_msg_relayed`, `signal_msg_invalid`, `signal_msg_limited`, `signal_id_limited`, `signal_queue_full`.
- **Relay credentials:** `ice_issued`, `ice_refused`, `ice_limited`, `ice_daily_cap`, `ice_provider_error`.
- **Alerts:** `push_subscribed`, `push_subscribed_ntfy`, `push_received`, `push_accepted_webpush`, `push_accepted_ntfy`, `push_failed`, `push_gone`, `push_limited`, `push_duplicate`, `push_revoked`, `push_watch_fired`, `push_ntfy_daily_cap`, `push_send_unknown`.
- **API:** `api_limited`, `api_refused_origin`, `devices_registered`, `turn_probe_ok`, `turn_probe_fail`.

Counters carry no labels with ids, rooms or addresses.

`push_accepted_*` means **the push service accepted the message**. It does not mean a phone showed it. Only the phone's own receipt (`sw.js`, shown on that phone as "shown on this phone") says that, and the server doesn't count receipts.

## Logs

JSON lines on stdout (`services/src/log.js`). The audit lines are `audit.*`: refused tokens, lockouts, revocations, admin access, rate limits. They hold the event, a reason and at most a /24 (IPv4) or /48 (IPv6) network prefix. **Never logged:** pairing secrets and invite codes, tokens and signatures, public or private keys, room codes and peer ids, subscription endpoints and keys, ntfy topics, capability secrets, message bodies, care records, media (the services never receive media). `services/test/api.test.js` checks the log output for these.

Keep logs for 14 days at most. Caddy's access log is off.

## Alert rules (for the operator, not for families)

Use any Prometheus-compatible scraper, or a simple cron job that reads `/status.json` and `/metrics`. Suggested rules:

| Rule | Condition | Severity |
|---|---|---|
| Signalling down | `/readyz` not 200 for 2 minutes, checked from outside | Page |
| Relay down | `turn_up == 0` for 5 minutes | Page |
| Notifications failing | `push_failed` grows faster than `push_accepted_*` over 15 minutes | Page |
| ntfy daily cap | `push_ntfy_daily_cap` > 0 | Ticket: move to Web Push or a paid ntfy plan |
| Storage failing | `status.json` storage = failing | Page |
| Memory | `rss_bytes` > 200 MB (limit 256 MB) for 10 minutes | Ticket |
| Unusual refusals | `signal_refused_*` or `ice_refused` 10× the 7-day median | Ticket: possible abuse (`docs/INCIDENT_RESPONSE.md`) |
| Relay credentials capped | `ice_daily_cap` > 0 | Ticket: check abuse, then the cap |
| Relay traffic | coturn traffic or Cloudflare TURN usage over 80% of the monthly budget | Ticket (`docs/INFRASTRUCTURE_COST_MODEL.md`) |
| Certificate | Fewer than 21 days left (`tools/check-deploy.py` checks this) | Ticket; fewer than 7 days: Page |
| Deployment | `tools/check-deploy.py` fails after a deploy | Roll back (`docs/INFRASTRUCTURE_DEPLOYMENT.md`) |

Certificates: Caddy renews Let's Encrypt certificates by itself, about a third of the way before expiry. Let's Encrypt is shortening certificate lifetimes (planned: 64 days in 2027, 45 days in 2028), so don't rely on long margins: alert on days left, not on a renewal date. coturn uses its own copy of the certificate: restart coturn after each renewal (a weekly restart is enough with 21-day alerts).

## Internal targets (not promises)

| What | Target | Measured where |
|---|---|---|
| Signalling available | 99.5% a month (about 3.6 hours down) | Outside check every minute |
| Relay available | 99.5% a month | `turn_up` |
| A crying alert accepted by the push service | 95% within 10 s of the nursery deciding Crying | `push_accepted_*` latency in logs |
| Deploys verified | 100% checked by `tools/check-deploy.py` | CI |

Push services and phones decide delivery. Lullo can't measure or promise when, or whether, a notification appears on a locked phone.

## Escalation

One maintainer (the owner) and no on-call rota. So:
1. **Page** rules go to the owner's phone (for example through the ntfy app on a private topic for the operator; never a family's topic).
2. If the owner can't act within an hour and the problem affects pairing or alerts, post on the status page: "Some phones may not connect or get alerts. Keep the app open, check your baby in person." Never suggest that Lullo replaces supervision.
3. Security problems follow `docs/INCIDENT_RESPONSE.md`.

## Status page

`/status` on the API host (for example `api.<domain>/status`). It shows the four parts, up/down, version and last check. It holds no family data and no counts. It does not promise availability. Its wording: "Lullo is run by volunteers. This page shows whether Lullo's servers answer right now."

## Tested

- `tests/infra.py`: status page and `/status.json` hold no ids; `/metrics` refuses without the admin token; restarting the services doesn't stop live sessions and both devices reconnect.
- `tools/check-deploy.py` against the local Docker stack and the local build: all checks pass. Against the live GitHub Pages site: the page, its meta CSP and HSTS pass; GitHub Pages can't send the other headers (`docs/evidence/phase-9/production-headers-github-pages.txt`).
- Not tested: a real outside uptime checker, real paging, real certificate renewal (no domain yet).
