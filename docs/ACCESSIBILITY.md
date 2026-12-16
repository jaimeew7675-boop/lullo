# Accessibility

**Target:** WCAG 2.2 level AA on the landing page, the nursery and the caregiver app, in every theme. Lullo is used half-asleep, one-handed, in the dark and sometimes with a screen reader, so accessibility is part of monitoring reliability, not decoration.

This page says what is built, what is tested automatically and what still needs a person. Automated tools find only part of the problems; **no screen-reader user or physical device has tested Phase 5 yet** (see "Not verified" below).

## What is built

| Need | How Lullo meets it | WCAG |
|---|---|---|
| States never by colour alone | every state has a word (Quiet, Fussing, Crying, Not connected, Sound unavailable…); the orb and colours only reinforce it | 1.4.1 |
| Contrast | all text pairs at least 4.5:1 in Dark, Light and Night (table in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md)); focus ring 3 px in the glow colour | 1.4.3, 1.4.11 |
| Screen readers hear changes | `#srSt` (`role=status`) announces "Nursery: Crying" / "Nursery: Quiet" without moving focus; warning banners are `role=alert`; toasts are `role=status` | 4.1.3 |
| Names for everything | icon buttons have labels ("Edit Feed at 9:40 PM", "Favourite: Rain"); icons are `aria-hidden`; switches are `role=switch` with `aria-checked`; segmented controls and filters use `aria-pressed`; the current section has `aria-current=page` | 4.1.2, 2.5.3 |
| Keyboard | every control is a native button, link, input or select; dialogs are native modal `<dialog>` (Escape closes); the Nightstand closes with Escape; Customise uses Move up / Move down buttons, not dragging | 2.1.1, 2.5.7 |
| Focus visible and not hidden | `:focus-visible` ring; a focus handler scrolls a control out from under the sticky live view, header or bottom navigation | 2.4.7, 2.4.11 |
| Touch targets | 44 × 44 px minimum for every control, 48 px on phones and tablets (`--touch`), with space between neighbouring icon buttons (above the 24 px of 2.5.8) | 2.5.8 |
| Text size | Default, Large (112.5%), Larger (125%) in Settings, on top of browser zoom; layouts reflow | 1.4.4 |
| Reflow | usable at 320 CSS px with no sideways scrolling | 1.4.10 |
| Text spacing | wider line, letter, word and paragraph spacing hide nothing | 1.4.12 |
| Motion | follows the system's reduced-motion setting, or the "Reduce motion" switch in Settings; no information is carried by motion | 2.3.3 |
| Orientation | portrait and landscape on phones and tablets | 1.3.4 |
| No memory or puzzle tests | pairing uses a QR code or codes that can be pasted; no passwords | 3.3.8 |
| Consistent help | Help and FAQ in the same place (landing page; Settings › Help) | 3.2.6 |
| Errors in words | "Choose a time in the last 12 hours", "That invite didn’t work. It may have expired or been used already. Make a new one on the nursery." | 3.3.1 |
| Dark room | Night theme and Nightstand reduce light; warnings brighten the screen unless turned off, and always show as text | — |
| Language | `lang="en"` | 3.1.1 |

## Tested automatically

From `tests/e2e.py` (Chromium) and `tests/compat.py` (Firefox and WebKit). Results for each run are in [PHASE_5_TEST_RESULTS.md](PHASE_5_TEST_RESULTS.md).

- **axe-core** (WCAG 2.1 A/AA rules, run through CDP): landing page, join form, nursery set-up steps and dashboard, night screen, every caregiver section, in the Light, Dark and Night themes (`a11y`, `ui`), and in each engine (`compat`).
- **Names:** every visible control has an accessible name; every visible control is reachable with Tab; focus is visible (`a11y`).
- **Focus not obscured:** Tab through Settings and Care on a 390 px phone, checking that no focused control sits under the live view, header or navigation (`ui`).
- **Announcements:** crying and the return to quiet are announced through `role=status`; warnings use `role=alert` or `aria-live` (`a11y`).
- **Text spacing** (1.4.12) and **reflow at 320 px** (1.4.10) on phone and nursery (`a11y`); **no sideways scrolling** from 320 to 2560 px in every section (`ui`, `mobile`).
- **Touch targets** ≥ 44 px at 8 phone and tablet viewports (`mobile`).
- **Reduced motion:** no animations run when the system asks for reduced motion (`a11y`).

## Not verified

- **Real screen readers**: VoiceOver on iPhone and iPad, TalkBack on Android, NVDA or JAWS on Windows. Automated checks can't judge whether the reading order and announcements make sense to a listener. Steps are in [MANUAL_DEVICE_TESTING.md](MANUAL_DEVICE_TESTING.md).
- **iOS Dynamic Type and browser zoom on real devices**: the text-size preference is tested in browsers, not on an iPhone with large system text.
- **Switch Control and voice control.**
- **Colour-vision simulations**: every state has a word. The Phase 8 palette was checked numerically (CIELAB distance after protanopia, deuteranopia and tritanopia simulation, see [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md)), not by colour-blind people.
- **Cognitive load at 3 a.m.**: needs real parents.

## When you change the interface

1. Use the tokens and components in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md); don't add new colours without checking 4.5:1 in all three themes.
2. Give every new control a visible label or `aria-label`; use native elements.
3. Keep 44 px targets; no `style="…"` (the CSP blocks it): add a class.
4. Never hide or dim a warning; say it in words.
5. Run `python3 tests/e2e.py a11y ui mobile` and `bash tests/run.sh compat`.
