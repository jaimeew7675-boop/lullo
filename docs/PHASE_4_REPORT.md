# Phase 4 report: security release, verification and production readiness

Work branch: `phase-4-rc` (release candidate), started from `main` at `5118ac7` on 6 December 2026.

## 4A. Repository reconciliation (start of Phase 4)

Checked on 6 December 2026 with `git fetch --all`, the GitHub REST API and the live site.

| Item | State | Action |
|---|---|---|
| `main` (production) | `5118ac7`, version `2026.12.04-3`. Released on 6 Dec at the owner's request ("Go live"). Live site served `2026.12.04-3` and the live test passed 7/7 against it. | Base of `phase-4-rc` |
| `claude/hopeful-fermat-mfir96` (security branch) | Same commit as `main` (`5118ac7`), nothing unmerged | None |
| `setup-check` | One commit adding `CHECK.md` (a version note for `2026.12.02-6`), 8 commits behind `main` | Nothing to carry over; can be deleted by the owner |
| Dependabot PRs 1–3 (actions/checkout 7.0.1, setup-node 7.2.0, setup-python 7.1.0) | Open. Pinned by commit SHA. Their CI runs reached the end-to-end tests and failed only on the talk-back bug below | **Taken into `phase-4-rc`** (cherry-picked, authorship kept) |
| Dependabot PR 4 (qrcode-generator 2.0.4) | Open. Changes only the lockfile; `vendor/qrcode.js` stays 1.4.4, so the byte-for-byte check fails (by design) | **Not taken.** Version 2 is a rewrite (new `dist/` layout) with nothing Lullo needs. Dependabot now ignores major versions of the two vendored libraries; the owner can close PR 4 |
| GitHub Actions (`tests` workflow) | **Failed on every run since it was added** (4 Dec), including `main` after the release: one test, "talk-back stops when the talking phone disconnects" | Root-caused and fixed (see 4B/4C, F24) |
| GitHub Pages settings | The API path is refused from this environment | Owner check in Settings → Pages |
| Documentation | `docs/SECURITY_TEST_RESULTS.md` said 165/165; true for the full Chromium build used locally, not for the headless build CI uses | Corrected in this phase; tests now run in both builds |

**Lesson recorded:** the `2026.12.04-3` release was checked with local tests and the live test, but CI's red status was not checked before release. The release checklist now requires a green CI run.
