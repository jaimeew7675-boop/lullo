# Phase 7 report: Lullo Intelligence

Version `2026.12.10-1`, branch `phase-7-intelligence`, built on production `2026.12.08-6` (`main` at `d223f5a`). **Not released.** It needs the owner's approval to merge, and the preview has not been published.

Lullo is not a medical device and does not monitor breathing. Phase 7 makes no diagnosis and doesn't detect emergencies. It makes no claim about SIDS, doesn't explain why a baby cries, and doesn't replace an adult watching the baby. It shows observations and estimates from what caregivers record and what the existing detector hears, each one labelled as such.

**The evidence in this report comes from automated browser tests on Linux and from synthetic recordings.** The tests used Chromium, Firefox and WebKit through Playwright, fake cameras and microphones, made-up care entries, and generated sounds. **No physical iPhone, iPad or Android device has run this version, and no real infant recording has been analysed.** Everything that depends on either is listed under "Remaining real-device testing" and "Known limitations".

## Executive summary

- **On the device only.** There is no AI service, account, cloud processing, analytics or subscription; nothing new leaves the house. The work is plain statistics: medians, ranges, counts and a small scoring function with fixed weights.
- **The cry detector is unchanged and stays in charge.** It alone decides Quiet, Fussing and Crying, every chime, the lost-connection alarm and every locked-phone alert. It was refactored into pure functions so the evaluation runs exactly the same code; the earlier test groups pass unchanged.
- **Sound analysis (experimental, off by default).** An owner can turn on a labeller on the nursery. It sorts sounds into cry-like, talking or TV, music, steady noise or unclear, learns the room's background, and learns from "not crying" answers. It only labels sounds and can't mute or delay an alert.
  - On a held-out synthetic test set, its verdicts were precision 1.00 and recall 0.98.
  - On the same set, the existing detector's crying alert was precision 0.53 and recall 0.83.
  - All of these are synthetic, made by the same generator as the development data, so they are optimistic. They say nothing reliable about real babies ([INTELLIGENCE_ACCURACY.md](INTELLIGENCE_ACCURACY.md)).
- **Insights on the phone** are worked out from the care diary each time and never stored:
  - an estimated nap window (a range, with confidence and sources; "Learning your routine" until there is enough; adjustable and can be turned off)
  - typical bedtime and waking
  - sleep compared across days and weeks, from recorded sleep only
  - soothing summaries, with the note that correlation isn't causation
  - detected crying and fussing episodes, with "What happened?"
  - a weekly report (CSV or print)
  - the care context while crying is detected, labelled "not the reason for crying"
- **Routines:** morning, bedtime, feeding, pumping, tummy time, bath, handoff or custom. Suggestions from records are applied only after review. Snooze and Dismiss work per phone. An optional locked-phone alert carries no details. The app explains what a browser can't do while closed.
- **Settings › Intelligence:** per-phone switches, a review of what is used, and the estimate shift. Owners can also turn sound analysis on or off, learn the room, reset what it learned, and clear intelligence history. Deleting records deletes what was learned from them; nothing derived is kept on phones.
- **Security:** three new messages and three new record kinds, each with a schema, a permission, limits and tests. Viewers get no insights or episodes, and phones can't forge detected records. Older phones and nurseries keep working.
- **Tests:** a new `intel` group, the synthetic accuracy evaluation, and the full regression. TODO numbers. Details: [PHASE_7_TEST_RESULTS.md](PHASE_7_TEST_RESULTS.md).
- **Not verified:** no real device ([MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 13, plus tests 1–12 still outstanding from earlier phases) and no real infant recordings.

TODO rest
