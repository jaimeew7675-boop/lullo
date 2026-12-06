# Lullo design system

Lullo should feel like a calm bedside lamp: soft, warm and quiet, but never vague about safety. This document is the reference for every screen in `index.html`. The tokens live at the top of the stylesheet (`/* ===== Lullo design tokens */`).

## Principles

1. **Calm by default, loud when it matters.** Everyday screens use soft surfaces and warm light. Crying, lost connections and device problems use coral, words and sound, and they are never hidden by dimming, auto-hide or a preference.
2. **Words, not colour alone.** Every state has a label ("Quiet", "Crying", "Not connected"). Colour reinforces the word; it never replaces it.
3. **Honest data.** Lullo shows only what it measured. No simulated waveforms, no inferred sleep, no breathing claims. Illustrations on the landing page are labelled "Illustration".
4. **One hand, half asleep.** Controls are at least 44 px, primary actions sit within thumb reach, and the night views are dark.
5. **No hidden cost.** No accounts, analytics, ads or outside font or icon services: fonts and icons ship with the page.

## Colour roles

Colours are used only through roles, so the three themes redefine roles and nothing else. Fills (`--glow`, `--rose`, `--deep`, `--ok`) carry `--on-*` text. The `*-t` colours are for text and icons on surfaces.

| Role | Dark (default) | Light | Night | Use |
|---|---|---|---|---|
| `--bg` | `#15111b` | `#f6efe6` | `#000` | page ground |
| `--p1` / `--p2` | `#1e1826` / `#2a2233` | `#fffaf4` / `#efe5ee` | `#0d0a10` / `#17121c` | cards / insets, chips |
| `--line` | `#3c3248` | `#ddd0de` | `#2a2231` | borders, dividers |
| `--ink` / `--mute` | `#f6efe6` / `#c3b6c6` | `#241a2c` / `#5d4e66` | `#cdbfc8` / `#998c9f` | text / secondary text |
| `--glow` / `--glow-t` | `#ffb385` | fill `#ffb385`, text `#94400f` | `#c9875f` / `#d9956f` | primary actions, fussing |
| `--rose` / `--rose-t` | `#ff7d8c` / `#ff8f9c` | fill `#ff7d8c`, text `#a8243b` | `#d46b79` / `#e98390` | crying, alarms, destructive |
| `--deep` / `--deep-t` | `#7f8aec` / `#a9b0f5` | fill `#7f8aec`, text `#3f4ab8` | `#6670c4` / `#959ce0` | calm, quiet, logged sleep |
| `--ok-t` | `#7fe0a8` | `#1a6e42` | `#74bf96` | working, connected |

**Contrast** (WCAG 2.2 AA needs 4.5:1 for text), computed from the tokens by `contrast.py` (relative luminance):

| Text on | Dark | Light | Night |
|---|---|---|---|
| ink on bg / p1 / p2 | 16.3 / 15.2 / 13.4 | 14.6 / 16.1 / 13.6 | 11.9 / 11.1 / 10.4 |
| mute on bg / p2 | 9.6 / 7.9 | 6.7 / 6.2 | 6.6 / 5.8 |
| glow-t on p2 | 8.8 | 5.7 | 7.4 |
| rose-t on p2 | 7.0 | 5.7 | 7.1 |
| deep-t on p2 | 7.4 | 5.9 | 7.1 |
| ok-t on p2 | 9.6 | 5.1 | 8.5 |
| on-glow / on-rose / on-deep on its fill | 9.9 / 7.4 / 6.0 | same fills | 6.4 / 5.8 / 4.7 |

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
| Button | `.btn`, `.btn.main` (glow), `.btn.danger` (rose outline), `.btn.ghost`, `.btn.big` | 44 px minimum, icon + label |
| Card | `.card`, header `.chd` (icon + `h3`), small header `h4` | |
| Chip / filter | `.chip` with `aria-pressed` | log buttons, history filters, sound categories |
| Segmented control | `.seg` > `button[aria-pressed]` | theme, text size, density, Nightstand layout |
| Switch | `button.sw[role=switch][aria-checked]` | always paired with a visible label |
| Badge | `.badge` + `ok` / `warn` / `bad` / `calm` | short words only |
| Status orb | `#orb.orb[data-st]` | quiet (lavender), fuss (peach), cry (coral, pulses), unk, off, warn |
| Banner | `#lostB`, `#healthB`, `#nsWarn`, `#nwarn` | `role=alert` or `aria-live`, never auto-hidden |
| Dialog | native modal `<dialog>`: `#ask` (confirm), `#logD`, `#custD` | Escape closes; the browser keeps focus inside while open |
| Toast | `#toast` | `role=status`, short confirmations only |
| Empty state | `.empty` | says what will appear and how |
| Sound meter | `canvas` + `meter()` | real levels only; a dashed fuss line; "No sound data" when nothing arrives |

## States and words

| State | Word | Colour | Sound |
|---|---|---|---|
| Quiet | Quiet | lavender | none |
| Fussing | Fussing | peach | none |
| Crying | Crying | coral | chime (on duty rules apply) |
| Connection lost | Not connected · Reconnecting | coral banner | chime every 15 s |
| Nursery page hidden | Monitoring interrupted | amber "warn" | none |
| Microphone not live | Sound unavailable | amber "warn" | none |
| No heartbeat yet | Checking | grey | none |

"Quiet" is shown only when the nursery's microphone is live, its page is on screen and the connection is healthy; otherwise the more specific warning wins (`pState()`).

## Layout

- Phones (< 1024 px): top bar, live picture, toolbar, status strip, then the current section; bottom navigation (Home, Monitor, Soothe, Care, Settings). On Soothe, Care and Settings a compact live bar (small picture, status, Talk) stays at the top.
- Tablets and computers (≥ 1024 px): sidebar navigation, the live picture in its own column, the section beside it. Content width is capped so lines stay readable up to 2560 px.
- The nursery uses one column on phones and portrait tablets and two from 900 px.

## Writing

Plain, short and kind. Say what happened and what to do ("Not connected to the nursery. Reconnecting…"). Use "caregiver" for anyone with a paired phone. Never say "safe", "protects" or "monitors breathing". Every monitoring screen carries: *Lullo is not a medical device and does not monitor breathing.*
