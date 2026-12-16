/* Lullo service worker: Web Push notifications only (Phase 9, docs/NOTIFICATIONS.md).
   Registered only when a parent turns on "Lullo notifications" on a copy of Lullo that has its own alert service.
   It has no fetch handler and caches nothing, so it can never keep a device on an old version of the app. */
'use strict';
const API = (() => { try { const a = new URL(self.location.href).searchParams.get('api') || ''; return /^https:\/\/[a-z0-9.-]+(:\d+)?$/i.test(a) || /^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?$/.test(a) ? a : ''; } catch (e) { return ''; } })();
const KINDS = { cry: 1, fuss: 1, lost: 1, rem: 1, rtn: 1, test: 1 };
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('push', e => {
  let d = {};
  try { d = e.data ? e.data.json() : {}; } catch (x) { d = {}; }
  const k = KINDS[d.k] ? d.k : 'x';
  const body = typeof d.b === 'string' ? d.b.slice(0, 140) : 'Open Lullo';
  const late = typeof d.x === 'number' && Date.now() > d.x;
  e.waitUntil((async () => {
    // Every push shows a notification (browsers require it). A late one says so, so an old cry isn't taken as new.
    await self.registration.showNotification(late ? 'Lullo (earlier alert)' : 'Lullo', {
      body, tag: 'lullo-' + k, renotify: k === 'cry' || k === 'lost', requireInteraction: k === 'cry' || k === 'lost',
      icon: 'icon-192.png', badge: 'icon-192.png', silent: false,
    });
    // Receipt: tells the service the notification was shown on this device (no other data).
    if (API && typeof d.r === 'string' && /^[A-Za-z0-9_-]{22}$/.test(d.r)) {
      try { await fetch(API + '/v1/push/rcpt', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ r: d.r }), credentials: 'omit', referrerPolicy: 'no-referrer' }); } catch (x) { /* offline */ }
    }
  })());
});
self.addEventListener('notificationclick', e => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(list => {
    for (const c of list) if ('focus' in c) return c.focus();
    return self.clients.openWindow('./');
  }));
});
