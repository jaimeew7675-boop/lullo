// Configuration from environment variables. Secrets can come from a file (NAME_FILE=/run/secrets/x)
// so they never sit in a compose file or the process list. Nothing secret is ever logged.
import { readFileSync } from 'node:fs';

function raw(env, name) {
  const f = env[name + '_FILE'];
  if (f) {
    try { return readFileSync(f, 'utf8').trim(); } catch (e) { throw new Error(`cannot read ${name}_FILE`); }
  }
  return env[name];
}
const str = (env, n, d) => { const v = raw(env, n); return v == null || v === '' ? d : String(v); };
const int = (env, n, d, lo, hi) => {
  const v = raw(env, n); if (v == null || v === '') return d;
  const x = Number(v);
  if (!Number.isInteger(x) || x < lo || x > hi) throw new Error(`${n} must be an integer from ${lo} to ${hi}`);
  return x;
};
const list = (env, n, d = []) => { const v = str(env, n, ''); return v ? v.split(',').map(s => s.trim()).filter(Boolean) : d; };
const bool = (env, n, d) => { const v = str(env, n, ''); return v ? /^(1|true|yes|on)$/i.test(v) : d; };

export function loadConfig(env = process.env) {
  const c = {
    env: str(env, 'LULLO_ENV', 'development'), // development | staging | production
    host: str(env, 'HOST', '127.0.0.1'),
    port: int(env, 'PORT', 8787, 0, 65535),
    dataDir: str(env, 'DATA_DIR', './data'),
    // Origins of the Lullo pages allowed to use these services (CORS and WebSocket Origin check)
    appOrigins: list(env, 'APP_ORIGINS', ['http://127.0.0.1:8080', 'http://localhost:8080']),
    // The audience a signed request must name: this service's public origin, e.g. https://signal.example.org
    audience: str(env, 'PUBLIC_ORIGIN', ''),
    trustProxy: bool(env, 'TRUST_PROXY', false), // take the client IP from X-Forwarded-For (only behind your own proxy)
    signal: {
      path: str(env, 'SIGNAL_PATH', '/signal/'),
      key: 'lullo',
      maxClients: int(env, 'SIGNAL_MAX_CLIENTS', 5000, 1, 1e6),
      maxPerIp: int(env, 'SIGNAL_MAX_PER_IP', 20, 1, 1e6),
      aliveMs: int(env, 'SIGNAL_ALIVE_MS', 60000, 5000, 600000),
      expireMs: int(env, 'SIGNAL_EXPIRE_MS', 5000, 1000, 60000),
      maxMsg: int(env, 'SIGNAL_MAX_MSG_BYTES', 65536, 4096, 1 << 20),
      bindDays: int(env, 'SIGNAL_BIND_DAYS', 45, 1, 3650),
      rate: int(env, 'SIGNAL_MSG_PER_SEC', 20, 1, 10000),
      burst: int(env, 'SIGNAL_MSG_BURST', 120, 1, 100000),
    },
    ice: {
      provider: str(env, 'TURN_PROVIDER', 'none'), // none | coturn | cloudflare
      ttl: int(env, 'TURN_TTL', 6 * 3600, 60, 48 * 3600),
      secrets: list(env, 'TURN_SECRETS'), // coturn static-auth-secret values; the first signs, all are valid (rotation)
      urls: list(env, 'TURN_URLS'), // turn:/turns: URLs handed out with credentials
      stun: list(env, 'STUN_URLS'),
      cfKeyId: str(env, 'CF_TURN_KEY_ID', ''),
      cfToken: str(env, 'CF_TURN_API_TOKEN', ''),
      cfBase: str(env, 'CF_TURN_API_BASE', 'https://rtc.live.cloudflare.com/v1'),
      relay: str(env, 'TURN_RELAY', 'on'), // on | off: off hands out STUN only (budget kill switch)
      perKeyHour: int(env, 'TURN_PER_DEVICE_HOUR', 30, 1, 100000),
      perIpHour: int(env, 'TURN_PER_IP_HOUR', 120, 1, 100000),
      perDay: int(env, 'TURN_MAX_PER_DAY', 20000, 1, 1e9),
      probe: str(env, 'TURN_PROBE', ''), // host:port for the STUN health probe
    },
    push: {
      on: bool(env, 'PUSH', false),
      vapidPublic: str(env, 'VAPID_PUBLIC_KEY', ''),
      vapidPrivate: str(env, 'VAPID_PRIVATE_KEY', ''),
      subject: str(env, 'VAPID_SUBJECT', ''),
      hosts: list(env, 'PUSH_HOSTS', ['fcm.googleapis.com', 'updates.push.services.mozilla.com', '.push.apple.com', '.notify.windows.com']),
      maxPerDevice: int(env, 'PUSH_MAX_PER_DEVICE', 5, 1, 100),
      maxSubs: int(env, 'PUSH_MAX_SUBS', 50000, 1, 1e8),
      subDays: int(env, 'PUSH_SUB_DAYS', 90, 1, 3650),
      perSubHour: int(env, 'PUSH_PER_SUB_HOUR', 60, 1, 100000),
      dedupeMs: int(env, 'PUSH_DEDUPE_MS', 10 * 60000, 1000, 86400000),
      receiptMs: int(env, 'PUSH_RECEIPT_MS', 30 * 60000, 60000, 86400000),
      timeoutMs: int(env, 'PUSH_TIMEOUT_MS', 10000, 1000, 60000),
      ntfyBase: str(env, 'NTFY_BASE', 'https://ntfy.sh'), // empty string = no ntfy relay; or your own ntfy server
      ntfyToken: str(env, 'NTFY_TOKEN', ''), // optional access token (reserved topics, or a self-hosted ntfy with deny-all)
      ntfyPerDay: 0, // set below
      // native apps (Phase 10). The keys are secrets: use APNS_KEY_FILE and FCM_SERVICE_ACCOUNT_FILE
      apns: { p8: str(env, 'APNS_KEY', ''), keyId: str(env, 'APNS_KEY_ID', ''), teamId: str(env, 'APNS_TEAM_ID', ''), topic: str(env, 'APNS_TOPIC', ''),
        base: str(env, 'APNS_BASE', 'https://api.push.apple.com'), sandbox: str(env, 'APNS_SANDBOX_BASE', 'https://api.sandbox.push.apple.com') },
      fcm: { account: str(env, 'FCM_SERVICE_ACCOUNT', ''), base: str(env, 'FCM_BASE', 'https://fcm.googleapis.com'), tokenUrl: str(env, 'FCM_TOKEN_URL', 'https://oauth2.googleapis.com/token') },
    },
    adminToken: str(env, 'ADMIN_TOKEN', ''), // bearer token for /metrics and /admin; empty = those endpoints are off
    logLevel: str(env, 'LOG_LEVEL', 'info'),
    version: str(env, 'LULLO_SERVICES_VERSION', '1.0.0'),
  };
  // anonymous ntfy.sh: about 250 messages a day per address (docs.ntfy.sh "Limitations"); a paid plan's token or your own ntfy lifts it
  c.push.ntfyPerDay = int(env, 'NTFY_MAX_PER_DAY', /^https:\/\/ntfy\.sh\/?$/.test(c.push.ntfyBase) && !c.push.ntfyToken ? 240 : 0, 0, 1e9);
  if (!['development', 'staging', 'production'].includes(c.env)) throw new Error('LULLO_ENV must be development, staging or production');
  if (!['none', 'coturn', 'cloudflare'].includes(c.ice.provider)) throw new Error('TURN_PROVIDER must be none, coturn or cloudflare');
  if (!['on', 'off'].includes(c.ice.relay)) throw new Error('TURN_RELAY must be on or off');
  if (!c.signal.path.startsWith('/') || !c.signal.path.endsWith('/')) throw new Error('SIGNAL_PATH must start and end with /');
  for (const o of c.appOrigins) if (!/^https?:\/\/[^/]+$/.test(o)) throw new Error('APP_ORIGINS must be origins like https://lullo.example.org');
  if (c.env !== 'development') {
    if (!c.audience || !/^https:\/\/[^/]+$/.test(c.audience)) throw new Error('PUBLIC_ORIGIN must be the https origin of this service outside development');
    if (c.appOrigins.some(o => !o.startsWith('https://'))) throw new Error('APP_ORIGINS must all be https outside development');
    if (c.adminToken && c.adminToken.length < 32) throw new Error('ADMIN_TOKEN must be at least 32 characters');
  }
  if (c.ice.provider === 'coturn' && (!c.ice.secrets.length || c.ice.secrets.some(s => s.length < 32) || !c.ice.urls.length))
    throw new Error('coturn needs TURN_SECRETS (each at least 32 characters) and TURN_URLS');
  if (c.ice.provider === 'cloudflare' && (!c.ice.cfKeyId || !c.ice.cfToken)) throw new Error('cloudflare needs CF_TURN_KEY_ID and CF_TURN_API_TOKEN');
  if (c.push.on && c.push.vapidPublic && (!c.push.vapidPrivate || !/^(mailto:|https:\/\/)/.test(c.push.subject)))
    throw new Error('Web Push needs VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY and VAPID_SUBJECT (mailto: or https:)');
  const { apns, fcm } = c.push;
  if (c.push.on && !c.push.vapidPublic && !c.push.ntfyBase && !apns.p8 && !fcm.account) throw new Error('PUSH=1 needs VAPID keys, an NTFY_BASE, an APNs key or a Firebase service account');
  if (apns.p8 && (!/^[A-Z0-9]{10}$/.test(apns.keyId) || !/^[A-Z0-9]{10}$/.test(apns.teamId) || !/^[A-Za-z0-9.-]{3,155}$/.test(apns.topic)))
    throw new Error('APNs needs APNS_KEY, APNS_KEY_ID and APNS_TEAM_ID (10 characters each) and APNS_TOPIC (the app\'s bundle id)');
  if (c.env !== 'development' && [apns.base, apns.sandbox, fcm.base, fcm.tokenUrl].some(u => !u.startsWith('https://'))) throw new Error('APNs and FCM addresses must be https outside development');
  if (c.push.ntfyBase && !/^https?:\/\/[^/]+\/?$/.test(c.push.ntfyBase)) throw new Error('NTFY_BASE must be an origin like https://ntfy.sh');
  if (c.env !== 'development' && c.push.ntfyBase.startsWith('http:')) throw new Error('NTFY_BASE must be https outside development');
  return c;
}

// A copy that is safe to print: every secret replaced by whether it is set.
export function redacted(c) {
  return JSON.parse(JSON.stringify(c, (k, v) =>
    ['secrets', 'cfToken', 'vapidPrivate', 'adminToken', 'ntfyToken', 'p8', 'account'].includes(k) ? (Array.isArray(v) ? `${v.length} set` : v ? 'set' : 'unset') : v));
}
