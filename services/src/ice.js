// Relay (TURN) credentials, issued server-side and short-lived. The app never contains a TURN password.
//
// coturn: the "TURN REST API" scheme coturn implements with `use-auth-secret`: username "<expiry>:<device id>",
//   password base64(HMAC-SHA1(secret, username)). coturn checks the expiry itself. Several secrets can be
//   configured for rotation (coturn accepts any of its static-auth-secret values; we sign with the first).
// cloudflare: asks Cloudflare Realtime TURN for credentials with the API token kept on this server.
// Relay is a fallback: browsers try direct (host and STUN) candidates first and use TURN only when needed.
import { createHmac } from 'node:crypto';
import { createSocket } from 'node:dgram';
import { randomBytes } from 'node:crypto';

export function coturnCreds(secret, label, ttlSec, now = Date.now()) {
  const exp = Math.floor(now / 1000) + ttlSec;
  const username = `${exp}:${label}`;
  const credential = createHmac('sha1', secret).update(username).digest('base64');
  return { username, credential, exp };
}

export class Ice {
  constructor({ cfg, log, metrics }) { this.c = cfg.ice; this.log = log; this.metrics = metrics; this.issuedToday = 0; this.day = 0; }

  stunOnly() { return this.c.stun.length ? [{ urls: this.c.stun }] : []; }

  async issue(kid) {
    const today = Math.floor(Date.now() / 86400000);
    if (today !== this.day) { this.day = today; this.issuedToday = 0; }
    if (this.c.provider === 'none' || this.c.relay === 'off') return { iceServers: this.stunOnly(), ttl: this.c.ttl, relay: false };
    if (++this.issuedToday > this.c.perDay) {
      this.metrics.inc('ice_daily_cap');
      this.log.audit('ice.daily_cap', { cap: this.c.perDay });
      return { iceServers: this.stunOnly(), ttl: 600, relay: false };
    }
    if (this.c.provider === 'coturn') {
      const { username, credential, exp } = coturnCreds(this.c.secrets[0], kid, this.c.ttl);
      this.metrics.inc('ice_issued');
      return { iceServers: [...this.stunOnly(), { urls: this.c.urls, username, credential }], ttl: this.c.ttl, exp, relay: true };
    }
    // cloudflare
    const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), 8000);
    try {
      const r = await fetch(`${this.c.cfBase}/turn/keys/${encodeURIComponent(this.c.cfKeyId)}/credentials/generate-ice-servers`, {
        method: 'POST', signal: ctl.signal,
        headers: { authorization: `Bearer ${this.c.cfToken}`, 'content-type': 'application/json' },
        body: JSON.stringify({ ttl: this.c.ttl }),
      });
      if (!r.ok) throw new Error('status ' + r.status);
      const j = await r.json();
      const list = Array.isArray(j.iceServers) ? j.iceServers : j.iceServers ? [j.iceServers] : [];
      // Keep only well-formed STUN/TURN entries. Port 53 URLs are dropped: browsers time out on them.
      const iceServers = list.map(s => ({
        urls: (Array.isArray(s.urls) ? s.urls : [s.urls]).filter(u => typeof u === 'string' && /^(stun|turns?):/.test(u) && !/:53(\?|$)/.test(u)),
        ...(typeof s.username === 'string' ? { username: s.username } : {}),
        ...(typeof s.credential === 'string' ? { credential: s.credential } : {}),
      })).filter(s => s.urls.length);
      this.metrics.inc('ice_issued');
      return { iceServers, ttl: this.c.ttl, exp: Math.floor(Date.now() / 1000) + this.c.ttl, relay: true };
    } catch (e) {
      this.metrics.inc('ice_provider_error');
      this.log.warn('ice.provider_error', { provider: 'cloudflare', why: String(e.message).slice(0, 40) });
      return { iceServers: this.stunOnly(), ttl: 300, relay: false, degraded: true };
    } finally { clearTimeout(t); }
  }
}

// Health probe: a STUN Binding request (RFC 5389) to the TURN server over UDP. Resolves the round trip in
// ms, or null if there is no answer within the timeout.
export function stunProbe(hostPort, timeoutMs = 2000) {
  return new Promise(resolve => {
    const [host, port] = hostPort.split(':');
    const s = createSocket(host.includes(':') ? 'udp6' : 'udp4');
    const tid = randomBytes(12);
    const msg = Buffer.concat([Buffer.from([0x00, 0x01, 0x00, 0x00, 0x21, 0x12, 0xa4, 0x42]), tid]);
    const t0 = Date.now();
    const done = v => { clearTimeout(timer); try { s.close(); } catch (e) { /* closed */ } resolve(v); };
    const timer = setTimeout(() => done(null), timeoutMs);
    s.on('message', b => { if (b.length >= 20 && b.readUInt16BE(0) === 0x0101 && b.subarray(8, 20).equals(tid)) done(Date.now() - t0); });
    s.on('error', () => done(null));
    s.send(msg, Number(port) || 3478, host);
  });
}
