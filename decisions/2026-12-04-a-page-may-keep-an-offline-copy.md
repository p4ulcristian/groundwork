# A page may keep an offline copy: one service worker, made from the running build, keeps its files, the page and the answers the same for everyone

> The user's decision, 2026-12-04, for Iron Rainbow's customizer on a bad connection (a shop's tablet, a customer on a phone). Since v8.2.0. Goes with groundwork-access's [A read whose answer is the same for everyone may be kept](https://github.com/p4ulcristian/groundwork-access/blob/main/decisions/2026-12-04-a-read-the-same-for-everyone-may-be-kept.md) (v0.8.16).

> **Changed in part** by [A page keeps the texts of its own language](2026-12-24-a-page-keeps-the-texts-of-its-own-language.md) (2026-12-24): the worker keeps only the catalogs its pages read, not every language's.

**Decision:** a new setting, `:offline`: `:none`, or the pages that keep a copy (each with `:also-modules`, the modules it loads on demand), `:wait-ms`, `:most-kept` and `:outside-files`. groundwork serves one service worker at the fixed address `/groundwork/offline-worker.js` (`Service-Worker-Allowed: /`, no-cache), made at the start from the running build (`groundwork.server.main.offline`):

- it downloads, when it installs, each offline page's module, its `:also-modules` and those they depend on (browser-build's `files-for-page`), and every language's catalog;
- an offline page, a kept message of questions and any other file of the site are answered fresh when the server starts answering within `:wait-ms`, else from the saved copy (with none saved, whatever the server answers); hashed files, fonts and the outside files kept `:saved-first` (content-named) from the copy first; outside files kept `:fresh-first` (overwritten in place: a thumbnail) as an offline page;
- it keeps only messages whose every question groundwork-access names the same for everyone (`list-reads-the-same-for-everyone`): the browser half names a message's questions in an `x-groundwork-questions` header, so the worker steps aside at once for anything else (writes carry none); the sse line, every address without a file's extension, keepalive and range requests never touch it;
- a message is kept only when every question in it was answered: a refusal comes back 200 too;
- its build id is a hash of what it was made with: a new build is a new script, which the browser takes at the next visit; taking over, it drops other builds' caches and saves the offline pages open in a window.

The page shell gives the browser half the page's `:offline-scope` (the address's language prefix and its fixed part, `/de/shops/`), or nil. The browser half registers the worker there (and, opened from the home screen, asks for persistent storage), takes off a worker that controls a page no longer offline, notes the questions it asks before the worker has the page (a page's first visit is never a worker's: the bridge's fetch, its names, body and answer; never a write) and hands them over when the worker says it took over, which keeps those it may, and asks its watched questions again through it, and tells the app of an answer from the copy: `[:groundwork.offline/copy]` is `{:saved-at :shown-at}`. With `:offline :none` the worker's address serves a worker that drops the caches and unregisters itself: switched off, every browser loses its copy at its next visit.

A page from the copy may be an older build than the server: groundwork's version check on the sse line reloads it once when the server is back.

**Why:** a page on a bad connection waited on the shell (no-store) and its answers before it drew anything, and with none it was blank, though the browser had kept most of its files. The worker can't guess what may be kept: groundwork knows the build's files, the pages and, through groundwork-access, which answers are anyone's. A shared tablet must never show one visitor another's rows, so only those are kept, and an app keeps no list of its own.

**The price:** a worker sits between the offline pages and the server; a bug in it is in every app that turns it on, so it is off unless a page names it, and `:none` removes it everywhere. An answer from the copy may be old (a price), which the app says, from `[:groundwork.offline/copy]`.

**Instead of:**
- **the app's own worker:** a hand-written list of public questions and of the build's files, which drift from the access rules and the build
- **IndexedDB in the browser half:** the answers come back shaped (dates, decimals), so storing them means turning them back into text; the worker keeps the server's text as it came
- **cache headers alone:** the shell and the answers are no-store, so a browser still waits for the server before drawing
- **a worker at the site's root for every page:** every request of every page through it; a scope per offline page keeps the rest of the app as it was
