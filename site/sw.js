/* TinyWasmDroid service worker.
   Keeps the small page shell and every runtime file the device has loaded in
   this browser, so a second visit works offline. The cache version is
   replaced at build time by scripts/build-web.sh. */
'use strict';

const VERSION = '__CACHE_VERSION__';
const SHELL_CACHE = 'tinywasmdroid-shell-' + VERSION;
const DATA_CACHE = 'tinywasmdroid-data-' + VERSION;
const SHELL = [
  './',
  './index.html',
  './styles.css',
  './i18n.js',
  './app.js',
  './device.js',
  './gamepad.js',
  './webhost.js',
  './favicon.svg',
  './manifest.webmanifest',
  './icon-192.png',
  './icon-512.png',
  './icon-maskable-512.png',
  './packs.json',
];

const scopeUrl = path => new URL(path, self.registration.scope).href;
const isRuntimeFile = url => /\.(pack|wasm)$/i.test(url.pathname) || /\/packs\.json$/i.test(url.pathname);

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const shell = await caches.open(SHELL_CACHE);
    await shell.addAll(SHELL.map(url => new Request(url, { cache: 'reload' })));
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    const keep = new Set([SHELL_CACHE, DATA_CACHE]);
    const keys = await caches.keys();
    await Promise.all(keys
      .filter(k => (k.startsWith('tinywasmdroid-shell-') || k.startsWith('tinywasmdroid-data-')) && !keep.has(k))
      .map(k => caches.delete(k)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;
  if (req.headers.has('range')) return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin || !url.href.startsWith(self.registration.scope)) return;
  if (/\.tar\.gz$/i.test(url.pathname)) return;

  if (isRuntimeFile(url)) {
    // Runtime files never change within one cache version: cache first, then
    // network, keeping a copy for the next visit.
    event.respondWith((async () => {
      const cache = await caches.open(DATA_CACHE);
      const hit = await cache.match(url.href);
      if (hit) return hit;
      const res = await fetch(req);
      if (res && res.ok) {
        const copy = res.clone();
        event.waitUntil(cache.put(url.href, copy).catch(() => {}));
      }
      return res;
    })());
    return;
  }

  // Page shell and small files: network first so updates arrive, falling back
  // to what this browser kept when there is no network.
  event.respondWith((async () => {
    const cache = await caches.open(SHELL_CACHE);
    try {
      const res = await fetch(req);
      if (res && res.ok && (res.type === 'basic' || res.type === 'default')) {
        const copy = res.clone();
        event.waitUntil(cache.put(req, copy).catch(() => {}));
      }
      return res;
    } catch (err) {
      const hit = await cache.match(req, { ignoreSearch: true });
      if (hit) return hit;
      if (req.mode === 'navigate') {
        const fallback = await cache.match(scopeUrl('./index.html'));
        if (fallback) return fallback;
      }
      throw err;
    }
  })());
});
