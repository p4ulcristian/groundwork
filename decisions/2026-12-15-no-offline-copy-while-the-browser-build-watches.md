# No offline copy while the browser build watches

> The user's decision, 2026-12-15, after Iron Rainbow's preview served a tab the code from before its last compile, through two reloads (#2629). Since v8.6.9. Changes in part [A page may keep an offline copy](2026-12-04-a-page-may-keep-an-offline-copy.md).

**What was wrong:** in development the browser build is watched and its files keep their names (`/js/base.js`). The offline worker answers such a file fresh when the server starts answering within `:wait-ms`, else from its saved copy. A server that has just restarted is compiling, slow: the page got the saved copy, the code from before, and a reload got it again. It looked like a fix that did nothing.

**Decision:** while `:browser-build` is `{:watch …}` the offline copy is off, whatever `:offline` says (`offline/settings-in-use`): pages register no worker, and the worker address answers the removing worker, so a browser that kept one drops it and its caches at its next visit. A release build (`:built`, hashed file names) keeps the copy as before.

**Why:** the offline copy is for the people using a built app on a bad connection; in development it can only show old code.

**Instead of:**
- **a shorter wait in development:** any wait loses to a long compile
- **network-first for unhashed files:** the worker would still answer from its copy when the server is down, which in development is every restart
