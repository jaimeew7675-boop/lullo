// Local stand-in for a browser push service and an ntfy server (tests/infra.py). Records what Lullo's service sends,
// decrypts Web Push messages with the test subscription's keys and checks the VAPID signature.
//   GET /sub     -> a subscription (endpoint + keys) for the browser stub to return from pushManager.subscribe
//   POST /push/* -> a Web Push message (answers 201, or ?code= set by POST /mode)
//   POST /       -> an ntfy publish (JSON body)
//   GET /log     -> everything received
import { createServer } from 'node:http';
import { createECDH, randomBytes, createPublicKey, verify } from 'node:crypto';
import { decrypt } from '../../services/src/webpush.js';

const port = Number(process.argv[2] || 8799);
const ua = createECDH('prime256v1'); ua.generateKeys();
const auth = randomBytes(16);
const log = [];
let code = 201;
createServer((req, res) => {
  const parts = []; req.on('data', d => parts.push(d));
  req.on('end', () => {
    const body = Buffer.concat(parts), url = new URL(req.url, 'http://x');
    if (req.method === 'GET' && url.pathname === '/sub') {
      res.writeHead(200, { 'content-type': 'application/json' });
      return res.end(JSON.stringify({ endpoint: `http://127.0.0.1:${port}/push/${randomBytes(6).toString('hex')}`, keys: { p256dh: ua.getPublicKey().toString('base64url'), auth: auth.toString('base64url') } }));
    }
    if (req.method === 'GET' && url.pathname === '/log') { res.writeHead(200, { 'content-type': 'application/json' }); return res.end(JSON.stringify(log)); }
    if (req.method === 'POST' && url.pathname === '/mode') { code = Number(url.searchParams.get('code')) || 201; return res.writeHead(204).end(); }
    if (req.method === 'POST' && url.pathname.startsWith('/push/')) {
      let payload = null, vapidOk = false;
      try { payload = JSON.parse(decrypt(body, ua.getPrivateKey(), ua.getPublicKey(), auth).toString()); } catch (e) { payload = { error: e.message }; }
      try {
        const m = /^vapid t=([^.]+)\.([^.]+)\.([^,]+), k=(.+)$/.exec(req.headers.authorization);
        const pub = Buffer.from(m[4], 'base64url');
        const key = createPublicKey({ key: { kty: 'EC', crv: 'P-256', x: pub.subarray(1, 33).toString('base64url'), y: pub.subarray(33).toString('base64url') }, format: 'jwk' });
        vapidOk = verify('SHA256', Buffer.from(`${m[1]}.${m[2]}`), { key, dsaEncoding: 'ieee-p1363' }, Buffer.from(m[3], 'base64url'));
      } catch (e) { vapidOk = false; }
      log.push({ ch: 'webpush', at: Date.now(), path: url.pathname, ttl: req.headers.ttl, urgency: req.headers.urgency, topic: req.headers.topic, vapidOk, payload, answered: code });
      return res.writeHead(code).end();
    }
    if (req.method === 'POST' && url.pathname === '/') {
      let j = null; try { j = JSON.parse(body.toString()); } catch (e) { j = null; }
      log.push({ ch: 'ntfy', at: Date.now(), origin: req.headers.origin || null, body: j });
      res.writeHead(200, { 'content-type': 'application/json' }); return res.end('{"id":"x"}');
    }
    // stand-in for Google sign-in and Firebase Cloud Messaging (the native Android app's alerts)
    if (req.method === 'POST' && url.pathname === '/token') { res.writeHead(200, { 'content-type': 'application/json' }); return res.end('{"access_token":"test","expires_in":3600}'); }
    if (req.method === 'POST' && /^\/v1\/projects\/[a-z-]+\/messages:send$/.test(url.pathname)) {
      log.push({ ch: 'fcm', at: Date.now(), body: JSON.parse(body.toString()) });
      res.writeHead(200, { 'content-type': 'application/json' }); return res.end('{"name":"x"}');
    }
    res.writeHead(404).end();
  });
}).listen(port, '127.0.0.1', () => console.log('fake push on ' + port));
