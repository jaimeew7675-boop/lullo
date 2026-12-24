// Device registration (optional). A device registers with a signed request (purpose "register"); the record holds its device id
// (hash of its public key), its platform and the app version. Nothing about families, nurseries or babies is stored: which phones
// belong to which nursery stays on the nursery. Push tokens are not kept here: the apps give theirs to /v1/push/sub, where they
// belong to one revocable subscription (push.js, native-push.js).

const PLATFORMS = new Set(['web', 'ios', 'android']);

export class Devices {
  constructor({ store, metrics }) { this.devs = store.col('devices'); this.metrics = metrics; }

  register(kid, body) {
    if (!body || !PLATFORMS.has(body.platform)) return [400, { why: 'platform' }];
    if (body.push != null) return [400, { why: 'use-push-sub' }];
    const app = typeof body.app === 'string' && /^[0-9A-Za-z.\-]{1,32}$/.test(body.app) ? body.app : '';
    const now = Date.now(), old = this.devs.get(kid);
    this.devs.set(kid, { plat: body.platform, app, c: old ? old.c : now, u: now });
    this.metrics.inc('devices_registered');
    return [200, { id: kid, api: 1 }];
  }

  unregister(kid) { this.devs.del(kid); return [204, null]; }

  stats() { return { devices: this.devs.size }; }
}
