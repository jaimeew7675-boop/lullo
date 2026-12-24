// Private notification service: Web Push, native push (native-push.js), and ntfy topics published from this server. Opt-in, per phone, alongside ntfy until it is verified on devices.
//
// 1. A phone subscribes in its browser (service worker + VAPID key from GET /v1/push/key) and registers the
//    subscription here with a signed request (purpose push-sub). It gets back a capability "sid.sk".
// 2. The phone gives the capability to its nursery over the authenticated data channel (message `wpush`).
//    The nursery keeps it per device id and never shows it to other phones.
// 3. The nursery sends an alert kind ("cry", "fuss", "lost", "rem", "test") with an event id. The text is
//    fixed here per kind, so this service never receives free text, names or care details.
// 4. The push service's answer is "accepted", which is NOT delivery. The phone's service worker posts a
//    receipt when it shows the notification; only then does the state say "received".
// Revocation: the phone (signed, purpose push-del) or the nursery (with the capability) deletes it; a push
// service answer of 404/410 deletes it too; unused subscriptions expire after PUSH_SUB_DAYS.
// Monitoring interruption: while monitoring, the nursery renews a "watch" every minute or so. If renewals
// stop (nursery switched off, lost power or network), the phone gets one "lost" notification.
import { randomBytes, timingSafeEqual } from 'node:crypto';
import { sha256b64u } from './auth.js';
import { Vapid, sendPush } from './webpush.js';
import { Apns, Fcm, APNS_TOKEN, FCM_TOKEN } from './native-push.js';
import { Window } from './store.js';
import { ref } from './log.js';

// The only texts this service ever sends. ntfy priority: 5 = max, 4 = high, 3 = default.
export const KINDS = {
  cry: { b: 'Crying in the nursery', ttl: 300, urgency: 'high', prio: 5 },
  fuss: { b: 'Fussing in the nursery', ttl: 120, urgency: 'normal', prio: 3 },
  lost: { b: "Lullo can't reach the nursery. Check the nursery device.", ttl: 900, urgency: 'high', prio: 5 },
  rem: { b: 'Care reminder from Lullo. Open Lullo to see it.', ttl: 3600, urgency: 'normal', prio: 3 },
  rtn: { b: 'Routine reminder from Lullo. Open Lullo to see it.', ttl: 3600, urgency: 'normal', prio: 3 },
  test: { b: 'Test alert from your nursery: locked-phone alerts are set up.', ttl: 300, urgency: 'normal', prio: 4 },
};
const TOPIC = /^lullo-[a-z0-9]{26}$/;
const SID = /^[A-Za-z0-9_-]{16}$/, SK = /^[A-Za-z0-9_-]{32}$/, EID = /^[A-Za-z0-9_-]{1,32}$/, RID = /^[A-Za-z0-9_-]{22}$/;

export class Push {
  constructor({ cfg, store, log, metrics }) {
    this.cfg = cfg; this.c = cfg.push; this.log = log; this.metrics = metrics;
    this.vapid = this.c.vapidPublic ? new Vapid(this.c.vapidPublic, this.c.vapidPrivate, this.c.subject) : null;
    this.subs = store.col('subs'); this.watches = store.col('watches');
    this.perSub = new Window(3600000, this.c.perSubHour);
    this.ntfyDay = new Window(86400000, this.c.ntfyPerDay || 1);
    this.dedupe = new Map(); this.rcpt = new Map(); this.state = new Map();
    this.sweeper = setInterval(() => this.sweep(), 5000); this.sweeper.unref?.();
    this.sender = sendPush;
    const a = this.c.apns, f = this.c.fcm;
    this.apns = a.p8 ? new Apns({ ...a, timeoutMs: this.c.timeoutMs }) : null;
    this.fcm = f.account ? new Fcm({ ...f, timeoutMs: this.c.timeoutMs }) : null;
  }

  endpointOk(ep) {
    let u; try { u = new URL(ep); } catch (e) { return false; }
    if (ep.length > 1024 || u.username || u.password) return false;
    const hostOk = this.c.hosts.some(h => h.startsWith('.') ? u.hostname.endsWith(h) : u.hostname === h || u.host === h);
    if (u.protocol === 'https:') return hostOk && !u.port;
    // plain http only for a local test push service in development
    return this.cfg.env === 'development' && u.protocol === 'http:' && ['127.0.0.1', 'localhost'].includes(u.hostname) && hostOk;
  }

  countFor(kid) { let n = 0; for (const [, s] of this.subs.entries()) if (s.kid === kid) n++; return n; }

  subscribe(kid, body) {
    if (body && body.ntfy !== undefined) return this.subscribeNtfy(kid, body.ntfy);
    for (const nk of ['apns', 'apnsSandbox', 'fcm']) if (body && body[nk] !== undefined) return this.subscribeNative(kid, nk, body[nk]);
    if (!this.vapid) return [404, { why: 'webpush-off' }];
    const ep = body && body.endpoint, k = body && body.keys;
    if (typeof ep !== 'string' || !this.endpointOk(ep)) return [400, { why: 'endpoint' }];
    if (!k || typeof k.p256dh !== 'string' || typeof k.auth !== 'string') return [400, { why: 'keys' }];
    const pd = Buffer.from(k.p256dh, 'base64url'), au = Buffer.from(k.auth, 'base64url');
    if (pd.length !== 65 || pd[0] !== 4 || au.length !== 16) return [400, { why: 'keys' }];
    // the same endpoint again replaces the old record (a phone re-subscribing)
    for (const [sid, s] of this.subs.entries()) if (s.ep === ep) this.subs.del(sid);
    if (this.countFor(kid) >= this.c.maxPerDevice) return [429, { why: 'device-limit' }];
    if (this.subs.size >= this.c.maxSubs) { this.log.audit('push.capacity', {}); return [503, { why: 'capacity' }]; }
    const sid = randomBytes(12).toString('base64url'), sk = randomBytes(24).toString('base64url');
    const now = Date.now(), exp = now + this.c.subDays * 86400000;
    this.subs.set(sid, { ep, p256dh: k.p256dh, auth: k.auth, kid, skh: sha256b64u(sk), c: now, u: now, exp });
    this.metrics.inc('push_subscribed');
    return [200, { sid, cap: `${sid}.${sk}`, exp }];
  }

  // ntfy topics, published from this server: ntfy.sh refuses publishing from web pages (403 "blocked" for any
  // request with a browser Origin), so the nursery can no longer post to it directly.
  subscribeNtfy(kid, topic) {
    if (!this.c.ntfyBase) return [404, { why: 'ntfy-off' }];
    if (typeof topic !== 'string' || !TOPIC.test(topic)) return [400, { why: 'topic' }];
    for (const [sid, s] of this.subs.entries()) if (s.nt === topic) this.subs.del(sid);
    if (this.countFor(kid) >= this.c.maxPerDevice) return [429, { why: 'device-limit' }];
    if (this.subs.size >= this.c.maxSubs) { this.log.audit('push.capacity', {}); return [503, { why: 'capacity' }]; }
    const sid = randomBytes(12).toString('base64url'), sk = randomBytes(24).toString('base64url');
    const now = Date.now(), exp = now + this.c.subDays * 86400000;
    this.subs.set(sid, { nt: topic, kid, skh: sha256b64u(sk), c: now, u: now, exp });
    this.metrics.inc('push_subscribed_ntfy');
    return [200, { sid, cap: `${sid}.${sk}`, exp }];
  }

  // the iPhone and Android apps' own tokens; the capability they get back works exactly like a web phone's
  subscribeNative(kid, nk, tok) {
    if (!(nk === 'fcm' ? this.fcm : this.apns)) return [404, { why: `${nk === 'fcm' ? 'fcm' : 'apns'}-off` }];
    if (typeof tok !== 'string' || !(nk === 'fcm' ? FCM_TOKEN : APNS_TOKEN).test(tok)) return [400, { why: 'token' }];
    for (const [sid, s] of this.subs.entries()) if (s.tok === tok) { this.subs.del(sid); this.watches.del(sid); }
    if (this.countFor(kid) >= this.c.maxPerDevice) return [429, { why: 'device-limit' }];
    if (this.subs.size >= this.c.maxSubs) { this.log.audit('push.capacity', {}); return [503, { why: 'capacity' }]; }
    const sid = randomBytes(12).toString('base64url'), sk = randomBytes(24).toString('base64url');
    const now = Date.now(), exp = now + this.c.subDays * 86400000;
    this.subs.set(sid, { nk, tok, kid, skh: sha256b64u(sk), c: now, u: now, exp });
    this.metrics.inc('push_subscribed_' + (nk === 'fcm' ? 'fcm' : 'apns'));
    return [200, { sid, cap: `${sid}.${sk}`, exp }];
  }

  async ntfySend(s, K) {
    const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), this.c.timeoutMs);
    try {
      const headers = { 'content-type': 'application/json' };
      if (this.c.ntfyToken) headers.authorization = 'Bearer ' + this.c.ntfyToken;
      const r = await fetch(this.c.ntfyBase.replace(/\/$/, '') + '/', { method: 'POST', headers, signal: ctl.signal, redirect: 'error',
        body: JSON.stringify({ topic: s.nt, title: 'Lullo', message: K.b, priority: K.prio, tags: ['baby'] }) });
      await r.arrayBuffer().catch(() => null);
      return { status: r.status };
    } catch (e) { return { status: 0, error: e.name === 'AbortError' ? 'timeout' : 'network' }; } finally { clearTimeout(t); }
  }

  // capability "sid.sk" -> [sid, record] or null
  byCap(cap) {
    if (typeof cap !== 'string') return null;
    const [sid, sk, extra] = cap.split('.');
    if (extra !== undefined || !SID.test(sid || '') || !SK.test(sk || '')) return null;
    const s = this.subs.get(sid);
    if (!s) return null;
    const a = Buffer.from(sha256b64u(sk)), b = Buffer.from(s.skh);
    return a.length === b.length && timingSafeEqual(a, b) ? [sid, s] : null;
  }

  unsubscribeByDevice(kid, sid) {
    const s = SID.test(sid || '') && this.subs.get(sid);
    if (s && s.kid === kid) { this.subs.del(sid); this.watches.del(sid); this.metrics.inc('push_revoked'); }
    return [204, null]; // same answer whether or not it existed
  }
  unsubscribeByCap(cap) {
    const hit = this.byCap(cap);
    if (hit) { this.subs.del(hit[0]); this.watches.del(hit[0]); this.metrics.inc('push_revoked'); }
    return [204, null];
  }

  async send(body) {
    const hit = this.byCap(body && body.cap);
    if (!hit) { this.metrics.inc('push_send_unknown'); return [404, { r: 'unknown' }]; }
    const [sid, s] = hit, kind = KINDS[body.k] ? body.k : null, e = body.e;
    if (!kind || typeof e !== 'string' || !EID.test(e)) return [400, { r: 'invalid' }];
    if (Date.now() > s.exp) { this.subs.del(sid); return [404, { r: 'expired' }]; }
    const dk = `${sid}|${kind}|${e}`;
    if (this.dedupe.has(dk)) { this.metrics.inc('push_duplicate'); return [200, { r: 'duplicate' }]; }
    if (!this.perSub.hit(sid)) { this.metrics.inc('push_limited'); this.log.audit('push.limited', { ref: ref(sid) }); return [429, { r: 'limited' }]; }
    this.dedupe.set(dk, Date.now());
    const out = await this.deliver(sid, s, kind, e);
    if (out[1].r !== 'accepted') this.dedupe.delete(dk); // a retry of a failed alert must go out
    return out;
  }

  async deliver(sid, s, kind, e) {
    const K = KINDS[kind], r = randomBytes(16).toString('base64url'), now = Date.now();
    const payload = { t: 'Lullo', b: K.b, k: kind, e, r, x: now + K.ttl * 1000 };
    // anonymous ntfy.sh allows about 250 messages a day per sending address, and this server is one address for
    // every family: stay under the plan's daily limit rather than be blocked (NTFY_MAX_PER_DAY, 0 = no cap)
    if (s.nt && this.c.ntfyPerDay && !this.ntfyDay.hit('all')) {
      this.metrics.inc('push_ntfy_daily_cap'); this.log.audit('push.ntfy_daily_cap', { cap: this.c.ntfyPerDay });
      return [429, { r: 'limited' }];
    }
    const nat = s.nk && (s.nk === 'fcm' ? this.fcm : this.apns);
    const res = s.nt ? await this.ntfySend(s, K)
      : s.nk ? (nat ? await nat.send(s, payload, { ttl: K.ttl, prio: K.prio, collapse: 'lullo-' + kind }) : { status: 0, error: 'not-configured' })
      : await this.sender(this.vapid, s, payload, { ttl: K.ttl, urgency: K.urgency, topic: 'lullo-' + kind, timeoutMs: this.c.timeoutMs });
    const st = { at: now, accepted: res.status >= 200 && res.status < 300, received: false, status: res.status };
    this.state.set(`${sid}|${e}`, st);
    if (st.accepted) {
      if (!s.nt) this.rcpt.set(r, { key: `${sid}|${e}`, at: now }); // ntfy has no receipts: never "received"
      st.ch = s.nt ? 'ntfy' : s.nk ? (s.nk === 'fcm' ? 'fcm' : 'apns') : 'webpush';
      s.u = now; s.exp = now + this.c.subDays * 86400000; this.subs.set(sid, s); // expiry counts from the last use
      this.metrics.inc('push_accepted'); this.metrics.inc('push_accepted_' + st.ch);
      return [200, { r: 'accepted', s: res.status }];
    }
    if (s.nk ? res.gone : res.status === 404 || res.status === 410) {
      this.subs.del(sid); this.watches.del(sid); this.metrics.inc('push_gone');
      return [200, { r: 'gone', s: res.status }];
    }
    this.metrics.inc('push_failed');
    this.log.warn('push.failed', { status: res.status, why: res.error || '' });
    return [200, { r: 'failed', s: res.status }];
  }

  receipt(body) {
    const r = body && body.r;
    if (typeof r === 'string' && RID.test(r)) {
      const x = this.rcpt.get(r);
      if (x) { this.rcpt.delete(r); const st = this.state.get(x.key); if (st) { st.received = true; st.rat = Date.now(); this.metrics.inc('push_received'); } }
    }
    return [204, null];
  }

  status(body) {
    const hit = this.byCap(body && body.cap);
    if (!hit || typeof body.e !== 'string' || !EID.test(body.e)) return [404, null];
    const st = this.state.get(`${hit[0]}|${body.e}`);
    return [200, st ? { accepted: st.accepted, received: st.received, at: st.at, s: st.status, ch: st.ch || '' } : { accepted: false, received: false }];
  }

  // body: { cap, s } or { caps: [up to 12], s } (one request per nursery for all its phones)
  watch(body) {
    const list = body && Array.isArray(body.caps) ? body.caps : [body && body.cap];
    if (!list.length || list.length > 12) return [400, null];
    const sec = Number(body.s);
    if (sec !== 0 && (!Number.isInteger(sec) || sec < 30 || sec > 900)) return [400, null];
    let found = 0;
    for (const cap of list) {
      const hit = this.byCap(cap);
      if (!hit) continue;
      found++;
      if (sec === 0) { this.watches.del(hit[0]); continue; }
      const prev = this.watches.get(hit[0]);
      this.watches.set(hit[0], { until: Date.now() + sec * 1000, fired: false, n: prev && !prev.fired ? prev.n : 0 });
    }
    return found ? [204, null] : [404, null];
  }

  async sweep() {
    const now = Date.now();
    for (const [k, t] of this.dedupe) if (now - t > this.c.dedupeMs) this.dedupe.delete(k);
    for (const [k, x] of this.rcpt) if (now - x.at > this.c.receiptMs) this.rcpt.delete(k);
    for (const [k, x] of this.state) if (now - x.at > this.c.receiptMs) this.state.delete(k);
    for (const [sid, w] of this.watches.entries()) {
      if (w.fired || now < w.until) continue;
      w.fired = true; w.tries = (w.tries || 0) + 1; this.watches.set(sid, w);
      const s = this.subs.get(sid);
      if (!s) { this.watches.del(sid); continue; }
      this.metrics.inc('push_watch_fired');
      const out = await this.deliver(sid, s, 'lost', 'w' + now.toString(36)).catch(() => null);
      // the nursery is gone, so only this server can try again: twice more, a little later
      const again = this.watches.get(sid);
      if ((!out || out[1]?.r === 'failed') && again && again.fired && w.tries < 3) this.watches.set(sid, { ...again, fired: false, until: Date.now() + 15000 });
    }
    if (now % 3600000 < 5000) for (const [sid, s] of this.subs.entries()) if (now > s.exp) { this.subs.del(sid); this.watches.del(sid); }
  }

  stats() { return { subs: this.subs.size, watches: this.watches.size }; }
}
