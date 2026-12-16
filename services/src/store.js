// A small durable key-value store: one JSON file per collection in DATA_DIR, written atomically
// (temporary file + rename, mode 0600). Keys that would identify a family (room ids) are stored only as
// HMACs under a random per-installation salt (DATA_DIR/salt), so the files never list room codes.
// Fine for the scale Lullo targets on one server (see docs/INFRASTRUCTURE_COST_MODEL.md); swap for a
// database behind the same interface if one server is ever not enough.
import { mkdirSync, readFileSync, writeFileSync, renameSync, existsSync, chmodSync } from 'node:fs';
import { join } from 'node:path';
import { createHmac, randomBytes } from 'node:crypto';

export class Store {
  constructor(dir, log) {
    this.dir = dir; this.log = log; this.cols = new Map(); this.dirty = new Set(); this.timer = null; this.failed = false;
    mkdirSync(dir, { recursive: true, mode: 0o700 });
    const sp = join(dir, 'salt');
    if (!existsSync(sp)) writeFileSync(sp, randomBytes(32).toString('base64url'), { mode: 0o600 });
    this.salt = readFileSync(sp, 'utf8').trim();
  }
  h(v) { return createHmac('sha256', this.salt).update(String(v)).digest('base64url').slice(0, 32); }
  col(name) {
    if (!/^[a-z]+$/.test(name)) throw new Error('bad collection');
    if (!this.cols.has(name)) {
      let m = new Map();
      const p = join(this.dir, name + '.json');
      if (existsSync(p)) {
        try { m = new Map(Object.entries(JSON.parse(readFileSync(p, 'utf8')))); }
        catch (e) { this.log?.error('store.corrupt', { col: name }); renameSync(p, p + '.corrupt-' + Date.now()); }
      }
      this.cols.set(name, m);
    }
    const m = this.cols.get(name), self = this;
    return {
      get: k => m.get(k),
      has: k => m.has(k),
      set(k, v) { m.set(k, v); self.touch(name); },
      del(k) { if (m.delete(k)) self.touch(name); },
      entries: () => m.entries(),
      get size() { return m.size; },
    };
  }
  touch(name) { this.dirty.add(name); if (!this.timer) this.timer = setTimeout(() => this.flush(), 500); }
  flush() {
    clearTimeout(this.timer); this.timer = null;
    for (const name of this.dirty) {
      const p = join(this.dir, name + '.json'), tmp = p + '.tmp';
      try {
        writeFileSync(tmp, JSON.stringify(Object.fromEntries(this.cols.get(name))), { mode: 0o600 });
        chmodSync(tmp, 0o600); renameSync(tmp, p); this.failed = false;
      } catch (e) { this.failed = true; this.log?.error('store.write', { col: name, code: e.code }); }
    }
    this.dirty.clear();
  }
  // used by /readyz
  writable() {
    try { const p = join(this.dir, '.probe'); writeFileSync(p, String(Date.now()), { mode: 0o600 }); return !this.failed; } catch (e) { return false; }
  }
}

// Token bucket per key, with a cap on how many keys it remembers (resource-exhaustion guard).
export class Buckets {
  constructor(rate, burst, max = 100000) { this.rate = rate; this.burst = burst; this.max = max; this.m = new Map(); }
  take(key, n = 1) {
    const now = Date.now();
    let b = this.m.get(key);
    if (!b) {
      if (this.m.size >= this.max) this.prune(now);
      if (this.m.size >= this.max) return false;
      b = { t: this.burst, at: now }; this.m.set(key, b);
    }
    b.t = Math.min(this.burst, b.t + (now - b.at) / 1000 * this.rate); b.at = now;
    if (b.t < n) return false;
    b.t -= n; return true;
  }
  // tokens left for key, without taking any (a key never seen has a full bucket)
  left(key) { const b = this.m.get(key); return b ? Math.min(this.burst, b.t + (Date.now() - b.at) / 1000 * this.rate) : this.burst; }
  prune(now = Date.now()) { for (const [k, b] of this.m) if (b.t + (now - b.at) / 1000 * this.rate >= this.burst) this.m.delete(k); }
}

// Fixed-window counters (per hour or day) for quotas.
export class Window {
  constructor(ms, limit, max = 100000) { this.ms = ms; this.limit = limit; this.max = max; this.m = new Map(); }
  hit(key) {
    const now = Date.now();
    let w = this.m.get(key);
    if (!w || now - w.at >= this.ms) {
      if (!w && this.m.size >= this.max) { for (const [k, x] of this.m) if (now - x.at >= this.ms) this.m.delete(k); if (this.m.size >= this.max) return false; }
      w = { at: now, n: 0 }; this.m.set(key, w);
    }
    if (w.n >= this.limit) return false;
    w.n++; return true;
  }
}
