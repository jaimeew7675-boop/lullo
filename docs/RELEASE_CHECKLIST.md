# Release checklist

`main` is production: whatever reaches it is live on GitHub Pages within a minute or two, and idle devices update themselves within 10 minutes. Release only from a branch whose tests pass, and only with the owner's approval.

**How changes reach `main`:** only through a pull request, with the required checks green on its final commit and the owner's approval. No direct pushes to `main`: not for a release, a rollback, a preview folder, or the docs that record a release. Once branch protection is turned on (`docs/BRANCH_PROTECTION.md`), GitHub enforces this. Until then (F15 in `docs/THREAT_MODEL.md` is still open), follow the same rule by hand.

The required checks (jobs of the `tests` workflow):
- **End-to-end, security, accessibility and mobile tests**
- **Supply chain, secrets and CSP**
- **Cross-browser (Firefox, WebKit, Edge)**
- **Private infrastructure (signalling, relay, alerts, outages, migration)** (Phase 9)

## Automated (every release)

- [ ] `VER` in `index.html` bumped (`YYYY.MM.DD-N`).
- [ ] `python3 tools/csp-hash.py` run after the last edit (`--check` passes).
- [ ] `npm test` passes in full (all groups, including `attacks`, `fake`, `health`, `data`, `a11y`, `mobile`, `outage`, `preview`), in Playwright's Chromium and in the headless shell CI uses.
- [ ] **CI is green on the pull request's final commit:** all required checks above (four from Phase 9). Don't release on a red or missing CI run. If a job failed and then passed on a re-run, record the failure as an open issue.
- [ ] `python3 tools/verify-vendor.py` and `python3 tools/secret-scan.py --history` pass.
- [ ] For changes to connections, media or timers: an endurance run (`tests/endurance.py --minutes 60` at least) and `tests/perf.py` compared with the previous release (`docs/PERFORMANCE_REPORT.md`).
- [ ] For changes to cameras, All cameras or streaming quality (Phase 8): `tests/endurance-grid.py --minutes 30 --cameras 3` at least, and the `monitor` group plus `bash tests/run.sh compat` (quality, audio only and All cameras in every engine pair).
- [ ] `CHANGELOG.md` updated.
- [ ] `npm audit` shows no high or critical issues.
- [ ] If a library changed: `vendor/` updated from the exact npm version, `cmp` against `node_modules` passes, `integrity` hashes recomputed (`openssl dgst -sha384 -binary vendor/<file> | openssl base64 -A`), `docs/sbom.cdx.json` regenerated (`npm sbom --sbom-format cyclonedx`).
- [ ] `python3 tests/e2e.py live` passes (real PeerJS cloud; needs internet).
- [ ] After release: the **release check** workflow is green on the merge commit (it runs the live test against the site), and run `LULLO_LIVE=https://jaimeew7675-boop.github.io/lullo/ python3 tests/e2e.py live` by hand.
- [ ] Optional before release, with the owner's approval: test the candidate as a preview (`docs/DEPLOYMENT_GUIDE.md`).
- [ ] Docs match the code: `CLAUDE.md`, `PRIVACY.md`, `docs/SECURITY_ARCHITECTURE.md`, `docs/THREAT_MODEL.md` statuses.
- [ ] Release status is the same everywhere it appears: `CHANGELOG.md`, `README.md`, `docs/ROADMAP.md`, the phase report and test results, `docs/MANUAL_DEVICE_TESTING.md`.

## Release procedure

1. Open a pull request from the work branch into `main`. Work through this checklist on that branch.
2. Wait for the required checks to pass on the final commit. The owner approves and merges it.
3. Within about 2 minutes Pages serves the new version. Check it: `curl -s https://jaimeew7675-boop.github.io/lullo/index.html | grep -o "const VER='[^']*'"`.
4. Check that the **release check** workflow and the `tests` workflow are green on the merge commit, and run the live test against the live site by hand.
5. Record the release (below). Because nothing is pushed to `main` directly, the record goes into the next pull request, or into its own small pull request.

### Record the release

Write these down in `CHANGELOG.md` (the version's entry), the phase report and `docs/ROADMAP.md`:
- [ ] the version the live site serves, and the date;
- [ ] the pull request number and the merge commit (short sha);
- [ ] the release check workflow result on the merge commit, and the `tests` workflow result on `main`;
- [ ] the live test result against the live site (for example 7/7);
- [ ] anything still open (known issues, flaky CI jobs), and where it is tracked.

Keep **Released** separate from **Verified on devices**. A release means the code is on the live site; it doesn't verify anything. A feature is Verified only when the owner has run its steps in `docs/MANUAL_DEVICE_TESTING.md` on a real device and recorded the result. Say both, for example "released 11 Dec 2026 (`2026.12.11-2`); not verified on devices".

## Release gates (security)

Don't release to the public if any of these is not met:

- [ ] No known unresolved Critical or High finding in `docs/THREAT_MODEL.md`.
- [ ] Authentication and authorization tests pass.
- [ ] Monitoring regression tests pass (pairing, video, sound, alerts, lost connection).
- [ ] Connection-failure detection works (lost connection, microphone, camera, frozen video).
- [ ] Revocation works (remove one, remove all, expiry).
- [ ] Sensitive-data review done for this change (URLs, console, storage, messages to other phones, ntfy).
- [ ] Dependency risks reviewed.
- [ ] Privacy notice accurate.
- [ ] **Real-device checks below done for the devices the change affects.** Automated browser tests are not real-device tests.

## Manual real-device checklist

**7 December 2026:** `2026.12.06-4` (Phase 4) and `2026.12.06-8` (Phase 5) were released by the owner's explicit decision with every row below still NOT VERIFIED; all automated checks above passed. **8 December 2026:** `2026.12.08-6` (Phase 6) was released the same way; device test 12 (`docs/MANUAL_DEVICE_TESTING.md`) is also NOT VERIFIED. **11 December 2026:** `2026.12.11-2` (Phase 7 with the Phase 7A connection fix) was released the same way (jaimeew7675-boop/lullo#9, `ffdc327`); device test 13 is also NOT VERIFIED. **16 December 2026:** `2026.12.16-4` (Phase 8 Advanced monitoring, with the F35 fix) was released the same way (jaimeew7675-boop/lullo#10, `b90dd21`), after every automated check above passed on the final commit; device test 14 is also NOT VERIFIED, and branch protection for `main` is still blocked on the owner. Nothing has been verified on a real device yet. Run the tests on the live version and record the results. **23 December 2026:** `2026.12.16-5` (Phase 9, web app part only; services not deployed) was released the same way (jaimeew7675-boop/lullo#12, `f9721d6`) with 8 of 8 check runs green; device test 15 is NOT VERIFIED.

The step-by-step version with expected results is `docs/MANUAL_DEVICE_TESTING.md`; record results there or here.

Automated tests run Chromium on Linux with a fake camera and microphone. They can't show how Safari, iOS power management, real cameras, real networks or locked screens behave. Mark a device verified only after a person has tested it, and note the date, OS and browser version.

For each device: pair with a fresh invite (QR and typed), accept on the nursery, watch for 10 minutes, then run the scenarios that apply.

| # | Device / setting | Checks | Result | Date / version |
|---|---|---|---|---|
| 1 | iPhone, Safari | Scan QR, wait for approval, video + sound, hold-to-talk, sounds, night light, cry chime, Tonight tab, Settings, ntfy alert while locked | NOT VERIFIED | |
| 2 | iPhone, Home Screen app | Must pair again (separate storage). Same as 1, plus: reopen from Home Screen reconnects without a new invite | NOT VERIFIED | |
| 3 | iPad, Safari (nursery) | Camera + mic permission, pickers hidden, invite QR, Accept/Reject, night screen, Turn off nursery, Delete all data | NOT VERIFIED | |
| 4 | iPad, Home Screen app (nursery) | Same as 3; Auto-Lock Never; screen stays on (Wake Lock) for 1 hour | NOT VERIFIED | |
| 5 | Android, Chrome (phone) | Same as 1 | NOT VERIFIED | |
| 6 | Windows, Chrome and Edge (nursery with webcam) | Camera/mic pickers, USB webcam unplug → phone shows Camera unavailable / Sound unavailable | NOT VERIFIED | |
| 7 | Several caregivers at once | Owner + Parent + Viewer + Babysitter: viewer has no controls or history; owner can remove; babysitter shows its end time | NOT VERIFIED | |
| 8 | Wi-Fi ↔ cellular | Walk out of Wi-Fi while watching: Reconnecting, lost chime, recovers on cellular without a new invite | NOT VERIFIED | |
| 9 | Locked screen | iPhone locked: web audio pauses (expected); ntfy alert arrives; on unlock the stream recovers | NOT VERIFIED | |
| 10 | Browser suspension | Switch the nursery iPad to another app: phone warns "Lullo isn't on screen" or loses connection and chimes | NOT VERIFIED | |
| 11 | Permission changes | Revoke camera or mic permission on the nursery during monitoring: phone shows Sound/Camera unavailable and chimes | NOT VERIFIED | |
| 12 | Real-world reconnection | Restart the nursery page; restart the router; phone recovers within about a minute without a new invite | NOT VERIFIED | |
| 13 | Upgrade from 2026.12.04-1 | Old paired phone shows the "pair again" message; old `?room=` link no longer pairs; settings (name, alert sound) kept | NOT VERIFIED | |
| 14 | Volume | Nursery at 100% in Lullo is not uncomfortably loud at 1 m with the device volume you use | NOT VERIFIED | |
| 15 | Protocol 2 upgrade (2026.12.06) | A phone and nursery paired on 2026.12.04-3 both update and reconnect without a new invite; video appears within a few seconds of connecting (media is held back until verified) | NOT VERIFIED | |
| 16 | Signalling outage | With Wi-Fi between the devices working, block 0.peerjs.com on the router for a minute: the phone keeps watching | NOT VERIFIED | |

Keep the safe-placement advice in mind during testing: the nursery device and cables at least 1 m (3 ft) from the crib, out of reach.

## Lullo's own services (Phase 9, once deployed)

Only when the site runs with Lullo's own services (`docs/INFRASTRUCTURE_DEPLOYMENT.md`). Production hosting changes only with the owner's approval.

- [ ] `bash tests/run.sh infra` passes (services unit tests and every browser group).
- [ ] `cd services && npm audit --audit-level=high` clean; the Docker image builds and runs as uid 1000.
- [ ] Staging first: deploy with `deploy-site.yml` target `staging`, then `python3 tools/check-deploy.py --site <staging site> --api <staging api>` passes, and device test 15 on staging.
- [ ] Services deployed before the site that needs them; the site's `lullo-config.json` names only services that answer.
- [ ] Production deploy waits for the owner's approval in the `production` environment; `tools/check-deploy.py` passes on production afterwards.
- [ ] Rollback ready: the previous Pages deployment (one tap in Cloudflare) and the previous image tag.
- [ ] Never load-test or attack third-party services (PeerJS cloud, ntfy.sh, Cloudflare, push services). `services/tools/load.js` runs only against a local copy it starts itself.

## Rollback

GitHub Pages serves whatever is on `main`. A rollback follows the same rule as a release: a pull request with the required checks green, never a direct push. To roll back:

```bash
git fetch origin && git checkout -b revert-<version> origin/main
```

```bash
git revert --no-edit <bad-commit>
```

```bash
git push origin revert-<version>
```

Then open a pull request into `main`, wait for the required checks and merge it. Devices that are idle reload within 10 minutes; devices that are monitoring update when the session ends. A rollback to before `2026.12.04-2` restores the old bearer-code pairing, which the threat model rates Critical. Prefer fixing forward. Rolling back from protocol 2 (2026.12.06) to 2026.12.04-3 makes devices on different versions refuse each other until both have updated, the same as an upgrade. More in `docs/DEPLOYMENT_GUIDE.md`.
