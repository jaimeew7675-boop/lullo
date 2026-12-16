# Advanced monitoring (Phase 8)

How Lullo watches more than one nursery, and the picture, quality and health features added in Phase 8.
Lullo is not a medical device and does not monitor breathing. Keep every camera at least 1 m (3 ft) from the crib, cables out of reach.

## Several nurseries on one phone ("cameras")

A phone can watch up to 4 nursery devices. Each one is a **camera slot**:

| Slot | Address | Local storage keys | Key database |
|---|---|---|---|
| 1 | `index.html` (as before) | `lullo-…` | `lullo` |
| 2–4 | `index.html?slot=k` | `lullo-s<k>-…` | `lullo-s<k>` |

The preview build adds its own prefix as before (`lullo-preview-s2-…`, `lullo-preview-s2`).

- Every slot is a complete caregiver instance. It has its own:
  - device key and device id;
  - pairing (`pair`, with the pinned nursery key);
  - role and permissions, which each nursery decides;
  - care copy and offline queue;
  - locked-phone alert topic, alarms and reconnection.

  So a problem with one camera (lost connection, removal, an expired babysitter invite) never changes another.
- Only four things are shared between slots, all of them this phone's own:
  - preferences (`prefs`);
  - the Home Screen hint (`a2hs`);
  - the phone's name (`pname`);
  - the list of cameras, `cams`: `{ "1": {room, n}, … }` holding the room code and a name typed on this phone, nothing else.
- Slot 1 uses the original names, so existing pairings keep working with no migration.
- Nursery mode isn't offered in slots 2–4.
- **Adding a camera.** If an invite link for a different nursery is opened on a phone that already watches one, Lullo asks "Add this nursery as another camera?".
  - Yes: the invite (still in the fragment, never sent to a server) opens in the first free slot.
  - No: a second question offers to replace the current nursery, as older versions did.
  - If that nursery is already a camera in another slot, the invite goes to that slot.
  - An invite opened in a page that is already running reloads the page so it is handled the same way.
- **Delete all data:** in camera 1 it clears every camera on the phone (all keys and all four databases). In camera k it clears only that camera.
- Addresses the app rewrites keep `slot` (`qsKeep()`), and auto-update keeps the whole query. A camera page reloads into the same camera.

## All cameras (`?grid=1`)

- The page holds one **tile** per camera: a same-origin frame `?slot=k&tile=1`.
- A tile runs the normal caregiver code for its slot, with a compact layout:
  - the live picture with its overlays, health and lost-connection banners, Listen, Talk, and Open (which opens that camera full screen);
  - zoom and picture-in-picture still work.
- **Frames.** The CSP now has `frame-src 'self'`, so Lullo's pages may be framed by Lullo only. The frame guard still refuses to run in any frame except a `tile=1` page whose parent is the top-level window with the same origin and path, so another site can't frame Lullo (tested).
- **Messages.** Tiles talk to the page only with `postMessage`, and both sides check `origin` and the exact window.
  - A tile sends its state word, warnings, whether it is paired, and a measurement summary.
  - The page sends `hello`, and `dim` for night view.
- **Alarms.**
  - In a tile, the camera's own alarm logic is unchanged (crying, lost connection, health). The tile hands each alarm to the All cameras page, which sounds and vibrates.
  - The page also repeats the chime every 15 s while any camera is crying or lost, the same rule as a single phone.
  - A paired camera whose tile stops reporting for 12 s counts as lost.
  - Browsers need one tap on the page before it can play sound, so a banner asks for it.
- **Layouts:**
  - Grid: one column on a phone held upright, two columns on wider or sideways screens.
  - Split: two cameras, side by side when sideways, stacked when upright.
  - Focus: one large picture and the others small.
- **Other controls:**
  - Full screen, with a CSS fallback where the Fullscreen API is missing (iPhone).
  - Night view: black page, a large clock, every camera's state and warnings in large type, and pictures dimmed to 12%. They keep streaming, so frozen-video detection stays meaningful.
- Each camera's state change is announced to screen readers with the camera's name.
- New cameras start muted in a tile. Tap Listen on the one you want to hear.

## Picture on the phone

These change only what this phone shows. The nursery and other phones are unaffected.

- **Zoom and pan:**
  - Ways to zoom: pinch, double-tap or double-click, Ctrl+wheel (trackpad pinch), the +/− buttons, or the Zoom slider in the Picture dialog. Zoom runs from 1× to 4×.
  - Drag to pan while zoomed; Reset returns to the whole picture.
  - Implemented as a CSS transform on the video (`ZM`, `zSet`). The page still scrolls vertically when not zoomed (`touch-action: pan-y`).
- **Picture dialog:**
  - Brightness 50–250 %, contrast 50–200 %, and shadows (gamma, 0.5–2.5) through an inline SVG `feComponentTransfer` filter.
  - Low-light boost: brightness 170 %, contrast 120 %, gamma 1.6.
  - Saved per camera on this phone (`vadj`).
  - WebKit (Safari, iPhone, iPad) doesn't reliably apply SVG filters to video, so the gamma control is hidden there and the boost uses brightness and contrast only.
  - Software enhancement can't add detail the camera didn't capture, and makes noise more visible; the dialog says so.
- **Brighten** (the original button) still works and stacks with these settings.
- **Float (picture-in-picture):**
  - Uses the standard API, or WebKit's presentation mode on iPhone and iPad.
  - The button shows only where the browser supports one of them.

## Streaming quality and audio only

The phone chooses a mode for itself in Settings › Monitoring › Streaming quality. The toolbar's Saver button switches Low on and off.

| Mode | What the nursery sends to this phone |
|---|---|
| Automatic (default) | Starts at High. Every 4 s the nursery reads its own WebRTC sender statistics: loss over 8 %, round trip over 0.7 s, available bandwidth under the current cap, or the encoder limited by bandwidth (only when uncapped) or CPU. Two poor readings drop one step (High → Standard → Low). 5 calm readings (20 s) raise one step. A drop within a minute of a rise doubles that wait, up to 160 s, so a poor link doesn't flap. |
| Low | The data saver: half resolution (never on WebKit, F28), 15 fps, 250 kbit/s, with the existing fallback if scaling stops the video. |
| Standard | 24 fps, 900 kbit/s. |
| High | The camera's full quality, no caps (what "data saver off" always meant). |
| Audio only | No video at all: the nursery detaches the camera from this phone's call (`replaceTrack(null)`). Sound, crying alerts, movement alerts and every warning carry on. The phone shows "Sound only" and doesn't raise "Video frozen". |

- **Messages:**
  - Phone → nursery `qm {m}`: `m` is one of auto, low, std, high, audio. `NEED` view, unknown keys refused.
  - Nursery → phone `qi {m, lv, why}`: the mode, the Automatic level (0 low, 1 standard, 2 high) and the reason for the last drop (loss, delay, bandwidth, cpu).
- **Version gating:**
  - A Phase 8 nursery sends `qi` after `hello`. A phone sends `qm` only after it has seen `qi`.
  - Before that, it uses the old `q {v}`. So an older nursery is never sent a message type it doesn't know, which it would count against the phone.
  - Older phones ignore `qi`.
- **Leaving audio only** re-attaches the camera only on a call whose fingerprints were already verified (F25). The camera is never attached before verification.
- **Warm-up (since `2026.12.16-2`).** Automatic makes no decision for 20 s after a new call or a re-attached camera. An encoder reports "bandwidth" while it ramps up, and without the warm-up Automatic dropped to Standard about 6 s after every pairing.
- **What "bandwidth" means at High (since `2026.12.16-3`).** The encoder reports "bandwidth" whenever a ceiling holds it back: Lullo's own at Low and Standard, and the browser's own (about 2.5 Mbit/s for 720p) at High. So at High it counts only when the browser reports a network estimate (`availableOutgoingBitrate`) below 90 % of 2.5 Mbit/s that isn't still rising by more than 5 % a reading, or reports none. Measured before the fix, after Audio only: the encoder said "bandwidth" for over 50 s with the estimate at 5.9 Mbit/s, and Automatic dropped to Standard. Loss, delay and CPU still count at once.
- **A frozen video call is rebuilt (since `2026.12.16-1`, F34).**
  - The phone sends `rv` when all of these hold:
    - its decoded frame count has not risen for 6 s;
    - audio packets are still arriving;
    - the nursery's heartbeat says its camera works;
    - the nursery has sent `qi`.

    It sends `rv` at most every 20 s.
  - The nursery (`NEED` view) closes that phone's call and places a new one through the usual verification. It ignores `rv`:
    - before verification;
    - in Audio only;
    - within 15 s of a call;
    - more than once per 20 s, or 6 times an hour per connection.
  - The "Video frozen" warning stays up until frames move again.

## Possible obstruction

- The nursery's movement loop (48×27 greyscale frames, twice a second) also measures how much detail the picture has (`obCheck`):
  - **Very dark** (mean brightness under 12, little variation) for 30 s: "Picture very dark: the camera may be covered or the room too dark to see".
  - **Flat but lit** (little variation and few edges) for 10 s: "Camera may be covered or facing a wall".
  - It clears after 3 s of a normal picture.
- Nursery → phone `ob {v, k}` (k = dark or flat) goes to every paired phone. Older phones ignore it.
- It is a warning, shown in the phone's health banner, the Nightstand, All cameras, Connection details and the nursery dashboard ("Picture").
- It is never an alarm, and it never changes crying alerts.
- A dark nursery at night can trigger "very dark"; the warning suggests the night light. Thresholds are in `OB` (test hook) and weren't tuned on real nurseries.

## Diagnostics

Settings › Connection details adds these, all measured by this phone's own `getStats()`. A browser that doesn't report a value shows "Not reported":
- streaming quality (with the nursery's Automatic level and reason);
- video and sound jitter;
- jitter-buffer delay;
- frames dropped;
- video freezes (count and total time);
- decoding time per frame;
- the share of sound the browser had to fill in (concealment);
- the camera view (obstruction).

The nursery's per-phone details add the quality mode.

Each camera has its own Connection details, so the measurements are per camera.

## Not verified

Everything above was tested in Chromium with fake devices (`tests/e2e.py monitor`). How these behave on a real iPhone, iPad or Android phone has not been checked:
- picture-in-picture;
- pinch gestures;
- full screen;
- four live frames at once (battery, heat, memory);
- the obstruction thresholds in a real dark nursery.

See `docs/MANUAL_DEVICE_TESTING.md`.
