# Deployment guide

How Lullo gets to families, how to test a release candidate without touching the live monitor, how to release, and how to roll back.

## How production works

- **Production is the `main` branch**, served by GitHub Pages at https://jaimeew7675-boop.github.io/lullo/. A push to `main` is live within a minute or two. GitHub Pages' own "deploy from branch" does the deployment; no workflow or secret is involved.
- Devices check the server's `VER` on open, on return to the app and every 10 minutes. An **idle** device reloads into the new version; a device that is **monitoring or watching never reloads mid-session**; it shows a banner and updates when the session ends.
- There is **no service worker**, so no device can be held on an old (possibly insecure) version.

## Test a release candidate without replacing the live version (preview)

A preview copy is built with `tools/make-preview.sh`, which switches the copy into test mode: it shows a **TEST VERSION** label and keeps **its own pairings, keys and history** under separate names (storage keys `lullo-preview-…`, key database `lullo-preview`). The live app's files are never in test mode. A preview nursery gets its own room code, so live phones don't connect to it. The automated `preview` test group checks this.

**Limits:** every GitHub Pages site of an account shares one web origin (`jaimeew7675-boop.github.io`), so on GitHub Pages the separation is by name only. The preview's code *could* read the live app's storage and use its device key on that browser. Treat a preview as having the same trust as the live app: only deploy code you'd be willing to release. A host with its own address (option C) separates them fully.

### Option A: GitHub Pages preview folder (simplest; needs your approval)

Adds a copy of the release candidate at **https://jaimeew7675-boop.github.io/lullo/preview/**. The live app at `/lullo/` is not changed and no device updates (its `VER` is unchanged), but it is a push to `main` and the preview becomes publicly reachable at that address. Say "deploy preview" and Claude will:

1. copy `index.html`, `vendor/`, `fonts/`, `manifest.webmanifest` and the icons from the release-candidate branch into `preview/` on `main`;
2. push, wait for Pages, run the live test against `…/lullo/preview/`;
3. tell you the link. Open it on the iPad (Nursery) and the iPhone (scan the QR code). Both show TEST VERSION.

Remove it afterwards by deleting the `preview/` folder from `main` (Claude can do this when you say so).

### Option B: on one computer only (no publishing)

Camera, microphone and WebCrypto need a secure page. `localhost` counts as secure, but only on that computer, so this tests a Windows or Mac nursery and a second browser window as the phone; it can't reach an iPhone or iPad.

```bash
git clone https://github.com/jaimeew7675-boop/lullo.git
```

```bash
cd lullo && git checkout phase-4-rc && npm ci
```

```bash
bash tools/preview.sh
```

Then open http://localhost:8080/preview/?peer=localhost:9000 in two browser windows (one Nursery, one Phone).

### Option C: a separate host (later)

Cloudflare Pages or Netlify give each branch its own preview address on its own origin. That needs an account and moves hosting; see `docs/INFRASTRUCTURE_OPTIONS.md`.

## Release (owner approval required)

1. Work through `docs/RELEASE_CHECKLIST.md`: automated checks, **green CI on the release branch**, release gates, and the device tests in `docs/MANUAL_DEVICE_TESTING.md` for the devices the change affects.
2. Merge the pull request into `main` (or ask Claude to fast-forward `main`).
3. Within about 2 minutes Pages serves the new `VER`. The **release check** workflow then pairs two browsers through the real PeerJS cloud against the live site. Check that it is green (Actions tab).
4. Watch one real nursery and phone update: idle devices update by themselves; monitoring devices update when the session ends or when the banner is tapped.

### Upgrading families from `2026.12.04-3` to the Phase 4 release

- The protocol version goes from 1 to 2 (media is held back until each call is verified). A phone and nursery must both be on the new version to connect.
- **No re-pairing is needed** for devices already paired on `2026.12.04-3`: keys and pairings are kept.
- An updated phone connecting to a nursery still on the old version says "The nursery is running an older version…". A phone still on the old version **can't** understand the updated nursery: it shows Not connected and chimes every 15 s until it updates. Its update banner appears within 10 minutes (tap it). Idle devices update by themselves within 10 minutes.
- **Update both devices together:** after the release, reload the nursery, then reload each phone (or close and reopen the Home Screen app).
- During the update window, keep normal supervision: a monitoring session on the old version continues until it ends, then updates.

### Upgrading from `2026.12.04-1` or earlier

Those versions used a shared pairing code. After updating, every phone shows that it needs a new invite. On the nursery: **New invite**, scan it on each phone, **Accept**. Settings such as names and alert sounds are kept.

## Rollback

Prefer fixing forward. If a release must be undone:

```bash
git checkout main && git pull
```

```bash
git revert --no-edit <bad-commit>
```

```bash
git push origin main
```

Idle devices pick up the reverted version within 10 minutes; monitoring devices when their session ends.

**Never roll back to before `2026.12.04-2`.** That would restore the old pairing, which the threat model rates Critical (anyone with the room code could watch). If rolling back to `2026.12.04-3` (protocol 1) from protocol 2, devices on protocol 2 will be told the other side is older and need a reload, the same as an upgrade.
