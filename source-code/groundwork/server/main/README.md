# groundwork.server.main

The server's one start: `start-app!` takes the app as one map (settings,
tables, changes, scope kinds, handlers, pages, background job kinds,
schedules), checks the settings (each library brings its part; every problem
at once), makes the app's one shaper from the `:shaped-json` settings and passes it to
bridge's routes, groundwork-background-jobs's workers, the page and the health checks (no
library makes its own; the running app holds it, `:shaped-json`), makes the app's
one logger from the `:logs` settings and passes its log to every library
that writes a line (the running app holds both, `:logs` and `:log`;
[the decision](../../../../decisions/2026-10-22-main-makes-one-logbook-and-passes-its-log-to-every-library.md)), migrates in development or refuses an unsafe or old database in
production, and starts the pool, the handlers (groundwork-access's check, groundwork's
`:groundwork-access/my-actions`, then groundwork-live-updates's notes; every app handler's
steps given the app's map at `:groundwork/given`),
groundwork-live-updates's listener (the `:live-updates :listening` settings), groundwork-background-jobs's
background job workers where `:background-jobs :run-here?` is true (each job's one transaction is
groundwork-access's `run-as-system!` as its kind's `:system-actor`, the app's kinds
too, so an app writes a system actor, and its sentences on the tables it
reaches, per kind of background work; every run given the same map at `:given`),
in development browser-build's
watcher of the browser build (`:browser-build {:watch options}`, checked by
browser-build before anything starts), and bridge's server (its
`:server` settings, bridge's, every key required; askers told apart by
session, else address; sse hooks for groundwork-live-updates, the ws hooks nil; files from
`:page :files`). `migrate-app!` is for the deploy, as the owner; the
`:migration` settings are each part's time limits. The page
shell answers every page address: the app's scripts and styles, and the
browser's settings (version, addresses, sse and ws reopen delays, the
question store's settings, `:live-updates :store`, the browser's groundwork-shaped-json settings,
`:browser-shaped-json`, the write retries, `:run-once :retry-writes`, pages) as
JSON in the page; its viewport, referrer policy and content security
policy are `:page` settings, and who may frame it the page's own
`:frame-ancestors` (below). What only the app knows is the app
map's `:render-page`, called for every page answer: its title, description,
head tags and the body inside `#app` (what a crawler reads before the app
draws), and the not-found page for a GET no route and no file answers
(page nil, 404); with `:content-security-policy {:policy "script-src
'nonce-{nonce}' …" :nonce? true}` each answer gets a nonce of its own, on
the shell's scripts and handed to `render-page` for the app's
([the decision](../../../../decisions/2026-10-23-a-page-says-its-own-head-and-body-through-the-apps-render-page.md)).
`render-page` runs in one read-only transaction as the request's asker,
held by the gates (groundwork-access's `run-as-asker-of-request!`, which looks the
asker up once, its first statement), and gets the asker it found,
`{:person-id :visitor-id :session-flags :token-id :outside-issuer}`, and that
`:transaction`; a request groundwork-access refuses runs no `render-page`: an
outside issuer's token that failed its check is answered 401
(`WWW-Authenticate: Bearer error="invalid_token"`), a cookie and a token at
once 403, each with its reason's text
([the decision](../../../../decisions/2026-10-27-a-pages-asker-is-found-once-in-its-one-transaction.md),
[the 401](../../../../decisions/2026-10-27-a-refused-outside-token-is-answered-401.md)).
It answers a page, `:answer :page`, or a redirect, `{:answer :redirect
:status 303 :location "/login?next=%2Fflex"}` (301, 302, 303, 307 or 308),
answered with its status and `Location`, never cached, and no shell: a
signed-out person sent to the login, not a 200 that is a login page
([the decision](../../../../decisions/2026-10-23-render-page-answers-a-page-or-a-redirect.md)):

```clojure
:render-page (fn [request page {:keys [nonce asker transaction]}]
               (cond
                 (nil? page)
                 {:answer :page :status 404 :title "Not found" :description nil :head-html "" :body-html "<main>No such page.</main>"}
                 (and (:signed-in-only? page) (nil? (:person-id asker)))
                 {:answer :redirect :status 303 :location (str "/login?next=" (java.net.URLEncoder/encode (:uri request) "UTF-8"))}
                 :else
                 {:answer :page :status 200 :title (languages/tr :site.home/title {}) :description (languages/tr :site.home/description {})
                  :head-html (str "<link rel=\"canonical\" href=\"…\">") :body-html (prerender request transaction)}))
``` The shell is in the request's
language: every request first gets it from groundwork-languages (the `:languages`
settings: the address's prefix, taken off before routing, the cookie,
Accept-Language, the default), and the shell's `<html lang>`, its
alternate links (at the `:access` `:allowed-origin`) and its JSON's
`:language` follow it; the JSON also carries the languages and each module's
stylesheet bundle (`:module-stylesheets`, browser-build's
`stylesheets-for-load-module`). Every page names the module it starts with,
`:module`, a keyword of the app's `:browser-modules` (one the root, `:depends-on
#{}`), and the app the not-found page's, `:not-found-module`: the shell links
that module's stylesheet bundle and script-tags its code, and those of every
module it depends on, root first, as browser-build's `files-for-page` reads
them from the build's manifests, once per module at the start (while watching,
after the watch's first compile); any other module loads on demand
([the decision](../../../../decisions/2026-10-27-every-page-names-the-module-it-starts-with.md),
[the routing's](../../../../decisions/2026-10-23-routing-extras-each-where-it-belongs.md)).
Every page says who may frame it, `:frame-ancestors`, required, and the app
the not-found page's, `:not-found-frame-ancestors`: `:own-site` (only the
app's own pages: `X-Frame-Options: SAMEORIGIN` and `frame-ancestors 'self'`
in the content security policy), `:no-site` (`DENY`, `'none'`) or
`:any-site` (neither: a shop's site embeds it); the `:content-security-policy`
setting names no frame-ancestors of its own
([the decision](../../../../decisions/2026-10-27-every-page-says-who-may-frame-it.md)).

```clojure
:browser-modules  {:main    {:entries [app.browser.main] :depends-on #{} :start app.browser.main/start!}   ; the root
                   :reports {:entries [app.reports.page] :depends-on #{:main} :start nil}}
:pages            {:orders/page    {:address "/orders/:order-id" :title "Order" :module :main :frame-ancestors :own-site}
                   :reports/page   {:address "/reports" :title "Reports" :module :reports      ; main's files, then reports'
                                    :frame-ancestors :own-site}
                   :customize/page {:address "/customize" :title "Customize" :module :main :frame-ancestors :any-site}}
:not-found-module :main
:not-found-frame-ancestors :own-site
```

Each language's catalog (`<catalogs-path>/<language>.json` on the
classpath) is read at the start, held by the running app as `:texts` for
the server's own texts outside a request (`(languages/with-language texts
"de" (languages/tr key args))`; inside one the request's language is
bound already), and served where the browser fetches it,
`/<catalogs-path>/<language>.json`
([the decision](../../../../decisions/2026-10-23-house-reads-the-catalogs-at-the-start-and-serves-them.md)).
Every reason a refusal may give has its text in every catalog, or the
start is refused, `:groundwork-languages/missing-texts`, naming each (groundwork-languages's
`check-texts-of-reasons`): groundwork-steps's, which bridge gives (`:groundwork-steps/too-many`,
`:groundwork-steps/failed`, `:groundwork-steps/invalid`, `:groundwork-steps/no-answer`, `:groundwork-steps/unfit`),
groundwork-access's (`:groundwork-access/signed-out`, `:groundwork-access/not-found`,
`:groundwork-access/not-allowed`, `:groundwork-access/token-refused`), groundwork's run-once ones and every handler's
`:refusals`.

```clojure
:languages {:languages [{:code "en" :name "English"} {:code "de" :name "Deutsch"}] :default "en" :cookie-name "lang"   ; groundwork-languages's; :cookie-name nil for none
            :preview-languages [] :fallback-language "en" :catalogs-path "i18n"}   ; [] in production; i18n/<language>.json
``` Every value that sets behaviour is a
setting; what stays fixed, and why:
[the decision](../../../../decisions/2026-10-22-every-value-that-sets-behaviour-is-a-setting.md).

Two plain GETs answer whoever runs the app (a deploy's proxy, a load
balancer), outside sessions, the Origin check and rate limits, at the
`:health` settings' paths, as JSON with the `:version`: live, 200 while the
process answers, no database; ready, 200 once `start-app!` has started the
server while the database answers `SELECT 1` within `:database-timeout-ms`,
else 503 with a reason. That the database matches the tables is not asked
again (the start refused a database that didn't). `stop-app!` answers ready
with 503 for `:not-ready-before-stop-ms` before the server stops:
[the decision](../../../../decisions/server/main/2026-10-22-main-answers-health-checks.md).

```clojure
:health {:live-path "/health/live" :ready-path "/health/ready"
         :database-timeout-ms 1000 :not-ready-before-stop-ms 0}
```

One more GET, for a monitor, outside them too: the `:error` lines groundwork-logs
keeps, after `?since=N`, as a JSON array, only with the `:errors` settings'
token as a bearer token (else 401). The browser's uncaught errors and
unhandled rejections, and those an app's error boundary reports, come in
as a message, `:groundwork/browser-error` (`{:kind :render-or-:uncaught
:version … :message … :stack … :url …}`), a handler of groundwork's own
(groundwork-access's session step, refusing `:groundwork-access/not-allowed` or
`:groundwork-access/token-refused`, then `:error :browser/error`, with the kind and
the bundle's version), limited per asker by `:browser-rate-limit`, and are
kept with the server's: one numbered list, which the app's monitor reads;
an app keeps none of its own
([the decision](../../../../decisions/server/main/2026-10-22-main-serves-the-kept-errors-and-logs-the-browsers.md),
[the one list](../../../../decisions/2026-10-23-browser-errors-go-to-the-composers-one-list.md)).

```clojure
:errors {:path "/groundwork/errors" :token #secret :errors/token :browser-rate-limit {:max 10 :per-ms 60000}}
```

One handler of groundwork-access's, `:groundwork-access/my-actions` (`make-my-actions-handler`):
the asker's actions by scope, and the open ones under nil kind and id, which
the browser's start names as groundwork-screens's `:actions-question`; an app's handler
of that name is refused. groundwork-access's access tables tell, so a membership or a
role changed asks it again:
[the decision](../../../../decisions/2026-10-23-the-browser-start-starts-parlor.md).

```clojure
:my-actions {:rate-limit {:max 60 :per-ms 60000}}   ; or nil for none
```

Every write runs once (`groundwork.server.main.run-once`): an app handler whose
action may write (groundwork-access's `does-action-only-read?` says no) has its steps
wrapped in one step, after groundwork-access's check, in its transaction, which
claims the request's one-time key (the `idempotency-key` header, a UUID)
for the message's name in `groundwork.run_once_keys`. A repeat by the same
person gets the first answer and saves nothing; one while the first runs
waits for it; someone else's is refused, `:groundwork/once-key-of-someone-else`,
and a key that isn't a UUID's text `:groundwork/once-key-not-a-uuid`:
groundwork's own reasons, added to every write's `:refusals` (a handler
that declares one itself is refused). Keys older than `:keep-keys-ms`
count as forgotten, and groundwork's background job `:groundwork/forget-old-once-keys`
deletes them on its cron line, run as groundwork's system actor
`:groundwork-once-keys`. A write's answer must fit its shape or
nothing is saved. A write without a key runs as it is:
[the decision](../../../../decisions/2026-10-23-every-write-runs-once-by-its-one-time-key.md).

```clojure
:run-once {:keep-keys-ms 86400000
           :forget-keys  {:cron "*/15 * * * *" :timeout-ms 60000 :attempts 3}
           :retry-writes {:times 2 :wait-ms 1000}}   ; the browser's, in the page; ends before a key is forgotten
```

Every app handler writes out `:daily-caps` beside bridge's `:rate-limit`,
`[]` for none (`groundwork.server.main.daily-caps`): `[{:max 10 :per :asker}
{:max 300 :per :everyone}]`, calls a UTC day, `:asker` the person (a token's
person too), else the visitor, else the request's address. A capped
handler's first step, after groundwork-access's check and inside a write's run-once
step, counts the call in `groundwork.daily_cap_counts`, in a transaction of
its own on a pool of its own (`:daily-caps :pool-size`), so every call let
through counts whether or not its work commits, and only callers the
check lets through spend a shared budget. Over a cap nothing is counted and
the call is refused `:groundwork/daily-cap-reached {:retry-after-ms n}`,
until midnight UTC: groundwork's own reason, added to every capped
handler's `:refusals` (and to every name's in the browser). groundwork's
background job `:groundwork/forget-old-daily-cap-counts`, run as its system
actor `:groundwork-daily-caps`, deletes the days before today:
[the decision](../../../../decisions/2026-10-23-daily-caps-are-counted-by-the-composer-after-the-permission.md).

```clojure
:daily-caps {:pool-size     2                                            ; the counts' own pool
             :forget-counts {:cron "15 0 * * *" :timeout-ms 60000 :attempts 3}}
```

```clojure
:logs         {:lowest-level :info :format :json                      ; groundwork-logs's; development :debug, :readable
                  :errors-kept 1000 :write-to :stdout}
:shaper            {:most-shapes-kept 1000                                 ; groundwork-shaped-json's settings on the JVM
                  :json-limits      {:max-nesting-depth 1000 :max-number-length 1000 :max-string-length 20000000
                                     :max-name-length 50000 :max-document-length nil :max-token-count nil
                                     :max-writing-nesting-depth 1000}}
:browser-shaped-json    {:most-shapes-kept 1000 :most-keys-kept 10000}          ; the browser's, but :exact-decimals
:postgres        {…                                                      ; groundwork-postgres's pool settings, all 21 keys
                  :metric-buckets {:query-seconds [0.001 0.005 0.025 0.1 0.5 2.5 10]
                                   :connection-acquire-seconds [0.001 0.01 0.1 1 10]
                                   :connection-usage-seconds [0.001 0.01 0.1 1 10 60]}}
:migration       {:instant-part {:statement-timeout-ms 30000 :lock-timeout-ms 5000}
                  :slow-part    {:statement-timeout-ms :none :lock-timeout-ms 5000}}
:provider-extensions ["pg_session_jwt"]                             ; the database's provider's (Neon's): never made or dropped, [] for none
:background-jobs {:run-here? true                                       ; false: no workers here, what it queues waits
                  :workers 4 :poll-ms 1000
                  :retry-first-wait-ms 30000 :retry-wait-factor 2 :retry-max-wait-ms 3600000
                  :stuck-after-time-limit-ms 60000 :forget-done-after-ms 604800000
                  :forget-done-every-ms 3600000 :stop-wait-ms 30000
                  :metric-buckets {:job-run-seconds [0.01 0.1 1 10 60 600]}}
:server          {…                                                      ; bridge's settings, every key
                  :metric-buckets {:answer-seconds [0.005 0.01 0.025 0.05 0.1 0.25 0.5 1 2.5 5 10]}}
:access        {:cookie-name "app_session" :session-days 30 :visitor-session-days 7   ; groundwork-access's
                  :renew-after-minutes 60 :allowed-origin "https://shop.example" :secure-cookie? true
                  :token-lead "shop_" :token-shown-characters 11 :token-longest-days 365 :grant-longest-days 30
                  :outside-issuers []}                                   ; or WorkOS AuthKit's, for /mcp
:live-updates        {:store     {:gather-changes-ms 50 :keep-unwatched-answers-ms 300000
                              :ask-again-at-most-every-ms 2000}           ; a question asked again at most once in it
                  :listening {:batch-window-ms 50 :check-stopped-every-ms 500
                              :reconnect-after-ms 1000 :stop-wait-ms 2000}}
:browser-build   :built                                                  ; or {:watch {…}}: browser-build's watch options
                                                                         ; but :modules, :files-folder and :log
```

`:background-jobs :run-here?` false is a server whose jobs are queued and
never run there (a preview on a copy of the database): no workers start,
the jobs it queues wait for a server that runs them, and
groundwork-background-jobs's metrics are declared all the same
(`declare-background-job-metrics!`), so each is counted; the running app's
`:workers` is nil. The rest of the part is written out either way, so a
preview's part is its quiet place's with one flag changed
([the decision](../../../../decisions/2026-10-27-a-server-may-run-no-background-jobs.md)).

What the app's own code needs of the running app it makes once, the app
map's `:make-given`, `(fn [parts] map)`, called at the start before the
handlers are made, with `{:settings :pool :run-as-system! :add-background-job-to-queue!
:shaper :meter :texts :file-storages :mailer}` (`run-as-system!` is
`(fn [system-actor {:keys [read-only? log]} f])`, `add-background-job-to-queue!`
`(fn [pool-or-transaction kind params {:keys [run-in-ms key]}])` on the app's
shaper and meter); the map it returns is in every app handler's steps'
context at `:groundwork/given` and every background job run's at `:given`,
the same map each time, and held by the running app as `:given`
([the decision](../../../../decisions/2026-10-27-handlers-get-the-apps-things-handed-in.md)).

```clojure
:make-given (fn [{:keys [pool run-as-system! add-background-job-to-queue! meter]}]
              {:pool pool :run-as-system! run-as-system! :meter meter :stripe stripe-client
               :add-job! add-background-job-to-queue!})
;; a step
{:name :orders/confirm
 :enter (fn [{:groundwork/keys [given] :as context}]
          ((:add-job! given) (:groundwork-access/transaction context) send-confirmation {:order/id id} {:run-in-ms 0 :key nil})
          …)}
```

One meter, made from the `:meter` settings and handed to groundwork-postgres's pool,
bridge's routes, groundwork-live-updates's listener and groundwork-background-jobs's workers; groundwork's
own metrics (`groundwork_stage{stage}`, `groundwork_ready_checks_total{outcome}`,
`groundwork_build_info{version}`) and groundwork-logs's counts read when the text is
written (`groundwork_logs_lines_total{level}`, `groundwork_logs_write_failures_total`,
`groundwork_logs_errors_kept`); the text at the `:metrics` path, outside sessions,
access and rate limits, only with its bearer token (else 401).
`:most-series-per-metric` covers the largest declaration: bridge's
`messages_total`, (handlers+1)×24; its `answer_seconds` and groundwork-postgres's
`query_seconds`, (names+1)×(buckets+3). `migrate-app!`'s owner pool counts
on a meter of its own, never served:
[the decision](../../../../decisions/2026-10-23-main-makes-one-meter-and-serves-its-text.md).

```clojure
:meter   {:jvm-metrics true :most-series-per-metric 5000}
:metrics {:path "/metrics" :token #secret :groundwork-metrics/token}
```

A visitor's session: a POST at the `:visitors` path, from the app's own
Origin only (else 403), groundwork-access's `start-visitor-session!`, answered
`{"visitor-id": "…"}` with its Set-Cookie; the page carries the path to the
browser's `start-visitor-session!`:
[the decision](../../../../decisions/2026-10-23-a-visitors-session-starts-on-a-post-of-houses.md).
One address (bridge's `find-client-address`, the `:server` settings'
`:client-address-header`) may POST it `:rate-limit` times; more are
answered 429 and make nothing (bridge's `make-rate-limited-ring-handler`):
[the decision](../../../../decisions/2026-10-23-the-visitor-route-is-rate-limited-by-address-with-mailrooms-buckets.md).

```clojure
:visitors {:path "/groundwork/visitor" :rate-limit {:max 10 :per-ms 60000}}
```

The REPL, groundwork-live-repl's, by the `:live-repl` settings, on a TCP address or a Unix
socket (`:address`), started last and stopped
first, groundwork's tools in `groundwork-live-repl.tools`: `(ask-as-person message asker)`,
`(why-refused asker handler-name params)`, `(explain-setting path)`, the
asker `{:person-id :visitor-id :session-flags}`; only the REPL names a
person (`ask-as-person` makes the handlers ready with groundwork-access.repl's step
in its session step's place, and answers by `answer-as`'s own path, with
no request):
[the decision](../../../../decisions/2026-10-23-the-repl-starts-last-and-house-brings-its-tools.md),
[the socket](../../../../decisions/2026-10-27-the-repl-may-listen-on-a-unix-socket.md).

```clojure
:live-repl {:mode :development :address {:kind :tcp :bind-address "127.0.0.1" :port 7888 :port-file ".nrepl-port"} :middleware []}
;; stage in a container: {:mode :ssh-only :address {:kind :unix-socket :path "/run/app/repl/live-repl.sock"} :middleware []},
;; its folder the app's user's, chmod 700; production {:mode :off :emergency-switch {…}} or {:mode :off :emergency-switch nil}
```

The app's files and email: its file storages, each named by the app in
`:file-storage :storages` (at least one), each made by groundwork-file-storage's
`make-file-storage` from its `:storage` settings and the app map's `:file-kinds`
(its own kinds of files, `[]` for none, the same for every storage), and one
mailer (groundwork-email's `make-mailer`, the `:email :sending` settings), on the
app's log and meter (and groundwork-shaped-json), held by the running app as
`:file-storages` (by name) and `:mailer`; each storage's files table
(`groundwork_file_storage.<its :storage settings' :table's name>`, no other
storage's) and `groundwork_email.emails` migrated with groundwork's tables;
groundwork-email's background job kind on the workers. A storage whose
`:upload` is a map has an upload route of its own (`groundwork.server.main.files`),
groundwork-file-storage's handler at its `:path` (no other storage's), storing
into that storage, asking groundwork-access's session step once (the Origin, or
a token; an outside token that fails its check 401), then the app map's
`:may-upload?` `(fn [asker storage-name])`, before the body is read; a storage
whose `:upload` is nil has no route. Each upload's `:max-file-bytes` must be
below `:server :max-body-bytes`
([the decision](../../../../decisions/2026-10-31-an-app-has-several-file-storages-each-with-its-own-upload.md)).
The provider's webhooks are groundwork-email's, at `:email :webhooks`' paths,
outside sessions, handing bounces to the app map's `:on-delivery-event`
`{tag f}` and every inbound email to the one `:on-inbound-email` function,
`(fn [email context])`, which routes it by its `:mailbox`:
[the decision](../../../../decisions/2026-10-23-main-makes-one-attic-and-one-postbox.md).
Each function runs in a transaction as groundwork-access's system actor `:email`
(`run-as-system!`), allowed what the app's sentences give `[:system
:email]` and nothing else:
[the decision](../../../../decisions/2026-10-23-postboxs-webhook-functions-run-as-doormans-system-actor-postbox.md).
A file is deleted by the app, with groundwork-file-storage's `delete-file!` on its
storage, `(get-in running [:file-storages :order-photos])` (or the given map's,
by name), and `(:pool running)`, after its own rows are kept, or, in a
handler's step, with groundwork-file-storage's `delete-file-after-commit!` on those and the
step's `(:groundwork-access/transaction context)`, which runs it once that
transaction commits (groundwork-postgres's `run-after-commit!`, which a step may call
itself for any work that may be lost: a cache, a harmless outside call;
work that must happen is a background job queued in the same transaction:
[groundwork-postgres's decision](https://github.com/p4ulcristian/groundwork-postgres/blob/tidy-up/decisions/2026-10-23-a-transaction-keeps-work-to-run-after-its-commit.md)).
Every transaction groundwork opens for app code carries the log of
whoever asked (groundwork-postgres's `:log`): groundwork-access's check, the message's, with its
request id and person; a job's, with its id and kind; a route's
`run-as-asker!` and `run-as-system!`, the route's; groundwork-email's webhook
functions, the app's. Work kept after the commit that fails is written
there, `:error :groundwork-postgres/after-commit-failed`.

```clojure
:file-storage {:storages {:order-photos {:storage {… :table :groundwork-file-storage/order-photos}   ; groundwork-file-storage's settings, every key
                                        :upload  {:path "/groundwork/files/order-photos" :key-prefix "orders/photos"
                                                  :allowed-content-types #{"image/png" "image/jpeg"}
                                                  :max-file-bytes 10000000 :max-files 10}}
                         :invoices     {:storage {… :table :groundwork-file-storage/invoices}
                                        :upload  nil}}}                           ; no upload route: the app stores them itself
:may-upload? (fn [{:keys [person-id]} storage-name]                              ; the app map's: who may upload to which
               (and (some? person-id) (= :order-photos storage-name)))
:email {:sending  {:provider {:name :log :level :info}                ; or {:name :postmark …}
                     :tags #{:orders/confirmation} :background-job {:timeout-ms 60000 :attempts 8}}
          :webhooks {:delivery-path "/email/delivery" :inbound-path "/email/inbound"
                     :token #secret :groundwork-email/webhook-token :inbound-domain "in.shop.example"}}
```

An app's table map says `:access` and `:live-updates`, never `:gates` or
`:on-change` (groundwork-access and groundwork-live-updates put them): one that writes either is
refused at the start, named:
[the decision](../../../../decisions/2026-10-23-an-apps-table-that-writes-what-house-puts-is-refused.md).
It writes out groundwork-postgres's `:indexes` (each a map), `:uniques`, `:checks`,
`:references` and `:triggers`, `[]` for none, and each reference what it
does on delete, on update and when it is checked; a record under a record
says groundwork-access's `:parent`, and groundwork-access adds its link and fill to them.
Beside `:tables` the app writes out groundwork-postgres's `:extensions`, `:functions`
and `:views` (`.sql` files, `[]` for none), which migrate declares with
groundwork-access's and groundwork-live-updates's own functions and those groundwork-access makes from the
sentences (`make-access-functions`). The place's settings say the extensions its database's
provider keeps, `:provider-extensions` (`[]` for none), which migrate and the
start's check declare as groundwork-postgres's `:provider-extensions`.

API: `groundwork.server.main.api` (`settings-shape`, `page-settings-shape`,
`health-settings-shape`, `migration-settings-shape`, `live-updates-settings-shape`,
`background-jobs-settings-shape`,
`my-actions-settings-shape`, `run-once-settings-shape`, `daily-caps-settings-shape`, `visitors-settings-shape`,
`browser-build-settings-shape`, `browser-shaped-json-settings-shape`,
`file-storage-settings-shape`, `email-settings-shape`,
`check-settings`, `make-groundwork-tables`, `make-ready-tables`, `migrate-app!`,
`start-app!`, `stop-app!`, `make-leak-test-answerer`: groundwork-access's leak test's
`:answer-message`, groundwork-bridge's runner plugged in, as over http, on a meter of its
own). Decisions:
[`decisions/server/main`](../../../../decisions/server/main/README.md).

The settings are one EDN file per environment, loaded by
[groundwork-settings](https://github.com/p4ulcristian/groundwork-settings) (`settings/load`): its `#secret`
references read from its sops file, its `#env` from the environment,
checked against `settings-shape`, every problem at once. Every secret in
them (`:postgres :password`, `:errors :token`, `:metrics :token`, the
bucket's keys, Postmark's and the webhooks' tokens) is groundwork-settings's, which prints
as its name; text written out where a secret belongs is refused:
[the decision](../../../../decisions/2026-10-23-secrets-are-safes-wrapped-secrets.md).

```clojure
(def running (main/start-app! {:settings (settings/load {:file  "settings/production.edn"
                                                     :shape main/settings-shape
                                                     :env   (System/getenv)})
                               :tables [shops orders] :extensions [] :functions [] :views []
                               :changes [] :scope-kinds scope-kinds
                               :handlers handlers :pages pages :browser-modules browser-modules :not-found-module :main
                               :not-found-frame-ancestors :own-site
                               :background-job-kinds [] :schedules []
                               :make-given (fn [_parts] {})   ; every handler's :groundwork/given, every job run's :given
                               :routes {}   ; the app's own server routes, records with a kind
                               :render-page render-page   ; each page's title, description, head and body
                               :file-kinds []   ; groundwork-file-storage's :kinds, the app's own kinds of files
                               :may-upload? (fn [{:keys [person-id]} _storage-name] (some? person-id))
                               :on-delivery-event {} :on-inbound-email (fn [_email _context] nil)}))
(main/stop-app! running)

;; in the app's tests: the leak test, each message answered as over http
(is (= [] (access/find-leaks (:handlers running) anna-request {:orders [order-in-another-shop]}
                              {:answer-message (main/make-leak-test-answerer running)
                               :scope-kinds scope-kinds :seed 7 :size 30})))
```

The app's own server routes (`:routes`), for what isn't a message or a
page: a provider's webhook, a login's callback, a machine's API. Each is a
record with a kind, served beside groundwork's routes and behind the same
language step
([the decision](../../../../decisions/2026-10-23-an-apps-own-server-routes-are-records-with-a-kind.md)):

```clojure
:routes {:stripe/webhook {:address "/stripe-webhook" :method :post :kind :provider
                          :rate-limit {:max 30 :per-ms 60000}
                          :handler (fn [request {:keys [log run-as-system!]}] …)}   ; the raw body, unread
         :flex/authorize {:address "/flex/authorize" :method :get :kind :person :rate-limit nil :bearer-challenge {}
                          :handler (fn [request {:keys [asker run-as-asker! sign-in!]}]
                                     {:status 302 :headers {"location" "/flex"
                                                            "set-cookie" (:set-cookie (sign-in! person-id {:session-flags #{}
                                                                                                           :session-lasts :session-days
                                                                                                           :outside-subjects {:workos workos-user-id}}))}})}
         :app/mcp        {:address "/mcp" :method :post :kind :person :rate-limit nil
                          :bearer-challenge {"resource_metadata" "https://shop.example/.well-known/oauth-protected-resource"}
                          :handler mcp/answer}}
```

A `:person` route is a person's, from their browser (the session's
cookie) or a script (a token groundwork-access made for them, or an outside
issuer's the `:access` settings name, `Authorization: Bearer`). It runs
groundwork-access's session step first, which finds who asks: by a
cookie a request that isn't a GET must come from the app's own pages, a
request with both a cookie and a token is refused, else 403, its body the
text of `:groundwork-access/not-allowed` in the request's language; an outside
token that fails its check is refused 401, `WWW-Authenticate: Bearer` with
the route's `:bearer-challenge` params (an MCP server's `resource_metadata`;
`{}` for none) and `error="invalid_token"`, its body the text of
`:groundwork-access/token-refused`. The handler
gets what groundwork-access found (`asker`, with the `:token-id` or
`:outside-issuer` it came by), `run-as-asker!` (a transaction as the
request's asker, held by the gates, carrying the route's log), `answer-as` (a message answered as
the request's asker, through every check a browser's message gets and each
handler's rate limit, counted per token or cookie), `sign-in!`
(`(sign-in! person-id {:session-flags :session-lasts :outside-subjects})`,
groundwork-access's options written out: `:session-lasts :session-days`, or
`{:minutes 60}` for an impersonated session, never pushed out; the
person's subject at each outside issuer the login proved) and
`sign-out!`. A `:provider` route reads no session and no token and
proves its caller itself; it has no asker. No code names a person: a token
call goes where a browser's does, the messages' own route or a `:person`
route
([the decision](../../../../decisions/2026-10-23-a-token-call-arrives-where-a-browsers-does.md)):

```clojure
;; MCP's JSON-RPC, turned into a message and answered as the token's person
(fn [request {:keys [answer-as]}]
  {:status 200 :body (json-text (answer-as {:orders/of-shop {"shop/id" "…"}}   ; JSON data, as the browser sends it
                                           request))})
``` An address groundwork serves, or two routes at one address
and method, refuse the start.

Its test starts the whole server as production does (`migrate-app!` as the
owner, `start-app!` as a role that owns nothing) and follows a new order
through groundwork-live-updates to every open sse line, as only its table, and each person's
asking again through the gates to only their own shop's orders; then the health checks: live
and ready without origin or session; ready 503 at its timeout while every
connection is held, 503 while the app's role can't log in, 200 again after
each; 503 while stopping; the metrics route, the visitor route and the
REPL's tools over a real nREPL connection on a Unix socket, three file storages
migrated, each upload route (who may, asked by its storage's name; none for a
storage without one; a file stored into each storage's own table when a
bucket is given), an email queued in a transaction and sent
by the workers, and its bounce handed to the app by its tag; each page's
framing headers, a page's asker looked up once and its rows read in its
transaction, an outside token refused 401 (a page, an upload, an app
route with its challenge) and in a message's answer, the given map in a
handler's steps and a job's run, and a second server with `:run-here?`
false that runs no workers and counts the job it queues. The end-to-end test
(`groundwork.end-to-end-test`) drives a sample app in a headless browser.

## The offline copy

With `:offline` naming pages, they keep a copy on the device: one service
worker at `/groundwork/offline-worker.js`, made from the running build, keeps
each such page, its modules (with `:also-modules`) and catalogs, and the
answers groundwork-access names the same for everyone, and answers from them
when the server is slow (`:wait-ms`) or gone. The browser half registers it
at the page's scope and tells the app of an answer from the copy,
`[:groundwork.offline/copy]`. `:offline :none` serves a worker that removes
itself. `groundwork.server.main.offline`;
[the decision](../../../../decisions/2026-12-04-a-page-may-keep-an-offline-copy.md).
