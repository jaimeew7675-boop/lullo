# Lullo: notes for Claude

Lullo is a two-device baby monitor that runs in the browser. One device (iPad, tablet or computer with a webcam) sits in the nursery; the parent watches from a phone. It is live for the owner's family at **https://jaimeew7675-boop.github.io/lullo/**, so treat `main` as production.

## How it ships

- **Everything is in `index.html`** (HTML, CSS and JS in one file, no build step). Keep it that way unless there is a strong reason. The only other served files are for Add to Home Screen: `manifest.webmanifest` and `icon-180.png` / `icon-192.png` / `icon-512.png` (iOS needs PNG icons).
- **GitHub Pages deploys `main`** (branch `main`, folder `/`). A push to `main` is live within a minute or two. `.nojekyll` makes Pages serve files as they are.
- **Bump `const VER='YYYY.MM.DD-N'` on every change** to `index.html`. Devices compare their `VER` with the server copy and update themselves (see "Auto-update"). Without a bump, phones keep the old version.
- The repo must stay **public**: GitHub Pages on a free plan only publishes public repos. Nothing secret lives in the code; pairing codes are generated on the device.

## Architecture

- **Libraries (CDN, pinned):** `peerjs@1.5.5` and `qrcode-generator@1.4.4` from jsDelivr. Fonts: Young Serif + Nunito Sans from Google Fonts.
- **Connection:** WebRTC through PeerJS. The free PeerJS cloud server is used only for signalling; video and audio go peer to peer (DTLS-SRTP), with PeerJS's default STUN/TURN. Add `?peer=host:port` (and `&ps=1` for TLS) to point at another PeerJS server; the tests use this. It only works when the page itself is on `localhost`/`127.0.0.1`, so a crafted link can't send a nursery's code to someone else's server.
- **Pairing:** the nursery makes a 12-character code (alphabet without 0/O/1/I/L), stored in `localStorage` as `lullo-code`. The nursery's peer id is `lullo-<code lowercase>`. The QR encodes `?room=<CODE>`. "New code" drops every paired phone. A refreshed nursery can hit `unavailable-id` for up to about a minute while the server releases the old id; it retries every 8 s.
- **Media direction:** the phone opens a data connection, then the **nursery calls the phone** with its camera/mic stream (the phone answers receive-only). Talk-back is a second call from phone to nursery with the phone's mic.
- **Data messages** (JSON over the data connection):
  - nursery → phone: `hello {st,since,on,events,moves,logs}`, `info {duty,dutyName,play,light,sens,auto,timer,vol,parents,cams,video}`, `st {st,since}`, `lv {v,c,s}` (level plus cry/fuss thresholds, about every 300 ms), `mv {at}` (movement started), `logs {items}`
  - phone → nursery: `hi {name,id}`, `ping` (every 3 s), `snd {k}`, `song {k}`, `stop`, `vol {v}`, `timer {v}`, `light {c,b}`, `sens {v}`, `auto {v}`, `flip`, `talk {on}`, `q {v:'low'|'high'}` (data saver), `duty {on}`, `push {topic}` (ntfy topic or null), `log {k}`, `unlog {id}`
  - Each phone has a stable id (`lullo-pid`, 12 chars) sent in `hi`, so duty and locked-phone alerts survive reconnects.
- **Watchdogs:** the nursery drops a phone after 15 s without a message. The phone declares the connection lost after 8 s without data, chimes every 15 s while lost, and rebuilds the connection every 12 s.

## Security

- **Integrity hashes:** both CDN scripts carry `integrity` (sha384) and `crossorigin="anonymous"`. If you change a library version, recompute the hash (`curl -s <url> | openssl dgst -sha384 -binary | openssl base64 -A`), or the app will refuse to load it.
- **Content-Security-Policy** (meta tag): scripts only from the page and jsDelivr, styles/fonts from Google Fonts, network only to the page, `0.peerjs.com`, `ntfy.sh` (locked-phone alerts) and localhost (tests). Adding a new outside service means editing the policy.
- **Locked-phone alerts** go through ntfy.sh, opt-in per phone. Only the text ("Crying in the nursery") and a random 30-character topic leave the house; never video or sound. The topic is the secret, like the pairing code.
- `window.__lullo` (test hook to set the cry state) exists only on localhost pages.
- **`referrer` is `no-referrer`**, so the `?room=` code never leaks to the CDN or font servers.
- **The pairing code is the key.** Anyone with it can watch, so it is 12 characters from `crypto.getRandomValues` (about 59 bits). The PeerJS cloud does not list peers (`/peerjs/peers` is 404), so codes can't be discovered there. "New code" revokes every phone.
- **Validate every data message** on the receiving side: the nursery checks kinds, ranges and own-property keys (`own()`), and only answers calls from paired phones; the phone only accepts calls from the nursery's id.

## Nursery (state `N`)

- **Media setup (`setupMedia`)** steps down so a camera is found whenever possible: saved device ids → default camera+mic → plain `{video:true,audio:true}` → camera alone (cry detection off) → mic alone (sound-only mode). It stops early on `NotAllowedError` so the user isn't prompted repeatedly. Never add hard constraints (`max`, `exact` except saved device ids); some webcams reject them.
- **Device pickers** (computers only; hidden on iPads, tablets and phones, where the phone's Camera button switches cameras) list the cameras and mics the browser actually sees (`enumerateDevices`). There is deliberately no front/back switch; the phone's Camera button cycles cameras and hides when there is only one.
- **Cry detection** (10 Hz loop, decisions once a second): level is RMS in dB mapped 0–1 (−60 dB → 0, −10 dB → 1). An adaptive noise floor follows the quiet room. Thresholds: `base = 0.6 − sens/100 × 0.35`; cry = floor + base, fuss = floor + 0.45 × base, both raised slightly while the nursery is playing a sound. **Cry** needs 3 s above the cry line with ≥45% of energy in 250–4000 Hz. Fuss after 3 s above the fuss line; quiet after 20 s below. Detection pauses while a parent talks, plus 3 s after; this is tracked per phone, so a phone that drops mid-talk can't leave detection off.
- **Sounds** are generated with Web Audio: shush, white, rain (pink), deep hum (brown), ocean, heartbeat, plus 3 public-domain lullabies (Twinkle Twinkle, Frère Jacques, Au clair de la lune) and "Moon drift", a generated original. Fade-out timer 15/30/60 min or never. Auto-soothe plays shush after 5 s of crying and stops after 2 min of quiet.
- **Night screen** ("Start monitoring") is black on purpose, so the screen doesn't light the room; streaming continues. Tapping shows controls for 20 s. The night light is a coloured glow on that screen, controllable from the phone.
- **Movement** (`mvTick`, twice a second): 48×27 greyscale frames from the preview video, compared after removing the average brightness (so the night light or exposure changes don't count). Movement starts when 2.5% of pixels change on two readings in a row and ends after 30 s of stillness; muted briefly after a camera switch or night-light change. Not a breathing monitor; the UI says so.
- **Kept on the nursery in `localStorage`:** state changes (`lullo-ev`, 24 h), movement (`lullo-mv`, 24 h), the care log (`lullo-log`, 7 days), duty and ntfy topics (in `lullo-n`). The phones get them in `hello`.
- **On duty:** one phone id at a time. It counts while that phone is connected or has locked-phone alerts on. Other phones don't chime for crying until it lasts 3 minutes (movement chimes follow the same rule).
- **Locked-phone alerts:** on entering crying, the nursery POSTs JSON to `https://ntfy.sh/` for the phone on duty (or every phone with a topic), at most once a minute; after 3 minutes of crying it sends to every phone.
- **Data saver** is per phone: `RTCRtpSender.setParameters` with half resolution, 15 fps, 250 kbit/s (about 80% less data).
- Wake Lock keeps the screen on while the page is visible.

## Parent phone (state `C`)

Pinned video with a toolbar (hold-to-talk, listen, brighten, photo, camera, full screen), a status strip with a live meter (and who is on duty), then tabs: Soothe, Tonight (12-hour timeline, stats, care log buttons, history of cries, fusses, movement and log entries), Settings (sensitivity, alert sound, on duty, movement alerts, data saver, your name, locked-phone alerts via ntfy, relay server). A relay (TURN) server is saved on the phone only; that is enough, since the phone's offer and answer carry relay candidates. Alerts chime when crying starts and when the connection drops. iPhones pause web audio when locked, so the UI tells parents to keep the phone unlocked or turn on locked-phone alerts (ntfy).

Phones and tablets in the browser see an "Add to Home Screen" hint on the home page. On iOS a Home Screen app has its own storage, so it must be paired again.

## Auto-update

Every page checks `index.html?check=<timestamp>` (no-store) on open, on return to the app, and every 10 min. If the server's `VER` differs: an **idle** device reloads into it right away (`?v=<new>`); a device that is **monitoring or watching never reloads mid-session**, since that would cut the stream and trigger the lost-connection alarm. It shows a banner and updates when the session ends or on tap. A `sessionStorage` guard prevents reload loops.

## Testing

```bash
npm install                         # local PeerJS server + libraries for offline tests
pip install playwright && python -m playwright install chromium
npm test                            # = bash tests/run.sh
```

`tests/run.sh` starts a local PeerJS server (127.0.0.1:9000) and a static server (127.0.0.1:8080), then runs `tests/e2e.py`. That script drives a nursery and a phone in separate browser contexts with Chrome's fake camera and mic, serving the CDN libraries from `node_modules`. It covers:
- a nursery on an iPad (pickers hidden) and on a computer (pickers shown)
- pairing, video, sounds, night light, hold-to-talk, tabs, and the lost-connection alarm
- camera failure modes (blocked camera, strict-constraint webcam, no microphone, permission refused), simulated by patching `getUserMedia`
- auto-update when idle, waiting while monitoring, and updating after the phone disconnects
- security and recovery: "Try again" after a refused camera starts cry detection, a tampered CDN script is blocked, and `?peer=` is ignored off localhost
- extras (two phones): manifest and icons, movement, on duty, care log and summary, locked-phone alerts (ntfy.sh is mocked), data saver (measured with `getStats`), night-screen hint, relay server

`python3 tests/e2e.py live` (not in `npm test`; needs internet) pairs two browsers through the real jsDelivr scripts (checking the integrity hashes) and the real PeerJS cloud. It tests the local copy by default; `LULLO_LIVE=https://jaimeew7675-boop.github.io/lullo/` tests the live site. The cloud environment must allow `cdn.jsdelivr.net`, `0.peerjs.com` and `jaimeew7675-boop.github.io`.

Set `CHROME=/path/to/chrome` to use a system Chrome instead of Playwright's Chromium. Screenshots go to `tests/out/` (git-ignored). Run the tests before every push to `main`. Real iPad/iPhone behaviour (Safari autoplay, screen lock, camera permissions) can't be covered here, so say so when a change depends on it.

## Design

Plum night ground `#15111b`, panels `#1e1826`/`#2a2233`, lines `#3c3248`, ink `#f6efe6`, muted `#c3b6c6`, peach glow `#ffb385` (primary actions), coral `#ff7d8c` (crying, alarms), lavender `#7f8aec` (calm). Young Serif for headings and big figures, Nunito Sans for everything else. Controls are at least 44 px. Keep the nursery screens dark and dim at night. Respect `prefers-reduced-motion`.

## Rules for this project

- Say "Lullo is not a medical device and does not monitor breathing" wherever monitoring is described. Keep the safe-placement advice: at least 1 m (3 ft) from the crib, cables out of reach.
- Don't add accounts, analytics or any server that sees video.
- The owner tests on a real iPad, iPhone and a computer and mostly works from a phone: explain changes plainly and briefly, and say which device each change affects.

## Ideas not built yet

- From the earlier single-device prototype: cry translator (likely reason from the care log), sleep forecast.
- A native iOS app, so locked-phone alerts don't need the ntfy app.
