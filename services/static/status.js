'use strict';
const NAMES = { signalling: 'Signalling (finding devices)', relay: 'Relay (TURN) for networks that block direct connections', notifications: 'Notifications (Web Push)', storage: 'Service storage' };
const WORDS = { up: 'Working', ok: 'Working', off: 'Not used here', paused: 'Paused by the operator', down: 'Not working', failing: 'Not working' };
async function load() {
  const list = document.getElementById('list');
  try {
    const r = await fetch('status.json', { cache: 'no-store' });
    const s = await r.json();
    list.textContent = '';
    for (const k of Object.keys(NAMES)) {
      const li = document.createElement('li');
      const v = String(s[k] || 'off');
      li.className = ['up', 'ok'].includes(v) ? 'good' : ['down', 'failing'].includes(v) ? 'bad' : 'idle';
      li.textContent = NAMES[k] + ': ' + (WORDS[v] || v);
      list.appendChild(li);
    }
    document.getElementById('when').textContent = 'Checked ' + new Date(s.checked).toLocaleString() + ' · version ' + s.v;
  } catch (e) {
    list.textContent = '';
    const li = document.createElement('li'); li.className = 'bad'; li.textContent = 'The status service is not answering.'; list.appendChild(li);
  }
}
load();
setInterval(load, 30000);
