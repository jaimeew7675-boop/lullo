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

- **Live version:** `2026.12.16-4`, released 16 December 2026 (Phase 8 Advanced monitoring, on top of Phase 7 Lullo Intelligence). Everything described above is in it.
- **Tested:** by automated browser tests with a fake camera and microphone (Chromium, Firefox and WebKit on Linux).
- **Verified on real devices:** not yet. No feature has been checked on a real iPhone, iPad or Android phone; the owner's checklist is [docs/MANUAL_DEVICE_TESTING.md](docs/MANUAL_DEVICE_TESTING.md).
- **Locked-phone alerts through ntfy don't arrive at the moment:** since December 2026 ntfy.sh refuses messages sent from web pages, and the live site has no server of its own yet. Keep the phone unlocked with Lullo open, or check in person. [docs/NOTIFICATIONS.md](docs/NOTIFICATIONS.md)
- **Sound analysis** is experimental and off by default. Its accuracy was measured on synthetic recordings only.
- **Phase 8 (released 16 December 2026):** several nurseries on one phone with an All cameras view (grid, split, focus, full screen, night view); zoom and pan; brightness, contrast and gamma; picture-in-picture; quality modes Automatic, Low, Standard, High and Audio only; a frozen picture that repairs itself; measured connection diagnostics; a possible-obstruction warning; separate care histories for up to 6 babies; and the Midnight blue, phone-first look. See [docs/ROADMAP.md](docs/ROADMAP.md) and [docs/MONITORING_ARCHITECTURE.md](docs/MONITORING_ARCHITECTURE.md).
- **Phase 9 (web part released 23 December 2026; services not deployed):** Lullo's own optional services: private signalling, a relay with short-lived credentials, Web Push alerts with "shown on this phone" receipts, a server-side ntfy relay, security headers, health and status pages, Docker and deploy tooling, and a plan for moving to a new address without losing care history. The live site keeps GitHub Pages and the public servers until the owner approves a move. See [docs/PHASE_9_REPORT.md](docs/PHASE_9_REPORT.md).
- **Phase 10 (pull request, not released):** native apps for iPhone, iPad, Apple Watch and Android in `native/`. Not in any store and not tested on physical devices yet. See [docs/NATIVE_ARCHITECTURE.md](docs/NATIVE_ARCHITECTURE.md) and [docs/PHASE_10_REPORT.md](docs/PHASE_10_REPORT.md).

## Developing

The app is `index.html` (plus `vendor/` libraries and `fonts/`). Whatever is on `main` is published through GitHub Pages, so changes reach `main` only through a pull request with green checks and the owner's approval ([docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md), [docs/BRANCH_PROTECTION.md](docs/BRANCH_PROTECTION.md)). Bump `VER` in `index.html` on every change so devices update themselves, then run `python3 tools/csp-hash.py`.

Tests run a nursery and a phone in two browser windows with a fake camera and mic:

```bash
npm install
pip install playwright && python -m playwright install chromium
npm test
```

Lullo's own services (optional, Phase 9) live in `services/` (Node 22) and `deploy/` (Docker Compose, Caddy, coturn). Try them locally with no accounts:

```bash
bash tests/run.sh infra
```

`CLAUDE.md` has the full technical notes (architecture, message protocol, cry detection, update rules, design tokens).

More documents:

- [CHANGELOG.md](CHANGELOG.md): what changed in each version.
- [docs/NOTIFICATIONS.md](docs/NOTIFICATIONS.md): setting up locked-phone alerts.
- [docs/MANUAL_DEVICE_TESTING.md](docs/MANUAL_DEVICE_TESTING.md): testing on a real iPad and iPhone.
- [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md): previews, releases and rollback.
- [docs/ROADMAP.md](docs/ROADMAP.md): what is planned.
- [docs/INFRASTRUCTURE_ARCHITECTURE.md](docs/INFRASTRUCTURE_ARCHITECTURE.md), [docs/INFRASTRUCTURE_DEPLOYMENT.md](docs/INFRASTRUCTURE_DEPLOYMENT.md), [docs/INFRASTRUCTURE_COST_MODEL.md](docs/INFRASTRUCTURE_COST_MODEL.md), [docs/SERVICE_MONITORING.md](docs/SERVICE_MONITORING.md), [docs/MIGRATION_GUIDE.md](docs/MIGRATION_GUIDE.md): Lullo's own services, how to deploy them, what they cost, how to watch them, and how families would move.
- [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md), [docs/UI_ARCHITECTURE.md](docs/UI_ARCHITECTURE.md), [docs/ACCESSIBILITY.md](docs/ACCESSIBILITY.md): how the interface is built.
- [docs/CARE_DATA_ARCHITECTURE.md](docs/CARE_DATA_ARCHITECTURE.md): how the care diary is stored and synced.
- [docs/INTELLIGENCE_ARCHITECTURE.md](docs/INTELLIGENCE_ARCHITECTURE.md), [docs/INTELLIGENCE_ACCURACY.md](docs/INTELLIGENCE_ACCURACY.md): how insights and sound analysis work, and what their accuracy measurements do and don't show.
- [docs/PHASE_9_REPORT.md](docs/PHASE_9_REPORT.md): the latest report (independent infrastructure, not deployed); [docs/PHASE_8_REPORT.md](docs/PHASE_8_REPORT.md): advanced monitoring; [docs/PHASE_7_REPORT.md](docs/PHASE_7_REPORT.md): Lullo Intelligence; [docs/PHASE_6_REPORT.md](docs/PHASE_6_REPORT.md): care tracker; [docs/PHASE_5_REPORT.md](docs/PHASE_5_REPORT.md): interface overhaul; [docs/PHASE_4_REPORT.md](docs/PHASE_4_REPORT.md): security and reliability verification.
