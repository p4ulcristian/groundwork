# The stylesheet watch listens on the document

> Fixes [A page links a lost stylesheet again before its code runs](2026-11-21-a-page-links-a-lost-stylesheet-again-before-its-code-runs.md). From Iron Rainbow, 2026-12-20: the customizer's code was in by 0.5 s and started at 1.2 s, the moment the page's load event fired (after Google's and Facebook's scripts). `window.groundworkStylesheets` was `{}` on prod.

**Decision:** the watch and the loader listen for a stylesheet link's `load` and `error` with capturing listeners on the **document**, not on window. The page's load event stays the last resort for a browser that says nothing.

**Why:** the HTML standard stops an element's `load` event at the document (it never reaches window, so it can't be mistaken for the page's load); `error` does reach window. Listening on window, the watch heard only failures, every healthy stylesheet waited for the page's load, and so did the code: marketing scripts held the app's start.

**Instead of:**
- **checking `link.sheet` in the loader:** Chrome gives a failed link an empty sheet, the reason the watch exists
- **dropping the wait:** a lost stylesheet would be found only after the code had drawn the app unstyled
