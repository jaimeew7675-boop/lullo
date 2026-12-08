# Care data architecture (Phase 6)

How Lullo stores, shares and deletes the care diary: feeds, bottles, pumping, milk, diapers, sleep, growth, activities, appointments, reminders, notes and handoffs.

Lullo is not a medical device and does not monitor breathing. Care entries are what caregivers record. Lullo shows totals and charts of them; it never infers sleep, judges health or gives medical advice.

## Where the data lives

| Place | What | Storage |
|---|---|---|
| **Nursery** (the authoritative copy) | every care record, a sequence counter, the retention setting, recent operation ids | IndexedDB `lullo` (`lullo-preview` in the test version), stores `care` and `meta` |
| **Phones with history permission** (owner, parent, babysitter) | a copy of the records, so Care works and exports offline | IndexedDB store `pcare`; sync state in `localStorage` `lullo-cmeta`; unsent changes in `lullo-cq`; unresolved conflicts in `lullo-cconf` |
| **Viewer phones** | nothing | — |
| **Anywhere else** | nothing | Lullo has no server that stores care data. ntfy.sh only ever receives "Care reminder from Lullo. Open Lullo to see it." for reminders a caregiver marked for locked phones. |

The database is version 2 of the same IndexedDB database that holds the device key (`keys`); opening it upgrades in place and never touches the key.

## Records

Every record has:

- `id`: 16 characters (A–Z, 2–9) made on the device that created it.
- `k`: one of `feed` (legacy), `breast`, `bottle`, `pump`, `milk`, `diaper`, `sleep`, `wake` (legacy), `growth`, `act`, `appt`, `rem`, `note`, `hand`.
- `t`: start time (ms since 1970, UTC). Durations use `e` (end): `e:0` means **running**, `e>0` finished.
- Fields per kind (validated by `CF` in `index.html`, unknown keys refused):

| Kind | Fields |
|---|---|
| breast | `sg`: segments `[side, start, end]` (end 0 = open); note |
| bottle | `mk` breast milk / formula / mixed, `of` offered ml, `ml` taken ml, note |
| pump | `sd` side(s), `l`, `r` ml or `tot` ml, `iv` add to storage (fridge/freezer/room), note |
| milk | `ml` amount stored, `st` room/fridge/freezer/thawed, `pa` pumped at, `lb` label, `lc` location, note |
| diaper | `ty` wet/dirty/mixed/dry, optional `co` colour and `cs` consistency, note |
| sleep | `ca` nap/night, note |
| growth | `wg` grams, `ln` length mm, `hc` head circumference mm, note |
| act | `a` tummy/bath/walk/play/other, `nm` name, note |
| appt | `a` doctor/vaccine/other, `nm`, note |
| rem | `nm`, `rp` repeat, `pu` also alert locked phones, `dn` done |
| note, hand | `n` (up to 600 characters) |

Fields only the nursery writes: `rev` (sequence number of the last change), `u` (time of the last change), `by` / `ub` (who created / last changed it, from the device's name on the nursery, never from the message), `ak` (handoff acknowledgements as names and times), `lf` (milk left), `hs` (milk history), `x` (milk finished), `th` (thawed at), `mt`, `inv` (milk made from this pumping), `sent` (reminder alert sent). Device ids that acknowledged a handoff (`aki`) stay on the nursery and are stripped before anything is sent.

Units: everything is stored in millilitres, grams and millimetres. Each phone shows its own choice (ml/oz, kg/lb and oz, cm/in), defaulting from the browser language. 1 oz = 29.5735 ml, 1 lb = 453.59237 g, 1 in = 25.4 mm.

## Sync

```
phone                          nursery
  csync {ep, seq}      ─────▶   full copy if the epoch differs or seq is behind a purge,
                       ◀─────   otherwise every record with rev > seq (deletions included)
                                care {ep, seq, ret, now, full, more, items[]}   (batches under 12,000 characters)
  cput {op, r, b?}     ─────▶   create or edit (b = rev the edit was based on)
  cdel {op, id}        ─────▶   delete (kept as a deletion marker for 30 days)
  ctmr {op, id, a, at?, s?} ──▶ pause / resume / switch side / stop a timer
  cmilk {op, id, a, ml?, st?, at?} ─▶ use / discard / thaw / move milk
  chack {op, id}       ─────▶   acknowledge a handoff
  cret {d}             ─────▶   retention in days (owners)
                       ◀─────   cok {op} or cno {op, why, r?}, then care {...} with the change to every permitted phone
```

- **The nursery decides.** It checks every change (schema, permission, time window, one running timer per kind, milk amounts) and gives it the next `rev`. Records and the sequence counter are written in **one IndexedDB transaction**; only then does the nursery answer `cok` and broadcast.
- **Epoch.** A random 12-character `ep` identifies the current history. Clearing the history makes a new epoch, so every phone replaces its copy instead of merging old entries back.
- **Offline queue.** A phone records each change in `lullo-cq` first and shows it at once marked *Not sent yet*. One operation is in flight at a time; an unanswered one is sent again after 8 s. The queue survives reloads (up to 300 changes).
- **No duplicates.** Each operation has a 12-character id. The nursery remembers the last 800 ids, so a retried operation is acknowledged without being applied twice. Creating a record whose id already exists is treated as a retry.
- **Conflicts.** An edit carries the `rev` it was based on. If someone else changed the record first, the nursery answers `cno conflict` with the current record. The phone keeps the refused change under *Care › History › Changes that weren't saved*, where the caregiver can **Apply mine** (sent again on top of the current version) or **Discard**. Nothing is dropped silently.
- **Deletions** are markers (`del:1`) so phones that were offline learn of them; markers are purged after 30 days, and a phone that last synced before the purge gets a full copy.
- **Timers** are stored as timestamps (start, segment starts and ends), so they keep running through reloads, lost connections and a closed app. Each phone converts with the nursery's clock (`now` in every `care` message), so a phone whose clock is wrong still logs at the right time.
- **Milk** operations are applied on the nursery in order: amounts never go below zero, a finished container can't be used, thawed milk can't be refrozen, and the same operation id is never applied twice.

## Permissions

| Message | Needs | Owner | Parent / babysitter | Viewer |
|---|---|---|---|---|
| `csync` (receive care data) | `hist` | ✓ | ✓ | ✗ |
| `cput`, `cdel`, `ctmr`, `cmilk`, `chack` | `log` | ✓ | ✓ | ✗ |
| `cret` | `manage` | ✓ | ✗ | ✗ |

Care writes have their own rate limit (20 at once, then 4 per second). A babysitter's access is checked on every message: once it has expired the nursery removes the device and refuses the change. A removed or expired phone deletes its copy (`pcWipe`) when the nursery refuses it after authentication, or when its own saved expiry passes.

## Older versions

- **Old phone, new nursery:** the nursery still sends `hello.logs` / `logs` (feeds, diapers and sleep in the old format) and accepts `log`, `edlog`, `unlog`, storing them as records with the same checks (not in the future, not over 7 days back).
- **New phone, old nursery:** if no `care` answer arrives within 5 s of connecting, the phone uses the old log (feed, diaper, asleep, awake) and says the nursery needs updating for the rest.
- New information only travels in new message types (`care`, `cok`, `cno`), because older phones refuse a whole message that has an unknown key.

## Migration

On first start the nursery converts the old `lullo-log` (localStorage, 7 days) into records: feeds and diapers one to one, an asleep and the next awake into one sleep, and an open asleep under 24 hours old into a running sleep timer. It writes them, marks the migration done (`meta.mig`) and only then removes the old key, so a failure leaves the old log in place to try again.

## Retention, backup and deletion

- **Retention:** owners choose 7 days, 30 days, 90 days, 1 year (default), 2 years or until deleted. Older entries are removed on the nursery and on every phone. Kept regardless: running timers, reminders not done, milk with some left.
- **Backup:** on the nursery, *Back up* saves a JSON file (`lullo-care-backup-YYYY-MM-DD.json`) on that device. *Restore* reads one and adds entries that are newer than what is there; it never deletes.
- **Exports** (phones): CSV with metric and imperial columns (cells that start with `=`, `+`, `-` or `@` get a `'` so spreadsheets don't run them), a printable report (print or save as PDF) and the share sheet on phones. Everything is made on the device; nothing is uploaded by Lullo.
- **Deletion:** *Clear care history* (owner, nursery) deletes every record and starts a new epoch, which empties every phone's copy. *Delete the copy on this phone* (Settings › Care) deletes just that phone's copy. *Delete all Lullo data* deletes the database. Files that were exported or shared, and screenshots, are outside Lullo and can't be deleted remotely.

## Storage failures

- If the nursery can't write, the change is answered `cno storage`; the phone keeps it in its queue, shows that the nursery couldn't save, and tries again after 30 s.
- If the nursery can't open its database, Care shows the error and no change is acknowledged.
- If a phone can't save its copy, it says so and syncs a full copy next time; the nursery still has everything.
- A full or failing `localStorage` on a phone is detected when the queue is saved, and the phone warns that the entry may not survive a reload.

## Limits

- One message under 12,000 characters of care data (PeerJS refuses messages over 16 KB). Phone → nursery messages stay under 1,200 characters.
- Notes up to 600 characters; names, labels and locations up to 24–40.
- Times: most entries from 400 days back to 5 minutes ahead; growth, appointments and milk from 3 years back; appointments and reminders up to 400 days ahead.

## What Lullo does not do

No growth percentiles (it draws your measurements; your health care provider can compare them with official charts). No inferred sleep (sleep is only what a caregiver logs). No guarantee that stored milk is safe: the milk view shows the CDC's storage guideline times for reference ([CDC: Proper Storage and Preparation of Breast Milk](https://www.cdc.gov/breastfeeding/breast-milk-preparation-and-storage/handling-breastmilk.html)) and says Lullo can't tell whether milk is safe. No diagnosis from diapers, feeds or sleep. Predictive sleep suggestions are planned for Phase 7, not here.
