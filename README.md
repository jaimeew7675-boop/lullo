# Lullo

A two-device baby monitor that runs in the browser.

- **Nursery (iPad, tablet or computer with a webcam):** open the site, choose "This is the nursery", allow camera and microphone, point it at the crib.
- **Phone (parent):** scan the QR code shown on the iPad. You get live video and sound, cry alerts, talk-back, white noise and lullabies played on the iPad, and a night light on the iPad screen.

Video and audio go peer to peer over WebRTC (encrypted). PeerJS's free public server is used only so the two devices can find each other.

Keep the iPad plugged in with Auto-Lock set to Never, and keep the Lullo page open on the phone. iPhones pause web audio when the screen locks.

Lullo is not a medical device and does not monitor breathing.

## Developing

The whole app is `index.html`. Pushing to `main` publishes it through GitHub Pages; bump `VER` in `index.html` on every change so devices update themselves.

Tests run a nursery and a phone in two browser windows with a fake camera and mic:

```bash
npm install
pip install playwright && python -m playwright install chromium
npm test
```

`CLAUDE.md` has the full technical notes (architecture, message protocol, cry detection, update rules, design tokens).
