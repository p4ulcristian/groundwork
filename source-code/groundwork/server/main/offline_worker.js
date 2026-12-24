/* groundwork's offline copy: the service worker (groundwork.server.main.offline).
 *
 * Served at /groundwork/offline-worker.js with CONFIG put in by the server,
 * made from the running build: a new build is a new worker, which the
 * browser takes on the next visit. It keeps what the offline pages need on
 * the device, so they open and answer on a bad connection or none:
 *
 *   an offline page (a navigation    fresh if the server starts answering
 *   whose address is one of them)    within waitMs, else the saved copy;
 *   a message of questions all the   with no saved copy, whatever the
 *   same for everyone (POST to the   server answers. A fresh answer is
 *   http address, every name its     kept for next time.
 *   x-groundwork-questions header
 *   lists in kept)
 *   any other file of the site (a
 *   path with an extension, outside
 *   /groundwork/)
 *
 *   a hashed file of the build,      the saved copy if there is one, else
 *   a font, an outside file the      downloaded and kept: their names
 *   settings keep :saved-first       change when their content does
 *
 *   an outside file kept             as an offline page
 *   :fresh-first (a thumbnail
 *   overwritten in place)
 *
 * Only the questions groundwork-access names the same for everyone
 * (list-reads-the-same-for-everyone) are kept, so a shared device never
 * shows one person another's rows. The browser half names a message's
 * questions in its x-groundwork-questions header (a write carries none),
 * so the worker steps aside at once for anything it doesn't keep; a kept
 * message is stored under its names and a hash of its body, and only when
 * every question in it was answered (a refusal comes back 200 too, and is
 * never kept). Writes, other
 * questions, the sse line and every address without a file's extension,
 * a request with keepalive, a range and every other site's requests pass
 * straight through, never touching the worker.
 *
 * Installing, it downloads the offline pages' files (each page's module,
 * the modules it loads on demand and those they depend on), best effort.
 * No language's texts: each page it has names the catalogs it reads
 * (catalogs in the same groundwork-offline/keep message), its language's
 * and the fallback's, and only those are kept.
 * Taking over, it drops the caches of other builds and saves the offline
 * pages open in a window, then tells each window ({type:
 * "groundwork-offline/ready"}). A page's first visit isn't the worker's (a
 * browser gives a page to a worker only from its next load), so the
 * browser half hands over what it asked before ({type:
 * "groundwork-offline/keep", asked: [{names, body, answer}]}), which the
 * worker keeps as if they had passed through it, and asks its watched
 * questions again through it. Each answer given from a saved copy
 * is told to the window that asked ({type: "groundwork-offline/saved",
 * savedAt}).
 */
'use strict';

const CONFIG = CONFIG_JSON;

const PREFIX = 'groundwork-offline-';
const CACHE = {
  pages:   `${PREFIX}pages-${CONFIG.build}`,
  code:    `${PREFIX}code-${CONFIG.build}`,
  answers: `${PREFIX}answers-${CONFIG.build}`,
  outside: `${PREFIX}outside`,
};
const PAGES = CONFIG.pages.map(pattern => new RegExp(pattern));
const KEPT = new Set(CONFIG.kept);
const HASHED = new RegExp(`\\.[0-9A-Fa-f]{${CONFIG.hashedNameMinHexDigits},}\\.[a-z0-9]+$`);
const FONT = /\.(woff2?|ttf|otf)$/;
const FILE = /\/[^/]+\.[A-Za-z0-9]+$/;

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE.code);
    await Promise.allSettled(CONFIG.files.map(async path => {
      const res = await fetch(path, { credentials: 'same-origin' });
      if (keepable(res)) await keep(cache, 'code', new Request(new URL(path, self.location.origin).href), res);
    }));
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    const mine = new Set(Object.values(CACHE));
    for (const name of await caches.keys()) {
      if (name.startsWith(PREFIX) && !mine.has(name)) await caches.delete(name);
    }
    await self.clients.claim();
    const windows = await self.clients.matchAll({ type: 'window' });
    const pages = await caches.open(CACHE.pages);
    await Promise.allSettled(windows.map(async client => {
      const url = new URL(client.url);
      if (url.origin === self.location.origin && isOfflinePage(url)) {
        const res = await fetch(url.href, { credentials: 'same-origin' });
        if (keepable(res)) await keep(pages, 'pages', pageKey(url), res);
      }
      client.postMessage({ type: 'groundwork-offline/ready' });
    }));
  })());
});

self.addEventListener('message', event => {
  const data = event.data || {};
  if (data.type !== 'groundwork-offline/keep') return;
  if (Array.isArray(data.asked)) event.waitUntil(keepAsked(data.asked));
  if (Array.isArray(data.catalogs)) event.waitUntil(keepCatalogs(data.catalogs));
});

// The catalogs a page reads its texts from, those not kept yet, best effort.
async function keepCatalogs(addresses) {
  const cache = await caches.open(CACHE.code);
  await Promise.allSettled(CONFIG.catalogs.filter(address => addresses.includes(address)).map(async address => {
    const key = new Request(new URL(address, self.location.origin).href);
    if (await cache.match(key)) return;
    const res = await fetch(address, { credentials: 'same-origin' });
    if (keepable(res)) await keep(cache, 'code', key, res);
  }));
}

// What a page asked before the worker had it, handed over: kept as if it had
// passed through, each message only when it is kept and every question in it
// was answered.
async function keepAsked(asked) {
  const cache = await caches.open(CACHE.answers);
  for (const { names, body, answer } of asked.slice(0, CONFIG.mostKept.answers)) {
    const list = String(names || '').split(',').filter(Boolean);
    if (!list.length || !list.every(name => KEPT.has(name)) || typeof body !== 'string' || typeof answer !== 'string') continue;
    const res = new Response(answer, { status: 200, headers: { 'content-type': 'application/json' } });
    if (await answeredEveryQuestion(res.clone())) await keep(cache, 'answers', await answerKey(list, body), res);
  }
}

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.keepalive) return;
  const url = new URL(req.url);
  const same = url.origin === self.location.origin;

  if (req.method === 'POST') {
    if (same && url.pathname === CONFIG.http) {
      const names = (req.headers.get('x-groundwork-questions') || '').split(',').filter(Boolean);
      if (names.length && names.every(name => KEPT.has(name))) event.respondWith(question(event, names));
    }
    return;
  }
  if (req.method !== 'GET' || req.headers.has('range')) return;

  if (req.mode === 'navigate') {
    if (same && isOfflinePage(url)) event.respondWith(freshOrSaved(event, 'pages', pageKey(url), () => fetch(req)));
    return;
  }
  if (same) {
    if (!FILE.test(url.pathname) || url.pathname.startsWith('/groundwork/')) return;
    if (HASHED.test(url.pathname) || FONT.test(url.pathname)) event.respondWith(savedOrFetched(event, 'code', req));
    else event.respondWith(freshOrSaved(event, 'code', new Request(url.href), () => fetch(req)));
    return;
  }
  // an outside file the 3D or the code asks for with CORS; an <img> (no-cors)
  // is the browser's own cache's: an opaque answer weighs megabytes in the quota
  const outside = req.mode === 'cors' && outsideFile(url);
  if (outside && outside.way === 'fresh-first') event.respondWith(freshOrSaved(event, 'outside', new Request(url.href), () => fetch(req)));
  else if (outside) event.respondWith(savedOrFetched(event, 'outside', req));
});

// ---------------------------------------------------------------------------
// The two ways of answering

// The server's answer if it starts within waitMs (kept for next time), else
// the saved copy (the server's answer, when it comes, is still kept). With
// nothing saved: whatever the server gives, however long it takes.
async function freshOrSaved(event, kind, key, go, worthKeeping = async () => true) {
  const cache = await caches.open(CACHE[kind]);
  const fresh = go().then(async res => {
    if (keepable(res) && await worthKeeping(res.clone())) await keep(cache, kind, key, res.clone());
    return res;
  });
  event.waitUntil(fresh.catch(() => {}));
  const quick = await Promise.race([
    fresh.then(res => ({ res }), err => ({ err })),
    wait(CONFIG.waitMs).then(() => ({ late: true })),
  ]);
  if (quick.res && quick.res.ok) return quick.res;
  const saved = await cache.match(key);
  if (saved) {
    tell(event, saved);
    return saved;
  }
  return quick.res || fresh;
}

// The saved copy, else downloaded and kept.
async function savedOrFetched(event, kind, req) {
  const cache = await caches.open(CACHE[kind]);
  const saved = await cache.match(req);
  if (saved) return saved;
  const res = await fetch(req);
  if (keepable(res)) event.waitUntil(keep(cache, kind, req, res.clone()));
  return res;
}

// ---------------------------------------------------------------------------
// The questions

async function question(event, names) {
  const req = event.request;
  const body = await req.clone().text();
  return freshOrSaved(event, 'answers', await answerKey(names, body), () => fetch(req), answeredEveryQuestion);
}

// Where a message's answer is kept: its names and a hash of its body.
async function answerKey(names, body) {
  return new Request(`${self.location.origin}/groundwork/offline-answers/${encodeURIComponent(names.join(','))}?body=${await sha256(body)}`);
}

// Whether every question of a message was answered: a refusal (another
// site's request, a limit, the server's own trouble) comes back 200 too,
// {"orders/list": {"groundwork-steps/refused": …}}, and is never kept.
async function answeredEveryQuestion(res) {
  try {
    const answers = await res.json();
    return Object.values(answers).every(a => !(a && typeof a === 'object' && !Array.isArray(a) && 'groundwork-steps/refused' in a));
  } catch {
    return false;
  }
}

// ---------------------------------------------------------------------------
// Helpers

function isOfflinePage(url) {
  return PAGES.some(page => page.test(url.pathname));
}

function outsideFile(url) {
  return CONFIG.outsideFiles.find(({ host, pathPrefixes }) =>
    url.host === host && pathPrefixes.some(prefix => url.pathname.startsWith(prefix)));
}

function pageKey(url) {
  // the same page whatever its query: the app reads that itself
  return new Request(`${url.origin}${url.pathname}`);
}

function keepable(res) {
  return Boolean(res) && res.ok && !res.redirected && (res.type === 'basic' || res.type === 'cors' || res.type === 'default');
}

async function keep(cache, kind, key, res) {
  const headers = new Headers(res.headers);
  headers.set('x-groundwork-saved-at', new Date().toISOString());
  const body = await res.blob();
  await cache.put(key, new Response(body, { status: res.status, statusText: res.statusText, headers }));
  const keys = await cache.keys();
  for (const old of keys.slice(0, Math.max(0, keys.length - CONFIG.mostKept[kind]))) await cache.delete(old);
}

async function tell(event, saved) {
  const id = event.clientId || event.resultingClientId;
  if (!id) return;
  const client = await self.clients.get(id);
  if (client) client.postMessage({ type: 'groundwork-offline/saved', savedAt: saved.headers.get('x-groundwork-saved-at') });
}

function wait(ms) {
  return new Promise(resolve => setTimeout(resolve, ms));
}

async function sha256(text) {
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2, '0')).join('');
}
