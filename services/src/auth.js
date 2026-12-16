// Signed requests. Every Lullo device already has an ECDSA P-256 key pair (private key non-extractable,
// kept in the browser). A request to these services carries a token signed with that key:
//
//   token   = "1." + ts + "." + base64url(raw public key, 65 bytes) + "." + base64url(signature, 64 bytes)
//   message = "lullo-svc-1|" + purpose + "|" + audience + "|" + subject + "|" + ts
//
// purpose: what the token is for (signal, ice, push-sub, push-del, register), so a token for one use can't
// be replayed for another. audience: this service's origin. subject: the peer id for signalling, or the
// SHA-256 of the request body, so a token can't be moved to another body. ts: milliseconds; tokens are
// accepted for SKEW ms either side and only once (replay cache). The device id is the same as the app's:
// the first 96 bits of SHA-256 of the raw public key, base64url.
import { createHash, webcrypto } from 'node:crypto';

const subtle = webcrypto.subtle;
const ALG = { name: 'ECDSA', namedCurve: 'P-256' };
const SIG = { name: 'ECDSA', hash: 'SHA-256' };
export const SKEW = 120000;
const PURPOSES = new Set(['signal', 'ice', 'push-sub', 'push-del', 'register']);
const RE = /^1\.(\d{13})\.([A-Za-z0-9_-]{87})\.([A-Za-z0-9_-]{86})$/;

export const sha256b64u = buf => createHash('sha256').update(buf).digest('base64url');
export const deviceId = pkRaw => createHash('sha256').update(pkRaw).digest().subarray(0, 12).toString('base64url');

export class ReplayCache {
  constructor(max = 200000) { this.seen = new Map(); this.max = max; }
  // true the first time a signature is seen within its window
  add(sig, until) {
    const now = Date.now();
    if (this.seen.size > this.max * 0.9) for (const [k, t] of this.seen) if (t < now) this.seen.delete(k);
    if (this.seen.has(sig)) return false;
    if (this.seen.size >= this.max) return false; // full of live entries: refuse rather than forget
    this.seen.set(sig, until);
    return true;
  }
  sweep() { const now = Date.now(); for (const [k, t] of this.seen) if (t < now) this.seen.delete(k); }
}

// Returns { ok:true, kid, pk } or { ok:false, why } (why is a short code, safe to log).
export async function verifyToken(token, { purpose, audience, subject = '', replay, now = Date.now() }) {
  if (!PURPOSES.has(purpose)) return { ok: false, why: 'purpose' };
  if (typeof token !== 'string' || token.length > 200) return { ok: false, why: 'format' };
  const m = RE.exec(token);
  if (!m) return { ok: false, why: 'format' };
  const ts = Number(m[1]);
  if (Math.abs(now - ts) > SKEW) return { ok: false, why: 'time' };
  const pk = Buffer.from(m[2], 'base64url'), sig = Buffer.from(m[3], 'base64url');
  if (pk.length !== 65 || pk[0] !== 4 || sig.length !== 64) return { ok: false, why: 'format' };
  let key;
  try { key = await subtle.importKey('raw', pk, ALG, false, ['verify']); } catch (e) { return { ok: false, why: 'key' }; }
  const msg = `lullo-svc-1|${purpose}|${audience}|${subject}|${m[1]}`;
  let good = false;
  try { good = await subtle.verify(SIG, key, sig, Buffer.from(msg)); } catch (e) { good = false; }
  if (!good) return { ok: false, why: 'signature' };
  if (replay && !replay.add(m[3], ts + SKEW + 1000)) return { ok: false, why: 'replay' };
  return { ok: true, kid: deviceId(pk), pk: m[2] };
}

// For tests and tools: make a token the way the app does.
export async function makeToken(keyPair, { purpose, audience, subject = '', ts = Date.now() }) {
  const pk = Buffer.from(await subtle.exportKey('raw', keyPair.publicKey));
  const msg = `lullo-svc-1|${purpose}|${audience}|${subject}|${ts}`;
  const sig = Buffer.from(await subtle.sign(SIG, keyPair.privateKey, Buffer.from(msg)));
  return `1.${ts}.${pk.toString('base64url')}.${sig.toString('base64url')}`;
}
export const newDeviceKey = () => subtle.generateKey(ALG, true, ['sign', 'verify']);
