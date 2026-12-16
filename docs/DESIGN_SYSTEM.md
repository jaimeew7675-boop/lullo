# Lullo design system

Lullo should feel like a calm night sky: soft, cool and quiet, but never vague about safety. This document is the reference for every screen in `index.html`. The tokens live at the top of the stylesheet (`/* ===== Lullo design tokens */`).

## Principles

1. **Calm by default, loud when it matters.** Everyday screens use soft navy surfaces. Crying and lost connections use red, device problems amber, always with words and sound, and they are never hidden by dimming, auto-hide or a preference.
2. **Words, not colour alone.** Every state has a label ("Quiet", "Crying", "Not connected"). Colour reinforces the word; it never replaces it.
3. **Honest data.** Lullo shows only what it measured. No simulated waveforms, no inferred sleep, no breathing claims. Illustrations on the landing page are labelled "Illustration".
4. **One hand, half asleep.** Controls are at least 44 px (48 px on phones and tablets), primary actions sit within thumb reach, and the night views are dark.
5. **No hidden cost.** No accounts, analytics, ads or outside font or icon services: fonts and icons ship with the page.

## Colour roles

Palette: **Midnight blue** (Phase 8, chosen by the owner): deep navy ground, cool white text, sky-blue actions, mint for calm and quiet, amber for fussing and warnings, red for crying and alarms. Colours are used only through roles, so the three themes redefine roles and nothing else. Fills (`--glow`, `--rose`, `--deep`, `--warn`, `--ok`) carry `--on-*` text. The `*-t` colours are for text and icons on surfaces.

| Role | Dark (default) | Light | Night | Use |
|---|---|---|---|---|
| `--bg` | `#0f1724` | `#eef2f8` | `#03060c` | page ground |
| `--p1` / `--p2` | `#18233a` / `#22304d` | `#ffffff` / `#e3eaf4` | `#0a1019` / `#111a29` | cards / insets, chips |
| `--line` | `#3a4d72` | `#c6d2e3` | `#1f2c42` | borders, dividers |
| `--ink` / `--mute` | `#eef3fb` / `#a9b8d1` | `#0f1d36` / `#45556f` | `#c4cedd` / `#8b98ad` | text / secondary text |
| `--glow` / `--on-glow` / `--glow-t` | `#7cc4ff` / `#08182b` / `#7cc4ff` | `#0b67b3` / `#ffffff` / `#0a5ea3` | `#5a9ad0` / `#020c18` / `#71ade0` | primary actions (sky blue), links, focus ring |
| `--warn` / `--on-warn` / `--warn-t` | `#ffc266` / `#2a1a00` / `#ffc670` | `#c97f00` / `#2a1a00` / `#8a4f00` | `#c99a4e` / `#140c00` / `#d8ab62` | fussing, health warnings, waiting (amber) |
| `--rose` / `--on-rose` / `--rose-t` | `#ff5d6c` / `#1f0509` / `#ff7f8b` | `#d42638` / `#ffffff` / `#b3172a` | `#e0475a` / `#1a0407` / `#f07480` | crying, alarms, destructive (red) |
| `--deep` / `--on-deep` / `--deep-t` | `#5fd3b0` / `#0f1724` / `#6fdcbc` | `#1c9a79` / `#0f1724` / `#0a6b53` | `#4db394` / `#000` / `#5cc3a3` | calm, quiet, logged sleep (mint) |
| `--ok` / `--ok-t` | `#5fd3b0` / `#7fe3c4` | `#1a8a5c` / `#126b45` | `#4db394` / `#68c79a` | working, connected |

**Fixed colours** (the same in every theme): `--fx-*` for overlays on the live picture, the waiting screen, the landing illustration and the QR code (always dark navy or, for the QR code, dark on white); `--nt-*` for the black night screens (the nursery's "Start monitoring" screen and the Nightstand), which stay black and dim whatever the theme. The night light colours (`LIGHTS`, `--lc`) are colours of light for the room, not interface colours, and did not change.

Fussing used to share the peach action colour. With sky-blue buttons it would have looked like a control, so fussing and warnings now have their own amber role (`--warn`), and the sound meter's fuss bars read `--warn`.

**Contrast** (WCAG 2.2 AA needs 4.5:1 for text, 3:1 for large text and graphics), computed from the tokens (relative luminance):

| Text on | Dark | Light | Night |
|---|---|---|---|
| ink on bg / p1 / p2 | 16.1 / 14.1 / 11.8 | 15.0 / 16.8 / 13.9 | 12.8 / 12.0 / 11.0 |
| mute on bg / p1 / p2 | 9.0 / 7.8 / 6.6 | 6.7 / 7.6 / 6.2 | 7.0 / 6.5 / 6.0 |
| glow-t on bg / p2 | 9.6 / 7.0 | 6.0 / 5.5 | 8.5 / 7.3 |
| warn-t on p1 / p2 | 10.1 / 8.5 | 6.6 / 5.4 | 9.0 / 8.2 |
| rose-t on p1 / p2 | 6.5 / 5.4 | 6.8 / 5.6 | 6.8 / 6.2 |
| deep-t on p1 / p2 | 9.4 / 7.9 | 6.5 / 5.4 | 8.9 / 8.1 |
| ok-t on p1 / p2 | 10.2 / 8.6 | 6.5 / 5.4 | 9.3 / 8.5 |
| on-glow / on-warn / on-rose / on-deep on its fill | 9.5 / 10.6 / 6.5 / 9.8 | 5.8 / 5.2 / 5.1 / 5.1 | 6.5 / 7.6 / 4.9 / 8.2 |

Night screens (black in every theme): `--nt-ink` on black 12.8, `--nt-mute` on black 7.2 and on `--nt-p1` 6.5, `--nt-on-rose` on `--nt-rose` (the Nightstand warning) 4.9, `--nt-rose-t` on `--nt-rose-bg` (the nursery's warning) 6.5. Live-picture overlays: `--fx-ink` on `--fx-scrim` over black video above 14, `--fx-mute` on `--fx-bg` 9.4.

**Alarm red stays apart from the other roles**, also for colour-blind viewers: in CIELAB, red differs from sky blue by ΔE 87–102, from mint by 100–110 and from amber by 55–61 with normal vision, and by at least ΔE 20 from each in protanopia, deuteranopia and tritanopia simulations (Machado 2009, full severity) in all three themes. Every state also has a word and an icon, so colour is never the only signal.

axe-core (WCAG 2.1 A/AA rules) runs on every theme in `tests/e2e.py ui`.

## Themes

`<html data-theme>`: `dark` (default), `light`, `night`. The preference `system` follows `prefers-color-scheme` (light or dark). **Night** is a near-black, low-luminance theme for use in a dark room; it never lowers the contrast of warnings. The nursery's "Start monitoring" screen is black in every theme on purpose, so the screen does not light the room. `meta[name=theme-color]` follows the theme.

## Type

- **Young Serif** (headings, big figures, the Nightstand clock), **Nunito Sans** 400–800 (everything else). Both are self-hosted (SIL OFL) in `fonts/`.
- Base 16 px, line height 1.5. Text size preference: Default 100%, Large 112.5%, Larger 125% (`data-text`), applied to `rem`, so layouts reflow instead of clipping.
- Labels for small headers are 0.74–0.8 rem, uppercase, weight 800, letter-spacing .08em. Body never goes below 0.82 rem.

## Space, shape, depth

- Spacing scale `--s1…--s6`: 4, 8, 12, 16, 24, 32 px. Card padding `--pad` 18 px (13 px with Compact density), grid gap `--gap` 12 px (8 px).
- Radius `--r1` 10, `--r2` 14, `--r3` 20, `--rp` pill.
- Shadows only in dark and light themes (`--shadow`); Night has none.

## Motion

`--t-fast` .12 s, `--t` .2 s, `--t-slow` .35 s, ease `cubic-bezier(.2,.7,.2,1)`. The "Reduce motion" preference (or the system setting) sets `data-motion=reduce`, which turns off every transition and animation (including the status orb's slow pulse). Motion never carries meaning on its own.

## Icons

One inline SVG sprite, built at start-up from the `I` map in the script (`<symbol id="i-NAME">`), drawn with 1.8 px strokes on a 24 px grid, `currentColor`. Use `<svg class="ic"><use href="#i-NAME"/></svg>` in markup or `ic('NAME')` in script. Icons are `aria-hidden`; the button's text or `aria-label` names it. No icon font or outside service.

## Components

| Component | Class / id | Notes |
|---|---|---|
| Button | `.btn`, `.btn.main` (glow), `.btn.danger` (rose outline), `.btn.ghost`, `.btn.big` | `--touch` minimum (48 px below 1024 px, 44 px on computers), icon + label |
| Card | `.card`, header `.chd` (icon + `h3`), small header `h4` | |
| Chip / filter | `.chip` with `aria-pressed` | log buttons, history filters, sound categories |
| Segmented control | `.seg` > `button[aria-pressed]` | theme, text size, density, Nightstand layout |
| Switch | `button.sw[role=switch][aria-checked]` | always paired with a visible label |
| Badge | `.badge` + `ok` / `warn` / `bad` / `calm` | short words only |
| Status orb | `#orb.orb[data-st]` | quiet (mint), fuss (amber), cry (red, pulses), unk, off, warn (amber) |
| Banner | `#lostB`, `#healthB`, `#nsWarn`, `#nwarn` | `role=alert` or `aria-live`, never auto-hidden |
| Dialog | native modal `<dialog>`: `#ask` (confirm), `#custD`, `#ced`, `#cpick` | Escape closes; the browser keeps focus inside while open; a bottom sheet on phones (≤ 640 px) with the actions pinned at the bottom |
| Toast | `#toast` | `role=status`, short confirmations only |
| Empty state | `.empty` | says what will appear and how |
| Sound meter | `canvas` + `meter()` | real levels only; a dashed fuss line; "No sound data" when nothing arrives |

## States and words

| State | Word | Colour | Sound |
|---|---|---|---|
| Quiet | Quiet | mint | none |
| Fussing | Fussing | amber | none |
| Crying | Crying | red | chime (on duty rules apply) |
| Connection lost | Not connected · Reconnecting | red banner | chime every 15 s |
| Nursery page hidden | Monitoring interrupted | amber "warn" | none |
| Microphone not live | Sound unavailable | amber "warn" | none |
| No heartbeat yet | Checking | grey | none |

"Quiet" is shown only when the nursery's microphone is live, its page is on screen and the connection is healthy; otherwise the more specific warning wins (`pState()`).

## Layout

- Phones (< 1024 px): top bar, live picture, toolbar, status strip, then the current section; solid bottom navigation (Home, Monitor, Soothe, Care, Settings) padded for the home bar. On Soothe, Care and Settings a compact live bar (small picture, status, Talk) stays at the top. Phones held sideways (landscape, ≤ 520 px tall) show the picture on the left and the toolbar and status beside it on Home and Monitor. See [PHASE_8_STYLE.md](PHASE_8_STYLE.md).
- Tablets and computers (≥ 1024 px): sidebar navigation, the live picture in its own column, the section beside it. Content width is capped so lines stay readable up to 2560 px.
- The nursery uses one column on phones and portrait tablets and two from 900 px.

## Writing

Plain, short and kind. Say what happened and what to do ("Not connected to the nursery. Reconnecting…"). Use "caregiver" for anyone with a paired phone. Never say "safe", "protects" or "monitors breathing". Every monitoring screen carries: *Lullo is not a medical device and does not monitor breathing.*
