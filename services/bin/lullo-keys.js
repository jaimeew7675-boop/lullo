#!/usr/bin/env node
// Generate fresh secrets for a new installation or a rotation (docs/INFRASTRUCTURE_DEPLOYMENT.md).
//   node bin/lullo-keys.js                 print them once (store them in your secret manager)
//   node bin/lullo-keys.js --write DIR     write DIR/turn_secrets, DIR/vapid_private, DIR/admin_token (mode 0600,
//                                          refuses to overwrite) and print only the VAPID public key
import { randomBytes } from 'node:crypto';
import { writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { generateVapidKeys } from '../src/webpush.js';

const v = generateVapidKeys();
const turn = randomBytes(32).toString('base64url'), admin = randomBytes(32).toString('base64url');
const i = process.argv.indexOf('--write');
if (i > 0) {
  const dir = process.argv[i + 1];
  if (!dir) { console.error('usage: lullo-keys.js --write DIR'); process.exit(2); }
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const files = { turn_secrets: turn, vapid_private: v.privateKey, admin_token: admin };
  for (const f of Object.keys(files)) if (existsSync(join(dir, f))) { console.error(`${join(dir, f)} exists: not overwriting (move it away to rotate)`); process.exit(1); }
  for (const [f, val] of Object.entries(files)) writeFileSync(join(dir, f), val + '\n', { mode: 0o600, flag: 'wx' });
  console.log(`Wrote ${Object.keys(files).join(', ')} to ${dir} (mode 0600).`);
  console.log(`VAPID_PUBLIC_KEY=${v.publicKey}    <- put this in deploy/.env (it is public)`);
} else {
  console.log(`VAPID_PUBLIC_KEY=${v.publicKey}`);
  console.log(`VAPID_PRIVATE_KEY=${v.privateKey}`);
  console.log(`TURN_SECRETS=${turn}`);
  console.log(`ADMIN_TOKEN=${admin}`);
}
