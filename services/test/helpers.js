import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from 'node:http';
import { createECDH, randomBytes, createPublicKey, verify as cverify } from 'node:crypto';
import WebSocket from 'ws';
import { loadConfig } from '../src/config.js';
import { createServices } from '../src/server.js';
import { makeToken, newDeviceKey } from '../src/auth.js';
import { generateVapidKeys, decrypt } from '../src/webpush.js';

export const APP = 'http://127.0.0.1:8080';

export function logSink() {
  const lines = [];
  return { lines, out: { write: s => { lines.push(s); return true; } } };
}

export async function start(env = {}, opts = {}) {
  const dataDir = env.DATA_DIR || mkdtempSync(join(tmpdir(), 'lullo-svc-'));
  const vk = generateVapidKeys();
  const cfg = loadConfig({
    PORT: '0', DATA_DIR: dataDir, APP_ORIGINS: APP, LOG_LEVEL: 'debug',
    PUSH: '1', VAPID_PUBLIC_KEY: vk.publicKey, VAPID_PRIVATE_KEY: vk.privateKey, VAPID_SUBJECT: 'mailto:ops@example.invalid',
    PUSH_HOSTS: 'localhost,127.0.0.1', ...env,
  });
  const sink = logSink();
  const { makeLogger } = await import('../src/log.js');
  const svc = createServices(cfg, { log: makeLogger('debug', sink.out), ...opts });
  const addr = await svc.listen();
  const base = `http://127.0.0.1:${addr.port}`;
  return { svc, cfg, base, port: addr.port, dataDir, logs: sink.lines, vapid: vk };
}

export async function device() { return newDeviceKey(); }

export async function token(kp, base, purpose, subject = '', ts) {
  return makeToken(kp, { purpose, audience: base, subject, ts });
}

// Connect like the PeerJS client does. Resolves { ws, msgs, next(type) }.
export function peer(base, id, tok, { origin = APP, key = 'lullo' } = {}) {
  const url = `${base.replace('http', 'ws')}/signal/peerjs?key=${key}&id=${encodeURIComponent(id)}&token=${tok}&version=1.5.5`;
  const ws = new WebSocket(url, { headers: origin ? { origin } : {} });
  const msgs = []; const waiters = [];
  ws.on('message', d => { const m = JSON.parse(d.toString()); msgs.push(m); for (const w of [...waiters]) if (w.f(m)) { waiters.splice(waiters.indexOf(w), 1); w.r(m); } });
  const closed = new Promise(r => ws.on('close', (code, reason) => r({ code, reason: reason.toString() })));
  ws.on('error', () => {});
  const next = (type, ms = 3000) => {
    const hit = msgs.find(m => m.type === type);
    if (hit) { msgs.splice(msgs.indexOf(hit), 1); return Promise.resolve(hit); }
    return new Promise((r, j) => {
      const w = { f: m => m.type === type, r: m => { msgs.splice(msgs.indexOf(m), 1); clearTimeout(t); r(m); } };
      const t = setTimeout(() => { waiters.splice(waiters.indexOf(w), 1); j(new Error('timeout waiting for ' + type)); }, ms);
      waiters.push(w);
    });
  };
  const send = m => ws.send(JSON.stringify(m));
  const opened = new Promise((r, j) => { ws.on('open', r); ws.on('unexpected-response', (q, res) => j(Object.assign(new Error('http ' + res.statusCode), { status: res.statusCode }))); });
  return { ws, msgs, next, send, closed, opened };
}

export async function api(base, path, { body, auth, method = 'POST', origin = APP, raw } = {}) {
  const headers = { 'content-type': 'application/json' };
  if (origin) headers.origin = origin;
  if (auth) headers.authorization = 'Lullo ' + auth;
  const r = await fetch(base + path, { method, headers, body: raw ?? (body === undefined ? undefined : JSON.stringify(body)) });
  const text = await r.text();
  let json = null; try { json = text ? JSON.parse(text) : null; } catch (e) { json = text; }
  return { status: r.status, json, headers: r.headers };
}

// A local stand-in for a browser push service: records each request, decrypts it with the subscriber's
// keys and checks the VAPID signature.
export async function fakePushService(answer = () => 201) {
  const ua = createECDH('prime256v1'); ua.generateKeys();
  const authSecret = randomBytes(16);
  const got = [];
  const srv = createServer((req, res) => {
    const parts = []; req.on('data', d => parts.push(d));
    req.on('end', () => {
      const body = Buffer.concat(parts);
      let payload = null, vapidOk = false, claims = null;
      try { payload = JSON.parse(decrypt(body, ua.getPrivateKey(), ua.getPublicKey(), authSecret).toString()); } catch (e) { payload = { error: e.message }; }
      try {
        const m = /^vapid t=([^.]+)\.([^.]+)\.([^,]+), k=(.+)$/.exec(req.headers.authorization);
        claims = JSON.parse(Buffer.from(m[2], 'base64url').toString());
        const pub = Buffer.from(m[4], 'base64url');
        const key = createPublicKey({ key: { kty: 'EC', crv: 'P-256', x: pub.subarray(1, 33).toString('base64url'), y: pub.subarray(33).toString('base64url') }, format: 'jwk' });
        vapidOk = cverify('SHA256', Buffer.from(`${m[1]}.${m[2]}`), { key, dsaEncoding: 'ieee-p1363' }, Buffer.from(m[3], 'base64url'));
      } catch (e) { vapidOk = false; }
      got.push({ headers: req.headers, payload, vapidOk, claims, size: body.length, path: req.url });
      res.writeHead(answer(got.length)).end();
    });
  });
  await new Promise(r => srv.listen(0, '127.0.0.1', r));
  srv.unref(); // a test that fails during setup must not leave this server holding the test process open
  const port = srv.address().port;
  return {
    got, close: () => new Promise(r => srv.close(r)),
    sub: (path = '/push/' + randomBytes(6).toString('hex')) => ({ endpoint: `http://127.0.0.1:${port}${path}`, keys: { p256dh: ua.getPublicKey().toString('base64url'), auth: authSecret.toString('base64url') } }),
  };
}

export const sleep = ms => new Promise(r => setTimeout(r, ms));
export { createHash } from 'node:crypto';
