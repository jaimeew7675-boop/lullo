// Web Push sending: VAPID (RFC 8292) and message encryption (RFC 8291, aes128gcm, RFC 8188).
// The push service (Apple, Google, Mozilla, Microsoft) only sees an encrypted blob; it can't read it.
import { createECDH, createCipheriv, createDecipheriv, createSign, hkdfSync, randomBytes, createPublicKey, createPrivateKey } from 'node:crypto';

const b64u = b => Buffer.from(b).toString('base64url');

// getPrivateKey() drops leading zero bytes (about 1 key in 256 is shorter than 32 bytes), so pad it back to 32
const d32 = d => d.length >= 32 ? d : Buffer.concat([Buffer.alloc(32 - d.length), d]);

export function generateVapidKeys() {
  const e = createECDH('prime256v1'); e.generateKeys();
  return { publicKey: b64u(e.getPublicKey()), privateKey: b64u(d32(e.getPrivateKey())) };
}

function vapidKeyObject(pub, priv) {
  const p = Buffer.from(pub, 'base64url');
  if (p.length !== 65 || p[0] !== 4) throw new Error('VAPID public key must be 65 bytes (uncompressed P-256)');
  const raw = Buffer.from(priv, 'base64url');
  // a key saved without its leading zero bytes (by an older generator) is still the same key
  if (raw.length < 1 || raw.length > 32) throw new Error('VAPID private key must be 32 bytes');
  const d = d32(raw);
  return createPrivateKey({ key: { kty: 'EC', crv: 'P-256', x: b64u(p.subarray(1, 33)), y: b64u(p.subarray(33)), d: b64u(d) }, format: 'jwk' });
}

export class Vapid {
  constructor(pub, priv, subject) {
    this.pub = pub; this.key = vapidKeyObject(pub, priv); this.subject = subject; this.cache = new Map();
    // check the pair belongs together
    const jwk = createPublicKey(this.key).export({ format: 'jwk' });
    if (b64u(Buffer.concat([Buffer.from([4]), Buffer.from(jwk.x, 'base64url'), Buffer.from(jwk.y, 'base64url')])) !== pub) throw new Error('VAPID keys do not match');
  }
  // Authorization header for one push service origin; JWTs are reused for up to 1 hour of their 12.
  header(endpoint) {
    const aud = new URL(endpoint).origin, now = Math.floor(Date.now() / 1000);
    const hit = this.cache.get(aud);
    if (hit && hit.exp - now > 11 * 3600) return hit.h;
    const exp = now + 12 * 3600;
    const head = b64u(JSON.stringify({ typ: 'JWT', alg: 'ES256' }));
    const body = b64u(JSON.stringify({ aud, exp, sub: this.subject }));
    const s = createSign('SHA256'); s.update(`${head}.${body}`);
    const sig = s.sign({ key: this.key, dsaEncoding: 'ieee-p1363' });
    const h = `vapid t=${head}.${body}.${b64u(sig)}, k=${this.pub}`;
    if (this.cache.size > 50) this.cache.clear();
    this.cache.set(aud, { h, exp });
    return h;
  }
}

// Encrypt `plaintext` (Buffer) for a subscription's keys. Returns the aes128gcm body.
export function encrypt(plaintext, p256dhB64u, authB64u) {
  const ua = Buffer.from(p256dhB64u, 'base64url'), authSecret = Buffer.from(authB64u, 'base64url');
  if (ua.length !== 65 || ua[0] !== 4 || authSecret.length !== 16) throw new Error('bad subscription keys');
  const as = createECDH('prime256v1'); as.generateKeys();
  const asPub = as.getPublicKey();
  const shared = as.computeSecret(ua);
  const keyInfo = Buffer.concat([Buffer.from('WebPush: info\0'), ua, asPub]);
  const ikm = Buffer.from(hkdfSync('sha256', shared, authSecret, keyInfo, 32));
  const salt = randomBytes(16);
  const cek = Buffer.from(hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16));
  const nonce = Buffer.from(hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12));
  const c = createCipheriv('aes-128-gcm', cek, nonce);
  const ct = Buffer.concat([c.update(Buffer.concat([plaintext, Buffer.from([2])])), c.final(), c.getAuthTag()]);
  const rs = Buffer.alloc(4); rs.writeUInt32BE(4096);
  return Buffer.concat([salt, rs, Buffer.from([asPub.length]), asPub, ct]);
}

// Send one message. Returns { status } of the push service's answer: 201/202 means the push service
// ACCEPTED it, which is not the same as the phone receiving it.
export async function sendPush(vapid, sub, payload, { ttl = 300, urgency = 'high', topic, timeoutMs = 10000 } = {}) {
  const body = encrypt(Buffer.from(JSON.stringify(payload)), sub.p256dh, sub.auth);
  const headers = {
    authorization: vapid.header(sub.ep), 'content-encoding': 'aes128gcm', 'content-type': 'application/octet-stream',
    ttl: String(ttl), urgency,
  };
  if (topic) headers.topic = topic;
  const ctl = new AbortController(); const t = setTimeout(() => ctl.abort(), timeoutMs);
  try {
    const r = await fetch(sub.ep, { method: 'POST', headers, body, signal: ctl.signal, redirect: 'error' });
    await r.arrayBuffer().catch(() => null);
    return { status: r.status };
  } catch (e) {
    return { status: 0, error: e.name === 'AbortError' ? 'timeout' : 'network' };
  } finally { clearTimeout(t); }
}

// For tests: decrypt an aes128gcm body with the subscriber's private key.
export function decrypt(body, uaPriv, uaPub, authSecret) {
  const salt = body.subarray(0, 16), idlen = body[20], asPub = body.subarray(21, 21 + idlen), ct = body.subarray(21 + idlen);
  const e = createECDH('prime256v1'); e.setPrivateKey(uaPriv);
  const shared = e.computeSecret(asPub);
  const ikm = Buffer.from(hkdfSync('sha256', shared, authSecret, Buffer.concat([Buffer.from('WebPush: info\0'), uaPub, asPub]), 32));
  const cek = Buffer.from(hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16));
  const nonce = Buffer.from(hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12));
  const d = createDecipheriv('aes-128-gcm', cek, nonce);
  d.setAuthTag(ct.subarray(ct.length - 16));
  const pt = Buffer.concat([d.update(ct.subarray(0, ct.length - 16)), d.final()]);
  let end = pt.length - 1; while (end >= 0 && pt[end] === 0) end--;
  if (pt[end] !== 2) throw new Error('bad padding delimiter');
  return pt.subarray(0, end);
}
