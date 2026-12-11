# Lullo Intelligence: architecture (Phase 7)

Lullo is not a medical device and does not monitor breathing. Nothing in Phase 7 diagnoses, detects emergencies, explains why a baby cries, or replaces an adult watching the baby.

Phase 7 adds observations computed **on the family's own devices** from what the nursery hears and what caregivers record. There is no AI service, no cloud processing, no account, no analytics and no subscription. Everything is plain statistics: medians, ranges, counts and a small hand-weighted scoring function.

## The one rule: the cry detector stays in charge

The cry detector from earlier phases (level, adaptive floor, 250–4000 Hz energy share, 3 seconds above the line) is unchanged. It alone decides Quiet / Fussing / Crying, every chime, the lost-connection alarm and every locked-phone alert. Phase 7 refactored it into pure functions (`levelOf`, `ratioOf`, `floorStep`, `thrOf`, `detStep`) so the evaluation tool runs exactly the same code. The behaviour is identical; the `care`, `ui`, `extras`, `health` and `attacks` groups pass unchanged.

Sound analysis runs **beside** it. It labels sounds and records information; it can't mute, delay, raise or lower an alert. Feedback that "this wasn't crying" only changes the analysis label (and says so: "like sounds marked not crying"); it never reaches `detStep`.

## Where things run

| Part | Device | Stored | Leaves the device? |
|---|---|---|---|
| Sound analysis (labels, room profile, learning from feedback) | Nursery | `localStorage` `lullo-sa` (room profile: 24 numbers; a 5-number summary for each of the last 60 episodes, and up to 60 feedback examples, all tied to episode ids) | Only the current label and confidence (`sai`) to paired phones |
| Detected episodes (`epi`), soothing sessions (`sth`), routines (`rtn`) | Nursery (authoritative), copied to phones with `hist` | Care store (IndexedDB), same sync as Phase 6 | To paired phones with history permission only |
| Insights: nap windows, bedtime and wake-up, sleep comparisons, soothing summaries, weekly report, routine suggestions | Each phone, computed on demand | Not stored (a per-minute memo in memory) | No |
| Per-phone switches, estimate shift, snoozed/dismissed routines, dismissed questions | Each phone | `lullo-prefs` (`ai`), `lullo-rtnS`, `lullo-fbX` (ids and times only) | No |

Audio is never recorded or stored. The analyser reads the live microphone 10 times a second (the same `AnalyserNode` reading the detector already takes) and keeps the last 3 seconds of summary numbers.

## Sound analysis (nursery, experimental, off by default)

Per frame (100 ms): level, pitch and voicing (autocorrelation on a 2:1 decimated, pre-emphasised signal, 70–1000 Hz), spectral flatness (150–6000 Hz), and "novelty": how far each 250–4100 Hz band rises above the room's usual level (the learned room profile, or a slow running minimum).

Every second, over the last 30 frames (`saSum`): voiced fraction, share of voiced frames above 290 Hz (`hi`, infant-like pitch) and below (`lo`, adult-like pitch), pitch steadiness (`pf`, the share of consecutive voiced frames whose pitch changes by under 0.7%: music holds notes, cries glide), mean voiced run length, flatness, novelty, and level variation.

`saClassify` turns those into four logistic scores with fixed weights (`SAW`): cry-like, talking or TV, music or tones, steady noise. Cry-like is multiplied by `1 − 0.8 × music`. The label is the highest score if it is at least 0.5, else Unclear. When Lullo itself is playing a sound, the cry-like score is reduced by 10%. Weights were set on development recordings only and frozen in a commit (`687f8a6`) before the held-out recordings were generated (`docs/INTELLIGENCE_ACCURACY.md`).

**Room profile:** an owner can tap Learn the room. For 30 seconds the nursery averages the 24 band levels; it is kept only if at least 150 frames were heard and at most 30% were active. Without it, novelty uses a running minimum.

**Learning from feedback:** when a caregiver marks an episode "not crying" (talking or TV, another noise, not crying) or adds what happened, the median feature vector of that episode becomes a negative or positive example (at most 60). A new sound closer than 0.35 to the negative centre, and closer to it than to the positive one, gets its cry-like score lowered by 0.2 and is shown as "like sounds marked not crying". Feedback whose episode is deleted, expires or is cleared is dropped (`saPrune`), so nothing learned outlives its record.

**Cost guard (older devices):** the analysis times itself. Over 3 ms per frame (average of 50) it switches to light mode (pitch every other frame); over 6 ms it stops and says so. Measured cost in the evaluation was about 0.22 ms per frame in Chromium on the test machine.

**Pauses:** analysis pauses while a parent talks (and 3 s after, as the detector does) and while the microphone isn't live.

## Detected episodes and soothing sessions (nursery)

`epTrack` follows the detector's own state: an episode runs from Fussing or Crying until Quiet (its end is the moment quiet began). Episodes within 2 minutes merge. Each records start, end, peak (fuss or cry), sounds playing, and (if analysis was on) the most frequent label and mean cry-like score. At most 150 a day.

`sthSave` records a sound that played for at least 10 seconds: which sound, start and end, the volume, whether auto-soothe started it, and who (the phone's name). At most 300 a day. Soothing sessions never change volume or playback.

Both kinds are nursery-managed: phones can't create or rewrite them (`cput` answers `kind`). They are kept at most 90 days (less if care retention is shorter). Deleting one is allowed for caregivers with `log` permission.

## Insights (phone)

Pure functions over the phone's copy of the care records (`cView()`), recomputed when records change:

- **Awake windows** (`awakeWins`): from the end of one recorded sleep to the start of the next; gaps over 8 hours are skipped (usually a missing record).
- **Nap window** (`napEst`): the middle half (25th to 75th percentile) of awake windows that ended in a nap, over the last 7 days if there are at least 6, else 14 days. Needs 6 windows on 3 different days; until then the card says "Learning your routine" with progress. Confidence: higher (15+ windows, spread ≤ 35% of the median), medium (8+, ≤ 60%), otherwise low. The sources (count, days, date range) are shown. A caregiver can shift it by ±15 or ±30 minutes or turn it off. The next window is shown after the morning wake-up or a nap; after a night waking (a night sleep that ended between 8 pm and 5 am) the card says nap windows are estimated for the daytime only.
- **Bedtime and wake-up** (`nightsIn`, `timeEst`): the first night sleep of each evening and the last wake-up of that night, last 14 nights, minutes measured from noon, so bedtimes either side of midnight, and wake-ups from just after midnight to late morning, stay together. Local clock time, so daylight saving changes don't move them.
- **Sleep patterns** (`sleepIns`): yesterday, last 7 days, the 7 before, last 30 days: sleep per day (day and night), average nap, average awake time before a nap, typical bedtime and wake-up, longest sleep, night wakings. Averages are over days **with sleep recorded**, and the table shows how many days that was.
- **Soothing** (`sootheIns`): per sound over 30 days: sessions, average length, last used, auto-soothe count, the median time until a detected episode ended after the sound started (shown only with 3 or more), and how often caregivers noted "soothing sound". Always shown with the note that settling after a sound doesn't mean the sound caused it.
- **Context while crying is detected** (`ctxHtml`): last feed and side, last diaper, asleep or awake since, the usual awake window (estimate), sleep in the last 24 hours, recent activity, what is playing, and the analysis label if on. Labelled "not the reason for crying".
- **Weekly report** (`weekRep`): feeds, breastfeeding time, bottles, pumping, diapers, recorded sleep, tummy time, detected crying and fussing, soothing; this week, the week before, the change, and the 4-week average. Counts only, no judgement words; exported as CSV or printed on the phone.
- **Routine suggestions** (`rtnSuggest`): bedtime and morning from the night estimates, bath and tummy time from the median time of at least 4 entries in 14 days. Review opens the routine form prefilled; nothing is added until Save.

Every insight carries a label: **Recorded** (from caregivers' entries), **Detected** (from the nursery's detector or analysis) or **Estimated** (a range worked out from records). Sleep is only ever what was recorded.

## Routines

`rtn` records: name, kind (morning, bedtime, feeding, pumping, tummy time, bath, handoff, custom), time of day, days of the week (bit mask), on/off, and whether to send a locked-phone alert. They never expire. Phones with Lullo open show a due routine (within an hour of its time) with Snooze 15 minutes and Dismiss; those are kept per phone. The nursery marks a routine as reminded (`ls`) when it falls due and, if asked, sends the detail-free ntfy text "Routine reminder from Lullo. Open Lullo to see it." under the same 12-an-hour limit as care reminders. The UI explains that browsers can't wake a closed app.

## Messages

| Message | Direction | Schema | Permission | Notes |
|---|---|---|---|---|
| `sai {on,l,c,lr,md,sm}` | nursery → phones (`view`) | `FROM_N.sai` (enumerated values only) | any paired phone | The live label; old phones ignore it |
| `cfb {op,id,o?,nc?}` | phone → nursery | `TO_N.cfb`: `o` up to 6 known outcomes, `nc` one of 4 values | `log` | Only on an `epi` record; care rate limit; idempotent op |
| `sactl {a}` | phone → nursery | `TO_N.sactl`: on, off, learn, reset, clear | `manage` (owners) | |
| `cput` with `k:'rtn'` | phone → nursery | `CF.rtn` | `log` | Existing message, new record kind |

No keys were added to existing messages. Phase 6 phones skip `epi`, `sth` and `rtn` records (their `vRec` doesn't know the kinds) and drop `sai`. A Phase 7 phone with a Phase 6 nursery hides the sound-analysis controls and Routines (an older nursery would count unknown messages against the phone).

## Deletion

- Deleting an episode deletes the feedback vectors learned from it.
- Clear intelligence history (owners, Settings › Intelligence) deletes every episode and soothing session (deletion markers sync to phones), the room profile and all learning. Care entries stay.
- Clear care history and Delete all data remove these too.
- Retention removes episodes and sessions after at most 90 days, and their learning with them.
- Phones keep nothing derived: insights are recomputed from the records each time.
