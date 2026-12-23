// Native push for the iPhone/iPad and Android apps: Apple Push Notification service and Firebase Cloud Messaging.
// Both answer whether they ACCEPTED an alert. That is not delivery: only the app's own receipt (POST /v1/push/rcpt) means
// "shown on this phone". Apple and Google can read these alerts (unlike Web Push, which is encrypted to the browser), so they carry
// only the alert's kind, its fixed text and random ids: never a name, a room code or care details.
import http2 from 'node:http2';
import { createPrivateKey, sign } from 'node:crypto';

const b64 = o => Buffer.from(typeof o === 'string' ? o : JSON.stringify(o)).toString('base64url');
export function jwt(key, header, claims) {
  const h = `${b64({ ...header, typ: 'JWT' })}.${b64(claims)}`;
  const ec = key.asymmetricKeyType === 'ec';
  return `${h}.${sign('sha256', Buffer.from(h), ec ? { key, dsaEncoding: 'ieee-p1363' } : key).toString('base64url')}`;
}

export const APNS_TOKEN = /^[0-9a-f]{64,200}$/;
export const FCM_TOKEN = /^[A-Za-z0-9_:.-]{32,4096}$/;

export class Apns {
  constructor({ p8, keyId, teamId, topic, base, sandbox, timeoutMs = 10000 }) {
    this.key = createPrivateKey(p8);
    if (this.key.asymmetricKeyType !== 'ec' || this.key.asymmetricKeyDetails.namedCurve !== 'prime256v1') throw new Error('APNS_KEY must be the P-256 .p8 key from Apple');
    Object.assign(this, { keyId, teamId, topic, timeoutMs }); this.bases = { apns: base, apnsSandbox: sandbox }; this.sessions = new Map(); this.tok = null;
  }

  // Apple accepts a token for up to an hour and refuses ones renewed more often than every 20 minutes
  auth() {
    const now = Math.floor(Date.now() / 1000);
    if (!this.tok || now - this.tok.iat > 45 * 60) this.tok = { iat: now, t: jwt(this.key, { alg: 'ES256', kid: this.keyId }, { iss: this.teamId, iat: now }) };
    return this.tok.t;
  }

  session(base) {
    let s = this.sessions.get(base);
    if (s && !s.closed && !s.destroyed) return s;
    s = http2.connect(base); s.usedAt = Date.now(); s.unref();
    const drop = () => { if (this.sessions.get(base) === s) this.sessions.delete(base); };
    s.on('error', drop); s.on('close', drop); s.on('goaway', () => { drop(); s.close(); });
    this.sessions.set(base, s); return s;
  }

  // A firewall can drop an idle connection without telling either end. Ask before trusting one that has been quiet.
  async ready(base) {
    const s = this.sessions.get(base);
    if (!s || s.closed || s.destroyed || Date.now() - (s.usedAt || 0) < 30000) return;
    const ok = await new Promise(r => { const t = setTimeout(() => r(false), 1500); try { s.ping(e => { clearTimeout(t); r(!e); }); } catch (e) { clearTimeout(t); r(false); } });
    if (!ok) this.forget(base, s);
  }
  forget(base, s) { if (this.sessions.get(base) === s) this.sessions.delete(base); s.destroy(); }

  // sub: { nk: 'apns' | 'apnsSandbox', tok }. No answer at all: once more on a new connection (the collapse id keeps it one alert).
  async send(sub, p, o) {
    await this.ready(this.bases[sub.nk]);
    const r = await this.post(sub, p, o);
    return r.status === 0 ? this.post(sub, p, o) : r;
  }

  post(sub, p, { ttl, prio, collapse }) {
    const urgent = prio >= 5;
    const body = JSON.stringify({
      aps: { alert: { title: p.t, body: p.b }, sound: 'default', 'mutable-content': 1, 'thread-id': 'lullo-' + p.k, 'interruption-level': urgent ? 'time-sensitive' : 'active' },
      k: p.k, e: p.e, r: p.r, x: p.x,
    });
    return new Promise(resolve => {
      let status = 0, text = '', done = false, rq, s;
      const end = o => { if (done) return; done = true; clearTimeout(t); resolve(o); };
      const t = setTimeout(() => { if (s) this.forget(this.bases[sub.nk], s); end({ status: 0, error: 'timeout' }); }, this.timeoutMs);
      try {
        s = this.session(this.bases[sub.nk]); rq = s.request({
          ':method': 'POST', ':path': `/3/device/${sub.tok}`, authorization: `bearer ${this.auth()}`, 'apns-topic': this.topic, 'apns-push-type': 'alert',
          'apns-priority': prio >= 4 ? '10' : '5', 'apns-expiration': String(Math.floor(Date.now() / 1000) + ttl), 'apns-collapse-id': collapse,
          'content-type': 'application/json',
        });
      } catch (e) { return end({ status: 0, error: 'network' }); }
      rq.on('response', h => { status = h[':status']; s.usedAt = Date.now(); });
      rq.setEncoding('utf8'); rq.on('data', d => { if (text.length < 2000) text += d; });
      rq.on('error', () => end({ status: 0, error: 'network' }));
      rq.on('close', () => {
        let why = ''; try { why = String(JSON.parse(text).reason || ''); } catch (e) { /* empty on success */ }
        if (why === 'ExpiredProviderToken') this.tok = null;
        // a token that will never work again is forgotten, like a 410 from a web push service
        end({ status, error: why, gone: status === 410 || (status === 400 && (why === 'BadDeviceToken' || why === 'DeviceTokenNotForTopic')) });
      });
      rq.end(body);
    });
  }
  close() { for (const s of this.sessions.values()) s.close(); this.sessions.clear(); }
}

export class Fcm {
  constructor({ account, base, tokenUrl, timeoutMs = 10000 }) {
    let a; try { a = JSON.parse(account); } catch (e) { throw new Error('FCM_SERVICE_ACCOUNT must be the JSON file from Firebase'); }
    if (!a || !/^[a-z0-9-]{4,60}$/.test(a.project_id || '') || typeof a.client_email !== 'string' || typeof a.private_key !== 'string') throw new Error('FCM_SERVICE_ACCOUNT is missing project_id, client_email or private_key');
    this.key = createPrivateKey(a.private_key); this.mail = a.client_email; this.kid = a.private_key_id; this.timeoutMs = timeoutMs;
    this.url = `${base}/v1/projects/${a.project_id}/messages:send`; this.tokenUrl = tokenUrl; this.tok = null; this.pending = null;
  }

  async call(url, headers, body) {
    const ctl = new AbortController(), t = setTimeout(() => ctl.abort(), this.timeoutMs);
    try {
      const r = await fetch(url, { method: 'POST', headers, body, signal: ctl.signal, redirect: 'error' });
      return { status: r.status, j: await r.json().catch(() => null) };
    } catch (e) { return { status: 0, error: e.name === 'AbortError' ? 'timeout' : 'network' }; } finally { clearTimeout(t); }
  }

  async access() {
    if (this.tok && Date.now() < this.tok.exp) return this.tok.t;
    this.pending ||= (async () => {
      const iat = Math.floor(Date.now() / 1000);
      const assertion = jwt(this.key, { alg: 'RS256', kid: this.kid }, { iss: this.mail, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: this.tokenUrl, iat, exp: iat + 3600 });
      const r = await this.call(this.tokenUrl, { 'content-type': 'application/x-www-form-urlencoded' }, new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }).toString());
      if (r.status !== 200 || !r.j || typeof r.j.access_token !== 'string') return null;
      this.tok = { t: r.j.access_token, exp: Date.now() + Math.max(60, (Number(r.j.expires_in) || 3600) - 300) * 1000 };
      return this.tok.t;
    })().finally(() => { this.pending = null; });
    return this.pending;
  }

  // A data message: the app itself shows the alert (with its own alarm sound) and sends the receipt.
  async send(sub, p, { ttl, prio, collapse }, again = false) {
    const at = await this.access();
    if (!at) return { status: 0, error: 'google-auth' };
    const r = await this.call(this.url, { 'content-type': 'application/json', authorization: `Bearer ${at}` }, JSON.stringify({ message: {
      token: sub.tok, data: { k: p.k, e: p.e, r: p.r, x: String(p.x) },
      android: { priority: prio >= 4 ? 'HIGH' : 'NORMAL', ttl: `${ttl}s`, collapse_key: collapse } } }));
    if (r.status === 401 && !again) { this.tok = null; return this.send(sub, p, { ttl, prio, collapse }, true); }
    const code = (r.j?.error?.details || []).map(d => d && d.errorCode).find(Boolean) || '';
    return { status: r.status, error: r.error || code, gone: r.status === 404 && code === 'UNREGISTERED' };
  }
  close() {}
}
