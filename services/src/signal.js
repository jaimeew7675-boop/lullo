// Private signalling server. It speaks the PeerJS server protocol, so the app's vendored PeerJS 1.5.5
// client works unchanged, and adds what the public PeerJS cloud can't:
//
// - Authenticated connections: the WebSocket URL's `token` must be a fresh signed request (auth.js) for
//   purpose "signal" and subject = the peer id. Each token works once.
// - Peer-id ownership: an id that starts with "lullo-" (a nursery's room address) is bound to the first
//   device key that claims it (stored as an HMAC of the id, kept SIGNAL_BIND_DAYS after last use). Another
//   key can't take it, even while the nursery is offline (closes the id-squatting gap of the public cloud).
//   The same key reconnecting replaces its own stale socket at once (no "unavailable-id" wait).
// - The server sets `src` on every relayed message; clients can't spoof who a message is from.
// - Only OFFER, ANSWER, CANDIDATE and LEAVE are relayed, with size, rate and queue limits.
// - Origin check, per-IP and global connection limits, idle cleanup, graceful shutdown.
//
// It sees WebRTC offers and answers (network candidates, DTLS fingerprints), never media or the
// data-channel content (that is end-to-end DTLS between the devices).
import { WebSocketServer } from 'ws';
import { randomUUID } from 'node:crypto';
import { verifyToken } from './auth.js';
import { Buckets } from './store.js';
import { ref, netOf } from './log.js';

const ID_RE = /^[A-Za-z0-9]+(?:[ _-][A-Za-z0-9]+)*$/;
const RELAY = new Set(['OFFER', 'ANSWER', 'CANDIDATE', 'LEAVE']);
const DAY = 86400000;

export class Signal {
  constructor({ cfg, store, log, metrics, replay, ipOf, audienceOf }) {
    this.cfg = cfg; this.s = cfg.signal; this.log = log; this.metrics = metrics; this.replay = replay;
    this.ipOf = ipOf; this.audienceOf = audienceOf;
    this.binds = store.col('binds'); this.store = store;
    this.clients = new Map(); // id -> client
    this.perIp = new Map();
    this.queue = new Map(); // dst -> [{ m, at, src }]
    this.queued = 0;
    this.idLimit = new Buckets(0.5, 30); // GET /id per IP
    this.authFail = new Buckets(0.2, 10); // failed handshakes per IP before we stop verifying for a while
    this.draining = false;
    this.wss = new WebSocketServer({ noServer: true, maxPayload: this.s.maxMsg, perMessageDeflate: false });
    this.sweeper = setInterval(() => this.sweep(), 2000);
    this.sweeper.unref?.();
  }

  // HTTP: GET {path}lullo/id hands out a random id for phones; peer listing is never offered.
  http(req, res, url) {
    const p = this.s.path;
    if (url.pathname === p + this.s.key + '/id') {
      if (!this.idLimit.take(this.ipOf(req))) { this.metrics.inc('signal_id_limited'); res.writeHead(429).end(); return true; }
      res.writeHead(200, { 'content-type': 'text/plain', 'cache-control': 'no-store' }).end('p-' + randomUUID());
      return true;
    }
    if (url.pathname === p + this.s.key + '/peers') { res.writeHead(401).end(); return true; }
    if (url.pathname === p || url.pathname === p.slice(0, -1)) {
      res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' }).end(JSON.stringify({ name: 'Lullo signalling', v: 1 }));
      return true;
    }
    return false;
  }

  matches(url) { return url.pathname === this.s.path + 'peerjs'; }

  upgrade(req, socket, head, url, originOk) {
    if (this.draining) { socket.write('HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\n\r\n'); socket.destroy(); return; }
    if (!originOk) { this.metrics.inc('signal_refused_origin'); this.log.audit('signal.origin', { net: netOf(this.ipOf(req)) }); socket.write('HTTP/1.1 403 Forbidden\r\nConnection: close\r\n\r\n'); socket.destroy(); return; }
    this.wss.handleUpgrade(req, socket, head, ws => this.accept(ws, req, url));
  }

  refuse(ws, type, msg, why, req) {
    this.metrics.inc('signal_refused_' + why);
    if (why !== 'busy') this.log.audit('signal.refused', { why, net: netOf(this.ipOf(req)) });
    try { ws.send(JSON.stringify(msg ? { type, payload: { msg } } : { type })); } catch (e) { /* closed */ }
    ws.close(1008, why.slice(0, 20));
  }

  async accept(ws, req, url) {
    const ip = this.ipOf(req), q = url.searchParams;
    const id = q.get('id') || '', key = q.get('key'), token = q.get('token') || '';
    ws.on('error', () => {});
    if (key !== this.s.key) return this.refuse(ws, 'INVALID-KEY', null, 'key', req);
    if (!ID_RE.test(id) || id.length > 64) return this.refuse(ws, 'ERROR', 'Invalid id', 'id', req);
    if (this.clients.size >= this.s.maxClients) return this.refuse(ws, 'ERROR', 'lullo-busy', 'busy', req);
    if ((this.perIp.get(ip) || 0) >= this.s.maxPerIp) return this.refuse(ws, 'ERROR', 'lullo-busy', 'ip', req);
    if (this.authFail.left(ip) < 1) return this.refuse(ws, 'ERROR', 'lullo-auth', 'locked', req);
    const v = await verifyToken(token, { purpose: 'signal', audience: this.audienceOf(req), subject: id, replay: this.replay });
    if (!v.ok) { this.authFail.take(ip); return this.refuse(ws, 'ERROR', 'lullo-auth', 'auth-' + v.why, req); }
    if (ws.readyState !== 1) return;
    // nursery room addresses are bound to one device key
    if (id.startsWith('lullo-')) {
      const h = this.store.h(id), b = this.binds.get(h), today = Math.floor(Date.now() / DAY);
      if (b && b.k !== v.kid && today - b.d <= this.s.bindDays) return this.refuse(ws, 'ERROR', 'lullo-bound', 'bound', req);
      if (!b || b.k !== v.kid || b.d !== today) this.binds.set(h, { k: v.kid, d: today });
    }
    const old = this.clients.get(id);
    if (old) {
      if (old.kid !== v.kid) return this.refuse(ws, 'ID-TAKEN', null, 'taken', req);
      this.metrics.inc('signal_replaced');
      this.drop(old, 4000, 'replaced');
    }
    const c = { id, ws, ip, kid: v.kid, seen: Date.now(), bucket: new Buckets(this.s.rate, this.s.burst, 1), bad: 0 };
    this.clients.set(id, c);
    this.perIp.set(ip, (this.perIp.get(ip) || 0) + 1);
    this.metrics.inc('signal_connections_total');
    ws.on('message', (data, isBinary) => this.onMessage(c, data, isBinary));
    ws.on('close', () => this.gone(c));
    ws.send(JSON.stringify({ type: 'OPEN' }));
    const waiting = this.queue.get(id);
    if (waiting) {
      this.queue.delete(id); this.queued -= waiting.length;
      for (const w of waiting) this.send(c, w.m);
    }
  }

  onMessage(c, data, isBinary) {
    c.seen = Date.now();
    if (isBinary || !c.bucket.take('m')) {
      this.metrics.inc('signal_msg_limited');
      if (++c.bad > 50) { this.log.audit('signal.flood', { ref: ref(c.kid), net: netOf(c.ip) }); this.drop(c, 1008, 'rate'); }
      return;
    }
    let m;
    try { m = JSON.parse(data.toString('utf8')); } catch (e) { c.bad++; return; }
    if (!m || typeof m !== 'object' || typeof m.type !== 'string') { c.bad++; return; }
    if (m.type === 'HEARTBEAT') return;
    if (!RELAY.has(m.type) || typeof m.dst !== 'string' || !ID_RE.test(m.dst) || m.dst.length > 64) { c.bad++; this.metrics.inc('signal_msg_invalid'); return; }
    const out = { type: m.type, src: c.id, dst: m.dst, payload: m.payload && typeof m.payload === 'object' ? m.payload : undefined };
    this.metrics.inc('signal_msg_relayed');
    const d = this.clients.get(m.dst);
    if (d) return this.send(d, out);
    if (m.type === 'LEAVE') return;
    // destination not connected (yet): hold briefly, then tell the sender it expired (PeerJS behaviour)
    let qd = this.queue.get(m.dst);
    if (!qd) { if (this.queue.size >= 10000) return this.expire(c.id, m.dst); qd = []; this.queue.set(m.dst, qd); }
    if (qd.length >= 50 || this.queued >= 20000) { this.metrics.inc('signal_queue_full'); return; }
    qd.push({ m: out, at: Date.now(), src: c.id }); this.queued++;
  }

  send(c, m) { try { if (c.ws.readyState === 1) c.ws.send(JSON.stringify(m)); } catch (e) { /* closed */ } }

  expire(src, dst) { const c = this.clients.get(src); if (c) this.send(c, { type: 'EXPIRE', src: dst, dst: src }); }

  drop(c, code, why) {
    this.gone(c);
    try { c.ws.close(code, why); } catch (e) { /* closed */ }
    setTimeout(() => { try { c.ws.terminate(); } catch (e) { /* gone */ } }, 2000).unref?.();
  }

  gone(c) {
    if (c.done) return;
    c.done = true;
    if (this.clients.get(c.id) === c) this.clients.delete(c.id);
    const n = (this.perIp.get(c.ip) || 1) - 1;
    if (n <= 0) this.perIp.delete(c.ip); else this.perIp.set(c.ip, n);
  }

  sweep() {
    const now = Date.now();
    for (const c of this.clients.values()) if (now - c.seen > this.s.aliveMs) { this.metrics.inc('signal_idle_dropped'); this.drop(c, 1001, 'idle'); }
    for (const [dst, qd] of this.queue) {
      const keep = [];
      const told = new Set();
      for (const w of qd) {
        if (now - w.at < this.s.expireMs) keep.push(w);
        else if (!told.has(w.src) && w.m.type === 'OFFER') { told.add(w.src); this.expire(w.src, dst); }
      }
      this.queued -= qd.length - keep.length;
      if (keep.length) this.queue.set(dst, keep); else this.queue.delete(dst);
    }
    const today = Math.floor(now / DAY);
    if (now % 3600000 < 2000) for (const [h, b] of this.binds.entries()) if (today - b.d > this.s.bindDays) this.binds.del(h);
  }

  stats() { return { clients: this.clients.size, queued: this.queued, binds: this.binds.size }; }

  // Graceful shutdown: refuse new sockets, tell clients to reconnect (PeerJS reconnects; live calls keep
  // running peer to peer, see F26), then close.
  async drain(ms = 1500) {
    this.draining = true;
    clearInterval(this.sweeper);
    for (const c of [...this.clients.values()]) this.drop(c, 1001, 'restarting');
    await new Promise(r => setTimeout(r, Math.min(ms, 200)));
    this.wss.close();
  }
}
