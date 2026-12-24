// HTTP + WebSocket front for Lullo's private services. Versioned API under /v1, signalling under
// SIGNAL_PATH, health endpoints for monitoring. See docs/INFRASTRUCTURE_ARCHITECTURE.md.
import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { timingSafeEqual, createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { Store, Window } from './store.js';
import { ReplayCache, verifyToken, sha256b64u } from './auth.js';
import { Signal } from './signal.js';
import { Ice, stunProbe } from './ice.js';
import { Push } from './push.js';
import { Devices } from './devices.js';
import { makeLogger, netOf } from './log.js';

const asset = f => readFileSync(fileURLToPath(new URL('../static/' + f, import.meta.url)));
// The public status page: service up/down only, never counts, ids or anything about a family.
const STATIC = {
  '/status': [asset('status.html'), 'text/html; charset=utf-8'],
  '/status.js': [asset('status.js'), 'text/javascript'],
  '/status.css': [asset('status.css'), 'text/css'],
};
const MAX_BODY = 8192;

class Metrics {
  constructor() { this.c = new Map(); this.t0 = Date.now(); }
  inc(k, n = 1) { this.c.set(k, (this.c.get(k) || 0) + n); }
  text(gauges) {
    const lines = [];
    for (const [k, v] of [...this.c].sort()) lines.push(`# TYPE lullo_${k} counter`, `lullo_${k} ${v}`);
    for (const [k, v] of Object.entries(gauges)) lines.push(`# TYPE lullo_${k} gauge`, `lullo_${k} ${v}`);
    return lines.join('\n') + '\n';
  }
}

export function createServices(cfg, { log = makeLogger(cfg.logLevel), pushSender } = {}) {
  const metrics = new Metrics();
  const store = new Store(cfg.dataDir, log);
  const replay = new ReplayCache();
  const ipOf = req => (cfg.trustProxy && String(req.headers['x-forwarded-for'] || '').split(',')[0].trim()) || req.socket.remoteAddress || '';
  const audienceOf = req => cfg.audience || `http://${req.headers.host}`;
  const signal = new Signal({ cfg, store, log, metrics, replay, ipOf, audienceOf });
  const ice = new Ice({ cfg, log, metrics });
  const push = cfg.push.on ? new Push({ cfg, store, log, metrics }) : null;
  if (push && pushSender) push.sender = pushSender;
  const devices = new Devices({ store, metrics });
  const perIp = new Window(3600000, 600);
  const iceKey = new Window(3600000, cfg.ice.perKeyHour), iceIp = new Window(3600000, cfg.ice.perIpHour);
  const health = { turn: cfg.ice.probe ? null : 'not-probed', turnMs: null, checkedAt: 0 };
  let shuttingDown = false;

  const originOk = o => !o ? false : cfg.appOrigins.includes(o);
  const cors = (req, h = {}) => {
    const o = req.headers.origin;
    if (o && originOk(o)) Object.assign(h, { 'access-control-allow-origin': o, vary: 'Origin', 'access-control-allow-headers': 'authorization, content-type', 'access-control-allow-methods': 'GET, POST', 'access-control-max-age': '600' });
    return h;
  };
  const sec = { 'x-content-type-options': 'nosniff', 'referrer-policy': 'no-referrer', 'cache-control': 'no-store', 'cross-origin-resource-policy': 'cross-origin' };
  const json = (req, res, code, obj) => {
    res.writeHead(code, cors(req, { ...sec, ...(obj == null ? {} : { 'content-type': 'application/json' }) }));
    res.end(obj == null ? undefined : JSON.stringify(obj));
  };
  // Bodies over MAX_BODY are refused with 413; the rest of the upload is discarded (cut off after 1 MB).
  const readBody = req => new Promise((resolve, reject) => {
    let n = 0, big = false; const parts = [];
    req.on('data', d => { n += d.length; if (n > MAX_BODY) { big = true; parts.length = 0; if (n > 1 << 20) req.destroy(); } else parts.push(d); });
    req.on('end', () => big ? reject(Object.assign(new Error('too large'), { code: 413 })) : resolve(Buffer.concat(parts)));
    req.on('error', reject);
  });
  const signed = async (req, raw, purpose, subject) => {
    const a = String(req.headers.authorization || '');
    if (!a.startsWith('Lullo ')) return { ok: false, why: 'missing' };
    return verifyToken(a.slice(6), { purpose, audience: audienceOf(req), subject: subject ?? sha256b64u(raw), replay });
  };
  const adminOk = req => {
    if (!cfg.adminToken) return false;
    const a = Buffer.from(createHash('sha256').update(String(req.headers.authorization || '')).digest());
    const b = Buffer.from(createHash('sha256').update('Bearer ' + cfg.adminToken).digest());
    return timingSafeEqual(a, b);
  };

  const statusDoc = () => ({
    service: 'lullo', v: cfg.version, env: cfg.env,
    signalling: shuttingDown ? 'down' : 'up',
    relay: cfg.ice.provider === 'none' ? 'off' : cfg.ice.relay === 'off' ? 'paused' : health.turn === false ? 'down' : 'up',
    notifications: push ? 'up' : 'off',
    storage: store.writable() ? 'ok' : 'failing',
    checked: new Date(health.checkedAt || Date.now()).toISOString(),
  });

  async function route(req, res) {
    const url = new URL(req.url, 'http://x');
    const p = url.pathname, ip = ipOf(req);
    if (req.method === 'OPTIONS') return json(req, res, originOk(req.headers.origin) ? 204 : 403, null);
    if (signal.http(req, res, url)) return;
    if (p === '/healthz') return json(req, res, 200, { ok: true });
    if (p === '/readyz') { const ok = !shuttingDown && store.writable(); return json(req, res, ok ? 200 : 503, { ok }); }
    if (p === '/status.json') return json(req, res, 200, statusDoc());
    if (STATIC[p]) {
      const [file, type] = STATIC[p];
      res.writeHead(200, { ...sec, 'cache-control': 'no-cache', 'content-type': type, 'content-security-policy': "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'" });
      return res.end(file);
    }
    if (p === '/metrics') {
      if (!adminOk(req)) { log.audit('admin.refused', { net: netOf(ip) }); return json(req, res, 401, null); }
      res.writeHead(200, { ...sec, 'content-type': 'text/plain; version=0.0.4' });
      const g = { ...signal.stats(), ...(push ? push.stats() : {}), ...devices.stats(), uptime_seconds: Math.round((Date.now() - metrics.t0) / 1000), heap_bytes: process.memoryUsage().heapUsed, rss_bytes: process.memoryUsage().rss, turn_up: health.turn === true ? 1 : 0 };
      return res.end(metrics.text(g));
    }
    if (!p.startsWith('/v1/')) return json(req, res, 404, null);
    if (req.headers.origin && !originOk(req.headers.origin)) { metrics.inc('api_refused_origin'); return json(req, res, 403, null); }
    if (!perIp.hit(ip)) { metrics.inc('api_limited'); return json(req, res, 429, null); }
    if (p === '/v1' || p === '/v1/') return json(req, res, 200, { api: 1, ice: cfg.ice.provider !== 'none', push: !!(push && push.vapid), ntfy: !!(push && cfg.push.ntfyBase), apns: !!(push && push.apns), fcm: !!(push && push.fcm) });
    if (req.method !== 'POST' && !(req.method === 'GET' && p === '/v1/push/key')) return json(req, res, 405, null);
    let raw;
    try { raw = req.method === 'POST' ? await readBody(req) : Buffer.alloc(0); } catch (e) { return json(req, res, e.code || 400, null); }
    let body = null;
    if (raw.length) { try { body = JSON.parse(raw.toString('utf8')); } catch (e) { return json(req, res, 400, { why: 'json' }); } }

    if (p === '/v1/ice') {
      const v = await signed(req, raw, 'ice', '');
      if (!v.ok) { metrics.inc('ice_refused'); log.audit('ice.refused', { why: v.why, net: netOf(ip) }); return json(req, res, 401, { why: 'auth' }); }
      if (!iceKey.hit(v.kid) || !iceIp.hit(ip)) { metrics.inc('ice_limited'); return json(req, res, 429, { why: 'limit' }); }
      return json(req, res, 200, await ice.issue(v.kid));
    }
    if (p === '/v1/devices') {
      const v = await signed(req, raw, 'register');
      if (!v.ok) { log.audit('devices.refused', { why: v.why, net: netOf(ip) }); return json(req, res, 401, { why: 'auth' }); }
      const [c, o] = body && body.remove === true ? devices.unregister(v.kid) : devices.register(v.kid, body);
      return json(req, res, c, o);
    }
    if (p.startsWith('/v1/push/')) {
      if (!push) return json(req, res, 404, { why: 'off' });
      if (p === '/v1/push/key') return json(req, res, push.vapid ? 200 : 404, { key: cfg.push.vapidPublic });
      if (p === '/v1/push/sub') {
        const v = await signed(req, raw, 'push-sub');
        if (!v.ok) { log.audit('push.sub_refused', { why: v.why, net: netOf(ip) }); return json(req, res, 401, { why: 'auth' }); }
        const [c, o] = push.subscribe(v.kid, body); return json(req, res, c, o);
      }
      if (p === '/v1/push/unsub') {
        if (body && typeof body.cap === 'string') { const [c] = push.unsubscribeByCap(body.cap); return json(req, res, c, null); }
        const v = await signed(req, raw, 'push-del', body && typeof body.sid === 'string' ? body.sid : '');
        if (!v.ok) return json(req, res, 401, { why: 'auth' });
        const [c] = push.unsubscribeByDevice(v.kid, body.sid); return json(req, res, c, null);
      }
      if (p === '/v1/push/send') { const [c, o] = await push.send(body); return json(req, res, c, o); }
      if (p === '/v1/push/rcpt') { const [c] = push.receipt(body); return json(req, res, c, null); }
      if (p === '/v1/push/state') { const [c, o] = push.status(body); return json(req, res, c, o); }
      if (p === '/v1/push/watch') { const [c, o] = push.watch(body); return json(req, res, c, o); }
    }
    return json(req, res, 404, null);
  }

  const server = createServer({ requestTimeout: 15000, headersTimeout: 10000, maxHeaderSize: 8192 }, (req, res) => {
    route(req, res).catch(e => { log.error('http.error', { msg: String(e && e.message).slice(0, 80) }); try { json(req, res, 500, null); } catch (x) { /* sent */ } });
  });
  server.keepAliveTimeout = 5000;
  server.on('upgrade', (req, socket, head) => {
    const url = new URL(req.url, 'http://x');
    socket.on('error', () => {});
    if (!signal.matches(url)) { socket.destroy(); return; }
    signal.upgrade(req, socket, head, url, originOk(req.headers.origin));
  });

  async function probe() {
    if (cfg.ice.probe) { const ms = await stunProbe(cfg.ice.probe); health.turn = ms != null; health.turnMs = ms; metrics.inc(ms != null ? 'turn_probe_ok' : 'turn_probe_fail'); }
    health.checkedAt = Date.now();
  }
  const prober = setInterval(probe, 30000); prober.unref?.();

  return {
    server, store, signal, push, ice, devices, metrics, health, probe,
    listen: () => new Promise(r => server.listen(cfg.port, cfg.host, () => { probe(); r(server.address()); })),
    async close() {
      if (shuttingDown) return; shuttingDown = true;
      clearInterval(prober);
      server.close();
      await signal.drain();
      if (push) { clearInterval(push.sweeper); push.apns?.close(); push.fcm?.close(); }
      store.flush();
      server.closeAllConnections?.();
    },
  };
}
