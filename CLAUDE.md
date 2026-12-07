# Lullo: notes for Claude

Lullo is a two-device baby monitor that runs in the browser. One device (iPad, tablet or computer with a webcam) sits in the nursery; the parent watches from a phone. It is live for the owner's family at **https://jaimeew7675-boop.github.io/lullo/**, so treat `main` as production.

## How it ships

- **The app is `index.html`** (HTML, CSS and JS in one file, no build step). Keep it that way unless there is a strong reason. Other served files: `vendor/` (the two libraries, byte-identical to npm), `fonts/` (self-hosted, SIL OFL), for Add to Home Screen `manifest.webmanifest` and `icon-180.png` / `icon-192.png` / `icon-512.png` (iOS needs PNG icons), and `og-image.png` (1200×630 link preview, made from `fonts/`; no tracking).
- **After every edit to `index.html`, run `python3 tools/csp-hash.py`.** The CSP allows the one inline `<script>` and the one `<style>` only by their SHA-256 hashes; a stale hash means the app does not run (or loses its styles). `tests/run.sh` checks it.
- **No `style="…"` attributes** (in HTML or in strings built by script): the CSP blocks them. Use a class (utilities like `.mt8`, `.bg-rose` sit after `[hidden]` in the stylesheet) or set `el.style.x` from script.
- **GitHub Pages deploys `main`** (branch `main`, folder `/`). A push to `main` is live within a minute or two. `.nojekyll` makes Pages serve files as they are.
- **Bump `const VER='YYYY.MM.DD-N'` on every change** to `index.html`. Devices compare their `VER` with the server copy and update themselves (see "Auto-update"). Without a bump, phones keep the old version.
- The repo must stay **public**: GitHub Pages on a free plan only publishes public repos. Nothing secret lives in the code; pairing codes are generated on the device.

## Architecture

- **Libraries (vendored, pinned):** `vendor/peerjs.min.js` (peerjs 1.5.5) and `vendor/qrcode.js` (qrcode-generator 1.4.4), loaded with SRI. Fonts: Young Serif + Nunito Sans in `fonts/` (latin + latin-ext). No CDN or font service is contacted.
- **Connection:** WebRTC through PeerJS. The free PeerJS cloud server is used only for signalling; video and audio go peer to peer (DTLS-SRTP), with PeerJS's default STUN/TURN. Add `?peer=host:port` (and `&ps=1` for TLS) to point at another PeerJS server; the tests use this. It only works when the page itself is on `localhost`/`127.0.0.1`, so a crafted link can't send a nursery's code to someone else's server.
- **Pairing (see `docs/SECURITY_ARCHITECTURE.md`):** the nursery's 12-character **room code** (`lullo-code`) is only an address: its peer id is `lullo-<code lowercase>`. Access needs a **device key** and an **invitation**:
  - Every device has an ECDSA P-256 key pair (WebCrypto, private key non-extractable, IndexedDB `lullo`/`keys`/`device`). Device id = first 96 bits of SHA-256 of the public key (16 base64url chars).
  - Invites (`N.invites`): 26-char secret for the QR link `…/#r=<room>&i=<secret>&f=<nursery id>` and a 10-char typed code; role; 10 minutes; single use. The fragment is stripped from the address bar on load.
  - Handshake on every connection (JSON serialization only, protocol `v:2`; older devices get `deny {why:'update'}` or a refusal telling them to update): nursery `chal {v,n,pk}` → phone `auth {v,n,pk,sig,name,inv?}` → nursery `wait` (new device, needs Accept) / `ok {sig,role,exp,id,pv?}` / `deny {why}`. Signatures cover the transcript `lullo-auth-1|room|nN|nP|nursery pk|phone pk|nursery DTLS fp|phone DTLS fp`. The phone pins the nursery key (`lullo-pair`).
  - Paired devices: `lullo-devs` on the nursery `{id:{pk,name,role,exp,added,last}}`. Roles: owner, parent, viewer; babysitter = parent with a 12 h expiry. Permissions (`CAN`, `NEED`) are enforced on the nursery for every message.
  - "Remove" cuts one device off at once; "Remove all phones" forgets every device and topic and changes the room code. A refreshed nursery can hit `unavailable-id` for up to about a minute; it retries every 8 s.
- **Media direction:** after authentication the **nursery calls the phone** with its camera/mic stream (the phone answers receive-only). Talk-back is a second call from phone to nursery. Each call is bound to the session: the caller sends `mfp {id,l,r}` (DTLS fingerprints) over the data channel, the other side drops the call if they don't match and echoes `mfp` back on a match. **The caller places every call with its tracks detached (`hold`, `replaceTrack(null)`) and attaches them (`release`) only after that echo**, so no media is sent before verification (F25). Talk-back plays only after that, while the phone holds Talk, for at most 60 s; the phone pings every second while talking and the nursery stops talk-back after 3.5 s of silence from it (F24).
- **Data messages** (JSON; schemas `TO_N` and `FROM_N` in `index.html`, unknown keys rejected, phone → nursery max 1200 chars, rate-limited):
  - nursery → phone: `chal`, `wait`, `deny`, `ok`, `hello {st,since,on,events,moves,logs,role}`, `info {duty,dutyName,push,play,light,sens,auto,timer,vol,parents,cams,video,ver}` (`push` is this phone's own alert status only: `{on,at,ok,test}`), `st`, `lv {v,c,s}` (about every 300 ms), `mv {at}`, `logs {items}`, `cleared`, `hb {cam,mic,vis,bat,chg}` (every 2 s), `mfp`, `talkoff`, `nope {what}`, `devs {list,pend}` and `inv {link,room,short,exp,role}` (owners)
  - phone → nursery: `auth`, `ping` (every 3 s), `name {name}`, `q {v}`, `mfp`, `snd {k}`, `song {k}`, `stop`, `vol {v}`, `timer {v}`, `light {c,b}`, `sens {v}`, `auto {v}`, `flip`, `talk {on}`, `duty {on}`, `push {topic}`, `ptest` (Send a test: the nursery posts a test alert to this phone's topic; `NEED` push, once per 30 s per device id, at most 6 an hour per nursery), `log {k,at?}` (at: Log earlier; refused if over 60 s ahead or 7 days back), `edlog {id,k,at}` (Edit an entry, same checks; `NEED` log), `unlog {id}`, and for owners `devs`, `approve {rid}`, `reject {rid}`, `revoke {id}`, `mkinv {role}`, `clearlog`
  - Keep any single message under 16 KB: PeerJS's JSON channel refuses larger ones (history is trimmed for that).
- **Watchdogs:** the nursery drops a phone after 15 s without a message, an unauthenticated connection after 10 s (the oldest is dropped when the 4 slots are full), a waiting one after 2 min; a waiting phone gives up after 2.5 min. The phone declares the connection lost after 8 s without data, chimes every 15 s while lost, and rebuilds the connection every 12 s. A first attempt with no progress for 15 s is rebuilt (F27). If the PeerJS server drops, both sides keep live connections and reconnect to it in the background (F26); don't destroy a peer that still has open connections. Refusals from a nursery that hasn't proved its key never stop the alarm or clear the pairing.

## Security

Read `SECURITY.md`, `PRIVACY.md`, `docs/THREAT_MODEL.md` and `docs/SECURITY_ARCHITECTURE.md` before changing pairing, messages, storage or anything that leaves the device.

- **CSP** (meta tag): `script-src 'self' 'sha256-…'` and `style-src 'self' 'sha256-…'` (update with `tools/csp-hash.py`), fonts from the page, network only to the page, `0.peerjs.com`, `ntfy.sh` and localhost (tests). Adding a new outside service means editing the policy and PRIVACY.md.
- **Integrity hashes:** both `vendor/` scripts carry `integrity` (sha384). To change a library: copy the exact npm file into `vendor/`, recompute the hash (`openssl dgst -sha384 -binary vendor/<file> | openssl base64 -A`), regenerate `docs/sbom.cdx.json`.
- **Framing:** the page refuses to run inside another site's frame (Pages can't send `frame-ancestors`).
- **Locked-phone alerts** go through ntfy.sh, opt-in per phone. Only the text ("Crying in the nursery") and a random topic (`lullo-` + 26 chars, about 129 bits) leave the house. Topics are never sent to other phones and are deleted when a device is removed.
- **Test hooks:** `window.__lullo` (`setSt`, `N`, `C`, `authed`) and `?peer=` exist only on localhost pages.
- **`referrer` is `no-referrer`.**
- **Never** trust ids, names or roles from message bodies; never send anything but `chal`/`wait`/`deny` before authentication; check permissions on the nursery, not just in the phone UI.

## Nursery (state `N`)

- **Set-up guide** (`#nursery[data-step]` 1–4, then `done`): Allow camera and microphone (the tap browsers need) → Check the picture (`renderCaps`) → Place it safely → Invite a caregiver. Pairing and media start at step 1, so Skip never skips security. `done` is the dashboard (`renderNHealth`, `nDiag`, `renderNSound`); `lullo-nset` makes Resume go straight there. Cards use `.nc` with `.s1`–`.s4`, `.s-only`, `.d-only`.
- Destructive actions (Remove, Remove all phones, Clear care history, Turn off, Delete all data) confirm through `ask()` (`<dialog id=ask>`), not `confirm()`.
- **Media setup (`setupMedia`)** steps down so a camera is found whenever possible: saved device ids → default camera+mic → plain `{video:true,audio:true}` → camera alone (cry detection off) → mic alone (sound-only mode). It stops early on `NotAllowedError` so the user isn't prompted repeatedly. Never add hard constraints (`max`, `exact` except saved device ids); some webcams reject them.
- **Device pickers** (computers only; hidden on iPads, tablets and phones, where the phone's Camera button switches cameras) list the cameras and mics the browser actually sees (`enumerateDevices`). There is deliberately no front/back switch; the phone's Camera button cycles cameras and hides when there is only one.
- **Cry detection** (10 Hz loop, decisions once a second): level is RMS in dB mapped 0–1 (−60 dB → 0, −10 dB → 1). An adaptive noise floor follows the quiet room. Thresholds: `base = 0.6 − sens/100 × 0.35`; cry = floor + base, fuss = floor + 0.45 × base, both raised slightly while the nursery is playing a sound. **Cry** needs 3 s above the cry line with ≥45% of energy in 250–4000 Hz. Fuss after 3 s above the fuss line; quiet after 20 s below. Detection pauses while a parent talks, plus 3 s after; this is tracked per phone, so a phone that drops mid-talk can't leave detection off.
- **Sounds** are generated with Web Audio: shush, white, rain (pink), deep hum (brown), ocean, heartbeat, plus 3 public-domain lullabies (Twinkle Twinkle, Frère Jacques, Au clair de la lune) and "Moon drift", a generated original. Fade-out timer 15/30/60 min or never. Auto-soothe plays shush after 5 s of crying and stops after 2 min of quiet.
- **Night screen** ("Start monitoring") is black on purpose, so the screen doesn't light the room; streaming continues. Tapping shows controls for 20 s. The night light is a coloured glow on that screen, controllable from the phone.
- **Movement** (`mvTick`, twice a second): 48×27 greyscale frames from the preview video, compared after removing the average brightness (so the night light or exposure changes don't count). Movement starts when 2.5% of pixels change on two readings in a row and ends after 30 s of stillness; muted briefly after a camera switch or night-light change. Not a breathing monitor; the UI says so.
- **Kept on the nursery in `localStorage`:** state changes (`lullo-ev`, 24 h), movement (`lullo-mv`, 24 h), the care log (`lullo-log`, 7 days), paired devices (`lullo-devs`), duty and ntfy topics (in `lullo-n`, keyed by device id). Phones with history permission get them in `hello`. `lullo-sv` is the storage version (2); old `lullo-pcode`/`lullo-pid` keys are deleted on load.
- **Nursery controls:** New invite (with role), Accept/Reject requests, Paired phones (Remove), Remove all phones, Clear care history, Turn off nursery, Delete all Lullo data.
- **Health:** heartbeat `hb` reports camera/mic track state, page visibility and battery. Cry decisions are skipped while the mic isn't live.
- **Safety limits:** volume 100% = gain 0.7, default 40%; night light changes from phones at most every 1.5 s.
- **On duty:** one device id at a time. It counts while that phone is connected or has locked-phone alerts on. Other phones don't chime for crying until it lasts 3 minutes (movement chimes follow the same rule).
- **Locked-phone alerts:** on entering crying, the nursery POSTs JSON to `https://ntfy.sh/` for the phone on duty (or every phone with a topic), at most once a minute; after 3 minutes of crying it sends to every phone. A failed POST is retried once after 15 s. Status is kept per device (`N.pushSt`) and sent only to that phone. Guide: `docs/NOTIFICATIONS.md`.
- **Data saver** is per phone: `RTCRtpSender.setParameters` with half resolution, 15 fps, 250 kbit/s (about 80% less data). WebKit (`WEBKIT`: Safari and every iOS browser) is never asked to scale, because it stalls and can hang (F28); elsewhere, if no frames go out within 3 s of scaling, `qCheck` sets `p.noScale` and keeps only the bitrate and frame-rate limits.
- Wake Lock keeps the screen on while the page is visible.

## Parent phone (state `C`)

Architecture: `docs/UI_ARCHITECTURE.md`. Joins with an invite link (QR) or room + invite code, then waits for Accept (three steps shown). Live view (`#watch` > `#stage`) with a toolbar (hold-to-talk, listen, brighten, photo, saver, camera, full screen), a status strip with a live meter ("No sound data" when levels stop) and who is on duty, a health banner (Sound unavailable, Camera unavailable, Video frozen, nursery not on screen, battery low) and a "Not live" label on stale video. The state word comes from `pState()`: Quiet only when the connection, the nursery's mic and its page are all healthy. Sections (`go(sec)`, `#pmain[data-sec]`; bottom nav on phones, sidebar ≥1024 px; navigation never touches the connection): **Home** (welcome, quick actions, last care, recent alerts, sound, health, duty; cards ordered and hidden with Customise), **Monitor** (connection health, Connection details, Nightstand), **Soothe** (categories, favourites, timer, volume, auto-soothe, night light), **Care** (12-hour lanes, stats, filters, Log earlier, Edit and Delete with confirmation; logged sleep only, never inferred), **Settings** (Monitoring, Sound and alerts, Locked-phone alerts, Appearance, Family and access, Privacy, Help with a redacted diagnostic summary `diagText()`). On phones Soothe/Care/Settings keep a compact live bar with Talk. **Nightstand** (`openStand`): dark bedside clock with state, last feed/diaper, duty and playing; layouts Status, Sound meter, Video, Full, Minimal; brightness and auto-dim; `#nsWarn` always shows crying, lost connection and health warnings above the dimming. Preferences (`lullo-prefs`, this device, validated by `cleanPrefs()`): theme (system/light/dark/night), text size, density, clock, start section, reduced motion, cards, favourites, Nightstand. Controls the role doesn't allow are hidden (and refused by the nursery anyway). Link states: Connecting, Authenticating, Waiting for approval, Connected, Degraded, Reconnecting, Not connected, plus Monitoring interrupted and Can't hear the nursery. Settings › Connection details (`#diagD`, `diag()`) shows link, path (direct/relay), round trip, frames, loss and the nursery's version from the phone's own `getStats`. A relay (TURN) server is saved on the phone only; that is enough, since the phone's offer and answer carry relay candidates. Alerts chime when crying starts and when the connection drops. State changes are also announced to screen readers through the hidden `#srSt` (role=status). iPhones pause web audio when locked, so the UI tells parents to keep the phone unlocked or turn on locked-phone alerts (ntfy).

Phones and tablets in the browser see an "Add to Home Screen" hint on the home page. On iOS a Home Screen app has its own storage, so it must be paired again.

## Preview (test version)

A copy built by `tools/make-preview.sh` (which sets `const PREVIEW=true` and re-hashes the CSP) is a test version: storage keys use `lullo-preview-` (`SK`), the key database is `lullo-preview` (`DBN`), a TEST VERSION label shows, and Delete all data there leaves the live app's data alone. `tools/make-preview.sh <dir>` builds the copy (Home Screen name "Lullo TEST"), `tools/preview.sh` serves it on localhost. Deploying it publicly (a `preview/` folder on `main`) needs the owner's approval: `docs/DEPLOYMENT_GUIDE.md`.

## Auto-update

Every page checks `index.html?check=<timestamp>` (no-store) on open, on return to the app, and every 10 min. If the server's `VER` differs: an **idle** device reloads into it right away (`?v=<new>`); a device that is **monitoring or watching never reloads mid-session**, since that would cut the stream and trigger the lost-connection alarm. It shows a banner and updates when the session ends or on tap. A `sessionStorage` guard prevents reload loops.

## Testing

```bash
npm install                         # local PeerJS server + libraries for offline tests
pip install playwright && python -m playwright install chromium
npm test                            # = bash tests/run.sh
```

`tests/run.sh` checks the CSP hash, starts a local PeerJS server (127.0.0.1:9000) and a static server (127.0.0.1:8080), then runs `tests/e2e.py`. That script drives a nursery and phones in separate browser contexts with Chrome's fake camera and mic. Phones pair the real way (`connect_phone`: invite link, then Accept on the nursery). Groups (`python3 tests/e2e.py <group>`):
- `ui`: set-up guide, sections keep the connection, preferences (persist, hostile values cleaned), Customise, favourites, Log earlier/Edit/Delete, diagnostic summary redaction, Nightstand warnings, focus not obscured, layouts 320–2560 px, axe in every theme
- `ipad`, `pairing`, `camera`, `update`, `extras`: the app's features, camera failure modes, auto-update, two phones, alerts, data saver, relay
- `security`: Try again after refusal, tampered library, injected script, third-party requests, framing, `?peer=` and test hooks off localhost
- `attacks`: `tests/attacker.html` speaks the protocol with its own key: room code alone, unknown device, wrong/expired/reused invite, replay, wrong session binding, spoofed key, approval, viewer limits, malformed/oversized/prototype-pollution messages, rate and connection limits, media binding, talk-back limits, owner phone management, removal, expiry, lockout, remove all
- `fake`: a fake nursery takes the nursery's id; the phone must send nothing and keep alarming
- `health`: talk-back stops on disconnect, mic/camera loss, frozen video
- `data`: hostile links, migration, stored secrets, non-extractable key, ntfy topics and status, console, clear history, delete all
- `a11y`: axe-core (WCAG 2.1 A/AA, run through CDP), accessible names, keyboard, focus, screen-reader announcements, reduced motion
- `mobile`: 8 viewports (emulated, not real devices): sideways scrolling, 44 px targets, video and Talk on screen, no service worker
- `outage`: the PeerJS server is killed for 40 s; live sessions must survive and pairing must work afterwards
- `preview`: the `/preview/` copy keeps its own storage and key database
- `stall`: the phone's first connection attempt hangs on purpose; it must retry by itself
- `saver`: Data saver falls back when scaling stops the video, and keeps scaling where it works
- `ntfy` (not in `npm test`; needs internet): a real alert from the nursery reaches ntfy.sh and is read back from the topic (two messages to a fresh random topic; never use it as a load test)
- `network` (not in `npm test`; needs `tc netem`, root or sudo): latency, loss and bandwidth limits

`bash tests/run.sh compat` runs `tests/compat.py`: a nursery and a phone in every pair of Chromium, Firefox and WebKit (`python -m playwright install firefox webkit`), with axe-core in each engine. Playwright's WebKit is not Safari on iOS. In a container without mDNS, Firefox needs `media.peerconnection.ice.obfuscate_host_addresses` off to reach another engine (set in the script). Playwright screenshots in WebKit inject a stylesheet that the CSP rightly refuses; the script ignores errors during screenshots only. CI's `browsers` job runs it plus key groups in Microsoft Edge.

`tests/endurance.py --minutes N --phones K` runs a real wall-clock night (sounds, light, cries, care log, hidden page, reloads) and checks for leaks; `tests/perf.py` measures CPU, layout, memory and bitrate for 1 and 3 phones and Data saver. Both accept `LULLO_URL`/`LULLO_PEER` to test another copy. Never describe a shortened run as a longer one. Results: `docs/PERFORMANCE_REPORT.md`.

Supply-chain checks: `python3 tools/verify-vendor.py` (vendored files byte-identical to npm, SRI matches), `python3 tools/secret-scan.py --history`, `npm audit`. CI runs them in the `supply-chain` job; `.github/workflows/release.yml` tests the live site through the real PeerJS cloud after each push to `main`.

`python3 tests/e2e.py live` (not in `npm test`; needs internet) pairs two browsers through the real PeerJS cloud. It tests the local copy by default; `LULLO_LIVE=https://jaimeew7675-boop.github.io/lullo/` tests the live site. The cloud environment must allow `0.peerjs.com` and `jaimeew7675-boop.github.io`. CI: `.github/workflows/test.yml` (read-only permissions, actions pinned by SHA).

Set `CHROME=/path/to/chrome` to use a system Chrome instead of Playwright's Chromium. Screenshots go to `tests/out/` (git-ignored); `python3 tools/screenshots.py <dir>` captures every screen for design review (`docs/PHASE_5_SCREENSHOTS.md`). Run the tests before every push to `main`, and push to `main` only with green CI on the branch and the owner's approval (`docs/RELEASE_CHECKLIST.md`). Real iPad/iPhone behaviour (Safari autoplay, screen lock, camera permissions) can't be covered here, so say so when a change depends on it.

## Design

Full system: `docs/DESIGN_SYSTEM.md` (tokens, themes, components, states, writing); accessibility: `docs/ACCESSIBILITY.md`. Use colour roles (`--bg --p1 --p2 --line --ink --mute --glow(-t) --rose(-t) --deep(-t) --ok-t`), never raw colours; themes are `[data-theme=light|night]` on `<html>` (dark is `:root`). Icons come from the inline sprite (`ic('name')`). Plum night ground `#15111b`, panels `#1e1826`/`#2a2233`, lines `#3c3248`, ink `#f6efe6`, muted `#c3b6c6`, peach glow `#ffb385` (primary actions), coral `#ff7d8c` (crying, alarms), lavender `#7f8aec` (calm). Young Serif for headings and big figures, Nunito Sans for everything else. Controls are at least 44 px. Keep the nursery screens dark and dim at night. Respect `prefers-reduced-motion`.

## Rules for this project

- Say "Lullo is not a medical device and does not monitor breathing" wherever monitoring is described. Keep the safe-placement advice: at least 1 m (3 ft) from the crib, cables out of reach.
- Don't add accounts, analytics or any server that sees video.
- The owner tests on a real iPad, iPhone and a computer and mostly works from a phone: explain changes plainly and briefly, and say which device each change affects.
- Don't weaken a security test to make it pass. New message types need a schema, a permission (`NEED`) and a test. Follow `docs/RELEASE_CHECKLIST.md` before a release.

## Ideas not built yet

- From the earlier single-device prototype: cry translator (likely reason from the care log), sleep forecast.
- A native iOS app, so locked-phone alerts don't need the ntfy app.
