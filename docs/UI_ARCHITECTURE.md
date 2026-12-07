# Lullo UI architecture (Phase 5)

Lullo is still one file, `index.html`, with no build step: the CSP allows its single `<style>` and single inline `<script>` by hash (`python3 tools/csp-hash.py` after every edit). This document describes how the interface is organised on top of the unchanged pairing, media and protocol code. Visual rules are in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md).

## Screens

`show(id)` switches between the top-level `<section class="screen">` elements:

| Screen | Id | Who sees it |
|---|---|---|
| Landing | `#home` | everyone before choosing a role; Resume if this device was set up before |
| Nursery | `#nursery` | the device in the baby's room |
| Night screen | `#nmon` | the nursery while monitoring (black on purpose) |
| Caregiver join | `#pjoin` | a phone without an invite link |
| Caregiver app | `#pmain.app` | a paired phone |
| Nightstand | `#nstand` | a full-screen overlay on a paired phone |

## Nursery set-up guide

`#nursery[data-step]` is `1`–`4` or `done`. Cards carry `.nc` plus `.s1`–`.s4` (shown only on that step), `.s-only` (only during the guide) or `.d-only` (only on the dashboard); one CSS rule hides the rest, so the same cards serve both the guide and the dashboard.

1. **Allow camera and microphone** (`#allowCam`). The tap is the user gesture browsers need for camera, microphone and sound. `prepNursery()` creates the room code, device key and first invite; `startMedia()` runs the unchanged `setupMedia()` fallback chain.
2. **Check the picture**: live preview, meter, camera and microphone pickers (computers only), and what this device can do (`renderCaps()`: video, sound, cry detection, movement, camera switching), each Ready, Off or with the reason.
3. **Place it safely**: 1 m (3 ft) from the crib, cables out of reach, power, screen; "not a medical device".
4. **Invite a caregiver**: QR code, typed codes, role, pending requests with Accept or Reject.

`done` is the nursery dashboard: Start monitoring, invite, paired phones (Remove, with confirmation), nursery health (`renderNHealth()`: camera, microphone, phones, pairing service, battery, version) with per-phone connection details (`nDiag()`), the sound playing and the night light, placement tips, and Stop or reset. `store 'nset'` remembers that set-up finished, and Resume goes straight to the dashboard. Pairing and the media pipeline start at step 1, so "Skip" never skips a security step.

## Caregiver app

`#pmain.app[data-sec]` holds the always-on live view (`#watch` > `#stage`) and five panels (`#tab-home`, `#tab-monitor`, `#tab-soothe`, `#tab-care`, `#tab-set`). `go(sec)` changes the section and sets `aria-current`; the WebRTC connection, video element and alarms are untouched by navigation, so switching sections never interrupts monitoring.

- **Phones (< 1024 px)**: bottom navigation (`#nav`). On Home and Monitor the full picture and toolbar show. On Soothe, Care and Settings the live view shrinks to a compact bar (small picture, status, Talk) that stays pinned, so the baby stays in view and Talk stays one tap away. `wsize()` measures the live view so the status strip and banners can stay sticky under it.
- **Tablets and computers (≥ 1024 px)**: sidebar navigation, live view in the middle column, the section on the right (`.app` grid; a wider grid from 1600 px).

### Rendering

Each area has one render function, called from the message handler and from the 1-second tick (`pSecond`):

| Function | Updates |
|---|---|
| `renderP()` | status orb, words, banners, screen-reader text (`#srSt`) via `pState()` |
| `pState()` | the single source of the state word: Not connected › Connecting/Waiting › Checking › Monitoring interrupted › Sound unavailable › Quiet/Fussing/Crying |
| `renderHome()` | Home cards in the saved order and visibility; Monitor's connection list and the last 12 hours |
| `renderInfo()` | Soothe: playing sound, timer, volume, auto-soothe, night light; camera switch visibility |
| `renderHist()` | Care: 12-hour lanes (sound, movement, logged sleep, care, connection), stats, filtered and grouped history with Edit and Delete |
| `renderPdevs()` | Settings › Family and access (owners) |
| `applyRole()` | hides sections and controls the role can't use (the nursery refuses them anyway) |
| `renderNS()` | the Nightstand |

Every value shown comes from the nursery's messages (`hello`, `info`, `st`, `lv`, `hb`, `logs`, `mv`) or the phone's own `getStats`; nothing is simulated. When no level has arrived for 2.5 s (or the microphone or connection is down), the meter says "No sound data" instead of drawing a flat line. Outages the phone saw (`PH.outs`, kept 24 h in `lullo-outs`) are its own observations, marked as connection lost.

### Nightstand

`openStand()` and `closeStand()` show a full-screen dark overlay with a clock, the nursery state, last feed and diaper (with history permission), who is on duty, and what's playing. Layouts (`NSLAY`): Status, Sound meter, Video, Full, Minimal. Brightness is an overlay (`--nsd`), and auto-dim deepens it after 30 s without a touch. **`#nsWarn` sits above the dim overlay and always shows crying, a lost connection or a health warning**; "Brighten for warnings" (on by default) also lifts the dimming. It works only while Lullo is open and the screen is on: the web can't run while the phone is locked, and the UI says so.

## Preferences

`PREFS` (stored as `lullo-prefs`, this device only) is always passed through `cleanPrefs()`, which keeps only known values and fills in defaults:

`{theme: system|light|dark|night, text: m|l|xl, density: cozy|compact, motion: system|reduce, clock: auto|12|24, start: home|monitor|soothe|care, order: [cards], hide: [cards], favs: ['kind:key'], ns: {layout, bright 10–100, dim, alert}, autoHide}`

`applyPrefs()` sets `data-theme`, `data-text`, `data-density` and `data-motion` on `<html>` and the theme colour. Reset restores the defaults. A damaged or hostile value can't inject markup or change other keys (covered in `tests/e2e.py ui`).

## Protocol changes in Phase 5

Two care-log changes, both schema-checked in `TO_N`, permission `log` in `NEED`, and covered in `tests/e2e.py attacks`:

- `log {k, at?}`: optional time for "Log earlier". The nursery refuses times more than 60 s ahead or more than 7 days back.
- `edlog {id, k, at}`: change the kind and time of an existing entry, with the same range checks. Unknown ids are ignored; extra keys are refused like every other message.

No other message, permission, storage format or security control changed.

## Confirmations

Removing a phone, Remove all phones, Clear care history, deleting a care entry, New alert topic, Reset appearance and Delete all data use `ask()`, a modal `<dialog>` (`#ask`) that returns a Promise. It falls back to `confirm()` where `<dialog>` is missing.

## Diagnostics

Monitor › Connection details (`diag()`) and the nursery's per-phone details are measured live. Settings › Help › Copy diagnostic summary (`diagText()`) produces a plain-text summary with versions, browser, link state, path, round trip, loss, video size and device health. It leaves out the room code, invite, device ids, names, alert topics, relay credentials, IP addresses and care history.

## Storage added in Phase 5

| Key | Where | What |
|---|---|---|
| `lullo-prefs` | phone | appearance and layout preferences |
| `lullo-outs` | phone | connection losses this phone saw (24 h) |
| `lullo-wel` | phone | the welcome card was dismissed, per room |
| `lullo-nset` | nursery | set-up guide finished |

Delete all data removes them with everything else.
