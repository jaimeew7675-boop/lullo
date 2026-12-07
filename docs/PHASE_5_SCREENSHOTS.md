# Phase 5 screenshots

Before: `2026.12.06-4` (commit `4bd34d8`, the Phase 4 release candidate). After: `2026.12.06-5` (`phase-5-ui`).

Changes after `-5` (up to `-8`) that these images don't show: the Privacy notice and Security links (landing page footer, Settings › Privacy) are now 44 px tall rows; on phones narrower than about 410 px with a two-camera nursery the toolbar wraps 4 + 3 (the fake camera here is a single camera, so the images show six buttons); with a warning showing, the Nightstand's settings panel opens below it. The images were not regenerated for these.

How they were made: headless Chromium on Linux with Chrome's **fake camera** (the green test pattern with a timer) and **fake microphone**, a local PeerJS server, and phones emulated at 390×844 (phone), 820×1180 (tablet) and 1440×900 (desktop). They are not photos of real devices, and no real nursery, baby or care history appears. Crying and the lost connection were simulated on the local test nursery. Regenerate with `python3 tools/screenshots.py docs/screenshots/phase-5/after` (servers as in `tests/run.sh`).

Reviewed by eye for: cut-off or overlapping text, controls under 44 px, warnings that could be missed, bright areas in Night and Nightstand, consistency between screens. Problems found in review and fixed before these final images: chip rows squeezed together (Soothe categories, Care filters, Settings index); "Open Soothe" and "Copy" cut off; a pressed button lit up brightly in the Night theme; the Nightstand's link dot always grey and its date touching the clock; and a **pre-existing bug from Phase 4** where the live picture collapsed to a tiny box whenever the video went stale (a lost connection or frozen video), because two elements shared the class name `stale`.

## Before

| | Phone | Tablet | Desktop |
|---|---|---|---|
| Landing | ![](screenshots/phase-5/before/landing-phone.png) | ![](screenshots/phase-5/before/landing-tablet.png) | ![](screenshots/phase-5/before/landing-desktop.png) |
| Soothe | ![](screenshots/phase-5/before/phone-soothe-phone.png) | ![](screenshots/phase-5/before/phone-soothe-tablet.png) | ![](screenshots/phase-5/before/phone-soothe-desktop.png) |
| Tonight | ![](screenshots/phase-5/before/phone-night-phone.png) | ![](screenshots/phase-5/before/phone-night-tablet.png) | ![](screenshots/phase-5/before/phone-night-desktop.png) |
| Settings | ![](screenshots/phase-5/before/phone-set-phone.png) | ![](screenshots/phase-5/before/phone-set-tablet.png) | ![](screenshots/phase-5/before/phone-set-desktop.png) |

Nursery: ![](screenshots/phase-5/before/nursery-desktop.png) Night screen controls: ![](screenshots/phase-5/before/nursery-night-controls.png)

## After

### Landing page

| Phone (dark) | Tablet (dark) | Desktop (light) |
|---|---|---|
| ![](screenshots/phase-5/after/landing-phone-dark.png) | ![](screenshots/phase-5/after/landing-tablet-dark.png) | ![](screenshots/phase-5/after/landing-desktop-light.png) |

### Nursery (tablet, landscape)

| Step 1: allow | Step 2: check | Step 3: place | Step 4: invite |
|---|---|---|---|
| ![](screenshots/phase-5/after/nursery-step1.png) | ![](screenshots/phase-5/after/nursery-step2.png) | ![](screenshots/phase-5/after/nursery-step3.png) | ![](screenshots/phase-5/after/nursery-step4.png) |

| Dashboard | Phone asking to join | With three phones | Night screen | Night screen controls |
|---|---|---|---|---|
| ![](screenshots/phase-5/after/nursery-dashboard.png) | ![](screenshots/phase-5/after/nursery-request.png) | ![](screenshots/phase-5/after/nursery-dashboard-phones.png) | ![](screenshots/phase-5/after/nursery-night-screen.png) | ![](screenshots/phase-5/after/nursery-night-controls.png) |

### Caregiver phone (390×844, dark)

| Waiting for approval | Home | Monitor | Soothe | Care | Settings |
|---|---|---|---|---|---|
| ![](screenshots/phase-5/after/phone-waiting-for-approval.png) | ![](screenshots/phase-5/after/phone-home-dark.png) | ![](screenshots/phase-5/after/phone-monitor-dark.png) | ![](screenshots/phase-5/after/phone-soothe-dark.png) | ![](screenshots/phase-5/after/phone-care-dark.png) | ![](screenshots/phase-5/after/phone-set-dark.png) |

Full pages: [Home](screenshots/phase-5/after/phone-home-dark-full.png) · [Care](screenshots/phase-5/after/phone-care-dark-full.png) · [Settings](screenshots/phase-5/after/phone-settings-dark-full.png)

### Themes and states (phone)

| Light | Dark | Night | Crying (simulated) | Connection lost (simulated) |
|---|---|---|---|---|
| ![](screenshots/phase-5/after/phone-home-light.png) | ![](screenshots/phase-5/after/phone-home-dark.png) | ![](screenshots/phase-5/after/phone-home-night.png) | ![](screenshots/phase-5/after/phone-state-crying.png) | ![](screenshots/phase-5/after/phone-state-lost.png) |

### Nightstand (phone)

| Clock and status | Clock and sound | Clock and video | Full video | Minimal | Crying (simulated) | Settings |
|---|---|---|---|---|---|---|
| ![](screenshots/phase-5/after/nightstand-status.png) | ![](screenshots/phase-5/after/nightstand-meter.png) | ![](screenshots/phase-5/after/nightstand-video.png) | ![](screenshots/phase-5/after/nightstand-full.png) | ![](screenshots/phase-5/after/nightstand-minimal.png) | ![](screenshots/phase-5/after/nightstand-crying.png) | ![](screenshots/phase-5/after/nightstand-settings.png) |

### Tablet and desktop

| Tablet 820×1180 (dark) | Desktop 1440×900 (dark) | Desktop (light) | Desktop Care | Desktop Soothe |
|---|---|---|---|---|
| ![](screenshots/phase-5/after/tablet-home-dark.png) | ![](screenshots/phase-5/after/desktop-home-dark.png) | ![](screenshots/phase-5/after/desktop-home-light.png) | ![](screenshots/phase-5/after/desktop-care-dark.png) | ![](screenshots/phase-5/after/desktop-soothe-dark.png) |

Layout checks at 320, 768, 1024, 1440, 1920 and 2560 px run in `tests/e2e.py ui` (no sideways scrolling in any section; sidebar from 1024 px); the 320, 1440 and 2560 px images are written to `tests/out/layout-*.png` on each run.

## Not shown

Real devices (iPhone, iPad, Android), real camera pictures in a dark room, iOS Dynamic Type, and VoiceOver. See [MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 11.
