# Phase 6 report: care tracker

Version `2026.12.08-6`, branch `phase-6-care`, built on production `2026.12.06-8` (`main` at `6d5c80e`). **Released to production on 8 December 2026** with the owner's approval (pull request [jaimeew7675-boop/lullo#8](https://github.com/jaimeew7675-boop/lullo/pull/8)), before the real-device checks (test 12). The preview was not published.

Lullo is not a medical device and does not monitor breathing. Phase 6 records what caregivers log. It doesn't infer sleep, judge milk safety, calculate growth percentiles or make medical assessments.

**The evidence in this report comes from automated browser tests on Linux.** The tests used Chromium, Firefox and WebKit through Playwright, fake cameras and microphones, synthetic care data, and emulated phone and tablet screens. **No physical iPhone, iPad or Android device has run this version.** Everything that depends on a real device is listed under "Remaining real-device testing".

## Executive summary

- **Care diary shared between caregivers.** It covers:
  - feeds: breastfeeding timers with left and right sides, pause, switch, finish and the last side; bottles; pumping
  - a breast-milk inventory
  - diapers, sleep, growth and activities (tummy time, bath, walk, play, custom)
  - appointments and vaccinations, reminders, notes and handoff summaries

  There are eleven views: Today, Feeding, Sleep, Diapers, Pumping, Milk, Growth, Activities, Handoff, History and Reports. A quick-log bar sits at the bottom, and timers show on Home and the Nightstand.
- **The nursery is the authoritative copy** (IndexedDB). Phones with history permission keep a copy that works offline. They queue changes and resend them safely, and conflicting edits are shown instead of silently overwritten. Deletions reach every phone. Retention is set by an owner. Backup and restore happen on the nursery. Viewers get no care data.
- **Reports and exports are made on the phone:** daily, weekly and monthly summaries or a custom date range, charts with a table, a CSV file and a printable report. Nothing is uploaded.
- **Security:**
  - Every new message has a strict schema, a permission, size limits and tests.
  - Revoked and expired phones can't sync. A removed phone deletes its copy when the nursery refuses it, and an expired phone deletes it when its time runs out.
  - ntfy reminders carry no details.
  - No new outside service was added. The CSP changed only in its two hashes.
- **Tests:** a new `care` group (88 checks) and the full regression: **418/418** in Chromium. The tests found eight app bugs during development, all fixed (listed in the test results), and no check was loosened. Details: [PHASE_6_TEST_RESULTS.md](PHASE_6_TEST_RESULTS.md).
- **Not verified:** nothing has run on a real iPhone, iPad or Android device ([MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 12).

## What was built

### Feeding

- **Breastfeeding:** tap L or R in the quick-log bar to start a timer on that side. While it runs you can pause, resume, switch sides or finish.
  - Each side's time is kept as segments.
  - Timers are timestamps on the nursery, so they survive a reload, a lost connection or a phone switching off. Another caregiver sees the same running timer.
  - Feeding shows the last side, the time since the last feed, today's count and minutes per side. Daily and weekly charts sit below.
- **Bottle:** breast milk, formula or mixed; amount offered and amount taken in ml or oz; duration and notes. Feeding totals per day and a 7-day chart.
- **Past feeds** can be added with any start and end time, then edited or deleted.

### Pumping and milk

- **Pumping:** left, right or both, with a timer or entered by hand. Amounts can be per side or a total. There are daily, weekly and monthly totals.
  - Optionally the amount goes into storage: room temperature, fridge or freezer.
  - Editing the pumping session later doesn't change milk already in storage.
- **Milk inventory:**
  - Containers have an amount, a storage place, the time pumped, a label and a location. They are sorted oldest first.
  - Actions: use some, use all, discard, thaw (from the freezer), and move between the fridge and freezer.
  - Thawed milk can't be refrozen. Amounts are applied on the nursery, so a container never goes negative. A retried or duplicate "use" is applied once.
- **Storage reminders** use the CDC's published guidance for healthy full-term babies (Breast Milk Storage and Preparation):
  - room temperature: up to 4 hours
  - fridge: up to 4 days
  - freezer: best within 6 months, up to 12 months acceptable
  - thawed: within 24 hours, never refreeze

  Each container shows how long it has been stored, with the guidance and a link to the CDC page. The app says it can't tell whether milk is safe: smell, temperature and a caregiver's judgement matter, and a timer alone can't decide. Lullo never calls milk safe.

### Diapers

- Wet, dirty, mixed or dry, with optional colour, consistency and notes. Time is editable. Shows who logged it, totals per day and the time since the last one.
- The view says Lullo doesn't assess hydration, illness or digestion, and points to the baby's doctor for concerns.

### Sleep

- **Sleep comes only from what caregivers log:** a timer (start, then "Woke up") or a manual entry, marked nap or night.
  - Lullo never infers sleep from silence or stillness, and the view says so.
  - Shows the current awake time, today's sleep, sleep per day for 7 days, the longest stretch and naps.
- **Sessions across midnight** are split between the days they cover.
- **Daylight-saving days** count their real length (23 or 25 hours).
- No predictions; those are planned for Phase 7.

### Growth

- Weight, length and head circumference, in metric or imperial (each phone chooses: ml/oz, kg/lb and oz, cm/in). Everything is stored in metric.
- Charts of measurements over time.
- **No percentiles.** The view says Lullo doesn't calculate them and points to the baby's doctor and the official growth charts. A percentile calculation would need verified reference tables, and adding unverified ones would be worse than none.

### Activities, appointments and reminders

- **Activities:** tummy time (timer), bath, walk, play or a named custom activity. Timers for different activities can run together; there is one running timer per kind.
- **Appointments and vaccinations:** with a name and notes. Future appointments are allowed; other entries can't be more than a minute in the future.
- **Reminders:** a time, a name, and repeat none or daily.
  - **While Lullo is open** on a phone, a due reminder shows a toast and a chime.
  - **On a locked phone**, a reminder marked "Also alert locked phones" goes through the existing ntfy alerts with the fixed text "Care reminder from Lullo. Open Lullo to see it.". The reminder's name is never sent. At most 12 such alerts go out an hour.
  - The app explains the difference between the two.

### Handoff

- Shows:
  - the last feed and side, the last diaper, and sleep
  - running timers
  - the last 12 hours of entries
  - open reminders and notes
  - who is on duty

  A caregiver writes a handoff note and others tap **Acknowledge**. An acknowledgement is recorded once per device with the device's name, which the nursery sets.
- Viewers don't see it.

### Dashboard, Home and Nightstand

- **Care section:**
  - Eleven views in a scrolling tab row and a date navigator (day, week or month; earlier or later; today).
  - The History view has filters by kind.
  - Tapping an entry opens its details with Edit and Delete.
  - The quick-log bar (L, R, Bottle, Diaper, Sleep, More) sits above the bottom navigation, within reach of a thumb.
- **Charts** are inline SVG with a hidden data table for screen readers. All three themes are supported.
- **Home** shows the last feed with its side, the last diaper, and asleep or awake since. Running timers are listed and can be stopped there.
- **Nightstand** shows the last feed with its side and running timers, and its quick-log button uses the same pickers.
- **Care never touches the connection.** Opening forms, charts or reports doesn't restart WebRTC. The live bar, Talk, alerts and the Nightstand warnings stay as they were. A test cries while a care form is open and checks that the alarm, video and sound levels carry on.

### Reports and exports

- **Summaries and reports:**
  - Today gives the day's summary. Each view steps through days, weeks or months.
  - Reports cover the last 7, 30 or 90 days or chosen dates, with per-day charts and tables. The charts show feeds, bottle amounts taken, sleep (night and naps), diapers, pumping and growth.
  - The printable "Care summary" lists totals per day, growth, the appointments and vaccinations recorded, and every entry. It is a plain record a caregiver can take to the baby's doctor.
- **CSV** of the selected range: one row per entry, with times, durations and amounts in the phone's units.
  - It has a byte-order mark so spreadsheet programs read it as UTF-8.
  - Cells starting with `=`, `+`, `-` or `@` get a leading `'` so they aren't treated as formulas.
- **Print / Save as PDF:** a report laid out for paper, through the browser's print dialog. The app hides everything else while printing and returns to normal afterwards.
- Everything is made on the phone and saved or shared only when a caregiver taps it. The report says it describes what was logged, is not a medical assessment, and that **files already exported or shared can't be erased remotely**.

### Storage

Design: [CARE_DATA_ARCHITECTURE.md](CARE_DATA_ARCHITECTURE.md).

- **Nursery:** IndexedDB database version 2, upgraded in place. The device key in the same database is untouched. Each change gets a sequence number, and deletions are kept as markers for 30 days. Clearing history starts a new epoch so every phone resets its copy.
- **Phones:** a copy in IndexedDB, a sync position, an offline queue, and a conflict list with Apply mine and Discard.
  - Operation ids make retries idempotent.
  - The phone corrects its own clock against the nursery's, so an entry made on a phone with a wrong clock lands at the right time.
  - A change the nursery never answers is moved to Care › History after 4 tries instead of blocking the queue.
- **Migration:** the old `lullo-log` (Phase 4/5 care log) is copied into the new store once. It is removed only after the save succeeds.
- **Retention:** 7, 30, 90, 365 or 730 days, or forever (default 365). Running timers, open reminders and milk still in storage are kept. Owners set it on their phone or on the nursery dashboard, and shortening asks first.
- **Backup and restore:** on the nursery dashboard (Care history card: Back up, Restore), and Back up from Reports on a phone with history access. A backup is a JSON file saved where the person chooses. Restore merges: it keeps the newer version of each entry.
- **Storage failures:** if the nursery can't save, it refuses the change. The phone keeps it queued and says so, and the change is sent again later. Nothing is acknowledged before it is saved. Tested by making IndexedDB writes fail.
- **Deletion:** Clear care history (nursery, owners) and Delete all Lullo data remove the nursery's store. Every phone wipes its copy on the next sync. Settings › Care tracker › Delete copy removes just that phone's copy.

### Older versions

- **Old phone, new nursery:** an old phone keeps its care log through the old `log`, `edlog`, `unlog` and `hello.logs` messages. Its entries become care records, and new kinds of entry are shown to it as the nearest old kind.
- **New phone, old nursery:** the phone falls back to the old care log when no care reply arrives within 5 seconds, and says the nursery needs updating for the new care features.
- No existing message gained keys, because older devices drop messages with unknown keys.

## Security review

The full list is in [THREAT_MODEL.md](THREAT_MODEL.md#phase-6-care-tracker-20261208-6). In short:

| Area | How it is held | Test |
|---|---|---|
| New phone → nursery messages (`csync`, `cput`, `cdel`, `ctmr`, `cmilk`, `chack`, `cret`) | Strict schemas, unknown keys refused, per-kind record validation, 1,200-character limit, permission in `NEED`, separate care rate limit (20, then 4/s) | `care`: malformed, oversized, unknown fields, `__proto__`, bad times, bursts |
| Fields only the nursery may set (author, sequence, milk left, acknowledgements) | Refused in messages; author comes from the device's stored name | `care`: `by: 'Mallory'` refused; no device ids in acknowledgements |
| Viewers | No `care` messages; `csync` refused | `care` |
| Parents and babysitters | Can log and edit; retention, clearing and backup are owner-only (nursery-side) | `care` |
| Removed and expired phones | Refused on their next message. A removed phone wipes its copy when an authenticated nursery refuses it; an expired babysitter's copy is wiped when its time runs out | `care` |
| Replays and duplicates | Operation ids; milk applied once | `care` |
| ntfy | Fixed text only, opt-in per reminder, at most 12 an hour | `care` (the alert text is checked) |
| Exports | User-initiated, local; CSV formula injection neutralised | `care` |
| Markup | Recorded text escaped; no `style` attributes; CSP unchanged except hashes | `care`, `security`, `a11y` |

**Finding:** F30 (Low), a compatibility regression found by the existing `attacks` tests during development. An old phone's `log` with a future time was stored as "now" instead of being refused. It was fixed before commit and never shipped.

**What Phase 6 can't do:**
- Data on a removed phone that never opens Lullo again stays on that phone.
- Files that were exported or shared can't be recalled.
- Care data isn't encrypted by Lullo on the device; it relies on the device's own protection (F17).

All of these are stated in PRIVACY.md and in the app.

## Automated test results

| Run | Result |
|---|---|
| Every group in Playwright Chromium (`bash tests/run.sh`), on `2026.12.08-6` | **418/418** (`care` 88; other groups 330) |
| Cross-browser: every pair of Chromium, Firefox and WebKit (`bash tests/run.sh compat`), now with a care check in each | **172/172** |
| Endurance in real time, 1 hour (not a night), 2 phones, a care entry every 5 minutes (`tests/endurance.py --minutes 60 --phones 2`) | **PASS**, all 11 checks: live at every sample, no memory, DOM, connection or timer growth. The longer 3-, 4- and 8-hour runs were made on earlier versions and not repeated for Phase 6 |
| Vendored libraries, secret scan with history, `npm audit`, CSP hashes | all pass |
| CI on the pull request (GitHub Actions: Chromium headless shell, Firefox, WebKit, Microsoft Edge, supply chain) | pass on `b5fd414` (`2026.12.08-6`). Two earlier CI runs failed in `care`; both causes were app bugs, now fixed |

Bugs the tests found and the fixes are in [PHASE_6_TEST_RESULTS.md](PHASE_6_TEST_RESULTS.md#bugs-found-by-the-tests-and-fixed). The ones that would have reached caregivers:
- an acknowledged handoff note vanished after the nursery reloaded
- a handoff acknowledgement could block a phone's queue of unsent changes
- Add milk was refused
- after a nursery storage failure, a queued entry was re-sent only when something else happened
- an older phone's future-dated log entry was stored as "now" (F30)
- "Awake since" could show the wrong time
- a removed phone could keep a small note with the room code (no care entries) if it was removed within half a second of a change
- with a nursery that hasn't updated, the phone's "older Lullo" notice could fail to appear (logging still worked)

All were fixed before this pull request.

## Performance

Monitoring performance is unchanged. Details: [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md#phase-6-production-20261206-8-vs-care-tracker-20261208-4). The setup was `tests/perf.py --seconds 60`, two runs of each version, alternating, on an otherwise idle machine.

| Scenario | Nursery CPU % | Phone CPU % | Phone style recalcs / min | Nursery heap MB | Phone heap MB | Phone DOM nodes | Phone kbit/s |
|---|---|---|---|---|---|---|---|
| 1 phone | 2.40 → 2.60 | 1.35 → 1.36 | 90 → 90 | 3.17 → 3.20 | 3.23 → 3.32 | 4587 → 4112 | 727 → 728 |
| 1 phone, night screen | 2.71 → 2.70 | 1.40 → 1.27 | 90 → 90 | 3.28 → 3.44 | 3.26 → 3.35 | 4694 → 4132 | 730 → 730 |
| 3 phones, night screen | 4.39 → 4.70 | 1.49 → 1.55 | 90 → 90 | 3.51 → 3.71 | 3.42 → 3.55 | 4796 → 4179 | 750 → 756 |
| 1 phone, Data saver, night screen | 2.62 → 2.50 | 1.36 → 1.45 | 90 → 90 | 3.29 → 3.28 | 3.31 → 3.45 | 4834 → 4167 | 272 → 266 |

- **CPU, bitrate and style work:** nursery and phone CPU, style recalculations and bitrate are within the spread between runs of the same version.
- **Memory:** heap is about 0.1 MB higher.
- **Phone DOM:** smaller, because Care views are drawn only when opened.
- **Page size:** 113.6 KB gzip (+39.1 KB).
- **Large histories:** with 5,000 entries, every Care view rendered in 27–53 ms in the final run (`care` checks under 500 ms). Video and sound levels kept flowing during care logging and with the large history (`care`).

## Known limitations

- **No physical-device verification.** Safari on iPhone and iPad, Chrome on Android, real screen lock, background tabs, printing to real printers and Save as PDF on iOS were not tested on hardware.
- **Reminders on a locked phone** need ntfy (opt-in, per reminder). Without it, a reminder shows only while Lullo is open on screen; browsers pause web pages on a locked phone.
- **One shared diary per nursery.** With two nurseries, each keeps its own diary.
- **Concurrent edits** of the same entry: the second becomes a conflict that a caregiver resolves. Timer actions and milk changes don't conflict; they apply in order.
- **Milk guidance** is the CDC's general guidance for healthy full-term babies, not personalised advice. Lullo can't tell whether milk is safe.
- **No growth percentiles or predictions**, on purpose.
- **Printing** uses the browser's print dialog; Save as PDF depends on the browser.
- **History size:** tested with 5,000 entries. Sync sends batches under 12,000 characters (the 16 KB message limit), so a first sync of a long history takes a few seconds.
- **Old phones** see new kinds of entry (bottle, pumping, milk, growth and so on) only as the nearest old kind in their simple log.

## Remaining real-device testing

[MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md), test 12. All items are NOT VERIFIED:

| # | Test |
|---|---|
| 12.1 | A breastfeeding timer through a locked iPhone |
| 12.2 | Two phones seeing the same timer |
| 12.3 | Airplane mode, then reconnecting without duplicates |
| 12.4 | CSV and printing or Save as PDF from iOS |
| 12.5 | Back up and Restore on the iPad |
| 12.6 | Units on two phones |
| 12.7 | The Night theme in a dark room |
| 12.8 | VoiceOver on Care |
| 12.9 | Removing a phone that has the diary open |
| 12.10 | Crying while logging care |
| 12.11 | A reminder through ntfy on a locked phone |

Also worth a look on the owner's devices:
- an old phone still on `2026.12.06-8` with the new nursery, and the reverse
- the Home Screen app on iOS: its separate storage means pairing again, and then its own copy of the diary

## Migration

- **Nursery:** on first load of `2026.12.08-6`, IndexedDB is upgraded to version 2 and the old `lullo-log` is copied in, then removed. Pairings, keys, prefs, events and movement history are unchanged.
- **Phones:** no migration. A phone with history permission builds its copy from the nursery on the next connection.
- **Order:** devices update themselves through the existing auto-update; a monitoring session finishes first. Phones and nursery can update in either order (see "Older versions").

## Rollback

Revert the Phase 6 merge on `main` with a **higher `VER`**.
- The Phase 5 code reads the old `lullo-log`, which is gone after migration. Care entries logged with Phase 6 would not show on a rolled-back nursery, although they stay in IndexedDB, which Phase 5 doesn't read or delete.
- The released Phase 5 version has no care backup (its only download is a photo), so none could be taken before the update. The migration copies the old log into the new store and removes the old copy only after that save succeeds (`care` tests: migration, removal after the save, run once). After the update, take a backup on the nursery (dashboard, Care history card, Back up) and keep it until you're happy with Phase 6.
- No re-pairing is needed.

## Readiness

| Area | Rating | Why |
|---|---|---|
| Care features | PASS | Every section of the Phase 6 brief built and tested with synthetic data |
| Data integrity | PASS | Offline queue, duplicates, conflicts, deletions, clock skew, retention, storage failure, 5,000 entries and migration tested |
| Security | PASS | New messages with schemas, permissions, limits and tests; full security suite unchanged and passing; no new services |
| Monitoring not disturbed | PASS | Video, sound levels and alarms checked while care is in use; navigation doesn't touch the connection |
| Automated tests and CI | PASS | 418/418 Chromium, 172/172 cross-browser, CI green on `b5fd414`; 1-hour endurance pass on `-4` (longer runs only on earlier versions) |
| Accessibility | PARTIAL | axe clean in three themes and on the dialogs, 44 px targets at 320 px; no real screen reader |
| Mobile | PARTIAL | Emulated sizes only; not yet used on a real phone |
| Production readiness | NOT VERIFIED | Released by the owner's decision; device test 12 still to be run |

**Owner decision (8 December 2026):** the owner asked for anything outstanding to be fixed and Phase 6 released. Before merging: CI green on the final commit, live PeerJS cloud test 7/7 on `2026.12.08-6`, and the backup note above corrected. Release and live-site checks are recorded in `CHANGELOG.md`. Run test 12 on the real iPad and iPhone next. A higher `VER` lets every device update itself.

## Not started

Phase 7 (predictions such as sleep forecasts and a cry translator) had not been started when this report was written. It was released later, on 11 December 2026 (`2026.12.11-2`; [PHASE_7_REPORT.md](PHASE_7_REPORT.md)), without a cry translator.
