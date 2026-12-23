import { test } from 'node:test';
import assert from 'node:assert/strict';
import { verifyToken, makeToken, newDeviceKey, ReplayCache, deviceId, SKEW } from '../src/auth.js';
import { webcrypto } from 'node:crypto';

const AUD = 'https://svc.example';

test('a fresh token for the right purpose, audience and subject is accepted once', async () => {
  const kp = await newDeviceKey(), replay = new ReplayCache();
  const t = await makeToken(kp, { purpose: 'signal', audience: AUD, subject: 'lullo-abc' });
  const v = await verifyToken(t, { purpose: 'signal', audience: AUD, subject: 'lullo-abc', replay });
  assert.equal(v.ok, true);
  const pk = Buffer.from(await webcrypto.subtle.exportKey('raw', kp.publicKey));
  assert.equal(v.kid, deviceId(pk));
  assert.equal(v.kid.length, 16);
  assert.deepEqual(await verifyToken(t, { purpose: 'signal', audience: AUD, subject: 'lullo-abc', replay }), { ok: false, why: 'replay' });
});

test('tokens are refused for another purpose, audience, subject, time or a tampered signature', async () => {
  const kp = await newDeviceKey();
  const t = await makeToken(kp, { purpose: 'signal', audience: AUD, subject: 'lullo-abc' });
  assert.equal((await verifyToken(t, { purpose: 'ice', audience: AUD, subject: 'lullo-abc' })).why, 'signature');
  assert.equal((await verifyToken(t, { purpose: 'signal', audience: 'https://other.example', subject: 'lullo-abc' })).why, 'signature');
  assert.equal((await verifyToken(t, { purpose: 'signal', audience: AUD, subject: 'lullo-abd' })).why, 'signature');
  const old = await makeToken(kp, { purpose: 'signal', audience: AUD, subject: 'x', ts: Date.now() - SKEW - 5000 });
  assert.equal((await verifyToken(old, { purpose: 'signal', audience: AUD, subject: 'x' })).why, 'time');
  const future = await makeToken(kp, { purpose: 'signal', audience: AUD, subject: 'x', ts: Date.now() + SKEW + 5000 });
  assert.equal((await verifyToken(future, { purpose: 'signal', audience: AUD, subject: 'x' })).why, 'time');
  const parts = t.split('.'); const sig = Buffer.from(parts[3], 'base64url'); sig[5] ^= 1; parts[3] = sig.toString('base64url');
  assert.equal((await verifyToken(parts.join('.'), { purpose: 'signal', audience: AUD, subject: 'lullo-abc' })).ok, false);
  // someone else's public key with this signature
  const other = await newDeviceKey(); const opk = Buffer.from(await webcrypto.subtle.exportKey('raw', other.publicKey)).toString('base64url');
  const swapped = t.split('.'); swapped[2] = opk;
  assert.equal((await verifyToken(swapped.join('.'), { purpose: 'signal', audience: AUD, subject: 'lullo-abc' })).why, 'signature');
});

test('malformed tokens are refused without throwing', async () => {
  for (const bad of [undefined, null, 42, '', 'x', '1.2.3.4', 'a'.repeat(500), '1.' + Date.now() + '.' + 'A'.repeat(87) + '.' + 'B'.repeat(86), { toString: () => 'x' }]) {
    const v = await verifyToken(bad, { purpose: 'signal', audience: AUD, subject: '' });
    assert.equal(v.ok, false);
  }
  assert.equal((await verifyToken('x', { purpose: 'admin', audience: AUD })).why, 'purpose');
});

test('the replay cache refuses rather than forgets when full of live entries', () => {
  const r = new ReplayCache(3);
  const until = Date.now() + 60000;
  assert.ok(r.add('a', until) && r.add('b', until) && r.add('c', until));
  assert.equal(r.add('d', until), false);
});
