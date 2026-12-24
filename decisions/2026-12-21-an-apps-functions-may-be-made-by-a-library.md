# An app's functions may be made by a library

> From Iron Rainbow, 2026-12-21 (ironrainbow#2946): groundwork-postgres's history makes its two trigger functions from the app's settings (`history-functions`, `{:name :sql}`), and the app map's `:functions` took only `.sql` files, so the app refused to start.

**Decision:** the app map's `:functions` holds `.sql` files on the classpath or functions a library made from data, `{:name :sql}` as groundwork-postgres declares them. The composer hands both to groundwork-postgres with groundwork-access's own made functions, as before.

**Why:** groundwork-postgres already takes made functions; the app map was the one place that didn't.

**Instead of:**
- **the composer adding the history itself**: a new app key and the composer naming every write's who and why; worth it once a second app keeps a history, not before
- **writing the made functions out as files in the app**: the same text twice, and stale the day the library changes it
