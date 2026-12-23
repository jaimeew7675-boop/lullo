// JSON-lines logging. Rules: never log tokens, signatures, keys, push endpoints, capability strings,
// room codes or peer ids, message bodies, or full IP addresses. Audit events carry a short hashed
// reference (`ref`) so repeated abuse from one source can be seen without storing who it was.
import { createHmac, randomBytes } from 'node:crypto';

const LEVELS = { debug: 10, info: 20, warn: 30, error: 40 };
const salt = randomBytes(16); // per process: refs can be correlated within one run, never across restarts

export function ref(value) {
  return value ? createHmac('sha256', salt).update(String(value)).digest('base64url').slice(0, 8) : '-';
}

// Keep only the network part of an address: /24 for IPv4, /48 for IPv6.
export function netOf(ip) {
  if (!ip) return '-';
  const v4 = /^(?:::ffff:)?(\d+)\.(\d+)\.(\d+)\.\d+$/.exec(ip);
  if (v4) return `${v4[1]}.${v4[2]}.${v4[3]}.0/24`;
  if (ip.includes(':')) return ip.split(':').slice(0, 3).join(':') + '::/48';
  return '-';
}

const FORBIDDEN = /token|secret|sig|endpoint|p256dh|auth|cap|password|credential|sdp|payload|key/i;

export function makeLogger(level = 'info', out = process.stdout) {
  const min = LEVELS[level] ?? 20;
  const write = (lvl, event, fields = {}) => {
    if ((LEVELS[lvl] ?? 20) < min) return;
    const rec = { t: new Date().toISOString(), lvl, event };
    for (const [k, v] of Object.entries(fields)) {
      if (FORBIDDEN.test(k)) continue; // defence in depth: a field with a secret-like name is dropped, not logged
      rec[k] = typeof v === 'string' && v.length > 120 ? v.slice(0, 120) + '…' : v;
    }
    out.write(JSON.stringify(rec) + '\n');
  };
  return {
    debug: (e, f) => write('debug', e, f),
    info: (e, f) => write('info', e, f),
    warn: (e, f) => write('warn', e, f),
    error: (e, f) => write('error', e, f),
    // Security-relevant events (refusals, limits, admin actions); same rules as above.
    audit: (e, f) => write('warn', 'audit.' + e, f),
  };
}
