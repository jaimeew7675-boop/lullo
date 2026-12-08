# Phase 6 screenshots

Version `2026.12.08-4`, branch `phase-6-care` (`2026.12.08-5` and `-6` change only how a removed phone deletes its copy and when the older-nursery notice is drawn; neither shows on these screens). The care diary on a phone (390×844), a tablet (820×1180) and a desktop (1440×900), plus the nursery's Care history card.

**How they were made:** `python3 tools/care-screenshots.py docs/screenshots/phase-6` (servers as in `tests/run.sh`). The setup is:
- headless Chromium on Linux with Chrome's **fake camera** (the green test pattern) and **fake microphone**, and a local PeerJS server
- phones and tablets emulated by screen size

**The care data is synthetic.** The script generates two weeks of made-up feeds, bottles, diapers, naps, night sleeps, pumping, milk, growth, tummy time, an appointment, a reminder and a handoff note. It restores them on the test nursery through its Restore button. "Sam" and "Alex" are invented caregiver names. No real nursery, baby, video or care history appears. The phone starts a left-side breastfeeding timer before the shots, so every view shows a running timer. Where the state reads "Fussing", that is the fake microphone's regular beeps reaching the cry detector; no crying was simulated.

These are not photos of real devices. Nothing here has been checked on a real iPhone, iPad or Android device ([MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 12).

**Full-page images** (phone Today and Milk) show the sticky quick-log bar and the bottom navigation partway down. A full-page capture draws fixed and sticky bars where the screen ended. On a phone they stay at the bottom of the screen as you scroll.

**Reviewed by eye** for cut-off or overlapping text, controls under 44 px, wording that could read as medical advice, consistency between views, and dark and Night themes. Problems found in review and fixed before these images:
- **"Awake since" showed the wrong time** when two sleep entries overlapped: it used the sleep that started last, not the one that ended last.
- **Today's subtitle said "No sleep yet"** even when sleep had been logged.
- **A running timer filled the whole first screen of every Care view on phones.** It now shows as one line (name, time, Finish) except on Today and its own view.
- **"How long (optional) (min)"** had doubled brackets.
- **"Longest today" could exceed "Today"**, because it counts a night sleep that crossed midnight. It is now "Longest stretch".

## Phone (390×844)

| Today (full page) | Feeding | Sleep | Diapers |
|---|---|---|---|
| ![](screenshots/phase-6/phone-care-today.png) | ![](screenshots/phase-6/phone-care-feed.png) | ![](screenshots/phase-6/phone-care-sleep.png) | ![](screenshots/phase-6/phone-care-diaper.png) |

| Pumping | Milk (full page) | Growth | Activities |
|---|---|---|---|
| ![](screenshots/phase-6/phone-care-pump.png) | ![](screenshots/phase-6/phone-care-milk.png) | ![](screenshots/phase-6/phone-care-growth.png) | ![](screenshots/phase-6/phone-care-act.png) |

| Handoff | History | Reports | Home: last care and timers |
|---|---|---|---|
| ![](screenshots/phase-6/phone-care-hand.png) | ![](screenshots/phase-6/phone-care-hist.png) | ![](screenshots/phase-6/phone-care-rep.png) | ![](screenshots/phase-6/phone-home-last-care.png) |

| Light | Dark | Night | Add bottle (dark) | More (quick log) |
|---|---|---|---|---|
| ![](screenshots/phase-6/phone-care-today-light.png) | ![](screenshots/phase-6/phone-care-today-dark.png) | ![](screenshots/phase-6/phone-care-today-night.png) | ![](screenshots/phase-6/phone-care-bottle-form.png) | ![](screenshots/phase-6/phone-care-more.png) |

## Tablet (820×1180)

| Today | Feeding | Sleep | Diapers |
|---|---|---|---|
| ![](screenshots/phase-6/tablet-care-today.png) | ![](screenshots/phase-6/tablet-care-feed.png) | ![](screenshots/phase-6/tablet-care-sleep.png) | ![](screenshots/phase-6/tablet-care-diaper.png) |

| Pumping | Milk | Growth | Activities |
|---|---|---|---|
| ![](screenshots/phase-6/tablet-care-pump.png) | ![](screenshots/phase-6/tablet-care-milk.png) | ![](screenshots/phase-6/tablet-care-growth.png) | ![](screenshots/phase-6/tablet-care-act.png) |

| Handoff | History | Reports |
|---|---|---|
| ![](screenshots/phase-6/tablet-care-hand.png) | ![](screenshots/phase-6/tablet-care-hist.png) | ![](screenshots/phase-6/tablet-care-rep.png) |

## Desktop (1440×900)

The live picture and Talk stay beside Care.

| Today | Feeding | Sleep | Diapers |
|---|---|---|---|
| ![](screenshots/phase-6/desktop-care-today.png) | ![](screenshots/phase-6/desktop-care-feed.png) | ![](screenshots/phase-6/desktop-care-sleep.png) | ![](screenshots/phase-6/desktop-care-diaper.png) |

| Pumping | Milk | Growth | Activities |
|---|---|---|---|
| ![](screenshots/phase-6/desktop-care-pump.png) | ![](screenshots/phase-6/desktop-care-milk.png) | ![](screenshots/phase-6/desktop-care-growth.png) | ![](screenshots/phase-6/desktop-care-act.png) |

| Handoff | History | Reports |
|---|---|---|
| ![](screenshots/phase-6/desktop-care-hand.png) | ![](screenshots/phase-6/desktop-care-hist.png) | ![](screenshots/phase-6/desktop-care-rep.png) |

## Nursery

The Care history card on the nursery dashboard: entry count, how long entries are kept, Back up and Restore. Clear care history is under Stop or reset.

![](screenshots/phase-6/nursery-care-card.png)
