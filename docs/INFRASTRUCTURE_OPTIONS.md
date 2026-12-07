# Infrastructure options

Phase 4H assessment, 6 December 2026. **No hosting has been changed.** Every option below that costs money or moves Lullo off GitHub Pages needs the owner's approval. Prices change: check each provider's current pricing page before deciding. The figures here were checked on the date above and are listed with their sources at the end.

## What Lullo uses today

| Piece | Today | What it can see |
|---|---|---|
| App hosting | GitHub Pages, branch `main`, HTTPS | Visitors' IP addresses and the files they load. Never video, sound or care history |
| Signalling | Free PeerJS cloud server `0.peerjs.com` | IP addresses, peer ids (`lullo-<room code>` and random phone ids), timing, and the WebRTC offers and answers (which contain DTLS fingerprints and network candidates). Not media, not data-channel content |
| NAT traversal | PeerJS's default STUN/TURN servers, or a relay the parent enters | STUN: IP addresses. TURN: IP addresses, timing and traffic volume. Media passing through TURN stays DTLS-SRTP encrypted end to end; the relay can't decrypt it |
| Locked-phone alerts | ntfy.sh, public topics | The topic name, the alert text ("Crying in the nursery"), the time, the nursery's IP address, and the subscriber's IP. Anyone who knows a topic can read it |

### Remaining risks of public signalling and public alert topics

- **Signalling server trust.** A hostile or compromised PeerJS server can block connections, squat a nursery's id while the nursery is offline (phones refuse it and keep alarming), and see who connects to whom and when. It **cannot** read media or data messages, impersonate the nursery to a paired phone (the nursery's key is pinned), or receive camera or microphone data by swapping in its own endpoint: since `2026.12.06-1`, media is held back until both ends confirm the call's fingerprints over the authenticated channel (finding F25). It could still try to guess a typed invite from a phone that types one (F21, mitigated by 10-character codes and a 2.5-minute limit).
- **Availability.** The free PeerJS cloud has no service level. If it is down, **paired phones that are already connected keep working** (media is peer to peer), but new connections and reconnections fail until it returns.
- **ntfy topics are bearer secrets.** A topic is random (about 129 bits) and never shown to other phones, but ntfy.sh stores messages for a while and anyone who learns the topic can read the alerts. Delivery is best effort: ntfy accepting a message does not mean it reached the phone.

## Hosting options

| | GitHub Pages (today) | Cloudflare Pages | Netlify | Self-hosted (VPS) |
|---|---|---|---|---|
| Cost for family use | Free | Free plan | Free plan: 300 credits/month; bandwidth costs credits (20 per GB in the current docs), and the site pauses when credits run out | About $4–6/month for a small VPS, plus a domain if wanted |
| HTTPS | Yes (enforced) | Yes | Yes | Yes, with Let's Encrypt (you maintain it) |
| Custom security headers | **No** | Yes (`_headers` file, up to 100 rules) | Yes (`_headers` or `netlify.toml`) | Yes (full control) |
| `frame-ancestors`, `Permissions-Policy`, `X-Content-Type-Options`, HSTS | Not possible (Lullo uses a script frame check instead) | Possible | Possible | Possible |
| Deployment protection | Branch protection on `main` (owner must enable) | Git-connected deploys, preview URLs per branch, access policies for previews | Deploy previews, locked deploys | Whatever you build |
| Rollback | `git revert` + push (about 1 minute) | One-click rollback to an earlier deployment | One-click rollback | Manual |
| Preview environments | Not built in (same origin as production; see `docs/DEPLOYMENT_GUIDE.md`) | Separate preview URLs on a separate origin | Separate preview URLs | Manual |
| Maintenance | None | Low | Low | Ongoing: OS updates, TLS, monitoring |
| Privacy | GitHub sees visitor IPs | Cloudflare sees visitor IPs | Netlify sees visitor IPs | Only you |

Moving the app off GitHub Pages changes the origin, so **every phone and nursery would have to pair again** (storage is per origin). That is a one-time cost to plan around, not a blocker.

## Signalling and TURN options

| Option | Cost | Privacy and security | Effort |
|---|---|---|---|
| Free PeerJS cloud (today) | Free | Third party sees connection metadata; no availability promise | None |
| Self-hosted PeerJS server (`peer` npm package, which the tests already use) | Small VPS (about $4–6/month), can share the VPS above | Only you see metadata; can add a key so only Lullo pages connect; still needs TLS | Low to moderate |
| Self-hosted coturn (TURN) with time-limited credentials | Same VPS; bandwidth for relayed sessions only | Media stays end-to-end encrypted; relay sees IPs and volume; credentials must be short-lived (a static password in the app would be public) | Moderate; needs a small credential service |
| Cloudflare Realtime TURN | $0.05 per GB after a free 1,000 GB per month (shared with their SFU) | Cloudflare sees IPs and volume, not media content; credentials are generated through their API, so a small server-side function is needed to hand them out | Moderate |

**How much data a relayed night uses:** the nursery stream is roughly 1–1.5 Mbit/s at full quality and about 0.25 Mbit/s with Data saver. An 8-hour night relayed at 1 Mbit/s is about 3.6 GB per phone; with Data saver, about 0.9 GB. Most home connections are direct (peer to peer) and use no relay at all. The phone's **Connection details** panel shows whether a session is direct or relayed.

## Notification options

| Option | Benefits | Limits | Infrastructure and cost |
|---|---|---|---|
| ntfy.sh public topics (today) | Free, works on locked iPhones and Android through the ntfy app, no account | Topic is a bearer secret; best-effort delivery; third party sees alert text and timing | None |
| ntfy.sh with reserved topics and access tokens | Only token holders can publish or read | Paid plan; token must be stored on the nursery (it can't be kept secret from someone with access to that device) | Paid ntfy.sh plan |
| Self-hosted ntfy with `auth-default-access: deny-all` | Private topics and access control; you control retention | You run a server; iPhone delivery of self-hosted ntfy goes through the ntfy.sh/Apple relay unless you build your own app | Same VPS; free software |
| Web Push (service worker + VAPID) | Built into browsers; on iOS 16.4+ works only for Home Screen apps | Needs a push server to hold subscriptions and send; needs a service worker, which must never pin devices to an old security version; delivery still best effort | Small server; free push services from browser vendors |
| Native iOS / Android apps (APNs / FCM) | Most reliable locked-screen alerts; critical-alert style options on iOS need Apple approval | App Store and Play Store accounts ($99/year Apple, $25 once Google), app review, a push server | Phase 10 |

## Recommendations

| Stage | Recommendation | Why |
|---|---|---|
| **Current family use** | Stay on GitHub Pages and the free PeerJS cloud. Turn on branch protection and 2FA. Keep ntfy as opt-in, with the troubleshooting guide in `docs/NOTIFICATIONS.md` | No cost; the security design (device keys, signed handshake, media hold-back) does not depend on trusting the hosting or signalling providers for confidentiality |
| **Limited beta** (a few outside families) | Move hosting to Cloudflare Pages (free) to get real security headers and isolated preview URLs. Run a small self-hosted PeerJS server for availability and metadata privacy. Add Cloudflare Realtime TURN or coturn with short-lived credentials | Beta users need reliability you control and headers that GitHub Pages can't send; costs stay within free tiers or a single small VPS |
| **Commercial release** | Own signalling with authentication and monitoring, authenticated TURN with cost limits, native apps with APNs/FCM for alerts, an incident-response rota, and an independent security review | A product sold to families needs service levels, reliable locked-screen alerts and accountability that free shared services don't provide |

## Sources (checked 6 December 2026)

- Cloudflare Realtime TURN pricing: [TURN FAQ](https://developers.cloudflare.com/realtime/turn/faq/), [Realtime pricing](https://developers.cloudflare.com/realtime/pricing/)
- Cloudflare Pages limits and headers: [Pages limits](https://developers.cloudflare.com/pages/platform/limits), [Pages headers](https://developers.cloudflare.com/pages/configuration/headers/index.md)
- Netlify credit-based plans: [Pricing](https://netlify.com/pricing), [Credit-based plans](https://docs.netlify.com/manage/accounts-and-billing/billing/billing-for-credit-based-plans/credit-based-pricing-plans/)
- ntfy access control: [ntfy configuration](https://docs.ntfy.sh/config/), [ntfy FAQ](https://docs.ntfy.sh/faq/)
