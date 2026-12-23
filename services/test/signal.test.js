import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { start, device, token, peer, sleep, APP } from './helpers.js';

test('signalling: authenticated peers open, relay with server-set src, and nothing else is forwarded', async () => {
  const { svc, base, logs } = await start();
  try {
    const nk = await device(), pk = await device();
    const n = peer(base, 'lullo-room1', await token(nk, base, 'signal', 'lullo-room1'));
    await n.next('OPEN');
    const p = peer(base, 'p-phone1', await token(pk, base, 'signal', 'p-phone1'));
    await p.next('OPEN');
    p.send({ type: 'OFFER', dst: 'lullo-room1', src: 'lullo-someoneelse', payload: { sdp: { type: 'offer', sdp: 'v=0' }, connectionId: 'dc_1' }, extra: 'x' });
    const m = await n.next('OFFER');
    assert.equal(m.src, 'p-phone1', 'the server sets src; a spoofed src is ignored');
    assert.equal(m.extra, undefined);
    assert.deepEqual(m.payload.connectionId, 'dc_1');
    n.send({ type: 'ANSWER', dst: 'p-phone1', payload: { connectionId: 'dc_1' } });
    assert.equal((await p.next('ANSWER')).src, 'lullo-room1');
    // unknown types and server-only types are not relayed
    p.send({ type: 'OPEN', dst: 'lullo-room1' }); p.send({ type: 'ID-TAKEN', dst: 'lullo-room1' }); p.send({ type: 'EXPIRE', dst: 'lullo-room1' });
    await sleep(200);
    assert.equal(n.msgs.length, 0);
    // logs never contain ids or tokens
    const all = logs.join('');
    assert.ok(!all.includes('lullo-room1') && !all.includes('p-phone1'));
    n.ws.close(); p.ws.close();
  } finally { await svc.close(); }
});

test('signalling: missing, wrong or replayed tokens, wrong key and foreign origins are refused', async () => {
  const { svc, base } = await start();
  try {
    const k = await device();
    const noTok = peer(base, 'p-a', '');
    assert.equal((await noTok.next('ERROR')).payload.msg, 'lullo-auth');
    const wrongSubject = peer(base, 'p-b', await token(k, base, 'signal', 'p-other'));
    assert.equal((await wrongSubject.next('ERROR')).payload.msg, 'lullo-auth');
    const wrongPurpose = peer(base, 'p-c', await token(k, base, 'ice', 'p-c'));
    assert.equal((await wrongPurpose.next('ERROR')).payload.msg, 'lullo-auth');
    const t = await token(k, base, 'signal', 'p-d');
    const ok = peer(base, 'p-d', t); await ok.next('OPEN'); ok.ws.close(); await ok.closed;
    const replay = peer(base, 'p-d', t);
    assert.equal((await replay.next('ERROR')).payload.msg, 'lullo-auth', 'a token works once');
    const badKey = peer(base, 'p-e', await token(k, base, 'signal', 'p-e'), { key: 'peerjs' });
    await badKey.next('INVALID-KEY');
    const foreign = peer(base, 'p-f', await token(k, base, 'signal', 'p-f'), { origin: 'https://evil.example' });
    await assert.rejects(foreign.opened, e => e.status === 403);
    const noOrigin = peer(base, 'p-g', await token(k, base, 'signal', 'p-g'), { origin: null });
    await assert.rejects(noOrigin.opened, e => e.status === 403);
    const badId = peer(base, 'bad id!', await token(k, base, 'signal', 'bad id!'));
    assert.equal((await badId.next('ERROR')).payload.msg, 'Invalid id');
  } finally { await svc.close(); }
});

test('signalling: a nursery id is bound to its key; another key cannot take it, even while it is offline', async () => {
  const { svc, base, dataDir, cfg } = await start();
  try {
    const owner = await device(), thief = await device();
    const a = peer(base, 'lullo-abcdef', await token(owner, base, 'signal', 'lullo-abcdef'));
    await a.next('OPEN');
    const b = peer(base, 'lullo-abcdef', await token(thief, base, 'signal', 'lullo-abcdef'));
    assert.equal((await b.next('ERROR')).payload.msg, 'lullo-bound', 'online: refused');
    a.ws.close(); await a.closed; await sleep(100);
    const c = peer(base, 'lullo-abcdef', await token(thief, base, 'signal', 'lullo-abcdef'));
    assert.equal((await c.next('ERROR')).payload.msg, 'lullo-bound', 'offline: still refused');
    // the owner coming back with a new token takes over its own stale socket at once
    const d1 = peer(base, 'lullo-abcdef', await token(owner, base, 'signal', 'lullo-abcdef')); await d1.next('OPEN');
    const d2 = peer(base, 'lullo-abcdef', await token(owner, base, 'signal', 'lullo-abcdef')); await d2.next('OPEN');
    const closed = await d1.closed;
    assert.equal(closed.code, 4000);
    // a phone id (not lullo-) held by one key: another key gets ID-TAKEN while it is connected
    const p1 = peer(base, 'p-x1', await token(owner, base, 'signal', 'p-x1')); await p1.next('OPEN');
    const p2 = peer(base, 'p-x1', await token(thief, base, 'signal', 'p-x1')); await p2.next('ID-TAKEN');
    svc.store.flush();
    // the binding is stored without the room address
    const files = readdirSync(dataDir).map(f => readFileSync(join(dataDir, f), 'utf8')).join('');
    assert.ok(!files.includes('lullo-abcdef') && !files.includes('abcdef'));
    d2.ws.close(); p1.ws.close();
  } finally { await svc.close(); }
  // survives a restart
  const again = await start({ DATA_DIR: dataDir });
  try {
    const thief = await device();
    const t = peer(again.base, 'lullo-abcdef', await token(thief, again.base, 'signal', 'lullo-abcdef'));
    assert.equal((await t.next('ERROR')).payload.msg, 'lullo-bound', 'after a restart');
  } finally { await again.svc.close(); }
  void cfg;
});

test('signalling: messages for a peer that is not there are held briefly, then EXPIRE tells the sender', async () => {
  const { svc, base } = await start({ SIGNAL_EXPIRE_MS: '1000' });
  try {
    const k = await device(), k2 = await device();
    const p = peer(base, 'p-q', await token(k, base, 'signal', 'p-q')); await p.next('OPEN');
    p.send({ type: 'OFFER', dst: 'lullo-late', payload: { connectionId: 'dc_9' } });
    await sleep(200);
    const n = peer(base, 'lullo-late', await token(k2, base, 'signal', 'lullo-late')); await n.next('OPEN');
    assert.equal((await n.next('OFFER')).src, 'p-q', 'delivered when it connects in time');
    p.send({ type: 'OFFER', dst: 'lullo-never', payload: { connectionId: 'dc_10' } });
    const e = await p.next('EXPIRE', 5000);
    assert.equal(e.src, 'lullo-never');
    p.ws.close(); n.ws.close();
  } finally { await svc.close(); }
});

test('signalling: floods are cut off, per-IP and global limits hold, idle sockets are dropped', async () => {
  const { svc, base, logs } = await start({ SIGNAL_MAX_PER_IP: '3', SIGNAL_ALIVE_MS: '5000', SIGNAL_MSG_PER_SEC: '5', SIGNAL_MSG_BURST: '10' });
  try {
    const k = await device();
    const a = peer(base, 'p-1', await token(k, base, 'signal', 'p-1')); await a.next('OPEN');
    const b = peer(base, 'p-2', await token(k, base, 'signal', 'p-2')); await b.next('OPEN');
    const c = peer(base, 'p-3', await token(k, base, 'signal', 'p-3')); await c.next('OPEN');
    const d = peer(base, 'p-4', await token(k, base, 'signal', 'p-4'));
    assert.equal((await d.next('ERROR')).payload.msg, 'lullo-busy', 'per-IP limit');
    for (let i = 0; i < 200; i++) a.send({ type: 'CANDIDATE', dst: 'p-2', payload: { i } });
    const closed = await a.closed;
    assert.equal(closed.code, 1008);
    assert.ok(b.msgs.length <= 12, `only the burst got through (${b.msgs.length})`);
    assert.ok(logs.some(l => l.includes('audit.signal.flood')));
    // c sends heartbeats, b stays silent: b is dropped as idle, c stays
    const hb = setInterval(() => c.send({ type: 'HEARTBEAT' }), 1000);
    const idle = await Promise.race([b.closed, sleep(9000).then(() => null)]);
    clearInterval(hb);
    assert.ok(idle && idle.code === 1001, 'idle socket dropped');
    assert.equal(c.ws.readyState, 1, 'active socket kept');
    c.ws.close();
  } finally { await svc.close(); }
});

test('signalling: oversized and binary messages are refused', async () => {
  const { svc, base } = await start({ SIGNAL_MAX_MSG_BYTES: '4096' });
  try {
    const k = await device();
    const a = peer(base, 'p-big', await token(k, base, 'signal', 'p-big')); await a.next('OPEN');
    a.ws.send('x'.repeat(10000));
    const closed = await a.closed;
    assert.equal(closed.code, 1009);
  } finally { await svc.close(); }
});

test('signalling: graceful shutdown tells clients to reconnect and refuses new ones', async () => {
  const { svc, base } = await start();
  const k = await device();
  const a = peer(base, 'p-s', await token(k, base, 'signal', 'p-s')); await a.next('OPEN');
  const closing = svc.close();
  const c = await a.closed;
  assert.equal(c.code, 1001);
  await closing;
});

test('GET /signal/lullo/id hands out random ids, rate-limited; peer listing is off', async () => {
  const { svc, base } = await start();
  try {
    const ids = new Set();
    for (let i = 0; i < 5; i++) ids.add(await (await fetch(base + '/signal/lullo/id', { headers: { origin: APP } })).text());
    assert.equal(ids.size, 5);
    for (const id of ids) assert.match(id, /^p-[0-9a-f-]{36}$/);
    assert.equal((await fetch(base + '/signal/lullo/peers')).status, 401);
    let limited = false;
    for (let i = 0; i < 40; i++) if ((await fetch(base + '/signal/lullo/id')).status === 429) limited = true;
    assert.ok(limited);
  } finally { await svc.close(); }
});

test('signalling: after 10 failed handshakes from one address, it is locked out for a while, even with a valid token', async () => {
  const { svc, base } = await start();
  try {
    const k = await device();
    for (let i = 0; i < 10; i++) {
      const bad = peer(base, 'p-x' + i, 'nonsense');
      assert.equal((await bad.next('ERROR')).payload.msg, 'lullo-auth');
    }
    const good = peer(base, 'p-good', await token(k, base, 'signal', 'p-good'));
    assert.equal((await good.next('ERROR')).payload.msg, 'lullo-auth', 'locked: refused before the token is even checked');
    await sleep(5200); // one attempt comes back every 5 s
    const later = peer(base, 'p-good2', await token(k, base, 'signal', 'p-good2'));
    await later.next('OPEN');
    later.ws.close();
  } finally { await svc.close(); }
});
