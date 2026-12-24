// APNs and FCM against local stand-ins that check what Apple and Google would check. No real push service is contacted.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http2 from 'node:http2';
import { createServer } from 'node:http';
import { createServer as createTcp, connect } from 'node:net';
import { createHash, generateKeyPairSync, verify } from 'node:crypto';
import { start, device, token, api } from './helpers.js';
import { loadConfig, redacted } from '../src/config.js';

const bodyHash = b => createHash('sha256').update(JSON.stringify(b)).digest('base64url');
const EC = generateKeyPairSync('ec', { namedCurve: 'prime256v1' }), RSA = generateKeyPairSync('rsa', { modulusLength: 2048 });
const P8 = EC.privateKey.export({ type: 'pkcs8', format: 'pem' });
const claimsOf = (t, pub, ec) => {
  const [h, c, s] = t.split('.');
  const ok = verify('sha256', Buffer.from(`${h}.${c}`), ec ? { key: pub, dsaEncoding: 'ieee-p1363' } : pub, Buffer.from(s, 'base64url'));
  return { ok, h: JSON.parse(Buffer.from(h, 'base64url')), c: JSON.parse(Buffer.from(c, 'base64url')) };
};

async function fakeApple() {
  const got = []; let answer = () => [200]; const sessions = new Set();
  const srv = http2.createServer();
  srv.on('session', s => { sessions.add(s); s.on('close', () => sessions.delete(s)); });
  srv.on('stream', (st, h) => { let b = ''; st.on('data', d => b += d); st.on('end', () => { const g = { path: h[':path'], h, body: JSON.parse(b) }; got.push(g); const [code, reason] = answer(g); if (code === 'hang') return; st.respond({ ':status': code }); st.end(reason ? JSON.stringify({ reason }) : ''); }); });
  await new Promise(r => srv.listen(0, '127.0.0.1', r));
  return { url: `http://127.0.0.1:${srv.address().port}`, got, sessions, set: f => answer = f, close: () => { for (const s of sessions) s.destroy(); return new Promise(r => srv.close(r)); } };
}
async function fakeGoogle() {
  const got = [], tokens = []; let answer = () => [200, { name: 'x' }];
  const srv = createServer((q, r) => { let b = ''; q.on('data', d => b += d); q.on('end', () => {
    const out = (c, j) => { r.writeHead(c, { 'content-type': 'application/json' }); r.end(JSON.stringify(j)); };
    if (q.url === '/token') { tokens.push(new URLSearchParams(b)); return out(200, { access_token: 'at' + tokens.length, expires_in: 3600 }); }
    const g = { url: q.url, auth: q.headers.authorization, body: JSON.parse(b) }; got.push(g); out(...answer(g)); }); });
  await new Promise(r => srv.listen(0, '127.0.0.1', r));
  return { url: `http://127.0.0.1:${srv.address().port}`, got, tokens, set: f => answer = f, close: () => { srv.closeAllConnections(); return new Promise(r => srv.close(r)); } };
}
const appleEnv = f => ({ APNS_KEY: P8, APNS_KEY_ID: 'ABCDE12345', APNS_TEAM_ID: 'TEAM123456', APNS_TOPIC: 'app.lullo', APNS_BASE: f.url, APNS_SANDBOX_BASE: f.url });
const googleEnv = f => ({ FCM_SERVICE_ACCOUNT: JSON.stringify({ project_id: 'lullo-test', client_email: 'push@lullo-test.example', private_key_id: 'kid1', private_key: RSA.privateKey.export({ type: 'pkcs8', format: 'pem' }) }), FCM_BASE: f.url, FCM_TOKEN_URL: f.url + '/token' });
const sub = async (base, k, body) => api(base, '/v1/push/sub', { body, auth: await token(k, base, 'push-sub', bodyHash(body)), origin: null });
const TOK = 'a1'.repeat(32), FTOK = 'fcm_Token:' + 'Z9-'.repeat(40);

test('APNs: signed subscription, provider token, fixed text, receipt, one connection', async () => {
  const f = await fakeApple(); const { svc, base, logs } = await start(appleEnv(f));
  try {
    const k = await device();
    assert.equal((await api(base, '/v1/push/sub', { body: { apns: TOK } })).status, 401);
    const s = await sub(base, k, { apns: TOK }); assert.equal(s.status, 200);
    assert.deepEqual((await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'cry', e: 'e1' } })).json, { r: 'accepted', s: 200 });
    const g = f.got[0], j = claimsOf(g.h.authorization.replace('bearer ', ''), EC.publicKey, true);
    assert.ok(j.ok); assert.deepEqual(j.h, { alg: 'ES256', kid: 'ABCDE12345', typ: 'JWT' }); assert.equal(j.c.iss, 'TEAM123456');
    assert.equal(g.path, '/3/device/' + TOK); assert.equal(g.h['apns-topic'], 'app.lullo'); assert.equal(g.h['apns-push-type'], 'alert'); assert.equal(g.h['apns-priority'], '10'); assert.equal(g.h['apns-collapse-id'], 'lullo-cry');
    assert.ok(Math.abs(Number(g.h['apns-expiration']) - Date.now() / 1000 - 300) < 5);
    assert.equal(g.body.aps.alert.body, 'Crying in the nursery'); assert.equal(g.body.aps['interruption-level'], 'time-sensitive'); assert.equal(g.body.aps['mutable-content'], 1);
    assert.deepEqual(Object.keys(g.body).sort(), ['aps', 'e', 'k', 'r', 'x'], 'nothing else leaves: no name, room or care detail');
    let st = (await api(base, '/v1/push/state', { body: { cap: s.json.cap, e: 'e1' } })).json;
    assert.equal(st.accepted, true); assert.equal(st.received, false, 'accepted by Apple is not received'); assert.equal(st.ch, 'apns');
    await api(base, '/v1/push/rcpt', { body: { r: g.body.r }, origin: null });
    st = (await api(base, '/v1/push/state', { body: { cap: s.json.cap, e: 'e1' } })).json; assert.equal(st.received, true);
    await api(base, '/v1/push/send', { body: { cap: s.json.cap, k: 'fuss', e: 'e2' } });
    assert.equal(f.got[1].h['apns-priority'], '5'); assert.equal(f.got[1].h.authorization, g.h.authorization, 'the provider token is reused'); assert.equal(f.sessions.size, 1);
    assert.ok(!logs.join('').includes(TOK), 'device tokens are never logged');
  } finally { await svc.close(); await f.close(); }
});

test('APNs: dead tokens are forgotten, temporary failures are not, a hung server times out', async () => {
  const f = await fakeApple(); const { svc, base } = await start({ ...appleEnv(f), PUSH_TIMEOUT_MS: '1000' });
  try {
    const k = await device(); let s = await sub(base, k, { apns: TOK });
    const send = (cap, e) => api(base, '/v1/push/send', { body: { cap, k: 'cry', e } }).then(r => r.json.r);
    f.set(() => [503, 'ServiceUnavailable']); assert.equal(await send(s.json.cap, 'a'), 'failed');
    f.set(() => [403, 'ExpiredProviderToken']); assert.equal(await send(s.json.cap, 'b'), 'failed');
    f.set(() => ['hang']); assert.equal(await send(s.json.cap, 'c'), 'failed');
    f.set(() => [200]); assert.equal(await send(s.json.cap, 'a'), 'accepted', 'a failed alert can be sent again');
    f.set(() => [410, 'Unregistered']); assert.equal(await send(s.json.cap, 'd'), 'gone'); assert.equal(await send(s.json.cap, 'e'), 'unknown');
    s = await sub(base, k, { apnsSandbox: TOK }); f.set(() => [400, 'BadDeviceToken']); assert.equal(await send(s.json.cap, 'f'), 'gone');
    // Apple closing the connection: the next alert opens a new one
    s = await sub(base, k, { apns: TOK }); f.set(() => [200]); assert.equal(await send(s.json.cap, 'g'), 'accepted'); for (const x of f.sessions) x.destroy(); await new Promise(r => setTimeout(r, 100));
    assert.equal(await send(s.json.cap, 'h'), 'accepted');
  } finally { await svc.close(); await f.close(); }
});

test('FCM: service-account sign-in once, high-priority data message, unregistered tokens forgotten', async () => {
  const f = await fakeGoogle(); const { svc, base, logs } = await start(googleEnv(f));
  try {
    const k = await device(), s = await sub(base, k, { fcm: FTOK }); assert.equal(s.status, 200);
    const send = (e, kind = 'cry') => api(base, '/v1/push/send', { body: { cap: s.json.cap, k: kind, e } }).then(r => r.json.r);
    assert.deepEqual(await Promise.all([send('1'), send('2', 'lost')]), ['accepted', 'accepted']);
    assert.equal(f.tokens.length, 1, 'one sign-in for concurrent alerts');
    const j = claimsOf(f.tokens[0].get('assertion'), RSA.publicKey, false);
    assert.ok(j.ok); assert.equal(j.c.scope, 'https://www.googleapis.com/auth/firebase.messaging'); assert.equal(j.c.iss, 'push@lullo-test.example');
    const g = f.got.find(x => x.body.message.data.k === 'cry'); assert.equal(g.url, '/v1/projects/lullo-test/messages:send'); assert.equal(g.auth, 'Bearer at1');
    assert.equal(g.body.message.token, FTOK); assert.equal(g.body.message.android.priority, 'HIGH'); assert.equal(g.body.message.android.ttl, '300s'); assert.deepEqual(Object.keys(g.body.message.data).sort(), ['e', 'k', 'r', 'x']);
    // an expired access token is renewed once
    let n = 0; f.set(() => n++ ? [200, {}] : [401, {}]); assert.equal(await send('3'), 'accepted'); assert.equal(f.tokens.length, 2);
    f.set(() => [500, {}]); assert.equal(await send('4'), 'failed');
    f.set(() => [404, { error: { details: [{ errorCode: 'UNREGISTERED' }] } }]); assert.equal(await send('5'), 'gone'); assert.equal(await send('6'), 'unknown');
    assert.ok(!logs.join('').includes(FTOK));
  } finally { await svc.close(); await f.close(); }
});

test('native tokens: refused when off or malformed, replaced when registered again, watched and revoked like web phones', async () => {
  const f = await fakeApple(); const off = await start(); const on = await start({ ...appleEnv(f), PUSH_MAX_PER_DEVICE: '2' });
  try {
    const k = await device();
    assert.equal((await sub(off.base, k, { apns: TOK })).status, 404); assert.equal((await sub(off.base, k, { fcm: FTOK })).status, 404); assert.equal((await sub(on.base, k, { fcm: FTOK })).status, 404);
    for (const bad of ['', 'x', 'A'.repeat(64), '../' + TOK, TOK + '\n', 5, null, { a: 1 }]) assert.equal((await sub(on.base, k, { apns: bad })).status, 400, String(bad));
    const a = await sub(on.base, k, { apns: TOK }), b = await sub(on.base, k, { apns: TOK }); assert.equal(on.svc.push.subs.size, 1);
    assert.equal((await api(on.base, '/v1/push/send', { body: { cap: a.json.cap, k: 'cry', e: 'z' } })).status, 404, 'the older capability stopped working');
    assert.equal((await api(on.base, '/v1/push/watch', { body: { cap: b.json.cap, s: 60 } })).status, 204);
    on.svc.push.watches.get(b.json.sid).until = Date.now() - 1; await on.svc.push.sweep(); assert.equal(f.got.at(-1).body.k, 'lost');
    await api(on.base, '/v1/push/unsub', { body: { cap: b.json.cap } }); assert.equal(on.svc.push.subs.size, 0);
    await sub(on.base, k, { apns: 'b'.repeat(64) }); await sub(on.base, k, { apns: 'c'.repeat(64) }); assert.equal((await sub(on.base, k, { apns: 'd'.repeat(64) })).status, 429);
  } finally { await off.svc.close(); await on.svc.close(); await f.close(); }
});

test('native push configuration: incomplete or unsafe settings refuse to start; keys are never printed', () => {
  const e = { PUSH: '1', NTFY_BASE: '', APNS_KEY: P8 };
  assert.throws(() => loadConfig(e), /APNs needs/);
  const good = { ...e, APNS_KEY_ID: 'ABCDE12345', APNS_TEAM_ID: 'TEAM123456', APNS_TOPIC: 'app.lullo' };
  const c = loadConfig(good); assert.ok(!JSON.stringify(redacted(c)).includes('PRIVATE KEY')); assert.equal(redacted(c).signal.key, 'lullo');
  assert.throws(() => loadConfig({ ...good, LULLO_ENV: 'production', PUBLIC_ORIGIN: 'https://a.example', APP_ORIGINS: 'https://b.example', APNS_BASE: 'http://x' }), /https/);
});

test('APNs: a connection that died silently is replaced, so the alert still arrives; a lost-nursery alert is tried again', async () => {
  const f = await fakeApple();
  // between Lullo and Apple: a relay that can stop passing data without closing, like a firewall that forgot the connection
  const pairs = []; let opened = 0;
  const relay = createTcp(c => { opened++; const u = connect(Number(new URL(f.url).port), '127.0.0.1'), p = { dead: false }; pairs.push(p); const pass = (a, b) => { a.on('data', d => { if (!p.dead) b.write(d); }); a.on('close', () => b.destroy()); a.on('error', () => {}); }; pass(c, u); pass(u, c); });
  await new Promise(r => relay.listen(0, '127.0.0.1', r));
  const { svc, base } = await start({ ...appleEnv({ url: `http://127.0.0.1:${relay.address().port}` }), PUSH_TIMEOUT_MS: '1000' });
  const send = async (cap, e, k = 'cry') => (await api(base, '/v1/push/send', { body: { cap, k, e } })).json.r;
  try {
    const s = await sub(base, await device(), { apns: TOK }), cap = s.json.cap;
    assert.equal(await send(cap, 'a'), 'accepted'); assert.equal(opened, 1);
    pairs.forEach(p => p.dead = true);
    assert.equal(await send(cap, 'b'), 'accepted', 'no answer: sent again on a new connection'); assert.equal(opened, 2); assert.equal(f.got.length, 2);
    // quiet for a while and dead: found by a ping, before the alert is trusted to it
    pairs.forEach(p => p.dead = true); for (const x of svc.push.apns.sessions.values()) x.usedAt -= 60000;
    assert.equal(await send(cap, 'c'), 'accepted'); assert.equal(opened, 3);
    // nobody but the server can repeat a "lost" alert, because the nursery is gone
    await api(base, '/v1/push/watch', { body: { cap, s: 60 } }); const w = () => svc.push.watches.get(s.json.sid), due = () => { const x = w(); x.until = Date.now() - 1; svc.push.watches.set(s.json.sid, x); };
    f.set(() => [503, 'ServiceUnavailable']); due(); await svc.push.sweep(); assert.equal(w().fired, false); f.set(() => [200]); const n = f.got.length; due(); await svc.push.sweep(); assert.equal(f.got.length, n + 1); assert.equal(f.got.at(-1).body.k, 'lost'); assert.equal(w().fired, true);
    f.set(() => [503, 'ServiceUnavailable']); await api(base, '/v1/push/watch', { body: { cap, s: 60 } }); for (let i = 0; i < 6; i++) { due(); await svc.push.sweep(); } assert.equal(f.got.length, n + 4, 'three tries, then it stops');
  } finally { await svc.close(); relay.close(); await f.close(); }
});
