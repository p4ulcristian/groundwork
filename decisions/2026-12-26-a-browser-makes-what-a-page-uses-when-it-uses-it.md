# A browser makes what a page uses when it uses it

> The user's go, 2026-12-26, from a profile of Iron Rainbow's customizer on a slow phone (ironrainbow#2963).

**Decision:** nothing is made at a page's start for every page, message or text the app has:
- `:shapes-by-name` of the browser's start may be a function, (fn [message-name]) answering the name's three shapes: each name's are made ready when it is first sent or heard. A map still works, and is checked whole.
- a page's router is made when an address may be its (groundwork-screens v0.10.7).
- a shape's eight tools are each made when first asked for (groundwork-shaped-json v0.2.4).
- a message without arguments is its own text (groundwork-languages v0.4.6).

- the settings of a start (this one, groundwork-screens v0.10.8, groundwork-controls v0.1.17) are checked in development builds and tests, not in a release.

**Why:** of the 11 seconds a slow phone worked before the customizer's first cards, 2.5 went to a router of every page, the shapes of every message and a formatter for every label; and 1 of the seconds after to tools of shapes nobody used.

**The price:** a mistake in one page's address or one message's shapes shows when that page or message is used, not at every start. The server checks the pages, and the browser tests take the shapes as a map.
