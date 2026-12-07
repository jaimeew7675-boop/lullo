# Phase 5 report: interface and parent experience overhaul

Version `2026.12.06-8`, branch `phase-5-ui`, built on the Phase 4 release candidate (`phase-4-rc`, `2026.12.06-4`, commit `4bd34d8`). **Released to production on 7 December 2026** with the owner's approval, straight after Phase 4 (PR [jaimeew7675-boop/lullo#6](https://github.com/jaimeew7675-boop/lullo/pull/6)). The owner's real-device checklist is still outstanding.

Lullo is not a medical device and does not monitor breathing. Phase 5 changed how Lullo looks and is organised; it did not change what it detects, how devices pair, or who may do what.

**Evidence in this report comes from automated browser tests on Linux (Chromium, Chrome headless shell, Microsoft Edge, Firefox and WebKit) with fake cameras and microphones, and emulated phone and tablet screens. No physical iPhone, iPad or Android device has run this version.** Everything that depends on a real device is listed under "Remaining real-device testing".

## Executive summary

Phase 5 rebuilt Lullo's interface around a documented design system while keeping every Phase 4 protection in place.

- **Caregiver app:** five sections (Home, Monitor, Soothe, Care, Settings) with a bottom bar on phones and a sidebar on computers. The live picture, the state and Talk stay on screen in every section. A Nightstand bedside view whose warnings can't be dimmed away. A care timeline with Log earlier, Edit and Delete. Caregiver management with roles explained. Per-device preferences and Light, Dark and Night themes.
- **Nursery:** a four-step set-up guide (pairing and media start at step 1, so Skip never skips security), a dashboard with health and per-phone connection details, and warnings on the night screen.
- **Landing page, branding and help:** clear entry points, FAQ, safety and privacy notes, share image, a help centre and a redacted diagnostic summary.
- **Tests:** 331 automated checks (255 before Phase 5), all passing in Microsoft Edge and in CI. Locally, every check that failed under load passed when rerun, and nothing was loosened. The phone does far less layout work (style recalculations about 1,800 → 90 a minute).
- **Fixed along the way:** a Phase 4 bug where the picture shrank when video went stale (F29); a toolbar that scrolled sideways on small phones with a two-camera nursery; 18 px links; Light and Night pages fading in from dark.
- **Not verified:** nothing has run on a real iPhone, iPad or Android device. The owner released Phase 4 and Phase 5 on 7 December 2026 with real-device testing still outstanding. Lullo is not a medical device and does not monitor breathing.

## Starting point

- Branch `phase-4-rc` at `4bd34d8` (`2026.12.06-4`), draft PR [jaimeew7675-boop/lullo#5](https://github.com/jaimeew7675-boop/lullo/pull/5), waiting for the owner's device tests.
- Phase 4 regression on `4bd34d8` before starting: Chromium 255/255, Chrome headless shell 255/255, Microsoft Edge 254/255 ("an expired invitation is rejected" timed out under load; passed in CI and in other runs), cross-browser 152 passed, 1 failed and the WebKit-nursery/Firefox-phone pair hung under local load (all 8 pairs pass in CI), real ntfy delivery and live PeerJS cloud test passed.
- Baseline interface: one long page per device; the phone had three tabs (Soothe, Tonight, Settings) under the video; dark theme only; browser `confirm()` dialogs; no set-up guidance on the nursery beyond tips; no bedside view. Baseline screenshots: [PHASE_5_SCREENSHOTS.md](PHASE_5_SCREENSHOTS.md#before).

## Design decisions

1. **Keep the identity, make it a system.** The plum night ground, peach glow, lavender calm and coral alarm colours are kept, but every colour is now a role token, so Light, Dark and Night are three sets of the same roles ([DESIGN_SYSTEM.md](DESIGN_SYSTEM.md)). All text pairs measure at least 4.5:1 in all three themes.
2. **Monitoring is always on screen.** The live picture, state word and Talk never leave the screen on a phone: Home and Monitor show the full picture; Soothe, Care and Settings keep a compact live bar. Navigating never touches the connection (tested: same stream, still connected, frames still arriving).
3. **Warnings beat calm.** Crying, lost connections and device problems are shown in words, above any dimming, and can't be hidden by preferences, auto-hide or the Nightstand. The state says Quiet only when the connection, the nursery's microphone and its screen are healthy.
4. **Honest data.** The sound meter draws only levels the nursery sent and says "No sound data" otherwise; sleep is only what someone logged; outages are only what this phone observed; the landing page mock-up is labelled "Illustration".
5. **Guided, not gated.** The nursery guide explains each step but pairing and media start at step 1, so Skip never skips security.
6. **No new dependencies or services.** Icons are an inline SVG sprite; fonts were already self-hosted; no framework, build step or outside request was added. The CSP is unchanged apart from the two hashes.
7. **Confirm the irreversible.** Removing phones, clearing or deleting data and deleting care entries ask first, in an accessible `<dialog>`.

## What was built

| Area | Built | Where |
|---|---|---|
| A. Design system | tokens (colour roles, type, space, radius, motion), components, icon sprite, three themes, documentation | `index.html` stylesheet; `docs/DESIGN_SYSTEM.md` |
| B. Landing page | hero, two clear entry points, features, three steps, works with, privacy and security, FAQ, help, safety note, footer | `#home` |
| C. Onboarding | nursery: 4-step guide with progress, Back, Skip; caregiver: invite link or typed codes, three-step waiting screen with name, welcome card with role explained | `#nursery[data-step]`, `#pwait`, `#welC` |
| D. Caregiver dashboard | Home, Monitor, Soothe, Care, Settings; bottom nav on phones, sidebar on computers | `#pmain.app` |
| E. Live monitoring | state orb and words via `pState()`, toolbar (Talk, Listen, Brighten, Photo, Saver, Camera, Full), full screen keeps warnings, optional auto-hide of the toolbar, real meter with fuss line and no-data state | `#watch` |
| F. Nightstand | 5 layouts, brightness, auto-dim, warnings above the dimming that brighten the screen, wake lock, quick actions | `#nstand` |
| G. Soothing | categories, favourites, now playing with time left, timer, volume, auto-soothe, night light, safety note | `#tab-soothe` |
| H. Care timeline | 12-hour lanes (sound, movement, logged sleep, care, connection), stats, filters, grouped history, Log earlier, Edit, Delete with confirmation | `#tab-care` |
| I. Caregiver management | roles explained, phone list with status badges, invites with QR on the phone, Accept/Reject, Remove with confirmation; enforced on the nursery as before | `#g-fam`, nursery dashboard |
| J. Preferences | theme, text size, density, clock, start section, reduced motion, Home card order and visibility, favourites, Nightstand layout and brightness, toolbar auto-hide; validated; Reset | `lullo-prefs` |
| K. Themes | Light, Dark, Night, System | `data-theme` |
| L. Nursery screen | dashboard with health, per-phone connection details, sound and night light, invites, phones, tips, stop or reset; night screen warnings | `#nursery`, `#nmon` |
| M. Responsive | 320 to 2560 px; phone, tablet portrait and landscape, desktop | media queries at 380, 640, 900, 1024, 1600 px |
| N. Interaction polish | 44 px targets, pressed states, toasts, transitions that respect reduced motion, focus kept visible | |
| O. Settings and help | grouped settings with an index, help centre, troubleshooting, redacted diagnostic summary | `#tab-set` |
| P. Branding | Open Graph and description metadata, 1200×630 share image, fuller manifest | `<head>`, `og-image.png`, `manifest.webmanifest` |

Not built: a timeline you can tap to zoom; drag-and-drop card arrangement (Move up/down buttons instead, which also work with a keyboard and screen reader).

## Navigation

```
Landing ─┬─ Set up nursery → 1 Allow → 2 Check → 3 Place → 4 Invite → Nursery dashboard ⇄ Night screen
         ├─ Connect as caregiver → invite link / codes → Waiting for approval → Caregiver app
         └─ Resume (this device was set up before)

Caregiver app: Home · Monitor (→ Nightstand) · Soothe · Care · Settings
```

## Customization

Per device, in Settings › Appearance and Home › Customize: theme (System, Light, Dark, Night), text size (Default, Large, Larger), spacing (Comfortable, Compact), time (Automatic, 12-hour, 24-hour), start section, reduced motion, Home cards (order, show or hide), favourite sounds, Nightstand layout, brightness, auto-dim and warning brightening, toolbar auto-hide in full screen. Stored in `lullo-prefs`, cleaned on every load (hostile or damaged values fall back to defaults and the cleaned copy is saved). Reset restores the defaults but keeps favourites.

## Performance

Measured with `tests/perf.py` (headless Chromium, fake camera and microphone, local PeerJS server, 60 s per scenario), twice on `4bd34d8` (before) and twice on Phase 5 (after), in the same container. Figures are the mean of the two runs; raw files: `docs/evidence/perf-phase5-before{1,2}-4bd34d8.json`, `docs/evidence/perf-phase5-after{1,2}.json`. All 8 runs were valid (every phone connected for the whole minute). CPU is a percentage of one core. Two endurance runs (5 browser pages streaming video) were running on the same machine during all four measurements, so CPU is several times higher than in the Phase 4 figures in [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md); before and after shared those conditions, so compare them with each other only, never with a phone.

| Scenario | Nursery CPU % | Phone CPU % | Phone style recalcs / min | Phone layouts / min | Phone heap MB | Phone DOM nodes | Video kbit/s |
|---|---|---|---|---|---|---|---|
| 1 phone | 11.3 → 9.6 | 6.4 → 4.7 | 1854 → 90 | 94 → 46 | 2.44 → 3.62 | 1919 → 4597 | 574 → 716 |
| 1 phone, night screen | 10.1 → 8.5 | 5.3 → 4.5 | 1770 → 90 | 94 → 46 | 2.46 → 3.42 | 1919 → 4678 | 697 → 596 |
| 3 phones, night screen | 38.7 → 38.3 | 19.0 → 13.6 | 1654 → 89 | 90 → 44 | 2.60 → 3.40 | 1911 → 4766 | 301 → 448 |
| 1 phone, night screen, Data saver | 5.0 → 5.2 | 3.2 → 2.8 | 1852 → 90 | 93 → 45 | 3.05 → 3.52 | 1738 → 4816 | 274 → 270 |

- **Less work on the phone.** Style recalculations fell from about 1,800 to 90 a minute and layouts halved; phone CPU fell 12 to 28% depending on the scenario. The Phase 4 performance report listed the recalculations as a candidate for Phase 5. The page was restructured as a whole, so no single change was isolated as the cause; the measurement, not an explanation, is the evidence.
- **More page.** The phone holds about 2.5 times as many DOM nodes (five sections, the Nightstand, dialogs and the icon sprite are all in the one page) and about 1 MB more JavaScript heap. Still small for a phone; no growth over time in the endurance runs.
- **Video bitrate** is set by the browser's congestion control and varies between runs; it is not affected by the interface.
- **Page size:** `index.html` grew from 138.8 KB to 236.6 KB (46.8 KB → 74.3 KB gzip, +27.5 KB). Nothing else is loaded that wasn't before; fonts and libraries are unchanged.
- **First paint** (phone viewport, local static server, 10 loads each after 2 warm-ups): median 278 ms before, 298 ms after (ranges 228–380 and 180–388 ms). The difference is inside the spread between loads.
- **Endurance:** see "Automated test results".

## Accessibility

Target WCAG 2.2 AA; full detail in [ACCESSIBILITY.md](ACCESSIBILITY.md).

- **Automated:** axe-core (WCAG 2.1 A/AA rule set) reports no violations on the landing page, join form, nursery guide steps, nursery dashboard, night screen and every caregiver section, in Light, Dark and Night (`a11y` and `ui` groups, Chromium and Edge), and on the landing page, nursery and phone in Firefox and WebKit (`compat`).
- **Contrast** was computed for every text and background pair in each theme: the lowest is 4.68:1 (Night, text on the lavender button) and 5.10:1 (Light, success text on a panel); Dark body text is 16.3:1.
- **Custom checks (all passing):** accessible names on every visible control; Tab reaches every control with a visible focus ring; focus is never hidden under the live view, header or navigation (WCAG 2.2, 2.4.11); 44 px targets at 8 viewports; no sideways scrolling from 320 to 2560 px in every section; text spacing (1.4.12); state changes announced through `role=status`; no animation with reduced motion; no label cut off in chip rows.
- **Found and fixed during Phase 5:** focus landing under the sticky live view on phones; chip labels squeezed into each other; a pressed button too bright in Night; a contrast failure caught only while the theme transition was running (tests now wait for it to finish).
- **Not verified:** VoiceOver, TalkBack and desktop screen readers; iOS Dynamic Type; colour-vision simulation; real parents at night. Rating: **PARTIAL**.

## Automated test results

Full results: [PHASE_5_TEST_RESULTS.md](PHASE_5_TEST_RESULTS.md). Final regression on `ca55f52` (`2026.12.06-8`); later commits change only tests and documents.

| Run | Result |
|---|---|
| Playwright Chromium, full suite | 330/331. The preview check failed on a race in the test; the test was fixed (`4fb65a0`) and `preview` then passed 8/8 |
| Chromium headless shell (CI's browser), full suite | First run stopped after two attack checks failed under load. Full rerun: 330/331 ("a wrong invite code is denied": no refusal arrived in time). `attacks` alone then passed 57/57 |
| Playwright Chromium, `attacks` alone | 57/57 |
| Microsoft Edge, full suite | 331/331 |
| Cross-browser pairs (Chromium, Firefox, WebKit) | 156/157. 7 of 8 pairs passed; the WebKit nursery + Firefox phone pair failed one Data saver check and then hung, as in Phase 4 on this machine |
| Real ntfy.sh delivery and real PeerJS cloud | 14/14 |
| Vendored libraries and SRI, secret scan with history, `npm audit` | pass, none found, 0 vulnerabilities |
| CI (GitHub Actions) on `4fb65a0` | all three jobs passed, including all 8 engine pairs and the Edge groups |

New in Phase 5: the `ui` group (59 checks: set-up guide, sections keep the connection, preferences and hostile values, Customize, favourites, Log earlier, Edit, Delete, diagnostic redaction, Nightstand warnings, layouts from 320 to 2560 px, axe in every theme), plus additions to `attacks`, `mobile`, `a11y` and `data`.

**Endurance (real wall-clock time, not accelerated):**
- Phase 4 base (`37307a5`): 240.1 minutes with 2 phones and 480.1 minutes (8 hours) with 3 phones, both PASS ([PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md)).
- Phase 5 (`2026.12.06-8`, the same `index.html` as released): **180.1 minutes** (3 hours) with 2 phones, **PASS**, all 11 checks. Live at all 180 samples, no phone ever marked lost, the reloading phone rejoined every 10 minutes; nursery heap 3.22 → 3.13 MB after warm-up, DOM nodes 3,818 → 3,752, at most 4 peer connections, 1 AudioContext, 6–7 interval timers, no script or console errors. Details in [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md) (run 5); raw results `docs/evidence/endurance-180m-phase5-ca55f52.json`.

## Security regression

Phase 5 did not change pairing, keys, invites, the handshake, permissions, media hold-back or the libraries. The CSP changed only in its two hashes. The whole security suite still passes: `security` 13, `attacks` 57, `fake` 9, `data` 20 and `health` 13 checks, in Chromium, the headless shell, Edge and CI. The three attack checks that failed under heavy local load passed when rerun, unchanged.

The new surfaces are reviewed in [THREAT_MODEL.md](THREAT_MODEL.md#phase-5-interface-overhaul-20261206-8):
- **`edlog` and `log.at`** (Log earlier, Edit): schema, `NEED` log, time limits (60 s ahead, 7 days back). Tests cover future, old and malformed times, extra keys, unknown ids, a viewer refused and a parent allowed.
- **Preferences** are device-local and cleaned on every load; hostile values are tested.
- **The diagnostic summary** is built only from versions, browser, link and media measurements and on/off settings, so it holds no code, key, id, name, alert topic or care entry. The test copies it and checks that the room code, device id, names and IP addresses are absent.
- **New markup** uses escaped or constant values, with no `style` attributes.
- **No new outside requests** from the app (tested during real pairing).
- **F29** (a Phase 4 reliability bug): the picture shrank when video went stale. Fixed here; it was on production from `2026.12.04-3` until this release.

## Known limitations

- **No physical-device verification.** Safari on iPhone and iPad, Chrome on Android, screen lock, autoplay, the wake lock and real cameras were not tested on hardware in Phase 5.
- **Nightstand needs the screen on.** Browsers stop web pages when a phone locks; the Nightstand says so. Locked-phone alerts (ntfy) remain the way to be alerted on a locked phone.
- **Full screen on iPhone.** Safari on iPhone lets only a video element go full screen, not a whole page, so the Nightstand fills the browser window instead (expected, not checked on a device). Add to Home Screen gives the most room.
- **Mixed versions.** Log earlier and Edit need a nursery on `2026.12.06-5` or later; a phone hides them when the nursery reports an older version. Everything else works between this version and `2026.12.06-4`. Phase 4's protocol rules still apply to older devices.
- **Timeline** shows lanes and lists; tapping a lane to zoom is not built.
- **Automated accessibility checks** cover WCAG 2.1 A/AA rules in axe-core plus custom checks; real screen readers were not used.
- **Performance figures** come from a shared Linux container under load and are comparable only with each other.
- **Theme on first paint.** The saved theme is applied as the page loads; on a slow device the first frame may show the dark colours briefly before Light. Colours no longer fade from dark.
- **Small phones with a two-camera nursery** get the seven toolbar buttons in two rows (4 + 3) through CSS `:has()`; an older browser without it still wraps the toolbar with no sideways scrolling, just less evenly.
- **WebKit nursery with a Firefox phone** (Playwright engines, on this machine only): one Data saver check fails and the run hangs, as in Phase 4; all 8 engine pairs pass in CI. Playwright's WebKit is not Safari.
- **Data saver frame-rate check** read one frame over its limit once under heavy load (run 1); it passed in every other run.
- **F29 on the live site:** the shrinking picture is fixed only on this branch.

## Remaining real-device testing

Add to the checklist in [MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md) (section "Phase 5 interface"):

1. iPad Safari: set-up guide, camera permission prompt on step 1, dashboard in portrait and landscape, night screen.
2. iPhone Safari and Home Screen app: every section, compact live bar while scrolling, Talk from Soothe and Care, Nightstand for 30 minutes with the screen on (dimming, warnings, battery), crying and lost-connection warnings on the Nightstand.
3. Android Chrome: the same as iPhone; full screen.
4. Light, Dark and Night themes in a dark room; Night theme brightness at the lowest setting.
5. Larger text with iOS Dynamic Type and browser zoom.
6. VoiceOver (iPhone, iPad) and TalkBack (Android): state announcements, navigation, dialogs.

## Migration

- **Storage:** no migration. New keys only (`lullo-prefs`, `lullo-outs`, `lullo-wel`, `lullo-nset`); existing pairings, keys, history and settings are read as before.
- **Protocol:** unchanged except the optional `log.at` and new `edlog` (see [UI_ARCHITECTURE.md](UI_ARCHITECTURE.md#protocol-changes-in-phase-5)). No re-pairing.
- **Order:** release Phase 4 first (it is the base of this branch), then Phase 5. When Phase 5 goes live, devices update themselves through the existing auto-update; a monitoring session finishes first.

## Rollback

Phase 5 is one set of commits on top of Phase 4. To roll back after a release: revert the Phase 5 merge commit on `main` (or redeploy the previous `main` commit), with a **higher `VER`** so devices update to the reverted copy. Preferences stored in `lullo-prefs` are ignored by older versions; nothing else needs cleaning. A phone that used Log earlier or Edit keeps those entries (they are ordinary log entries). See [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md).

## Readiness

Ratings are for this branch as tested above, not for production.

| Area | Rating | Why |
|---|---|---|
| Visual design | PASS | Design system documented; three themes; screenshots at every size reviewed. The owner's own review on their devices is still to come |
| Mobile experience | PARTIAL | Passes at 8 emulated viewports (targets, no sideways scrolling, Talk and video on screen) and in WebKit and Firefox; not yet used on a real iPhone, iPad or Android phone |
| Desktop experience | PASS | Chromium, Edge, Firefox and WebKit on Linux at 1024 to 2560 px; sidebar, keyboard and focus tested. Safari on a Mac and Windows not tried |
| Accessibility | PARTIAL | axe clean in every theme and engine, plus custom checks; no real screen reader or Dynamic Type yet |
| Monitoring reliability | PARTIAL | Health, outage, stall, Data saver and endurance runs pass; real devices, locked phones and real nurseries not tested |
| Security | PASS | Full suite unchanged and passing; new surfaces reviewed and tested; no new services |
| Performance | PASS | Phone CPU and layout work down; page +27.5 KB gzip; first paint unchanged within noise |
| Production readiness | NOT VERIFIED | Needs Phase 4 released first, then the owner's device checklist (test 11) and approval |

**Release recommendation:** don't release Phase 5 yet. First release Phase 4 ([jaimeew7675-boop/lullo#5](https://github.com/jaimeew7675-boop/lullo/pull/5)) after its device tests. Then run `MANUAL_DEVICE_TESTING.md` test 11 on this branch with a local preview copy (no public deployment without approval), fix what it finds, and merge with the owner's approval. A higher `VER` lets every device update itself.

**Owner decision (7 December 2026):** the owner approved releasing Phase 4 and Phase 5 before the device checklist. Phase 4 was merged (`33c5e65`), served and verified on the live site (live test 7/7, release check green), then Phase 5 was released the same way. Production readiness stays NOT VERIFIED until test 11 and the earlier device tests are run on the live version.

## Recommended Phase 6 scope

Not started. Suggested first items, from the roadmap and what Phase 5 showed:

1. Run the owner device checklist for Phases 4 and 5; fix what it finds.
2. Care tracking depth from the roadmap: feeds with amounts and sides, diaper types, notes, day summaries and export, using the Care section's lanes and dialogs.
3. Move history to IndexedDB so a longer history fits (localStorage limits).
4. Timeline zoom and tap-for-details.
5. Keep "not a medical device" and no inferred sleep or health claims.
