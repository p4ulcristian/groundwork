# The browser start hands screens its store as five functions

> The user's decision, 2026-11-28. Since v8.0.18. Goes with groundwork-screens's [The store is five functions any server hands in](https://github.com/p4ulcristian/groundwork-screens/blob/main/decisions/2026-11-28-the-store-is-five-functions-any-server-hands-in.md) (v0.9.0).

**Decision:** `start-app!` still makes groundwork-live-updates's question store and keeps it (`:store` of what it returns, the sse line's handlers, a write's own changed tables), but hands groundwork-screens `(screens-store store)`: the five functions groundwork-screens v0.9.0 asks for, each a call of groundwork-live-updates. An app on groundwork changes nothing.

**Why:** groundwork-screens no longer knows groundwork-live-updates, so another app (Claudia, over its websocket frames) can use the screens with a store of its own; the composer is where groundwork's own store is put in.

**Instead of:**
- **the wrapper in groundwork-live-updates:** it would know groundwork-screens, one layer up
- **each app wrapping it:** every app on groundwork would change for what the composer already knows
