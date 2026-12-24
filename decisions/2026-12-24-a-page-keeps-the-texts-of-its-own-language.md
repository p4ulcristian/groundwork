# A page keeps the texts of its own language, and texts it has are not sent again

> The user's decision, 2026-12-24, from Iron Rainbow's customizer on a slow connection (ironrainbow#2963). Changes one part of [A page may keep an offline copy](2026-12-04-a-page-may-keep-an-offline-copy.md): the worker no longer downloads every language's catalog.

**Decision:**
- the offline copy keeps only the catalogs a page reads: its language's and the fallback language's. The page shell names them (`:offline-catalogs`), the browser half tells the worker each time the worker says it has the page (`catalogs` in `groundwork-offline/keep`), and the worker keeps those of them it knows (its CONFIG's `catalogs`). Another language is kept when a page moves to it: its fetch passes through the worker.
- a catalog is answered with an `etag` (the start of its SHA-256) and a request that names it in `if-none-match` with 304 and no body. It stays `no-cache`: asked every time, so a deploy's new texts are what the next fetch gets.

**Why:** Iron Rainbow's catalogs are about 190 KB each compressed. Every first visit downloaded three to read one, and every later visit the one again, though nothing had changed: a second or more on a slow phone, each time.

**The price:** a visitor who reads in one language and is offline when they switch to another gets the texts of neither copy: the switch fails as it does without an offline copy.

**Instead of:**
- **the worker guessing from the page's address:** a cookie or the browser's own setting picks the language too; only the server knows what it chose
- **a hash in the catalog's name:** every fetch would need the name from the page, and a move to another language has no page load to read it from
