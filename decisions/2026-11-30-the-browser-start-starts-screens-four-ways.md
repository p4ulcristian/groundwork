# The browser start starts groundwork-screens' four parts

> The user's decision, 2026-11-30. Since v8.1.0. Goes with groundwork-screens's [Four starts, each its own settings](https://github.com/p4ulcristian/groundwork-screens/blob/main/decisions/2026-11-30-four-starts-each-its-own-settings.md) (v0.10.0).

**Decision:** `start-app!` dispatches groundwork-screens' four starts in order (answers, can-i, texts, pages), each with its own settings, where it dispatched the one start before. What an app hands `start-app!` doesn't change.

**Why:** groundwork-screens v0.10.0 has no single start any more (a clean break, the user's choice). An app on groundwork starts screens only through `start-app!`, so it changes nothing; code that starts screens itself (a test helper) dispatches the starts it needs.
