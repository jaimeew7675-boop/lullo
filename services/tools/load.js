#!/usr/bin/env node
// Controlled load test of Lullo's signalling server ON THIS MACHINE ONLY. It starts its own copy of the services
// on 127.0.0.1 (a temporary data folder, generous per-address limits since every simulated device shares one
// address) and refuses any other target: never run load tests against public or third-party infrastructure.
//
//   node tools/load.js --families 1000 --minutes 5 [--phones 2] [--renegotiate 60]
//
// Each family is one nursery and --phones phones, each with its own key and a signed token, connected over a
// WebSocket like the app. Every device sends PeerJS heartbeats every 5 s; every --renegotiate seconds each phone
// runs an offer/answer with 10 candidates through the nursery (more often than real use: phones reconnect rarely).
// Reports connection time, relay latency (p50/p95/p99), refused or lost connections, and the server's CPU and
// memory read from /proc. Results are measurements of this machine, not a capacity guarantee.
import { spawn } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { randomBytes } from 'node:crypto';
import WebSocket from 'ws';
import { makeToken, newDeviceKey } from '../src/auth.js';

const arg = (n, d) => { const i = process.argv.indexOf('--' + n); return i > 0 ? Number(process.argv[i + 1]) : d; };
const FAM = arg('families', 100), MIN = arg('minutes', 2), PHONES = arg('phones', 2), RENEG = arg('renegotiate', 60);
const PORT = arg('port', 8797), BASE = `http://127.0.0.1:${PORT}`, APP = 'http://127.0.0.1:8090';
const here = dirname(fileURLToPath(import.meta.url));
const sleep = ms => new Promise(r => setTimeout(r, ms));
const pct = (a, p) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); return +s[Math.min(s.length - 1, Math.floor(p / 100 * s.length))].toFixed(1); };

const data = mkdtempSync(join(tmpdir(), 'lullo-load-'));
const total = FAM * (1 + PHONES);
const svc = spawn(process.execPath, [join(here, '../bin/lullo-services.js')], {
  env: { ...process.env, LULLO_ENV: 'development', HOST: '127.0.0.1', PORT: String(PORT), DATA_DIR: data, APP_ORIGINS: APP,
    SIGNAL_MAX_CLIENTS: String(total + 100), SIGNAL_MAX_PER_IP: String(total + 100), LOG_LEVEL: 'warn', ADMIN_TOKEN: 'x'.repeat(40) },
  stdio: ['ignore', 'ignore', 'inherit'],
});
svc.on('exit', c => { if (!svc.stopping) { console.error(`the services exited early (code ${c})`); process.exit(2); } });
const tick = () => { const f = readFileSync(`/proc/${svc.pid}/stat`, 'utf8').split(') ')[1].split(' '); return (+f[11] + +f[12]); };
const rssMB = () => +(Number(/VmRSS:\s+(\d+)/.exec(readFileSync(`/proc/${svc.pid}/status`, 'utf8'))[1]) / 1024).toFixed(1);
const HZ = 100;

const stats = { open: [], relay: [], refused: 0, lost: 0, sent: 0, recv: 0 };
function connect(id, key) {
  return new Promise(async (res) => {
    const t0 = performance.now();
    const tok = await makeToken(key, { purpose: 'signal', audience: BASE, subject: id });
    const ws = new WebSocket(`ws://127.0.0.1:${PORT}/signal/peerjs?key=lullo&id=${id}&token=${tok}&version=1.5.5`, { headers: { origin: APP } });
    const d = { id, ws, open: false, pending: new Map() };
    ws.on('message', b => {
      const m = JSON.parse(b);
      if (m.type === 'OPEN') { d.open = true; stats.open.push(performance.now() - t0); res(d); return; }
      if (m.type === 'ERROR' || m.type === 'ID-TAKEN') { stats.refused++; res(d); return; }
      stats.recv++;
      if (m.payload && m.payload.t0 && m.type !== 'CANDIDATE') stats.relay.push(Date.now() - m.payload.t0);
      if (m.type === 'OFFER') send(d, { type: 'ANSWER', dst: m.src, payload: { t0: Date.now(), sdp: { type: 'answer', sdp: 'v=0' }, connectionId: m.payload.connectionId } });
    });
    ws.on('close', () => { if (d.open && !d.closing) stats.lost++; d.open = false; });
    ws.on('error', () => { stats.refused++; res(d); });
  });
}
function send(d, m) { if (d.open) { d.ws.send(JSON.stringify(m)); stats.sent++; } }

(async () => {
  for (let i = 0; i < 50; i++) { try { if ((await fetch(BASE + '/healthz')).ok) break; } catch (e) { /* starting */ } await sleep(100); }
  console.log(`Local load test: ${FAM} families × (1 nursery + ${PHONES} phones) = ${total} connections, ${MIN} min, renegotiation every ${RENEG} s`);
  const keys = await Promise.all(Array.from({ length: Math.min(total, 200) }, () => newDeviceKey())); // reused round-robin: signing cost is the client's
  const c0 = tick(), w0 = Date.now();
  const fams = [];
  for (let f = 0; f < FAM; f++) {
    const n = await connect('lullo-' + randomBytes(6).toString('hex'), keys[(f * 3) % keys.length]);
    const ps = [];
    for (let p = 0; p < PHONES; p++) ps.push(connect('p-' + randomBytes(10).toString('hex'), keys[(f * 3 + p + 1) % keys.length]));
    fams.push({ n, ps: await Promise.all(ps) });
  }
  const ramp = (Date.now() - w0) / 1000, cRamp = tick() - c0;
  console.log(`connected in ${ramp.toFixed(1)} s (server CPU ${(cRamp / HZ / ramp * 100).toFixed(0)}% of one core while connecting), refused ${stats.refused}, RSS ${rssMB()} MB`);
  const all = fams.flatMap(f => [f.n, ...f.ps]);
  const hb = setInterval(() => { for (const d of all) send(d, { type: 'HEARTBEAT' }); }, 5000);
  const neg = setInterval(() => {
    for (const f of fams) for (const p of f.ps) {
      // spread over the interval like real devices
      setTimeout(() => {
        const cid = 'dc_' + randomBytes(6).toString('hex');
        send(p, { type: 'OFFER', dst: f.n.id, payload: { t0: Date.now(), sdp: { type: 'offer', sdp: 'v=0\r\n' + 'a=x\r\n'.repeat(400) }, connectionId: cid } });
        for (let k = 0; k < 10; k++) send(p, { type: 'CANDIDATE', dst: f.n.id, payload: { t0: Date.now(), candidate: { candidate: 'candidate:1 1 udp 1 192.0.2.1 9 typ host' }, connectionId: cid } });
      }, Math.random() * RENEG * 1000);
    }
  }, RENEG * 1000);
  const samples = [];
  const end = Date.now() + MIN * 60000;
  let c1 = tick(), t1 = Date.now();
  while (Date.now() < end) {
    await sleep(Math.min(30000, end - Date.now()));
    const c2 = tick(), t2 = Date.now();
    const s = { min: +((t2 - w0) / 60000).toFixed(1), cpu: +((c2 - c1) / HZ / ((t2 - t1) / 1000) * 100).toFixed(1), rss: rssMB(), relayP95: pct(stats.relay, 95), lost: stats.lost };
    samples.push(s); console.log(JSON.stringify(s));
    c1 = c2; t1 = t2;
  }
  clearInterval(hb); clearInterval(neg);
  const m = await (await fetch(BASE + '/metrics', { headers: { authorization: 'Bearer ' + 'x'.repeat(40) } })).text();
  const g = k => Number((new RegExp(`^lullo_${k} (\\d+)`, 'm').exec(m) || [])[1] || 0);
  const out = {
    families: FAM, phones: PHONES, connections: total, minutes: MIN, renegotiate_s: RENEG,
    connect_ms: { p50: pct(stats.open, 50), p95: pct(stats.open, 95), p99: pct(stats.open, 99) },
    relay_ms: { p50: pct(stats.relay, 50), p95: pct(stats.relay, 95), p99: pct(stats.relay, 99), n: stats.relay.length },
    refused: stats.refused, lost: stats.lost, sent: stats.sent, received: stats.recv,
    server: { cpu_pct_avg: +(samples.reduce((a, s) => a + s.cpu, 0) / Math.max(1, samples.length)).toFixed(1), cpu_pct_max: Math.max(...samples.map(s => s.cpu)), rss_mb_end: rssMB(),
      relayed: g('signal_msg_relayed'), limited: g('signal_msg_limited'), clients_at_end: g('clients') },
    note: 'measured on this machine with simulated devices on one address; not a capacity guarantee',
  };
  console.log('RESULT ' + JSON.stringify(out));
  for (const d of all) { d.closing = true; try { d.ws.close(); } catch (e) { /* gone */ } }
  svc.stopping = true; svc.kill('SIGTERM');
  await new Promise(r => svc.on('exit', r));
  rmSync(data, { recursive: true, force: true });
  process.exit(stats.lost || stats.refused ? 1 : 0);
})();
