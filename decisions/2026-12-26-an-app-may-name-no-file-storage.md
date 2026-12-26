# An app may name no file storage

> Changes in part [An app has several file storages, each with its own upload](2026-10-31-an-app-has-several-file-storages-each-with-its-own-upload.md).

> From Claudia, 2026-12-26: its files are on its servers' disks, and its first test had to name a storage at an address nothing listens on to be let through the settings' check.

**Decision:** `:file-storage :storages` may be `{}`. An app that names no storage has no files table, no upload route and no storage among what its `:make-given` is handed (`:file-storages` is `{}`). The key stays required: an app says it keeps no files, it does not forget to say.

**Why:** "at least one" made an app that keeps no files in S3 invent one: settings for a bucket that is not there, a secret that opens nothing, and a files table in its database that nothing writes. The composer already walks the storages wherever it uses them (the tables, the routes, the start and the stop), so none is the walk over nothing; only the settings' check refused it.

**Instead of:** `:file-storage` nil or left out (every part of the settings is required, so a missing one is a mistake found at the start; an empty map says the same thing without a second way to say it).

Not changed: a storage named is checked as before (a files table and an upload path of its own, its body limit under the server's).
