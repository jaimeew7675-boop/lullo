# Phase 5 report: interface and parent experience overhaul

Version `2026.12.06-5`, branch `phase-5-ui`, built on the Phase 4 release candidate (`phase-4-rc`, `2026.12.06-4`, commit `4bd34d8`). Not released: production (`main`) is unchanged.

Lullo is not a medical device and does not monitor breathing. Phase 5 changed how Lullo looks and is organised; it did not change what it detects, how devices pair, or who may do what.

**Evidence in this report comes from automated browser tests on Linux (Chromium, Chrome headless shell, Microsoft Edge, Firefox and WebKit) with fake cameras and microphones, and emulated phone and tablet screens. No physical iPhone, iPad or Android device has run this version.** Everything that depends on a real device is listed under "Remaining real-device testing".

## Executive summary

@@SUMMARY@@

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

@@TESTS@@

## Security regression

@@SECURITY@@

## Known limitations

- **No physical-device verification.** Safari on iPhone and iPad, Chrome on Android, screen lock, autoplay, the wake lock and real cameras were not tested on hardware in Phase 5.
- **Nightstand needs the screen on.** Browsers stop web pages when a phone locks; the Nightstand says so. Locked-phone alerts (ntfy) remain the way to be alerted on a locked phone.
- **Full screen on iPhone.** Safari on iPhone lets only a video element go full screen, not a whole page, so the Nightstand fills the browser window instead (expected, not checked on a device). Add to Home Screen gives the most room.
- **Mixed versions.** Log earlier and Edit need a nursery on `2026.12.06-5` or later; a phone hides them when the nursery reports an older version. Everything else works between this version and `2026.12.06-4`. Phase 4's protocol rules still apply to older devices.
- **Timeline** shows lanes and lists; tapping a lane to zoom is not built.
- **Automated accessibility checks** cover WCAG 2.1 A/AA rules in axe-core plus custom checks; real screen readers were not used.
- **Performance figures** come from a shared Linux container under load and are comparable only with each other.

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

@@READINESS@@

## Recommended Phase 6 scope

Not started. Suggested first items, from the roadmap and what Phase 5 showed:

1. Run the owner device checklist for Phases 4 and 5; fix what it finds.
2. Care tracking depth from the roadmap: feeds with amounts and sides, diaper types, notes, day summaries and export, using the Care section's lanes and dialogs.
3. Move history to IndexedDB so a longer history fits (localStorage limits).
4. Timeline zoom and tap-for-details.
5. Keep "not a medical device" and no inferred sleep or health claims.
