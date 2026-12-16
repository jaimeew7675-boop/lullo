# Lullo

A two-device baby monitor that runs in the browser.

- **Nursery (iPad, tablet or computer with a webcam):** open the site, tap **Set up nursery** and follow the four steps: allow camera and microphone, check the picture, place it safely, invite a caregiver.
- **Phone (caregiver):** scan the invite QR code shown on the iPad, then tap **Accept** on the iPad. You get live video and sound, cry alerts, talk-back, soothing sounds and a night light played on the iPad, a shared care diary, and a dim **Nightstand** view for the bedside.

The caregiver app has five sections: Home, Monitor, Soothe, Care and Settings, in Light, Dark or Night themes, with larger text and reduced motion if you want them.

**Care** is a diary the caregivers share: breastfeeding timers (left/right, pause, switch), bottles, pumping, a breast-milk inventory, diapers, sleep, growth, tummy time and other activities, appointments, reminders, notes and handoff summaries, with charts, a CSV export and a printable report. The nursery device keeps the shared copy (in its browser storage, never on a server); phones keep a copy that works offline and catches up when they reconnect. Viewers see no care data. Care never interrupts the live picture or alerts. It records what you log; it doesn't infer sleep, judge milk safety or make medical assessments.

**Insights** are worked out on your own devices from what you record: an estimated nap window shown as a range, typical bedtime and waking, sleep compared across days and weeks, which soothing sounds were used, a weekly report and routine reminders. Each one says whether it was recorded, detected or estimated, and you can correct or turn off each one. While crying is detected, Home shows recent care (last feed, diaper, how long awake) as context; Lullo doesn't claim to know why a baby cries. An experimental sound analysis on the nursery, off by default, labels sounds (cry-like, talking or TV, music, noise). It has only been tested on synthetic recordings, and it never changes alerts. No AI service, account or subscription is involved.

Each invite works once, for 10 minutes. Each phone gets its own access (Owner, Parent, Babysitter for 12 hours, or Viewer) and can be removed on its own.

Video and audio go peer to peer over WebRTC (encrypted). PeerJS's free public server is used only so the two devices can find each other. See [PRIVACY.md](PRIVACY.md) and [SECURITY.md](SECURITY.md).

Keep the nursery device and its cables at least 1 m (3 ft) from the crib, out of reach.

Keep the iPad plugged in with Auto-Lock set to Never, and keep the Lullo page open on the phone. iPhones pause web audio when the screen locks.

Lullo is not a medical device and does not monitor breathing.

## Status

- **Live version:** `2026.12.11-2`, released 11 December 2026 (Phase 7 Lullo Intelligence with the Phase 7A connection fix). Everything described above is in it.
- **Tested:** by automated browser tests with a fake camera and microphone (Chromium, Firefox and WebKit on Linux).
- **Verified on real devices:** not yet. No feature has been checked on a real iPhone, iPad or Android phone; the owner's checklist is [docs/MANUAL_DEVICE_TESTING.md](docs/MANUAL_DEVICE_TESTING.md).
- **Sound analysis** is experimental and off by default. Its accuracy was measured on synthetic recordings only.
- **Next:** Phase 8 (advanced monitoring) is in a pull request awaiting the owner's review; none of it is released. It adds: several nurseries on one phone with an All cameras view (grid, split, focus, full screen, night view); zoom and pan; brightness, contrast and gamma; picture-in-picture; quality modes Automatic, Low, Standard, High and Audio only; measured connection diagnostics; a possible-obstruction warning; separate care histories for up to 6 babies; and the Midnight blue, phone-first look. See [docs/ROADMAP.md](docs/ROADMAP.md) and [docs/MONITORING_ARCHITECTURE.md](docs/MONITORING_ARCHITECTURE.md).

## Developing

The app is `index.html` (plus `vendor/` libraries and `fonts/`). Whatever is on `main` is published through GitHub Pages, so changes reach `main` only through a pull request with green checks and the owner's approval ([docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md), [docs/BRANCH_PROTECTION.md](docs/BRANCH_PROTECTION.md)). Bump `VER` in `index.html` on every change so devices update themselves, then run `python3 tools/csp-hash.py`.

Tests run a nursery and a phone in two browser windows with a fake camera and mic:

```bash
npm install
pip install playwright && python -m playwright install chromium
npm test
```

`CLAUDE.md` has the full technical notes (architecture, message protocol, cry detection, update rules, design tokens).

More documents:

- [CHANGELOG.md](CHANGELOG.md): what changed in each version.
- [docs/NOTIFICATIONS.md](docs/NOTIFICATIONS.md): setting up locked-phone alerts.
- [docs/MANUAL_DEVICE_TESTING.md](docs/MANUAL_DEVICE_TESTING.md): testing on a real iPad and iPhone.
- [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md): previews, releases and rollback.
- [docs/ROADMAP.md](docs/ROADMAP.md): what is planned.
- [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md), [docs/UI_ARCHITECTURE.md](docs/UI_ARCHITECTURE.md), [docs/ACCESSIBILITY.md](docs/ACCESSIBILITY.md): how the interface is built.
- [docs/CARE_DATA_ARCHITECTURE.md](docs/CARE_DATA_ARCHITECTURE.md): how the care diary is stored and synced.
- [docs/INTELLIGENCE_ARCHITECTURE.md](docs/INTELLIGENCE_ARCHITECTURE.md), [docs/INTELLIGENCE_ACCURACY.md](docs/INTELLIGENCE_ACCURACY.md): how insights and sound analysis work, and what their accuracy measurements do and don't show.
- [docs/PHASE_7_REPORT.md](docs/PHASE_7_REPORT.md): the latest report (Lullo Intelligence, released 11 December 2026); [docs/PHASE_6_REPORT.md](docs/PHASE_6_REPORT.md): care tracker; [docs/PHASE_5_REPORT.md](docs/PHASE_5_REPORT.md): interface overhaul; [docs/PHASE_4_REPORT.md](docs/PHASE_4_REPORT.md): security and reliability verification.
