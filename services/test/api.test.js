import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { createHmac, createHash } from 'node:crypto';
import { start, device, token, api, fakePushService, sleep, APP } from './helpers.js';
import { coturnCreds } from '../src/ice.js';
import { loadConfig } from '../src/config.js';

const SECRET = 'x'.repeat(40), SECRET2 = 'y'.repeat(40);
const bodyHash = b => createHash('sha256').update(JSON.stringify(b)).digest('base64url');

test('ICE: coturn credentials are short-lived, HMAC-signed and only for signed requests', async () => {
  const { svc, base } = await start({ TURN_PROVIDER: 'coturn', TURN_SECRETS: `${SECRET},${SECRET2}`, TURN_URLS: 'turn:127.0.0.1:3478?transport=udp', STUN_URLS: 'stun:127.0.0.1:3478', TURN_TTL: '3600', TURN_PER_DEVICE_HOUR: '3' });
  try {
    const k = await device();
    assert.equal((await api(base, '/v1/ice', { body: {} })).status, 401, 'no token');
    const r = await api(base, '/v1/ice', { raw: '', auth: await token(k, base, 'ice', '') });
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('cache-control'), 'no-store');
    const turn = r.json.iceServers.find(s => s.username);
    const [exp, label] = turn.username.split(':');
    assert.ok(Math.abs(Number(exp) - (Date.now() / 1000 + 3600)) < 5, 'expires in TURN_TTL');
    assert.equal(label.length, 16, 'labelled with the device id, for per-device quotas in coturn');
    assert.equal(turn.credential, createHmac('sha1', SECRET).update(turn.username).digest('base64'), 'signed with the first secret');
    assert.deepEqual(r.json.iceServers[0], { urls: ['stun:127.0.0.1:3478'] });
    // a token for another purpose is refused
    assert.equal((await api(base, '/v1/ice', { raw: '', auth: await token(k, base, 'signal', '') })).status, 401);
    // per-device limit
    await api(base, '/v1/ice', { raw: '', auth: await token(k, base, 'ice', '') });
    await api(base, '/v1/ice', { raw: '', auth: await token(k, base, 'ice', '') });
    assert.equal((await api(base, '/v1/ice', { raw: '', auth: await token(k, base, 'ice', '') })).status, 429);
    // a foreign page can't ask
    assert.equal((await api(base, '/v1/ice', { raw: '', auth: await token(await device(), base, 'ice', ''), origin: 'https://evil.example' })).status, 403);
  } finally { await svc.close(); }
});

test('ICE: relay off (budget switch) or daily cap hands out STUN only', async () => {
  const off = await start({ TURN_PROVIDER: 'coturn', TURN_SECRETS: SECRET, TURN_URLS: 'turn:x:3478', STUN_URLS: 'stun:x:3478', TURN_RELAY: 'off' });
  try {
    const r = await api(off.base, '/v1/ice', { raw: '', auth: await token(await device(), off.base, 'ice', '') });
    assert.equal(r.json.relay, false);
    assert.ok(r.json.iceServers.every(s => !s.username));
    assert.equal((await api(off.base, '/status.json', { method: 'GET' })).json.relay, 'paused');
  } finally { await off.svc.close(); }
  const cap = await start({ TURN_PROVIDER: 'coturn', TURN_SECRETS: SECRET, TURN_URLS: 'turn:x:3478', TURN_MAX_PER_DAY: '1' });
  try {
    const a = await api(cap.base, '/v1/ice', { raw: '', auth: await token(await device(), cap.base, 'ice', '') });
    const b = await api(cap.base, '/v1/ice', { raw: '', auth: await token(await device(), cap.base, 'ice', '') });
    assert.equal(a.json.relay, true); assert.equal(b.json.relay, false);
  } finally { await cap.svc.close(); }
});

test('ICE: Cloudflare Realtime TURN through a local stand-in; the API token stays on the server', async () => {
  const seen = [];
  let fail = false;
  const cf = createServer((req, res) => {
    let b = ''; req.on('data', d => b += d); req.on('end', () => {
      seen.push({ url: req.url, auth: req.headers.authorization, body: JSON.parse(b) });
      if (fail) return res.writeHead(500).end();
      res.writeHead(201, { 'content-type': 'application/json' }).end(JSON.stringify({ iceServers: [{ urls: ['stun:stun.cloudflare.com:3478', 'stun:stun.cloudflare.com:53'] }, { urls: ['turn:turn.cloudflare.com:3478?transport=udp', 'turn:turn.cloudflare.com:53?transport=udp', 'turns:turn.cloudflare.com:443?transport=tcp'], username: 'u1', credential: 'c1' }] }));
    });
  });
  await new Promise(r => cf.listen(0, '127.0.0.1', r)); cf.unref();
  const { svc, base } = await start({ TURN_PROVIDER: 'cloudflare', CF_TURN_KEY_ID: 'key123', CF_TURN_API_TOKEN: 'secret-api-token', CF_TURN_API_BASE: `http://127.0.0.1:${cf.address().port}/v1`, TURN_TTL: '7200' });
  try {
    const r = await api(base, '/v1/ice', { raw: '', auth: await token(await device(), base, 'ice', '') });
    assert.equal(seen[0].url, '/v1/turn/keys/key123/credentials/generate-ice-servers');
    assert.equal(seen[0].auth, 'Bearer secret-api-token');
    assert.deepEqual(seen[0].body, { ttl: 7200 });
    assert.ok(!JSON.stringify(r.json).includes('secret-api-token'));
    const urls = r.json.iceServers.flatMap(s => s.urls);
    assert.ok(urls.length === 3 && urls.every(u => !/:53(\?|$)/.test(u)), 'port 53 dropped');
    fail = true;
    const d = await api(base, '/v1/ice', { raw: '', auth: await token(await device(), base, 'ice', '') });
    assert.equal(d.json.relay, false); assert.equal(d.json.degraded, true);
  } finally { await svc.close(); cf.close(); }
});

test('coturn credential format matches the TURN REST API', () => {
  const c = coturnCreds('s3cret-s3cret-s3cret-s3cret-s3cret', 'dev', 60, 1700000000000);
  assert.equal(c.username, '1700000060:dev');
  assert.equal(c.credential, createHmac('sha1', 's3cret-s3cret-s3cret-s3cret-s3cret').update('1700000060:dev').digest('base64'));
});

async function subscribe(base, k, sub) {
  return api(base, '/v1/push/sub', { body: sub, auth: await token(k, base, 'push-sub', bodyHash(sub)) });
}

test('Web Push: subscribe (signed), send fixed texts encrypted with VAPID, receipts, dedupe, revoke', async () => {
  const fake = await fakePushService();
  const { svc, base, logs } = await start();
  try {
    const k = await device();
    const sub = fake.sub();
    assert.equal((await api(base, '/v1/push/sub', { body: sub })).status, 401);
    const s = await subscribe(base, k, sub);
    assert.equal(s.status, 200);
    assert.match(s.json.cap, /^[A-Za-z0-9_-]{16}\.[A-Za-z0-9_-]{32}$/);
    // a token signed for another body is refused
    const other = fake.sub('/push/other');
    assert.equal((await api(base, '/v1/push/sub', { body: other, auth: await token(k, base, 'push-sub', bodyHash(sub)) })).status, 401);
    const r = await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'ev1' } });
    assert.deepEqual(r.json, { r: 'accepted', s: 201 });
    const g = fake.got[0];
    assert.equal(g.vapidOk, true, 'VAPID signature verifies');
    assert.equal(g.claims.aud, new URL(sub.endpoint).origin);
    assert.ok(g.claims.exp - Date.now() / 1000 <= 24 * 3600);
    assert.equal(g.headers['content-encoding'], 'aes128gcm');
    assert.equal(g.headers.ttl, '300'); assert.equal(g.headers.urgency, 'high'); assert.equal(g.headers.topic, 'lullo-cry');
    assert.equal(g.payload.b, 'Crying in the nursery');
    assert.deepEqual(Object.keys(g.payload).sort(), ['b', 'e', 'k', 'r', 't', 'x']);
    assert.ok(g.payload.x > Date.now(), 'carries an expiry');
    // accepted is not received
    let st = await api(base, '/v1/push/state', { body: { cap: s.json.cap, e: 'ev1' } });
    assert.equal(st.json.accepted, true); assert.equal(st.json.received, false);
    assert.equal((await api(base, '/v1/push/rcpt', { body: { r: g.payload.r } })).status, 204);
    st = await api(base, '/v1/push/state', { body: { cap: s.json.cap, e: 'ev1' } });
    assert.equal(st.json.received, true, 'the service worker receipt marks it received');
    // the same event again is a duplicate, not a second notification
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'ev1' } })).json.r, 'duplicate');
    assert.equal(fake.got.length, 1);
    // free text, unknown kinds, wrong capability
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'custom', e: 'ev2', b: 'hello' } })).status, 400);
    // change the last character to a different one (replacing it with a fixed letter matched the real one 1 time in 64)
    const forged = s.json.cap.slice(0, -1) + (s.json.cap.endsWith('A') ? 'B' : 'A');
    assert.notEqual(forged, s.json.cap);
    assert.equal((await api(base, '/v1/push/send', { body: { cap: forged, k: 'cry', e: 'ev3' } })).status, 404);
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap + '.x', k: 'cry', e: 'ev3' } })).status, 404);
    // another device can't remove it; its own device can
    const sid = s.json.cap.split('.')[0];
    const thief = await device();
    await api(base, '/v1/push/unsub', { body: { sid }, auth: await token(thief, base, 'push-del', sid) });
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'test', e: 'ev4' } })).json.r, 'accepted');
    assert.equal((await api(base, '/v1/push/unsub', { body: { sid }, auth: await token(k, base, 'push-del', sid) })).status, 204);
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'ev5' } })).status, 404, 'revoked');
    const all = logs.join('');
    assert.ok(!all.includes(s.json.cap) && !all.includes(sub.endpoint) && !all.includes(sub.keys.auth), 'nothing secret in the logs');
  } finally { await svc.close(); await fake.close(); }
});

test('Web Push: the nursery can revoke with the capability; 410 from the push service deletes it', async () => {
  let code = 201;
  const fake = await fakePushService(() => code);
  const { svc, base } = await start();
  try {
    const k = await device();
    const a = await subscribe(base, k, fake.sub('/a'));
    assert.equal((await api(base, '/v1/push/unsub', { body: { cap: a.json.cap } })).status, 204);
    assert.equal((await api(base, '/v1/push/send', { body: { cap: a.json.cap, k: 'cry', e: 'x1' } })).status, 404);
    const b = await subscribe(base, k, fake.sub('/b'));
    code = 410;
    assert.equal((await api(base, '/v1/push/send', { body: { cap: b.json.cap, k: 'cry', e: 'x2' } })).json.r, 'gone');
    assert.equal((await api(base, '/v1/push/send', { body: { cap: b.json.cap, k: 'cry', e: 'x3' } })).status, 404);
    code = 500;
    const c = await subscribe(base, k, fake.sub('/c'));
    assert.equal((await api(base, '/v1/push/send', { body: { cap: c.json.cap, k: 'cry', e: 'x4' } })).json.r, 'failed');
  } finally { await svc.close(); await fake.close(); }
});

test('Web Push: only real push services are accepted as endpoints (no SSRF), with per-device limits', async () => {
  const fake = await fakePushService();
  const { svc, base } = await start({ PUSH_HOSTS: 'fcm.googleapis.com,.push.apple.com', PUSH_MAX_PER_DEVICE: '2' });
  try {
    const k = await device(), keys = fake.sub().keys;
    for (const ep of ['http://127.0.0.1:1/x', 'https://169.254.169.254/latest', 'https://evil.example/push', 'https://fcm.googleapis.com.evil.example/x',
      'https://user:pw@fcm.googleapis.com/x', 'https://fcm.googleapis.com:8443/x', 'file:///etc/passwd', 'javascript:alert(1)']) {
      assert.equal((await subscribe(base, k, { endpoint: ep, keys })).status, 400, ep);
    }
    assert.equal((await subscribe(base, k, { endpoint: 'https://fcm.googleapis.com/fcm/send/abc', keys })).status, 200);
    assert.equal((await subscribe(base, k, { endpoint: 'https://web.push.apple.com/QABC', keys })).status, 200);
    assert.equal((await subscribe(base, k, { endpoint: 'https://fcm.googleapis.com/fcm/send/def', keys })).status, 429);
    assert.equal((await subscribe(base, k, { endpoint: 'https://fcm.googleapis.com/fcm/send/ghi', keys: { p256dh: 'AAAA', auth: 'BBBB' } })).status, 400);
  } finally { await svc.close(); await fake.close(); }
});

test('Web Push: a stopped nursery watch sends one "lost" alert', async () => {
  const fake = await fakePushService();
  const { svc, base } = await start();
  try {
    const s = await subscribe(base, await device(), fake.sub());
    assert.equal((await api(base, '/v1/push/watch', { body: { cap: s.json.cap, s: 5 } })).status, 400, 'at least 30 s');
    assert.equal((await api(base, '/v1/push/watch', { body: { cap: s.json.cap, s: 30 } })).status, 204);
    // pretend 30 s passed without a renewal
    const sid = s.json.cap.split('.')[0];
    const w = svc.push.watches.get(sid); w.until = Date.now() - 1; svc.push.watches.set(sid, w);
    await svc.push.sweep(); await svc.push.sweep();
    assert.equal(fake.got.length, 1);
    assert.equal(fake.got[0].payload.k, 'lost');
    // stopping cleanly sends nothing
    await api(base, '/v1/push/watch', { body: { cap: s.json.cap, s: 30 } });
    await api(base, '/v1/push/watch', { body: { cap: s.json.cap, s: 0 } });
    await svc.push.sweep();
    assert.equal(fake.got.length, 1);
    // one request renews every phone's watch; unknown capabilities in the list are skipped; at most 12
    const s2 = await subscribe(base, await device(), fake.sub());
    assert.equal((await api(base, '/v1/push/watch', { body: { caps: [s.json.cap, s2.json.cap, 'A'.repeat(16) + '.' + 'B'.repeat(32)], s: 60 } })).status, 204);
    assert.ok(svc.push.watches.get(sid) && svc.push.watches.get(s2.json.cap.split('.')[0]));
    assert.equal((await api(base, '/v1/push/watch', { body: { caps: Array(13).fill(s.json.cap), s: 60 } })).status, 400);
    assert.equal((await api(base, '/v1/push/watch', { body: { caps: ['nope'], s: 60 } })).status, 404);
  } finally { await svc.close(); await fake.close(); }
});

test('ntfy relay: the server publishes fixed texts to the phone\'s topic (ntfy.sh refuses browsers)', async () => {
  const got = [];
  const ntfy = createServer((req, res) => { let b = ''; req.on('data', d => b += d); req.on('end', () => { got.push({ h: req.headers, b: JSON.parse(b) }); res.writeHead(200).end('{}'); }); });
  await new Promise(r => ntfy.listen(0, '127.0.0.1', r)); ntfy.unref();
  const { svc, base } = await start({ VAPID_PUBLIC_KEY: '', NTFY_BASE: `http://127.0.0.1:${ntfy.address().port}`, NTFY_TOKEN: 'tk_secret' });
  try {
    const k = await device();
    assert.equal((await subscribe(base, k, { ntfy: 'not-a-topic' })).status, 400);
    const topic = 'lullo-' + 'a'.repeat(26);
    const s = await subscribe(base, k, { ntfy: topic });
    assert.equal(s.status, 200);
    const r = await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'n1' } });
    assert.equal(r.json.r, 'accepted');
    assert.deepEqual(got[0].b, { topic, title: 'Lullo', message: 'Crying in the nursery', priority: 5, tags: ['baby'] });
    assert.equal(got[0].h.origin, undefined, 'no browser Origin');
    assert.equal(got[0].h.authorization, 'Bearer tk_secret');
    const st = await api(base, '/v1/push/state', { body: { cap: s.json.cap, e: 'n1' } });
    assert.equal(st.json.received, false, 'ntfy gives no receipts');
    assert.equal(st.json.ch, 'ntfy');
    assert.equal((await api(base, '/v1/push/key', { method: 'GET' })).status, 404, 'no VAPID key configured');
    // a subscription in use doesn't expire: each delivered alert moves its expiry to subDays after now
    const sid = s.json.cap.split('.')[0], before = svc.push.subs.get(sid).exp;
    await new Promise(r => setTimeout(r, 20));
    assert.equal((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'n2' } })).json.r, 'accepted');
    assert.ok(svc.push.subs.get(sid).exp > before, 'expiry counts from the last use');
    // daily ntfy cap (anonymous ntfy.sh allows ~250 a day per address)
    svc.push.c.ntfyPerDay = 3; svc.push.ntfyDay.limit = 3;
    const rs = [];
    for (let i = 0; i < 4; i++) rs.push((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'rem', e: 'd' + i } })).status);
    assert.deepEqual(rs, [200, 200, 200, 429], 'three a day, then the cap');
    assert.equal(loadConfig({ NTFY_BASE: 'https://ntfy.sh' }).push.ntfyPerDay, 240, 'capped by default on anonymous ntfy.sh');
    assert.equal(loadConfig({ NTFY_BASE: 'https://ntfy.sh', NTFY_TOKEN: 'tk_x' }).push.ntfyPerDay, 0, 'a paid token lifts the default cap');
  } finally { await svc.close(); ntfy.close(); }
});

test('push: per-subscription hourly limit', async () => {
  const fake = await fakePushService();
  const { svc, base } = await start({ PUSH_PER_SUB_HOUR: '3' });
  try {
    const s = await subscribe(base, await device(), fake.sub());
    const rs = [];
    for (let i = 0; i < 5; i++) rs.push((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'fuss', e: 'f' + i } })).status);
    assert.deepEqual(rs, [200, 200, 200, 429, 429]);
  } finally { await svc.close(); await fake.close(); }
});

test('health, readiness, public status (no counts) and token-protected metrics', async () => {
  const { svc, base } = await start({ ADMIN_TOKEN: 'z'.repeat(40) });
  try {
    assert.equal((await api(base, '/healthz', { method: 'GET' })).status, 200);
    assert.equal((await api(base, '/readyz', { method: 'GET' })).status, 200);
    const s = (await api(base, '/status.json', { method: 'GET' })).json;
    assert.deepEqual(Object.keys(s).sort(), ['checked', 'env', 'notifications', 'relay', 'service', 'signalling', 'storage', 'v']);
    assert.equal((await api(base, '/metrics', { method: 'GET' })).status, 401);
    const m = await fetch(base + '/metrics', { headers: { authorization: 'Bearer ' + 'z'.repeat(40) } });
    assert.equal(m.status, 200);
    assert.match(await m.text(), /lullo_clients 0/);
    const page = await fetch(base + '/status');
    assert.match(page.headers.get('content-security-policy'), /default-src 'none'/);
    assert.match(await page.text(), /not a medical device/);
    assert.equal((await api(base, '/v1/nothing')).status, 404);
    assert.equal((await api(base, '/v1/push/send', { raw: 'x'.repeat(10000) })).status, 413);
    assert.equal((await api(base, '/v1/push/send', { raw: '{bad json' })).status, 400);
  } finally { await svc.close(); }
});

test('device registration: signed, validated, and never holds a push token', async () => {
  const { svc, base } = await start();
  try {
    const k = await device();
    const body = { platform: 'ios', app: '1.0.0' };
    assert.equal((await api(base, '/v1/devices', { body })).status, 401);
    const r = await api(base, '/v1/devices', { body, auth: await token(k, base, 'register', bodyHash(body)) });
    assert.equal(r.status, 200); assert.equal(r.json.api, 1);
    for (const bad of [{ platform: 'windows-phone' }, { platform: 'ios', push: { type: 'apns', token: 'a'.repeat(64) } }])
      assert.equal((await api(base, '/v1/devices', { body: bad, auth: await token(k, base, 'register', bodyHash(bad)) })).status, 400);
    assert.ok(!JSON.stringify([...svc.devices.devs.entries()]).includes('aaaa'));
  } finally { await svc.close(); }
});

test('configuration refuses unsafe production settings', () => {
  assert.throws(() => loadConfig({ LULLO_ENV: 'production' }), /PUBLIC_ORIGIN/);
  assert.throws(() => loadConfig({ LULLO_ENV: 'production', PUBLIC_ORIGIN: 'https://s.example', APP_ORIGINS: 'http://a.example' }), /https/);
  assert.throws(() => loadConfig({ TURN_PROVIDER: 'coturn', TURN_SECRETS: 'short', TURN_URLS: 'turn:x' }), /32/);
  assert.throws(() => loadConfig({ LULLO_ENV: 'staging', PUBLIC_ORIGIN: 'https://s.example', APP_ORIGINS: 'https://a.example', ADMIN_TOKEN: 'short' }), /ADMIN_TOKEN/);
  const ok = loadConfig({ LULLO_ENV: 'production', PUBLIC_ORIGIN: 'https://s.example', APP_ORIGINS: 'https://a.example' });
  assert.equal(ok.env, 'production');
  void APP; void sleep;
});

test('VAPID keys: generated private keys are always 32 bytes; a key saved without leading zeros still works', async () => {
  const { generateVapidKeys, Vapid } = await import('../src/webpush.js');
  let short = 0;
  for (let i = 0; i < 3000; i++) {
    const k = generateVapidKeys();
    assert.equal(Buffer.from(k.privateKey, 'base64url').length, 32);
    const d = Buffer.from(k.privateKey, 'base64url');
    if (d[0] === 0) {
      short++;
      // the form an older generator saved: leading zero dropped
      const v = new Vapid(k.publicKey, d.subarray(1).toString('base64url'), 'mailto:ops@example.org');
      assert.match(v.header('https://fcm.googleapis.com/fcm/send/x'), /^vapid t=/);
    }
    new Vapid(k.publicKey, k.privateKey, 'mailto:ops@example.org');
  }
  assert.ok(short > 0, 'some generated keys start with a zero byte (about 1 in 256), so padding was exercised');
});
