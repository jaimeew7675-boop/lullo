# Protecting `main` (production) on GitHub

`main` is the live app. These settings make sure nothing reaches it without a pull request and green tests, and turn on GitHub's security alerts. Only the owner can apply them: Claude's access can read these settings but can't change them.

Status as of 2026-12-16 (from the GitHub API, `tools/check-protection.py`: 6 PASS, 10 FAIL, 4 UNKNOWN; unchanged since 13 December). Changing these settings from a Claude session is refused (HTTP 403), so each needs the owner:

| # | Setting | Status |
|---|---|---|
| 1 | Ruleset protecting `main` | **OWNER ACTION REQUIRED** (no ruleset, no branch protection) |
| 2 | Dependabot alerts | **OWNER ACTION REQUIRED** (off) |
| 3 | Dependabot security updates | **OWNER ACTION REQUIRED** (off) |
| 4 | Private vulnerability reporting | **OWNER ACTION REQUIRED** (off) |
| 5 | Secret scanning and push protection | DONE (both on) |
| 6 | Actions: read-only token, no PR approval, allowed actions | **OWNER ACTION REQUIRED** (please check; can't be read from here) |
| 7 | Pages source and `github-pages` environment | **OWNER ACTION REQUIRED** (please check; can't be read from here) |
| 8 | Workflow files: read-only permissions, actions pinned by SHA | DONE |
| 9 | `.github/dependabot.yml` (weekly npm, Actions, Docker and Compose updates, including `services/`) | DONE |
| 10 | `staging` and `production` environments for `deploy-site.yml` (Phase 9; only when moving hosting) | Not needed yet: see step 8 |

**On a phone:** GitHub's app has no repository settings. Use the browser instead. In Safari tap **aA → Request Desktop Website**; in Chrome tap **⋮ → Desktop site**. Steps 2 to 7 work this way. Step 1 (import a file) is easiest on a computer.

## 1. Ruleset for `main`

**Desktop browser recommended.**

1. Download [`docs/github/main-ruleset.json`](github/main-ruleset.json) (open it on GitHub, then **Download raw file**).
2. Go to **Settings → Rules → Rulesets → New ruleset → Import a ruleset**, pick the file.
3. Check it says **Enforcement: Active**, then **Create**.

Or create it by hand (**New ruleset → New branch ruleset**):

- Name: `Protect main (production)`. Enforcement status: **Active**.
- Bypass list: **leave empty**. You keep admin rights to change settings, but your own changes also go through pull requests.
- Target branches: **Add target → Include default branch**.
- Tick **Restrict deletions**.
- Tick **Block force pushes**.
- Tick **Require a pull request before merging**:
  - Required approvals: **0** (you can't approve your own pull request, and you're the only person).
  - Tick **Dismiss stale pull request approvals when new commits are pushed**.
  - Tick **Require conversation resolution before merging**.
- Tick **Require status checks to pass**:
  - Tick **Require branches to be up to date before merging**.
  - Add these four checks, exactly, with source **GitHub Actions**:
    - `End-to-end, security, accessibility and mobile tests`
    - `Supply chain, secrets and CSP`
    - `Cross-browser (Firefox, WebKit, Edge)`
    - `Private infrastructure (signalling, relay, alerts, outages, migration)` (added in Phase 9; it exists on `main` once Phase 9 is merged. If you set up the ruleset before that, add the first three now and this one after the merge, or GitHub waits for a check that `main`'s pull requests can't produce yet.)
- **Create**.

## 2. Dependabot alerts

**Settings → Advanced Security** (called **Code security** on some accounts) → **Dependabot alerts → Enable**. GitHub then warns you about known problems in the test tools.

## 3. Dependabot security updates

Same page → **Dependabot security updates → Enable**. Dependabot then opens pull requests that fix those problems. Like any change, they need green checks before you merge.

## 4. Private vulnerability reporting

Same page → **Private vulnerability reporting → Enable**. This adds the **Report a vulnerability** button that `SECURITY.md` asks people to use.

## 5. Secret scanning and push protection (already on)

To confirm: same page, **Secret Protection** (or **Secret scanning**) shows **Enabled**, and **Push protection** shows **Enabled**. Nothing to do.

## 6. Actions settings

**Settings → Actions → General.**

- **Actions permissions:** choose **Allow *your account*, and select non-*your account*, actions and reusable workflows**, tick **Allow actions created by GitHub**, leave the rest unticked. Lullo's workflows only use `actions/checkout`, `actions/setup-node` and `actions/setup-python`, all pinned to a commit, so this is enough. If you see **Require actions to be pinned to a full-length commit SHA**, tick it too.
- **Workflow permissions:** choose **Read repository contents and packages permissions**.
- Untick **Allow GitHub Actions to create and approve pull requests**.
- **Save** (each section has its own Save button).

## 7. Pages

- **Settings → Pages → Build and deployment:** Source **Deploy from a branch**, branch **main**, folder **/ (root)**. This is how the site is deployed today; just confirm.
- **Settings → Environments → github-pages → Deployment branches and tags:** **Selected branches and tags**, with one rule: `main`. GitHub usually sets this up itself; confirm it, and add the rule if the list is empty or says "No restriction".

## 8. Deployment environments (Phase 9, only when moving hosting)

Needed only if you approve moving Lullo to Cloudflare Pages (`docs/INFRASTRUCTURE_DEPLOYMENT.md`). Until then the deploy workflow skips itself.

- **Settings → Environments → New environment** `staging`: Deployment branches **Selected branches**, rule `main` and `phase-*`. Add the secret `CLOUDFLARE_API_TOKEN` (a token limited to **Cloudflare Pages: Edit** on one account) and the variables listed in the deployment guide.
- **New environment** `production`: Deployment branches **Selected branches**, rule `main` only. Tick **Required reviewers** and add yourself, so every production deploy waits for your tap. Same secret and variables.
- Nothing here changes the current GitHub Pages site.

## What changes for you

- Every change, even a typo in a doc, reaches `main` only through a pull request whose required checks are green. Nobody can push straight to `main`, force-push it or delete it, including you and Claude.
- **To release:** open the pull request, wait for the required checks to turn green, then tap **Merge pull request** (or **Squash and merge**) and **Confirm**. The site updates a minute or two later.
- **"Update branch":** the checks must have run on the latest `main`. If something else was merged first, the pull request shows **This branch is out-of-date**. Tap **Update branch**, wait for the checks to pass again, then merge.
- If a check fails, the Merge button stays grey. Ask Claude to fix the branch; don't turn the rule off.
- Emergency: you can still edit or disable the ruleset in Settings, because you are an admin. Turn it back on straight after.
- Dependabot pull requests follow the same rules.

## How to check

Ask Claude to run, or run on a computer with the GitHub CLI signed in as you:

```bash
python3 tools/check-protection.py
```

It prints PASS, FAIL or UNKNOWN for each item above and exits with an error if anything FAILs. UNKNOWN means that setting couldn't be read with the current access (Claude's access can't read the Actions, Pages and environment settings); check those by eye.

`python3 tools/check-protection.py --probe-push` also tries one direct push to `main` (without force). It should be refused. The probe commit has exactly the same files as `main`, so even if GitHub accepted it, the site would not change (it would only add an empty commit and say FAIL loudly). The tool never tests force-push or deletion for real; it checks those through the API.
