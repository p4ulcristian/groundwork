# A browser error carries the request's User-Agent

> Builds on [Main serves the kept errors to a monitor, and logs the browser's](2026-10-22-main-serves-the-kept-errors-and-logs-the-browsers.md).

**Decision:** the browser error's log line gets one more data key, `:browser/ua`: the request's `User-Agent` header as sent, clipped to 400 characters, left out when the request has none. Nothing changes in the browser: the header comes with every message already.

**Why:** a monitor reading the kept errors can't tell what a failure broke on: an iPhone's Safari, an old Chrome on a Mac, a Windows PC. Apps worked around it by putting `navigator.userAgent` into the stack (Iron Rainbow's boot splash does), which hides the real stack and works for one kind of error only. The header is on the request the server already handles, so every browser error gets it at no cost to the page.

**The price:** each browser error line grows by up to 400 characters. The User-Agent is what the browser says it is; a browser can lie, and some (Safari, Chrome's reduced UA) round their versions.

**Instead of:**
- the browser sending `navigator.userAgent` in the message: a second copy of what the header already says, and a field a page could fill with anything
- parsing it into device, system and browser here: that's the monitor's reading, and what it reads out changes more often than the logs do
- the whole header unclipped: a header can be long, and the log is kept
