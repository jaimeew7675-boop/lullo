# Phase 8: Midnight blue and mobile-first styling

Version `2026.12.13-2`. The owner asked for an interface that suits phones first ("it's most likely going to be used on mobile rather than desktops") and a different colour. They chose **Midnight blue**: deep navy ground, white text, sky-blue buttons, mint for calm and quiet, red for alarms. This phase changes only CSS, a few colour values in markup and script strings, and the app manifest. No behaviour, controls, ids or classes changed.

Lullo is not a medical device and does not monitor breathing.

## Colour

- Every colour role (`--bg`, `--p1`, `--p2`, `--line`, `--ink`, `--mute`, `--glow`, `--rose`, `--deep`, `--ok` and their `-t` / `--on-*` partners) has new values in Dark, Light and Night. Values and contrast ratios: [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md#colour-roles).
- **Sky-blue buttons carry dark navy text** in Dark and Night (9.5:1 and 6.5:1). In Light the buttons are a deeper blue `#0b67b3` with white text (5.8:1).
- **New amber role `--warn`** for fussing, health warnings (Sound unavailable, Camera unavailable…) and "waiting" dots. Fussing used to share the peach action colour; in sky blue it would look like a button or like calm. So the states now read mint (Quiet), amber (Fussing), red (Crying).
- **Crying and lost connection stay red**, distinct from the blue buttons, the mint calm colour and the amber warnings, also in colour-blindness simulations (numbers in the design system). Words and icons stay on every state.
- The nursery's **monitoring screen stays black**, and the Nightstand stays black and dim, in every theme. Their colours are fixed tokens (`--nt-*`) so a theme can't brighten them. Overlays on the live picture, the waiting screen, the landing illustration and the QR code use fixed `--fx-*` tokens.
- Raw colours that bypassed the tokens were replaced: video overlays, waiting screen, night screen and Nightstand, landing illustration, inline SVG drawings (logo, illustration, placement diagram), `meta theme-color` (also as switched by the script per theme), the sound meter's fallback colours and its fuss colour (now read from `--warn`), and `theme_color` / `background_color` in `manifest.webmanifest`.
- Not changed: the night-light colours (peach, candle, rose, lilac, sea are colours of light for the room) and the printable report's print colours. (The PNG icons and `og-image.png` followed in `2026.12.16-1`.)

## Mobile-first

Which device: **phones** unless noted. Tested in Chromium emulation, not on a real iPhone or iPad.

- **Bigger touch targets on phones and tablets.** Buttons, chips, segmented controls, links, expanders and icon buttons use `--touch`: 48 px below 1024 px wide (phones and the nursery iPad), 44 px on computers. Text fields are 48 px tall. Neighbouring icon buttons on care entries are 6 px apart instead of 2 px.
- **Bottom sheets.** On phones (≤ 640 px) every dialog (confirmations, Customize, care entry, "Log a diaper" and other pickers) opens from the bottom edge, full width, with a grab bar, scrolls inside, stops above the notch, and keeps its buttons pinned at the bottom (within thumb reach) with room for the home bar. The buttons share the width, so they are easy to hit.
- **Solid bottom navigation** (no see-through blur), slightly larger labels, still padded for the home bar. The quick-log bar on Care is solid too, so log buttons never sit over moving content.
- **Phones held sideways** (landscape, up to 520 px tall) on Home and Monitor: the live picture sits on the left at the largest size that fits, with the toolbar (3 per row) and the status strip beside it, so Talk and the state are on screen with the picture. On an iPhone 15 sideways the picture grows from about 330 to 420 px wide. The Care quick-log bar is shorter there (icon and label side by side).
- **Safe areas:** page content is padded for a notch on either side in landscape (it was only padded for the left side).
- Kept as they were: the sticky live view at the top of Home and Monitor, the compact live bar with Talk on Soothe, Care and Settings, 16 px inputs (no iOS zoom), no sideways scrolling at 320 px, reduced motion (the sheet's slide-in is turned off with the other animations).
- Desktop (sidebar from 1024 px) and the nursery's layouts are unchanged apart from colour.

## Screenshots

`docs/screenshots/p8-style/`, Chromium with the fake camera (green test picture), Dark theme, device scale 2:

| Before | After | Screen |
|---|---|---|
| `before_landing.png` | `after_landing.png` | landing page, phone 390 × 844 |
| `before_home.png` | `after_home.png` | caregiver Home with live view, phone |
| `before_care.png` | `after_care.png` | Care › Today with the quick-log bar, phone |
| `before_care-entry.png` | `after_care-entry.png` | "Log a diaper": centred dialog before, bottom sheet after, phone |
| `before_settings.png` | `after_settings.png` | Settings with compact live bar, phone |
| `before_ipad-nursery.png` | `after_ipad-nursery.png` | nursery dashboard, iPad portrait 820 × 1180 |

## Tests

`python3 tests/e2e.py ui a11y mobile pairing` pass (axe-core contrast in Light, Dark and Night; 44 px targets and no sideways scrolling at 8 viewports; layouts 320–2560 px). One assertion in the `security` group compared the page background with the old plum and cream values; it now checks the new navy and light values (same check, new token values).

## Open points

- Real iPhone and iPad checks: bottom sheets with the iOS keyboard open, the home-bar padding, and landscape on a notched iPhone.
- Done in `2026.12.16-1`: the Home Screen icons (`icon-*.png`) and the link preview (`og-image.png`) are navy with the sky-blue moon of the in-app logo, drawn by `tools/make-icons.py`. A phone that already added Lullo to its Home Screen may keep the old icon until it is removed and added again.
