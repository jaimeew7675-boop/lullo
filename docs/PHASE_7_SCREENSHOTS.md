# Phase 7 screenshots

Version `2026.12.10-4`, branch `phase-7-intelligence` (Phase 7A, `2026.12.11-2`, changes only when the nursery sends its pairing challenge, so nothing on screen differs). Released as part of `2026.12.11-2` on 11 December 2026; these screens are from automated browsers, not real devices. They show Insights, the crying context card, episode feedback, routines, sound analysis and the Intelligence settings on a phone (390×844, and 320 px wide for reflow), plus the nursery dashboard.

**How they were made:** run `python3 tools/screenshots-intel.py docs/screenshots/phase-7`, with servers as in `tests/run.sh`. The setup is:
- headless Chromium on Linux;
- Chrome's **fake camera** (the green test pattern) and **fake microphone**;
- a local PeerJS server;
- phone sizes emulated.

**The data is synthetic.** The script writes 14 days of made-up care data through the normal care messages: sleeps, breastfeeds, diapers, baths and tummy time. "Sam" is an invented caregiver name. No real nursery, baby, video, sound or care history appears.
- **The crying is simulated** through the test hook (`setSt('cry')`). It is not a recording of a baby.
- **The shush entry** under Soothe is a real 11.5-second play of the generated shush sound.
- **The "Hears" label** shows what sound analysis made of the fake microphone's test beeps: "Steady noise".

**They were taken at about 2 AM** (container time). That is why the Nap window card says "Night waking at 2:05 AM: nap windows are estimated for the daytime only." It is also why no nap window appears on the Nightstand. In the daytime, the card shows the next estimated window as a time range.

These are not photos of real devices. Nothing here has been checked on a real iPhone, iPad or Android device ([MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 13).

**Full-page images** show the sticky quick-log bar and the bottom navigation partway down. A full-page capture draws fixed and sticky bars where the screen ended. On a phone they stay at the bottom of the screen.

## Reviewed by eye

I checked each image for:
- wording that claims to know why a baby cries, or that reads as medical advice or judgement;
- missing Recorded, Detected or Estimated tags;
- cut-off or overlapping text;
- consistency between Insights, Home and the Nightstand;
- the light, dark and Night themes.

**Problems found in review and fixed before these images:**
- **A nap window appeared after a night waking.** It showed on Insights and on the Nightstand, at 2 AM. Nap windows are now estimated only after daytime sleep (`2026.12.10-3`).
- **"Typical wake-up" on Insights showed 4:04 PM.** Times were wrapped at 4 AM, which split early wake-ups from the rest. Wake-ups are now measured from noon (`2026.12.10-3`).
- **"6:30 AM – 6:30 AM"** appeared when both ends of a range rounded to the same time. It now reads "about 6:30 AM" (`2026.12.10-3`).
- **The nursery's sound analysis card** lacked a final full stop. The button now reads "Learn the room" (`2026.12.10-4`).

The intel test group checks each of these fixes.

## Phone (390×844)

| Insights, still learning | Home while crying: context card | Home after crying ends |
|---|---|---|
| ![](screenshots/phase-7/p7-insights-learning.png) | ![](screenshots/phase-7/p7-home-crying-context.png) | ![](screenshots/phase-7/p7-home-crying-ended.png) |

| "What happened?" feedback | Home (full page) | Insights (full page) |
|---|---|---|
| ![](screenshots/phase-7/p7-what-happened-dialog.png) | ![](screenshots/phase-7/p7-home-full.png) | ![](screenshots/phase-7/p7-insights-full.png) |

| Insights, light | Insights, Night | Routines: suggestions to review |
|---|---|---|
| ![](screenshots/phase-7/p7-insights-light.png) | ![](screenshots/phase-7/p7-insights-night.png) | ![](screenshots/phase-7/p7-routines-suggested.png) |

| Monitor: sound analysis (experimental) | Soothe: recent soothing | Settings › Intelligence |
|---|---|---|
| ![](screenshots/phase-7/p7-monitor-sound-analysis.png) | ![](screenshots/phase-7/p7-soothe-recent.png) | ![](screenshots/phase-7/p7-settings-intelligence.png) |

| Nightstand |
|---|
| ![](screenshots/phase-7/p7-nightstand.png) |

## 320 px wide (reflow)

![](screenshots/phase-7/p7-insights-320.png)

## Nursery dashboard

The dashboard (full page) includes the owner's Sound analysis card: Experimental, off by default. The owner turns it on from a phone or here.

![](screenshots/phase-7/p7-nursery-dashboard.png)
