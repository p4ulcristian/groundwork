# The browser start takes the app's keyboard shortcuts

> Replaced by [The browser start takes the app's controls](2026-12-15-the-browser-start-takes-the-apps-controls.md) (v8.6.0).

> The user's decision, 2026-12-15 (Iron Rainbow #2629). Since v8.5.0, with groundwork-screens v0.10.2.

**Decision:** `start-app!` takes a required `:shortcuts` option, every keyboard shortcut the app has (groundwork-screens's shortcut-shape; `[]` for none), and dispatches `:groundwork-screens/start-keys` after the other four starts, with the browser's platform (`groundwork-screens.api/find-platform`).

**Why:** groundwork starts groundwork-screens for the app; the keys part is one more of its starts, so the app declares its shortcuts where it declares its pages and their questions, once ([groundwork-screens's decision](https://github.com/p4ulcristian/groundwork-screens/blob/main/decisions/2026-12-15-keyboard-shortcuts-are-data-one-listener-one-list.md)).

**Instead of:**
- **an optional key:** groundwork's settings are all required; an app with no shortcuts says `[]`
- **the app dispatching start-keys itself:** every other start is groundwork's; one more place an app could forget it
