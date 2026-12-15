# The browser start takes the app's controls

> The user's decision, 2026-12-15 (Iron Rainbow #2629). Since v8.6.0, with groundwork-controls v0.1.0 and groundwork-screens v0.10.3. Replaces [The browser start takes the app's keyboard shortcuts](2026-12-15-the-browser-start-takes-the-apps-shortcuts.md).

**Decision:** `start-app!` takes a required `:controls` option, `{:shortcuts :navigation :gamepad}`, groundwork-controls's start settings the app gives: every shortcut for the keyboard and pads (`[]` for none), whether the arrows and the pad move the focus, the pad's timing (nil for no pads). groundwork adds `:platform` (`groundwork-controls.api/find-platform`) and `:find-page-name` (groundwork-screens's `find-page`, the page shown) and starts groundwork-controls after groundwork-screens. v8.5.0's `:shortcuts` and its `start-keys` are gone: the keys left groundwork-screens for [groundwork-controls](https://github.com/p4ulcristian/groundwork-controls).

**Why:** groundwork starts the browser's libraries for the app; the app declares its controls where it declares its pages, once, and the two libraries meet only through one function groundwork writes.

**Instead of:**
- **the app starting groundwork-controls itself:** every other browser start is groundwork's
- **groundwork-controls reading groundwork-screens's db:** it would depend on screens' insides; find-page is screens' api
