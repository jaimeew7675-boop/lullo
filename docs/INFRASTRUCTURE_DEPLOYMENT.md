# Deploying Lullo's own infrastructure (Phase 9)

16 December 2026. **Nothing here has been done yet.** Each step that creates an account, costs money, registers a domain or changes what families use needs the owner's approval first. Today's production (`https://jaimeew7675-boop.github.io/lullo/`) keeps running untouched until the new setup has been verified on real devices and the owner approves the move (`docs/MIGRATION_GUIDE.md`).

Lullo is not a medical device and does not monitor breathing. No service here receives video, sound or care records.

## Owner decisions needed first

| # | Decision | Options | Recommendation |
|---|---|---|---|
| D1 | A domain | Register one (cost not checked here), or use the free `<project>.pages.dev` name for the site plus a server name you already have | A domain you control: certificates, ntfy and push contacts and the families' Home Screen apps all depend on it staying the same |
| D2 | Where the site runs | Cloudflare Pages (free) / Caddy on the server / stay on GitHub Pages | Cloudflare Pages |
| D3 | Server for the services and coturn | Hetzner CPX02 (€5.49/month, Helsinki) / DigitalOcean $4 / other | Hetzner CPX02, or the cheapest plan in stock near you. One server for staging, one for production |
| D4 | Relay | coturn on the server / Cloudflare Realtime TURN | coturn; Cloudflare as a later fallback |
| D5 | ntfy alerts through the server | Off / anonymous ntfy.sh (≈250 a day for everyone) / ntfy paid plan / your own ntfy | Anonymous to start (capped at 240 a day); Web Push for everyone who can |
| D6 | When to move families | After staging passes and device tests are done | Announce; keep GitHub Pages running for 30 days in parallel |

## What you need on your computer

- Git, Python 3.12, Node.js 22, Docker with Compose v2.
- No paid account is needed to run everything locally (`deploy/compose.dev.yml`, or `bash tests/run.sh infra`).

## 1. Try it locally (no accounts, no cost)

```bash
python3 tools/build-site.py deploy/site-dev --env development --api http://127.0.0.1:8787 --signal ws://127.0.0.1:8787/signal/ --ice --push --ntfy
```

```bash
node services/bin/lullo-keys.js --write deploy/secrets-dev
```

```bash
sudo chown -R 1000:1000 deploy/secrets-dev
```

```bash
VAPID_PUBLIC_KEY=<the key printed above> docker compose -f deploy/compose.dev.yml up --build
```

Open `http://127.0.0.1:8090/` in two browser profiles (one as the nursery, one as the phone). Run the browser tests against it:

```bash
INFRA_EXTERNAL=1 INFRA_TURN_SECRET="$(sudo cat deploy/secrets-dev/turn_secrets)" python3 tests/infra.py signal relay
```

## 2. Staging server

1. **Create the server** (D3). Ubuntu 24.04 LTS, SSH key login only. Note its IPv4 and IPv6 addresses.
2. **DNS**: `api.staging.<domain>` and `turn.staging.<domain>` → the server (A and AAAA).
3. **Firewall** (provider firewall and `ufw`): allow 22/tcp (your IP only), 80/tcp, 443/tcp, 443/udp, 3478/tcp+udp, 5349/tcp, 49160–49999/udp. Deny everything else.
4. **Install Docker** (Docker's official apt repository) and enable unattended security updates (`unattended-upgrades`).
5. **Get the code** (a release tag or a commit that passed CI):

   ```bash
   git clone https://github.com/jaimeew7675-boop/lullo.git && cd lullo/deploy
   ```

6. **Secrets** (mode 0600, owned by uid 1000, never committed; `.gitignore` covers them):

   ```bash
   node ../services/bin/lullo-keys.js --write secrets && sudo chown -R 1000:1000 secrets
   ```

   It prints the VAPID **public** key for the next step. Keep a copy of `secrets/` in your password manager.
7. **Configuration**: `cp .env.example .env`, then fill in `LULLO_ENV=staging`, `API_HOST`, `TURN_HOST`, `APP_ORIGINS=https://staging.<your site>`, `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT=mailto:<an address you read>`.
8. **TURN certificate** (for `turns:` on 5349, which helps on networks that allow only HTTPS). Use certbot or acme.sh for `turn.staging.<domain>`, then copy `fullchain.pem` and `privkey.pem` into `deploy/certs/turn.staging.<domain>/` owned by uid 1000. Use a renewal hook that copies them again and runs `docker compose restart coturn`. Change the two `cert=`/`pkey=` paths and `realm`/`server-name` in `coturn/turnserver.conf` to your host name. Behind 1:1 NAT, set `external-ip`.
9. **Start**:

   ```bash
   docker compose --env-file .env up -d --build
   ```

10. **Check**:

    ```bash
    curl -s https://api.staging.<domain>/status.json
    ```

    It should show `signalling`, `relay` and `notifications` as `up`.

### Staging site (Cloudflare Pages)

1. Cloudflare account (free) → Workers & Pages → Create → Pages → **Direct Upload** project named `lullo` (no Git connection, so Cloudflare gets no access to the repository).
2. Settings › General › **Enable access policy** for preview deployments (Cloudflare Access, free for up to 50 users), so staging is visible only to you.
3. API token: My Profile › API Tokens › Create › custom token with **Account › Cloudflare Pages › Edit** only, for this account only, with an expiry date.
4. In GitHub: Settings › Environments › create **staging** and **production**. In **production**, add yourself as a **required reviewer** and limit deployment branches to `main`. In each environment add:
   - secrets `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID`;
   - the variable `LULLO_API_HOST` (`api.staging.<domain>` or `api.<domain>`).

   Then add the repository variables `CF_PAGES_PROJECT=lullo`, `LULLO_STAGING_URL=https://staging.lullo.pages.dev/` and `LULLO_SITE_URL=<production URL>`.
5. Actions › **deploy site** › Run workflow › `staging`. The workflow builds the site with `--env staging --preview` (TEST VERSION label, separate storage, not indexed), uploads it to the `staging` branch of the Pages project, then runs `tools/check-deploy.py` against what is served.
6. Check it yourself:

   ```bash
   python3 tools/check-deploy.py --site https://staging.lullo.pages.dev/ --api https://api.staging.<domain>
   ```

   Then pair a real iPad and iPhone on staging and run device tests 1–15 in `docs/MANUAL_DEVICE_TESTING.md`.

## 3. Production

Production is the same steps with a second server, its own secrets, `LULLO_ENV=production`, the `production` environment (needs your approval in GitHub), and the site on your domain:

- Cloudflare Pages › Custom domains › add `<domain>`. Cloudflare issues the certificate.
- Optional, only once everything is settled: `--hsts-preload` in the build and submit the domain to hstspreload.org. This is **hard to undo**; it's an owner decision, not a default.

Before production: `docs/RELEASE_CHECKLIST.md` (Phase 9 section), staging verified on real devices, and the migration announcement ready (`docs/MIGRATION_GUIDE.md`).

## Updating

- **Site**: merge to `main` (CI green, owner approval), then run **deploy site** › `production` and approve it. The workflow refuses production from any branch but `main`.
- **Services**:

  ```bash
  cd lullo && git fetch && git checkout <tag> && cd deploy && docker compose --env-file .env up -d --build lullo-services
  ```

  SIGTERM drains gracefully: live calls continue peer to peer, and devices reconnect to signalling with fresh tokens (tested: `tests/infra.py outage`).
- **Images**: Dependabot proposes base-image and dependency updates as pull requests (`.github/dependabot.yml`).

## Rollback

| What | How | Time |
|---|---|---|
| Site on Cloudflare Pages | Dashboard › the project › Deployments › an earlier production deployment › **Rollback**. Or run **deploy site** from the earlier commit | Seconds |
| Site on GitHub Pages | `git revert` through a pull request | 1–2 minutes |
| Services | `git checkout <previous tag>` then `docker compose up -d --build lullo-services`. The data format is unchanged within v1 | About a minute |
| Turning the services off for families without a site rollback | Deploy the site with a `lullo-config.json` that names no services (build without `--api`). Devices fall back to the public PeerJS server and direct ntfy | One site deploy |
| Relay costs out of control | `TURN_RELAY=off` in `.env` then `docker compose up -d lullo-services` (STUN only; relayed families lose video until it is back on) | Seconds |

Every rollback of the services leaves pairing intact: pairing lives on the devices, not on the server.

## Backup and recovery

The services keep very little, all in the `services-data` volume:

| File | What | If lost |
|---|---|---|
| `salt` | Random per-installation salt for hashed room ids | Room bindings and subscriptions can't be matched. Nurseries re-bind on their next connection; phones turn alerts off and on |
| `binds.json` | Room address → device key bindings (hashed) | Any key could claim a room address until its nursery reconnects (it re-binds at once). Restore it |
| `subs.json`, `watches.json` | Alert subscriptions and watches | Phones must turn Lullo notifications off and on again |
| `devices.json` | Phase 10 device registrations | Re-registered automatically later |

Back up daily:

```bash
docker run --rm -v lullo_services-data:/d:ro -v $PWD/backups:/b alpine tar czf /b/services-$(date +%F).tgz -C /d .
```

Keep 14 days, encrypted at rest (for example `age` or `gpg`), off the server. The secrets live in your password manager, not in these backups. Restore by stopping `lullo-services`, extracting into the volume, and starting it again.

Care records, pairings and keys are **not** on the server and can't be restored from it. Each nursery keeps its own care history (`Back up` on the nursery dashboard).

## Alerts for the native apps (optional)

Needs an Apple Developer account (paid yearly) and a Firebase project (free). Without them, the native apps still alert while Lullo is running, and through ntfy.

1. **Apple:** Certificates, Identifiers & Profiles › Keys › **+** › Apple Push Notifications service. Download the `.p8` once. Put it in `deploy/secrets/apns_key` (mode 0600, owner 1000).
2. **Google:** Firebase console › Project settings › Service accounts › Generate new private key. Put the JSON in `deploy/secrets/fcm_account`. The account needs only the *Firebase Cloud Messaging API Admin* role.
3. In `compose.yml`, add `apns_key` and `fcm_account` to the `secrets:` list of `lullo-services` and to the top-level `secrets:` (`file: ./secrets/…`).
4. In `.env`: `APNS_KEY_FILE=/run/secrets/apns_key`, `APNS_KEY_ID=…`, `APNS_TEAM_ID=…`, `APNS_TOPIC=app.lullo.monitor` (the app's bundle id), `FCM_SERVICE_ACCOUNT_FILE=/run/secrets/fcm_account`.
5. `docker compose up -d lullo-services`, then send a test from the app: Settings › Alerts while Lullo is closed › Send a test through the nursery. "Received by this phone" is the only proof of delivery.

## Rotating secrets

| Secret | How | Effect on families |
|---|---|---|
| TURN shared secret | 1) Add the new secret first in `secrets/turn_secrets` (`new,old`) and restart **coturn and the services**. 2) Wait longer than `TURN_TTL` (6 h). 3) Remove the old one and restart both | None (tested in `tests/infra.py relay`) |
| Admin token | Replace `secrets/admin_token`, restart the services, update your monitoring | None |
| VAPID key pair | Generate a new pair and restart. **Every existing Web Push subscription stops working** (push services refuse the new key for it): phones show that the alert didn't reach the push service, and each parent must turn Lullo notifications off and on. Do this only if the private key leaked | Phones re-enable notifications |
| Cloudflare API tokens | Roll them in the Cloudflare dashboard, then update the GitHub environment secrets | None |
| APNs key | Create a second key at Apple, replace `secrets/apns_key` and `APNS_KEY_ID`, restart, then revoke the old one | None |
| Firebase service account | Create a new key, replace `secrets/fcm_account`, restart, delete the old key | None |
| ntfy token | Replace it in your ntfy account, then `NTFY_TOKEN` | None |

## Least privilege

- The services run as uid 1000 with a read-only root filesystem, no Linux capabilities, `no-new-privileges`, 256 MB memory and 128 processes. Only port 8787 is exposed, and only to Caddy.
- coturn runs as uid 1000 (no root, relay ports above 1024), with host networking because it needs a port range.
- Caddy keeps only `NET_BIND_SERVICE` and keeps no access log (WebSocket URLs carry ids).
- The GitHub deploy workflow has `contents: read` only. Its Cloudflare token can edit Pages and nothing else. Production needs a required reviewer.
- `/metrics` needs the admin token. There is no other admin interface.

## Incident response

`docs/INCIDENT_RESPONSE.md` applies. For the services:

- **Suspected compromise**: stop the services (`docker compose stop`). Families fall back automatically only if the site's config is changed (deploy a no-services build). Then rotate every secret above and rebuild the server from a clean image.
- Logs hold no pairing secrets, keys, media, care data or push credentials (tested: the logger drops fields whose names match token, secret, signature, endpoint, key and similar).
