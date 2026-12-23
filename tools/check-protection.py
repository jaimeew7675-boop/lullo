#!/usr/bin/env python3
"""Check that GitHub protects Lullo's production branch (main) and the repository's security settings.

    python3 tools/check-protection.py               # read-only: GitHub API reads through `gh` + local workflow files
    python3 tools/check-protection.py --probe-push  # also try one harmless direct push to main (must be refused)

Prints one line per requirement: PASS, FAIL or UNKNOWN (with the reason, for example when an API path
can't be read with the current token or proxy). Exit code 1 if anything FAILs. Python 3 stdlib only;
needs the GitHub CLI (`gh`), signed in with an account that can read the repository's settings.

Branch rules are read from both repository rulesets (GET /repos/{r}/rules/branches/main, the rules in
force) and classic branch protection (GET /repos/{r}/branches/main/protection); either may satisfy a rule.

The default run makes no changes. --probe-push makes a commit with exactly the same files as origin/main
(same tree, origin/main as its parent) and pushes it to main without --force. If protection works, GitHub
refuses it (PASS). If GitHub accepts it, that is a FAIL: main is not protected. Even then no file changes,
so the live site stays the same. Force-push and deletion are never probed (that could damage
production); they are checked through the API only. Setup guide: docs/BRANCH_PROTECTION.md.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_REPO = "jaimeew7675-boop/lullo"
BRANCH = "main"
ACTIONS_APP_ID = 15368  # GitHub Actions, as the source of required status checks
REQUIRED_CHECKS = [
    "End-to-end, security, accessibility and mobile tests",
    "Supply chain, secrets and CSP",
    "Cross-browser (Firefox, WebKit, Edge)",
    "Private infrastructure (signalling, relay, alerts, outages, migration)",
]

results = []  # (status, requirement, detail)


def report(status, requirement, detail=""):
    results.append((status, requirement, detail))
    print(f"{status:<7} {requirement}" + (f": {detail}" if detail else ""), flush=True)


class Api:
    """Small wrapper around `gh api` for GET requests. Returns (http_status, parsed_json_or_None, message)."""

    def __init__(self):
        self.gh = shutil.which("gh")

    def get(self, path):
        if not self.gh:
            return None, None, "the gh CLI is not installed"
        try:
            p = subprocess.run([self.gh, "api", "-H", "Accept: application/vnd.github+json", path],
                               capture_output=True, text=True, timeout=60)
        except (OSError, subprocess.TimeoutExpired) as e:
            return None, None, f"gh failed: {e}"
        body = None
        if p.stdout.strip():
            try:
                body = json.loads(p.stdout)
            except ValueError:
                body = None
        if p.returncode == 0:
            return 200, body, ""
        m = re.search(r"\(HTTP (\d{3})\)", p.stderr)
        code = int(m.group(1)) if m else None
        msg = body.get("message") if isinstance(body, dict) else None
        if not msg:
            err = p.stderr.strip().splitlines()
            msg = err[-1] if err else "no output"
        return code, body, msg


def unreadable(what, code, msg):
    return f"{what} not readable here ({'HTTP ' + str(code) if code else 'no response'}: {msg})"


# ---------------------------------------------------------------- branch rules

def check_branch_rules(api, repo):
    base = f"repos/{repo}"
    code_r, eff, msg_r = api.get(f"{base}/rules/branches/{BRANCH}")
    rules_ok = code_r == 200 and isinstance(eff, list)
    code_c, cls, msg_c = api.get(f"{base}/branches/{BRANCH}/protection")
    classic = cls if code_c == 200 and isinstance(cls, dict) else None
    classic_none = code_c == 404  # "Branch not protected"
    classic_ok = classic is not None or classic_none

    if not rules_ok and not classic_ok:
        why = f"rulesets: {unreadable('rules', code_r, msg_r)}; classic: {unreadable('protection', code_c, msg_c)}"
        for req in ("main is protected (ruleset or classic protection, active)", "requires a pull request",
                    "requires the four CI checks, strict (up to date)", "blocks force pushes", "blocks deletion",
                    "requires conversation resolution", "applies to admins (no bypass)"):
            report("UNKNOWN", req, why)
        return

    eff = eff if rules_ok else []
    by_type = {}
    for r in eff:
        by_type.setdefault(r.get("type"), []).append(r)
    partial = "" if (rules_ok and classic_ok) else (
        f" (only {'rulesets' if rules_ok else 'classic protection'} readable)")

    # Rulesets in force on main, with their details (enforcement, bypass actors).
    rs_ids = sorted({r.get("ruleset_id") for r in eff if r.get("ruleset_id")})
    rulesets = {}
    for rid in rs_ids:
        c, body, m = api.get(f"{base}/rulesets/{rid}")
        rulesets[rid] = body if c == 200 and isinstance(body, dict) else None

    # 1. exists and active
    active = [rid for rid, b in rulesets.items() if b and b.get("enforcement") == "active"]
    if eff or classic:
        bits = []
        if eff:
            bits.append(f"{len(rs_ids)} ruleset(s) in force on main"
                        + (f", active: {', '.join(str(a) for a in active)}" if active else ""))
        if classic:
            bits.append("classic branch protection on")
        report("PASS", "main is protected (ruleset or classic protection, active)", "; ".join(bits) + partial)
    else:
        report("FAIL", "main is protected (ruleset or classic protection, active)",
               "no ruleset applies to main and classic protection is off" + partial)

    # 2. pull request
    pr = by_type.get("pull_request")
    cpr = "required_pull_request_reviews" in (classic or {})
    if pr or cpr:
        report("PASS", "requires a pull request", "ruleset" if pr else "classic protection")
    else:
        report("FAIL", "requires a pull request", "direct pushes to main are allowed" + partial)

    # 3. required checks, strict
    found, strict, notes = set(), False, []
    for r in by_type.get("required_status_checks", []):
        p = r.get("parameters") or {}
        strict = strict or bool(p.get("strict_required_status_checks_policy"))
        for c in p.get("required_status_checks") or []:
            found.add(c.get("context"))
            if c.get("integration_id") not in (None, ACTIONS_APP_ID):
                notes.append(f"'{c.get('context')}' expects app {c.get('integration_id')}, not GitHub Actions")
    rsc = (classic or {}).get("required_status_checks")
    if rsc:
        strict = strict or bool(rsc.get("strict"))
        found.update(rsc.get("contexts") or [])
        for c in rsc.get("checks") or []:
            found.add(c.get("context"))
            if c.get("app_id") not in (None, ACTIONS_APP_ID):
                notes.append(f"'{c.get('context')}' expects app {c.get('app_id')}, not GitHub Actions")
    missing = [c for c in REQUIRED_CHECKS if c not in found]
    if not missing and strict:
        report("PASS", "requires the four CI checks, strict (up to date)",
               "; ".join(notes) if notes else "all four required, branch must be up to date")
    else:
        why = []
        if missing:
            why.append("missing: " + ", ".join(f"'{c}'" for c in missing))
        if not strict:
            why.append("not strict (branch need not be up to date)")
        report("FAIL", "requires the four CI checks, strict (up to date)", "; ".join(why + notes) + partial)

    # 4. force pushes
    if by_type.get("non_fast_forward") or (classic and not (classic.get("allow_force_pushes") or {}).get("enabled")):
        report("PASS", "blocks force pushes", "ruleset" if by_type.get("non_fast_forward") else "classic protection")
    else:
        report("FAIL", "blocks force pushes", "force pushes to main are allowed" + partial)

    # 5. deletion
    if by_type.get("deletion") or (classic and not (classic.get("allow_deletions") or {}).get("enabled")):
        report("PASS", "blocks deletion", "ruleset" if by_type.get("deletion") else "classic protection")
    else:
        report("FAIL", "blocks deletion", "main can be deleted" + partial)

    # 6. conversation resolution
    conv = any((r.get("parameters") or {}).get("required_review_thread_resolution") for r in pr or [])
    if conv or ((classic or {}).get("required_conversation_resolution") or {}).get("enabled"):
        report("PASS", "requires conversation resolution", "ruleset" if conv else "classic protection")
    else:
        report("FAIL", "requires conversation resolution", "unresolved review comments don't block a merge" + partial)

    # 7. admins included
    req = "applies to admins (no bypass)"
    if not eff and not classic:
        report("FAIL", req, "nothing protects main, for anyone" + partial)
        return
    problems, unknown = [], []
    for rid, b in rulesets.items():
        if b is None or "bypass_actors" not in b:
            unknown.append(f"ruleset {rid} details not readable")
            continue
        if b.get("bypass_actors"):
            kinds = ", ".join(sorted({str(a.get("actor_type")) for a in b["bypass_actors"]}))
            problems.append(f"ruleset {rid} '{b.get('name')}' has bypass actors ({kinds})")
        if b.get("current_user_can_bypass") not in (None, "never"):
            problems.append(f"ruleset {rid}: you can bypass it ({b.get('current_user_can_bypass')})")
    if classic and not (classic.get("enforce_admins") or {}).get("enabled") and not eff:
        problems.append("classic protection does not include administrators (enforce_admins off)")
    if problems:
        report("FAIL", req, "; ".join(problems))
    elif unknown:
        report("UNKNOWN", req, "; ".join(unknown))
    else:
        how = "no bypass actors on the ruleset(s)" if eff else "enforce_admins on"
        report("PASS", req, how)


# ---------------------------------------------------------------- repository security settings

def check_repo_settings(api, repo):
    base = f"repos/{repo}"
    code, info, msg = api.get(base)
    sa = (info or {}).get("security_and_analysis") if code == 200 else None
    if code != 200:
        report("UNKNOWN", "owner is still an admin", unreadable("repository", code, msg))
    elif (info.get("permissions") or {}).get("admin"):
        report("PASS", "owner is still an admin", "your account has admin on the repository")
    else:
        report("FAIL", "owner is still an admin", "the signed-in account is not an admin (are you signed in as the owner?)")

    # Dependabot alerts: vulnerability-alerts answers 204 (on) or 404 (off); else read the alerts list.
    req = "Dependabot alerts"
    c, _, m = api.get(f"{base}/vulnerability-alerts")
    if c == 200:
        report("PASS", req, "enabled")
    elif c == 404:
        report("FAIL", req, "disabled")
    else:
        c2, _, m2 = api.get(f"{base}/dependabot/alerts?per_page=1")
        if c2 == 200:
            report("PASS", req, "enabled (the alerts list is readable)")
        elif c2 == 403 and "disabled" in (m2 or "").lower():
            report("FAIL", req, f"disabled ({m2})")
        else:
            report("UNKNOWN", req, unreadable("vulnerability-alerts", c, m) + "; " + unreadable("dependabot/alerts", c2, m2))

    def sa_status(key):
        return ((sa or {}).get(key) or {}).get("status")

    req = "Dependabot security updates"
    st = sa_status("dependabot_security_updates")
    if st == "enabled":
        report("PASS", req, "enabled")
    elif st == "disabled":
        report("FAIL", req, "disabled")
    else:
        c, body, m = api.get(f"{base}/automated-security-fixes")
        if c == 200 and isinstance(body, dict):
            report("PASS" if body.get("enabled") else "FAIL", req, "enabled" if body.get("enabled") else "disabled")
        else:
            report("UNKNOWN", req, unreadable("automated-security-fixes", c, m))

    req = "private vulnerability reporting"
    c, body, m = api.get(f"{base}/private-vulnerability-reporting")
    if c == 200 and isinstance(body, dict) and "enabled" in body:
        report("PASS" if body["enabled"] else "FAIL", req, "enabled" if body["enabled"] else "disabled")
    else:
        report("UNKNOWN", req, unreadable("private-vulnerability-reporting", c, m))

    for key, req in (("secret_scanning", "secret scanning"), ("secret_scanning_push_protection", "push protection")):
        st = sa_status(key)
        if st == "enabled":
            report("PASS", req, "enabled")
        elif st == "disabled":
            report("FAIL", req, "disabled")
        else:
            report("UNKNOWN", req, "security_and_analysis not readable here (needs admin)")


def check_actions_and_pages(api, repo):
    """Settings the owner changes by hand. Often not readable through restricted tokens or proxies."""
    base = f"repos/{repo}"
    req = "Actions: default workflow token is read-only, can't approve pull requests"
    c, body, m = api.get(f"{base}/actions/permissions/workflow")
    if c == 200 and isinstance(body, dict):
        bad = []
        if body.get("default_workflow_permissions") != "read":
            bad.append(f"default permissions are '{body.get('default_workflow_permissions')}'")
        if body.get("can_approve_pull_request_reviews"):
            bad.append("Actions may create and approve pull requests")
        report("FAIL" if bad else "PASS", req, "; ".join(bad) if bad else "read, and can't approve")
    else:
        report("UNKNOWN", req, unreadable("actions/permissions/workflow", c, m))

    req = "Actions: only GitHub-owned (or selected) actions allowed"
    c, body, m = api.get(f"{base}/actions/permissions")
    if c == 200 and isinstance(body, dict):
        allowed = body.get("allowed_actions")
        if not body.get("enabled", True):
            report("PASS", req, "Actions is turned off (note: the CI checks then can't run)")
        elif allowed in ("local_only", "selected"):
            extra = ""
            if allowed == "selected":
                c2, sel, _ = api.get(f"{base}/actions/permissions/selected-actions")
                if c2 == 200 and isinstance(sel, dict):
                    extra = (f": github_owned_allowed={sel.get('github_owned_allowed')}, "
                             f"verified_allowed={sel.get('verified_allowed')}, patterns={sel.get('patterns_allowed')}")
            report("PASS", req, f"allowed_actions={allowed}{extra}")
        else:
            report("FAIL", req, f"allowed_actions={allowed} (any action from any repository can run)")
    else:
        report("UNKNOWN", req, unreadable("actions/permissions", c, m))

    req = "Pages: deploys from branch main, folder /"
    c, body, m = api.get(f"{base}/pages")
    if c == 200 and isinstance(body, dict):
        src = body.get("source") or {}
        ok = body.get("build_type") in (None, "legacy") and src.get("branch") == BRANCH and src.get("path") == "/"
        report("PASS" if ok else "FAIL", req,
               f"build_type={body.get('build_type')}, branch={src.get('branch')}, path={src.get('path')}")
    else:
        report("UNKNOWN", req, unreadable("pages", c, m))

    req = "Pages: github-pages environment deploys only from main"
    c, body, m = api.get(f"{base}/environments/github-pages")
    if c == 200 and isinstance(body, dict):
        pol = body.get("deployment_branch_policy")
        if not pol:
            report("FAIL", req, "no deployment branch rule (any branch may deploy)")
        elif pol.get("protected_branches"):
            report("PASS", req, "protected branches only")
        else:
            c2, br, m2 = api.get(f"{base}/environments/github-pages/deployment-branch-policies")
            names = [p.get("name") for p in (br or {}).get("branch_policies", [])] if c2 == 200 else None
            if names is None:
                report("UNKNOWN", req, unreadable("deployment-branch-policies", c2, m2))
            elif names == [BRANCH]:
                report("PASS", req, "only main")
            else:
                report("FAIL", req, f"allowed: {names}")
    else:
        report("UNKNOWN", req, unreadable("environments/github-pages", c, m))


# ---------------------------------------------------------------- local files

SHA_RE = re.compile(r"^[^@\s]+@[0-9a-f]{40}$")


def check_workflows():
    files = sorted((ROOT / ".github" / "workflows").glob("*.y*ml"))
    if not files:
        report("FAIL", "workflows: read-only permissions", "no workflow files found")
        return
    perm_bad, pin_bad = [], []
    for f in files:
        lines = f.read_text().splitlines()
        top = None
        for i, line in enumerate(lines):
            raw = line.split("#", 1)[0].rstrip()
            if not raw.strip():
                continue
            m = re.match(r"^(\s*)permissions:\s*(.*)$", raw)
            if m:
                indent, inline = len(m.group(1)), m.group(2).strip()
                if indent == 0:
                    top = True
                scopes = {}
                if inline in ("read-all", "{}"):
                    pass
                elif inline == "write-all":
                    scopes["(all)"] = "write"
                elif inline.startswith("{"):
                    for part in inline.strip("{}").split(","):
                        if ":" in part:
                            k, v = part.split(":", 1)
                            scopes[k.strip()] = v.strip()
                elif inline:
                    scopes["(value)"] = inline
                else:
                    for nxt in lines[i + 1:]:
                        n = nxt.split("#", 1)[0].rstrip()
                        if not n.strip():
                            continue
                        if len(n) - len(n.lstrip()) <= indent:
                            break
                        if ":" in n:
                            k, v = n.split(":", 1)
                            scopes[k.strip()] = v.strip()
                for k, v in scopes.items():
                    if v not in ("read", "none"):
                        perm_bad.append(f"{f.name}:{i + 1} {k}: {v}")
            u = re.match(r"^\s*(?:-\s*)?uses:\s*['\"]?([^'\"\s]+)", raw)
            if u:
                ref = u.group(1)
                if ref.startswith("./") or (ref.startswith("docker://") and "@sha256:" in ref):
                    continue
                if not SHA_RE.match(ref):
                    pin_bad.append(f"{f.name}:{i + 1} {ref}")
        if not top:
            perm_bad.append(f"{f.name}: no top-level permissions: block")
    names = ", ".join(f.name for f in files)
    report("FAIL" if perm_bad else "PASS", "workflows: top-level permissions, read-only scopes",
           "; ".join(perm_bad) if perm_bad else names)
    report("FAIL" if pin_bad else "PASS", "workflows: every uses: pinned to a 40-character SHA",
           "; ".join(pin_bad) if pin_bad else names)


def check_ruleset_file():
    """The importable ruleset in docs/ must name the CI jobs that really exist."""
    req = "docs/github/main-ruleset.json matches the CI job names"
    path, wf = ROOT / "docs" / "github" / "main-ruleset.json", ROOT / ".github" / "workflows" / "test.yml"
    try:
        rs = json.loads(path.read_text())
        jobs = set(re.findall(r"^ {4}name:\s*(.+?)\s*$", wf.read_text(), re.M))
    except (OSError, ValueError) as e:
        report("FAIL", req, str(e))
        return
    ctx = [c.get("context") for r in rs.get("rules", []) if r.get("type") == "required_status_checks"
           for c in (r.get("parameters") or {}).get("required_status_checks", [])]
    bad = [c for c in REQUIRED_CHECKS if c not in ctx or c not in jobs]
    report("FAIL" if bad else "PASS", req, ("not matching: " + ", ".join(bad)) if bad else "four checks, all jobs in test.yml")


# ---------------------------------------------------------------- live push probe (opt-in)

def git(*args, env=None):
    return subprocess.run(["git", "-C", str(ROOT), *args], capture_output=True, text=True, env=env, timeout=120)


def probe_push(remote):
    req = "live probe: a direct push to main is refused"
    f = git("fetch", "--quiet", remote, BRANCH)
    if f.returncode != 0:
        report("UNKNOWN", req, f"git fetch failed: {f.stderr.strip()}")
        return
    parent = git("rev-parse", "FETCH_HEAD").stdout.strip()
    tree = git("rev-parse", f"{parent}^{{tree}}").stdout.strip()
    if not re.fullmatch(r"[0-9a-f]{40}", parent or "") or not re.fullmatch(r"[0-9a-f]{40}", tree or ""):
        report("UNKNOWN", req, "could not read the remote main commit")
        return
    env = dict(os.environ)
    for k, cfg, fallback in (("GIT_AUTHOR_NAME", "user.name", "check-protection probe"),
                             ("GIT_AUTHOR_EMAIL", "user.email", "probe@localhost.invalid")):
        if not env.get(k):
            env[k] = git("config", cfg).stdout.strip() or fallback
    env.setdefault("GIT_COMMITTER_NAME", env["GIT_AUTHOR_NAME"])
    env.setdefault("GIT_COMMITTER_EMAIL", env["GIT_AUTHOR_EMAIL"])
    c = git("commit-tree", tree, "-p", parent, "-m",
            "Protection probe (tools/check-protection.py): no file changes; this push should have been refused",
            env=env)
    sha = c.stdout.strip()
    if c.returncode != 0 or not re.fullmatch(r"[0-9a-f]{40}", sha):
        report("UNKNOWN", req, f"git commit-tree failed: {c.stderr.strip()}")
        return
    # Same tree as main, main as parent, no --force: at worst an empty commit lands on main.
    p = git("push", "--porcelain", remote, f"{sha}:refs/heads/{BRANCH}")
    out = (p.stdout + "\n" + p.stderr).strip()
    low = out.lower()
    rejected = any(ln.startswith("!") for ln in p.stdout.splitlines())
    if p.returncode == 0 and not rejected:
        report("FAIL", req, f"!!! GitHub ACCEPTED a direct push to main ({sha[:12]}). main is NOT protected. "
               "The commit changes no files, so the site is the same, but apply docs/BRANCH_PROTECTION.md now.")
        print("\n" + "!" * 72 + "\n!!! DIRECT PUSH TO MAIN WAS ACCEPTED: BRANCH PROTECTION IS NOT WORKING\n"
              + "!" * 72, flush=True)
    elif any(s in low for s in ("protected branch", "gh013", "gh006", "rule violation", "pull request",
                                "required status check", "cannot update this protected ref")):
        report("PASS", req, "GitHub refused it: " + next(
            (ln.strip() for ln in out.splitlines() if "remote:" in ln and ln.strip() != "remote:"), "protected"))
    elif "non-fast-forward" in low or "fetch first" in low:
        report("UNKNOWN", req, "main moved during the probe; run it again")
    else:
        report("UNKNOWN", req, f"push failed for another reason (no push access?): {out.splitlines()[-1] if out else ''}")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--repo", default=DEFAULT_REPO, help=f"owner/name (default {DEFAULT_REPO})")
    ap.add_argument("--probe-push", action="store_true",
                    help="also push a no-change commit to main without --force; it must be refused")
    ap.add_argument("--remote", default="origin", help="git remote for --probe-push (default origin)")
    a = ap.parse_args()

    api = Api()
    print(f"Checking {a.repo}, branch {BRANCH}" + ("" if api.gh else " (gh CLI not found: API checks are UNKNOWN)"))
    check_branch_rules(api, a.repo)
    check_repo_settings(api, a.repo)
    check_actions_and_pages(api, a.repo)
    check_workflows()
    check_ruleset_file()
    if a.probe_push:
        probe_push(a.remote)

    n = {s: sum(1 for r in results if r[0] == s) for s in ("PASS", "FAIL", "UNKNOWN")}
    print(f"\n{n['PASS']} PASS, {n['FAIL']} FAIL, {n['UNKNOWN']} UNKNOWN. Setup guide: docs/BRANCH_PROTECTION.md")
    return 1 if n["FAIL"] else 0


if __name__ == "__main__":
    sys.exit(main())
