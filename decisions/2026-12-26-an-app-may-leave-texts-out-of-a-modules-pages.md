# An app may leave texts out of a module's pages

> Adds to [A page keeps the texts of its own language](2026-12-24-a-page-keeps-the-texts-of-its-own-language.md).

**Decision:** an app's map may have `:module-texts`: by module, the starts of the text keys its pages never show (`:leave-out`), and the starts of those among them they do (`:but-keep`). A page starting with that module fetches its catalogs from `/<catalogs-path>/for/<module>/<language>.json`, without them. Pages of other modules, and an app that says nothing, fetch the whole catalog as before. The page's settings say where, so the browser's code is the same.

render-page is told the page's `:catalog-addresses`, for an app whose head asks for the texts before its code runs.

**Why:** Iron Rainbow keeps every text of the product in one catalog, 10,450 of them, its back office's and its emails' too. A customer's phone fetched and read all of them to show a page that has a fifth.

**Instead of:**
- a list of what a module does show: a text forgotten there shows as its key's name to a customer. One forgotten here is only sent for nothing.
- a catalog file per module in the app's repository: a translator edits one file a language, and the server's own `tr` needs them all.

**The price:** the app must load another module's pages whole when texts are left out, and a test of its own should hold that no module's code names a text left out of its pages.
