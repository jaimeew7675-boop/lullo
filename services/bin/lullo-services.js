#!/usr/bin/env node
// Start Lullo's private services. Configuration: environment variables (see deploy/.env.example and services/src/config.js).
import { loadConfig, redacted } from '../src/config.js';
import { createServices } from '../src/server.js';
import { makeLogger } from '../src/log.js';

let cfg;
try { cfg = loadConfig(); } catch (e) { console.error('config: ' + e.message); process.exit(2); }
const log = makeLogger(cfg.logLevel);
const svc = createServices(cfg, { log });
const addr = await svc.listen();
log.info('start', { env: cfg.env, port: addr.port, config: JSON.stringify(redacted(cfg)) });
let stopping = false;
for (const sig of ['SIGTERM', 'SIGINT']) process.on(sig, async () => {
  if (stopping) return; stopping = true;
  log.info('stop', { sig });
  const hard = setTimeout(() => process.exit(1), 10000); hard.unref();
  await svc.close();
  process.exit(0);
});
