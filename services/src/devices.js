// Phase 10 foundation: device registration and native push provider interfaces. Not used by the web app
// in Phase 9. A device registers with a signed request (purpose "register"); the record holds its device id
// (hash of its public key), platform and an optional native push token. Nothing about families, nurseries
// or babies is stored: which phones belong to which nursery stays on the nursery, as today.
//
// Providers share one interface: send(target, kind, payload) -> { status, accepted }.
//   webpush: implemented (push.js / webpush.js)
//   apns, fcm: interfaces only. They answer { status: 501 } until Phase 10 adds credentials and code.
//   See docs/PHASE_10_HANDOFF.md.

const PLATFORMS = new Set(['web', 'ios', 'android']);
const PUSH_TYPES = new Set(['apns', 'fcm']);

export class NotConfigured extends Error { constructor(p) { super(`${p} push is not configured (Phase 10)`); this.status = 501; } }

export const providers = {
  apns: { name: 'apns', async send() { return { status: 501, accepted: false, why: 'not-configured' }; } },
  fcm: { name: 'fcm', async send() { return { status: 501, accepted: false, why: 'not-configured' }; } },
};

export class Devices {
  constructor({ store, metrics }) { this.devs = store.col('devices'); this.metrics = metrics; }

  register(kid, body) {
    if (!body || !PLATFORMS.has(body.platform)) return [400, { why: 'platform' }];
    const app = typeof body.app === 'string' && /^[0-9A-Za-z.\-]{1,32}$/.test(body.app) ? body.app : '';
    let push = null;
    if (body.push != null) {
      const p = body.push;
      if (!p || !PUSH_TYPES.has(p.type) || typeof p.token !== 'string' || p.token.length < 16 || p.token.length > 4096) return [400, { why: 'push' }];
      push = { type: p.type, token: p.token };
    }
    const now = Date.now(), old = this.devs.get(kid);
    this.devs.set(kid, { plat: body.platform, app, push, c: old ? old.c : now, u: now });
    this.metrics.inc('devices_registered');
    return [200, { id: kid, push: push ? 'stored-not-active' : 'none', api: 1 }];
  }

  unregister(kid) { this.devs.del(kid); return [204, null]; }

  stats() { return { devices: this.devs.size }; }
}
