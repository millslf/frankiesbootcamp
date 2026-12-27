// Service worker for the installable app. It deliberately caches almost nothing: pages show personal, live competition data,
// so they are never stored. It only keeps the app icons and a small "you are offline" page.
const CACHE = 'fbc-shell-v1';
const SHELL = ['offline.html', 'images/pwa/icon-192.png', 'images/pwa/icon-512.png'];

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(SHELL.map((path) => new URL(path, self.registration.scope).href))).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((key) => key !== CACHE).map((key) => caches.delete(key)))).then(() => self.clients.claim()));
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') { return; }
  if (request.mode === 'navigate') {
    // Always the live page; only when there is no connection at all, show the offline page.
    event.respondWith(fetch(request).catch(() => caches.match(new URL('offline.html', self.registration.scope).href)));
    return;
  }
  const url = new URL(request.url);
  if (url.origin === self.location.origin && url.pathname.indexOf('/images/pwa/') !== -1) {
    event.respondWith(caches.match(request).then((hit) => hit || fetch(request)));
  }
});
