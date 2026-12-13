# Security policy

Lullo watches a sleeping baby, so security reports are welcome and taken seriously.

## Reporting a vulnerability

Please report privately and don't post details in a public issue.

1. Use GitHub's **Report a vulnerability** button on the repository's **Security** tab (private vulnerability reporting), if it is shown.
2. If it isn't available, open an issue titled "Security contact request" **with no details**, and the owner will reply with a private way to send them.

Please include: what an attacker needs (for example, the room code, an old invite, a paired phone), the steps, and what they can do. Test only against your own devices. Don't test against other people's nurseries, the public PeerJS server or ntfy.sh beyond normal use.

Expect an acknowledgement within 7 days. Critical issues (someone outside the household can watch, listen, control the nursery or silence alerts) are fixed first.

## Supported versions

Only the live version at https://jaimeew7675-boop.github.io/lullo/ is supported. Devices update themselves when idle. A test copy served from a `/preview/` folder shows TEST VERSION and isn't supported for real monitoring.

## How the code is protected

`main` is the live app. The repository is meant to be set up so that every change reaches it through a pull request with green tests: no direct pushes, force pushes or deletion, and no bypass, even for the owner. Dependabot alerts, private vulnerability reporting, secret scanning and push protection should be on, and the workflows run with a read-only token and actions pinned to commits. The owner applies these settings by hand; the steps and what is still to do are in [docs/BRANCH_PROTECTION.md](docs/BRANCH_PROTECTION.md). Check with `python3 tools/check-protection.py`.

## What Lullo protects, and what it doesn't

See [docs/SECURITY_ARCHITECTURE.md](docs/SECURITY_ARCHITECTURE.md) and [docs/THREAT_MODEL.md](docs/THREAT_MODEL.md). In short:

- Phones must be invited (single-use, 10-minute invitations) **and** accepted on the nursery. Each device proves itself with its own key every time it connects.
- Media is encrypted end to end between the nursery and each phone. No server stores or relays readable video or sound. From 2026.12.06, no camera or microphone media is sent on a call until the call is verified against the authenticated session.
- Lullo is **not** proof against: someone holding an unlocked, paired phone; a compromised device or browser; a compromised GitHub account (which could change the app); or someone blocking the network. It depends on the PeerJS and ntfy.sh services being available.
- Lullo is not a medical device and does not monitor breathing. Alerts can be delayed or missed (locked iPhones pause web audio; ntfy delivery isn't guaranteed).

## If you think someone has access

Follow [docs/INCIDENT_RESPONSE.md](docs/INCIDENT_RESPONSE.md). The quick version: on the nursery, tap **Remove all phones** (this also changes the room code), then invite your own phones again.
