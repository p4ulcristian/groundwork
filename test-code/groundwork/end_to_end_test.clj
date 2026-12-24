(ns groundwork.end-to-end-test
  "groundwork from end to end: a sample app (groundwork-test.sample.*: shops and
   their orders, Anna in one shop and Bob in another, one page \"orders
   of my shop\" with a write \"add order\", English and German, one module
   loaded on demand), its browser half release-built by browser-build, started
   by groundwork's own start-app! on a throwaway Postgres, served over HTTP and
   driven by a headless browser over the DevTools protocol
   (groundwork-test.cdp). No window opens.

   Runs when GROUNDWORK_SQL_TEST_PORT (and _USER, a superuser) and
   GROUNDWORK_E2E_BROWSER (a headless shell or Chrome) are set:

     GROUNDWORK_SQL_TEST_PORT=5499 GROUNDWORK_SQL_TEST_USER=$USER \\
     GROUNDWORK_E2E_BROWSER=~/.cache/ms-playwright/chromium_headless_shell-1248/chrome-linux/headless_shell \\
     clojure -X:test :nses '[groundwork.end-to-end-test]'"
  (:require
   [groundwork-postgres.api :as postgres]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.api :as access]
   [groundwork-test.cdp :as cdp]
   [groundwork-test.sample.server :as sample]
   [groundwork.server.main.api :as main]
   [jsonista.core :as json]
   [groundwork-logs.api :as logs]
   [groundwork-metrics.api :as metrics]
   [groundwork-settings.api :as settings]
   [groundwork-browser-build.api :as browser-build])
  (:import
   (java.net ServerSocket URI)
   (java.net.http HttpClient HttpRequest HttpResponse$BodyHandlers)
   (java.nio.file Files)
   (java.nio.file.attribute FileAttribute)
   (java.util Base64)))

(def ^:private postgres-port (some-> (System/getenv "GROUNDWORK_SQL_TEST_PORT") parse-long))
(def ^:private owner (System/getenv "GROUNDWORK_SQL_TEST_USER"))
(def ^:private browser-binary (System/getenv "GROUNDWORK_E2E_BROWSER"))

(def ^:private anna #uuid "0a000000-0000-4000-8000-00000000000a")
(def ^:private bob #uuid "0b000000-0000-4000-8000-00000000000b")
(def ^:private annas-shop #uuid "5a000000-0000-4000-8000-00000000005a")
(def ^:private bobs-shop #uuid "5b000000-0000-4000-8000-00000000005b")

(def ^:private lines
  "The lines the app's logger wrote, as JSON data."
  (atom []))

(defn- find-free-port []
  (with-open [socket (ServerSocket. 0)] (.getLocalPort socket)))

(defn- make-temporary-folder [prefix]
  (str (Files/createTempDirectory prefix (make-array FileAttribute 0))))

(defn- make-database-settings [user]
  {:host "localhost" :port postgres-port :database "postgres" :user user :password nil
   :tls :off :tls-root-cert nil :pool-size 8
   :connection-wait-ms 30000 :connection-check-wait-ms 5000
   :connection-max-lifetime-ms 1800000 :connection-keepalive-every-ms 120000
   :leak-warning-after-ms :none
   :connect-timeout-seconds 10 :read-timeout-seconds :none :tcp-keepalive? false
   :statement-timeout-ms 5000 :lock-timeout-ms :none :idle-in-transaction-timeout-ms :none
   :time-zone "UTC"
   :metric-buckets {:query-seconds [0.001 0.01 0.1 1] :connection-acquire-seconds [0.001 0.01 0.1 1]
                    :connection-usage-seconds [0.001 0.01 0.1 1]}})

(defn- make-storage-settings
  "One storage's groundwork-file-storage settings, recording into this files table;
   a bucket nothing answers at (the test uploads no file)."
  [table]
  {:endpoint "http://127.0.0.1:1" :bucket "sample" :access-key (settings/make-secret :groundwork-file-storage/access-key "key")
   :secret-key (settings/make-secret :groundwork-file-storage/secret-key "secret")
   :region "us-east-1" :table table :public-url nil :cache-purge nil
   :longest-link-seconds 300 :head-bytes 4096 :deletes? true
   :connect-timeout-ms 1000 :request-timeout-ms 1000
   :retries {:max-retries 0 :first-wait-ms 0 :max-wait-ms 0}})

(defn- make-settings [user server-port files-folder]
  {:version           "e2e-1"
   :shaped-json              {:most-shapes-kept 1000
                       :json-limits      {:max-nesting-depth 1000 :max-number-length 1000 :max-string-length 20000000
                                          :max-name-length 50000 :max-document-length nil :max-token-count nil
                                          :max-writing-nesting-depth 1000}}
   :browser-shaped-json      {:most-shapes-kept 1000 :most-keys-kept 10000}
   :logs           {:lowest-level :info :format :json :errors-kept 100
                       :write-to     #(swap! lines conj (json/read-value %))}
   :metrics           {:jvm-metrics true :most-series-per-metric 5000
                       :route {:path "/metrics" :token (settings/make-secret :groundwork-metrics/token "the-metrics-token")}}
   :live-repl             {:mode :off :emergency-switch nil}
   :errors            {:path "/groundwork/errors" :token (settings/make-secret :errors/token "the-errors-token") :browser-rate-limit {:max 10 :per-ms 60000}}
   :migrate-at-start? false
   :browser-build     :built
   :bridge            {:ip "127.0.0.1" :port server-port :proxy-protocol :disable :client-address-header nil :server-header nil
                       :max-body-bytes 8388608 :max-request-head-bytes 8192 :max-ws-message-bytes 4194304
                       :idle-timeout-ms 60000 :threads {:min 8 :max 50 :idle-timeout-ms 60000}
                       :addresses {:http "/groundwork/http" :sse "/groundwork/sse" :ws "/groundwork/ws"}
                       :ping-every-ms 1000 :sse-reconnect-after-ms 1000 :ws-reopen-after-ms 1000
                       :stop-wait-ms 2000 :stop-wait-after-cut-ms 500
                       :rate-limit-buckets-before-cleanup 10000
                       :metric-buckets {:answer-seconds [0.005 0.05 0.5 5]}}
   :postgres          (make-database-settings user)
   :migration         {:instant-part {:statement-timeout-ms 10000 :lock-timeout-ms 5000}
                       :slow-part    {:statement-timeout-ms :none :lock-timeout-ms 5000}}
   :provider-extensions []
   :access          {:cookie-name "e2e_session" :session-days 1 :visitor-session-days 1 :renew-after-minutes 60
                       :allowed-origin (str "http://127.0.0.1:" server-port) :secure-cookie? false
                       :token-lead "e2e_" :token-shown-characters 10 :token-longest-days 30 :grant-longest-days 30
                       :outside-issuers []}
   :visitors          {:path "/groundwork/visitor" :rate-limit {:max 10 :per-ms 60000}}
   :my-actions        {:rate-limit nil}
   :daily-caps        {:pool-size 2 :forget-counts {:cron "15 0 * * *" :timeout-ms 10000 :attempts 1}}
   :run-once          {:keep-keys-ms 600000
                       :forget-keys  {:cron "0 * * * *" :timeout-ms 10000 :attempts 1}
                       :retry-writes {:times 2 :wait-ms 300}}
   :background-jobs   {:run-here? true :workers 1 :poll-ms 1000
                       :retry-first-wait-ms 30000 :retry-wait-factor 2 :retry-max-wait-ms 3600000
                       :stuck-after-time-limit-ms 60000 :forget-done-after-ms 604800000
                       :forget-done-every-ms 3600000 :stop-wait-ms 2000
                       :metric-buckets {:job-run-seconds [0.1 1 10]}}
   ;; two storages: the sample's order photos with their upload route, its invoices without one
   :file-storage      {:storages {:order-photos {:storage (make-storage-settings :groundwork-file-storage/order-photos)
                                                 :upload  {:path "/groundwork/files/order-photos" :key-prefix "sample/orders"
                                                           :allowed-content-types #{"image/png"} :max-file-bytes 1000000 :max-files 1}}
                                  :invoices     {:storage (make-storage-settings :groundwork-file-storage/invoices)
                                                 :upload  nil}}}
   :email           {:sending  {:provider {:name :log :level :info} :tags #{:sample/none}
                                  :background-job {:timeout-ms 10000 :attempts 1}}
                       :webhooks {:delivery-path "/email/delivery" :inbound-path "/email/inbound"
                                  :token (settings/make-secret :groundwork-email/webhook-token "the-webhook-token-0123") :inbound-domain "in.sample.test"}}
   :live-updates          {:store     {:gather-changes-ms 50 :keep-unwatched-answers-ms 300000 :ask-again-at-most-every-ms 0}
                       :listening {:batch-window-ms 50 :check-stopped-every-ms 500
                                   :reconnect-after-ms 1000 :stop-wait-ms 2000}}
   :languages         {:languages [{:code "en" :name "English"} {:code "de" :name "Deutsch"}] :default "en" :cookie-name nil
                       :preview-languages [] :fallback-language "en" :catalogs-path "groundwork_test/sample/i18n"}
   :page              {:viewport "width=device-width, initial-scale=1"
                       :content-security-policy :none :referrer-policy "same-origin" :script-loading :deferred-tags
                       :files {:folder files-folder :hashed-name-min-hex-digits 8 :hashed-file-cache-seconds 31536000}}
   ;; the orders page keeps an offline copy, with the reports it loads on demand
   :offline           {:pages         {:orders/page {:also-modules [:reports]}}
                       :wait-ms       1000
                       :most-kept     {:pages 20 :code 100 :answers 100 :outside 100}
                       :outside-files []}
   :health            {:live-path "/health/live" :ready-path "/health/ready"
                       :database-timeout-ms 1000 :not-ready-before-stop-ms 2000}})

(defn- build-browser-half!
  "The sample's browser half, release-built by browser-build into a new folder,
   as the deploy builds it; returns the folder."
  []
  (let [folder (make-temporary-folder "groundwork-e2e-files")]
    (with-out-str (browser-build/build-for-release! {:modules            sample/browser-modules
                                                :files-folder       folder
                                                :cache-folder       ".shadow-cljs"
                                                :compile-threads    4
                                                :browsers {:boot {:chrome 80 :safari 14 :ios-safari 14 :firefox 78} :full {:chrome 109 :safari 16 :ios-safari 16 :firefox 121}}
                                                :resolve            {}
                                                :closure-defines    {}
                                                :warnings-as-errors #{}
                                                :silenced-warnings  #{}
                                                :rewrite-css?                false
                                                :download-timeout-ms 60000
                                                :on-undefined-custom-property :fail
                                                :custom-properties-set-elsewhere #{}
                                                :source-maps?       false
                                                :gzip-level         1
                                                :package-installer  :npm
                                                :scripts-beside-the-build []
                                                :browser-api-baseline nil
                                                :strip-script       nil}))
    folder))

(defn- start-owner-pool! []
  (let [log (logs/log-function (logs/make-logger {:lowest-level :error :format :json :errors-kept 10
                                                         :write-to     (fn [_])}))]
    (postgres/start-pool! (make-database-settings owner)
                          {:log log :meter (metrics/make-meter {:jvm-metrics false :most-series-per-metric 10000} {:log log})})))

(defn- run-sql! [pool text]
  (postgres/run-statement! pool (postgres/make-query-from-sql-text "e2e setup" text) {}))

(defn- count-orders-with-note [pool note]
  (:n (postgres/find-one-row pool (postgres/make-query-from-sql-text "e2e: orders with a note"
                                                                     "SELECT count(*) AS n FROM orders WHERE order__note = param('order/note')")
                             {:order/note note})))

(defn- make-database-afresh!
  "As the owner: an empty database, the role the app runs as, the
   migration, two shops, Anna founding one and Bob the other, and one
   order in each."
  [owner-pool app]
  (run-sql! owner-pool (str "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public; DROP SCHEMA IF EXISTS groundwork_postgres CASCADE; "
                            "DROP SCHEMA IF EXISTS groundwork_background_jobs CASCADE; DROP SCHEMA IF EXISTS groundwork_access CASCADE; DROP SCHEMA IF EXISTS groundwork CASCADE; "
                            "DROP SCHEMA IF EXISTS groundwork_file_storage CASCADE; DROP SCHEMA IF EXISTS groundwork_email CASCADE"))
  (run-sql! owner-pool "DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'groundwork_e2e_app') THEN CREATE ROLE groundwork_e2e_app LOGIN; END IF; END $$")
  (with-out-str (main/migrate-app! app (make-database-settings owner) "groundwork_e2e_app"))
  (run-sql! owner-pool (str "INSERT INTO shops VALUES ('" annas-shop "', 'Anna''s'), ('" bobs-shop "', 'Bob''s')"))
  (postgres/run-in-transaction! owner-pool {:read-only? false :log nil}
                                (fn [transaction]
                                  (access/add-scope! transaction sample/scope-kinds :shop annas-shop anna nil)
                                  (access/add-scope! transaction sample/scope-kinds :shop bobs-shop bob nil)))
  (run-sql! owner-pool (str "INSERT INTO orders (order__shop_id, order__note) VALUES ('" annas-shop "', 'a-seed'), ('" bobs-shop "', 'b-seed')"))
  (run-sql! owner-pool (str "INSERT INTO notices (notice__shop_id, notice__text) VALUES ('" annas-shop "', 'Closed Monday'), ('" bobs-shop "', 'Open late')")))

(defn- get-text
  "A plain GET: [status body], with a bearer token when given."
  [url token]
  (let [response (.send (HttpClient/newHttpClient)
                        (cond-> (HttpRequest/newBuilder (URI. url))
                          token (.header "authorization" (str "Bearer " token))
                          true  (.build))
                        (HttpResponse$BodyHandlers/ofString))]
    [(.statusCode response) (.body response)]))

(defn- read-metric
  "A sample's value in the metrics text, or nil."
  [text sample-name]
  (some->> (str/split-lines text)
           (some #(when (str/starts-with? % (str sample-name " ")) %))
           (re-find #" (\S+)$")
           second
           parse-double))

(defn- list-notes [connection page]
  (cdp/evaluate connection page "Array.from(document.querySelectorAll('#orders li')).map(li => li.textContent)"))

(defn- wait-for-notes
  "The page's notes once they are these, else what they are after timeout-ms."
  [connection page notes timeout-ms]
  (or (cdp/wait-for connection page (str "(() => { const n = Array.from(document.querySelectorAll('#orders li')).map(li => li.textContent);"
                                         " return JSON.stringify(n) === " (json/write-value-as-string (json/write-value-as-string notes))
                                         " ? n : null })()")
                    timeout-ms)
      (list-notes connection page)))

(defn- find-header [headers header-name]
  (some (fn [[k v]] (when (= header-name (str/lower-case (name k))) v)) headers))

(defn- has-program? [program-name]
  (some #(.canExecute (io/file % program-name)) (str/split (or (System/getenv "PATH") "") #":")))

(deftest the-sample-apps-development-settings-load
  (if-not (has-program? "sops")
    (println "groundwork.end-to-end-test: the development settings skipped, sops is not on the PATH")
    (let [settings (settings/load {:file  "test-code/groundwork_test/sample/settings/development.edn"
                               :shape main/settings-shape
                               :env   {"PATH"                 (System/getenv "PATH")
                                       "SAMPLE_DATABASE_PORT" "5432"
                                       "SAMPLE_DATABASE_USER" "sample"}})]
      (is (= settings (main/check-settings settings)) "groundwork's own check takes them as they are")
      (is (= 5432 (get-in settings [:postgres :port])) "#env filled, as its type")
      (is (= "#secret :errors/token" (pr-str (get-in settings [:errors :token]))) "a secret prints as its name")
      (is (= "development-only-errors-token" (settings/reveal (get-in settings [:errors :token])))
          "read from the development sops file, with the development-only key")
      (is (not (str/includes? (pr-str settings) "development-only-")) "no secret's text in the settings printed"))))

(deftest the-sample-app-in-a-headless-browser
  (if-not (and postgres-port browser-binary)
    (println "groundwork.end-to-end-test: skipped, GROUNDWORK_SQL_TEST_PORT and GROUNDWORK_E2E_BROWSER are not both set")
    (let [files-folder (build-browser-half!)
          server-port  (find-free-port)
          origin       (str "http://127.0.0.1:" server-port)
          app          (sample/make-app (make-settings "groundwork_e2e_app" server-port files-folder))
          owner-pool   (start-owner-pool!)]
      (try
        (make-database-afresh! owner-pool app)
        (let [running    (main/start-app! app)
              stopped?   (atom false)
              connection (cdp/launch! browser-binary)
              sign-in    #(:set-cookie (access/sign-in! (:pool running) {:headers {}} %
                                                         {:settings (:access (:settings app)) :tables (:tables app) :session-flags #{}
                                                          :session-lasts :session-days :outside-subjects {}}))
              annas      (cdp/make-context! connection)
              bobs       (cdp/make-context! connection)
              dialogs    (atom [])
              failed-add (atom nil)
              adds-seen  (atom [])
              metrics    #(second (get-text (str origin "/metrics") "the-metrics-token"))]
          (cdp/set-cookie! connection annas "127.0.0.1" (sign-in anna))
          (cdp/set-cookie! connection bobs "127.0.0.1" (sign-in bob))
          ;; a dialog is answered "no" (the unsaved guard's confirm), on the hook's own thread
          (cdp/add-hook! connection (fn [{:keys [method sessionId params]}]
                                      (when (= "Page.javascriptDialogOpening" method)
                                        (swap! dialogs conj (:message params))
                                        (cdp/send! connection sessionId "Page.handleJavaScriptDialog" {:accept false}))))
          ;; while Fetch is on: the first "add order" answer is lost on its way (the server saved it), the rest pass
          (cdp/add-hook! connection (fn [{:keys [method sessionId params]}]
                                      (when (= "Fetch.requestPaused" method)
                                        (let [{:keys [requestId request]} params
                                              add? (str/includes? (str (:postData request)) "orders/add")]
                                          (when add? (swap! adds-seen conj (find-header (:headers request) "idempotency-key")))
                                          (if (and add? (compare-and-set! failed-add nil :failing))
                                            (let [{:keys [body base64Encoded]} (cdp/send! connection sessionId "Fetch.getResponseBody" {:requestId requestId})]
                                              (reset! failed-add (if base64Encoded (String. (.decode (Base64/getDecoder) ^String body) "UTF-8") body))
                                              (cdp/send! connection sessionId "Fetch.failRequest" {:requestId requestId :errorReason "ConnectionReset"}))
                                            (cdp/send! connection sessionId "Fetch.continueRequest" {:requestId requestId}))))))
          (try
            (let [anna-1 (cdp/open-page! connection annas)
                  anna-2 (cdp/open-page! connection annas)
                  bob-1  (cdp/open-page! connection bobs)]
              (testing "1. the page loads in its language; /de/… is German, from groundwork-languages's catalog"
                (cdp/go-to! connection anna-1 (str origin "/shops/" annas-shop "/orders"))
                (is (= "Orders of my shop" (cdp/wait-for connection anna-1 "document.querySelector('#title')?.textContent || null" 15000)))
                (is (= "en" (cdp/evaluate connection anna-1 "document.documentElement.lang")))
                (cdp/go-to! connection anna-2 (str origin "/de/shops/" annas-shop "/orders"))
                (is (= "Bestellungen meines Ladens"
                       (cdp/wait-for connection anna-2 "document.querySelector('#title')?.textContent || null" 15000)))
                (is (= "de" (cdp/evaluate connection anna-2 "document.documentElement.lang")))
                (is (= "Bestellung hinzufügen" (cdp/wait-for connection anna-2 "document.querySelector('#add')?.textContent || null" 5000))))
              (testing "2. the sse line opens; Anna sees only her shop's orders (the gates)"
                (is (some #(and (str/ends-with? (get-in % [:params :response :url]) "/groundwork/sse")
                                (= 200 (get-in % [:params :response :status]))
                                (= "text/event-stream" (get-in % [:params :response :mimeType])))
                          (cdp/list-events connection (:session-id anna-1) "Network.responseReceived"))
                    "the browser's sse line, answered as an event stream")
                (is (= ["a-seed"] (wait-for-notes connection anna-1 ["a-seed"] 5000)) "shop B's b-seed never reaches her")
                (is (= "open" (cdp/wait-for connection anna-1 "document.querySelector('#line')?.dataset.line || null" 5000))
                    "the app's :on-line-change heard it open"))
              (testing "3. Bob adds in his shop: his screen changes, Anna's doesn't; Anna adds in hers: her other open screen updates, not reloaded"
                (cdp/go-to! connection bob-1 (str origin "/shops/" bobs-shop "/orders"))
                (is (= ["b-seed"] (wait-for-notes connection bob-1 ["b-seed"] 10000)))
                (cdp/evaluate connection anna-1 "window.sampleNotReloaded = true")
                (cdp/type-text! connection bob-1 "#note" "b-new")
                (cdp/click! connection bob-1 "#add")
                (is (= ["b-seed" "b-new"] (wait-for-notes connection bob-1 ["b-seed" "b-new"] 5000)))
                (Thread/sleep 1500)
                (is (= ["a-seed"] (list-notes connection anna-1)) "Bob's order never shows on Anna's screen")
                (cdp/type-text! connection anna-2 "#note" "a-new")
                (cdp/click! connection anna-2 "#add")
                (is (= ["a-seed" "a-new"] (wait-for-notes connection anna-1 ["a-seed" "a-new"] 5000))
                    "the other tab hears the ring and asks again")
                (is (true? (cdp/evaluate connection anna-1 "window.sampleNotReloaded === true")) "without a reload"))
              (testing "4. can-i? shows the add button to Anna in her shop only"
                (is (true? (cdp/evaluate connection anna-1 "document.querySelector('#add') !== null")))
                (cdp/go-to! connection anna-2 (str origin "/shops/" bobs-shop "/orders"))
                (is (= "Not found." (cdp/wait-for connection anna-2 "document.querySelector('main')?.dataset.actions === 'ready' && document.querySelector('#refused')?.textContent || null" 10000))
                    "Bob's shop's orders: the handler acts in the shop it names, which Anna isn't in")
                (is (= [] (list-notes connection anna-2)))
                (is (false? (cdp/evaluate connection anna-2 "document.querySelector('#add') !== null")) "and no add button"))
              (testing "5. a write whose answer is lost is sent again with the same one-time key: one row, the same answer"
                (cdp/send! connection (:session-id anna-1) "Fetch.enable" {:patterns [{:urlPattern "*/groundwork/http" :requestStage "Response"}]})
                (cdp/type-text! connection anna-1 "#note" "a-retry")
                (cdp/click! connection anna-1 "#add")
                (let [shown (cdp/wait-for connection anna-1 "(t => t.startsWith('ready ') ? t : null)(document.querySelector('#last-add').textContent)" 10000)]
                  (cdp/send! connection (:session-id anna-1) "Fetch.disable" {})
                  (is (= 2 (count @adds-seen)) "sent twice")
                  (is (and (some? (first @adds-seen)) (apply = @adds-seen)) "with the same key")
                  (is (= 1 (count-orders-with-note owner-pool "a-retry")) "saved once")
                  (is (= (str "ready " (get-in (json/read-value @failed-add) ["orders/add" "order/id"])) shown)
                      "the answer shown is the one that was lost: the server kept it for the key")))
              (testing "6. an error thrown in the browser, and one an error boundary reports, reach the one errors list"
                (cdp/evaluate connection anna-1 "setTimeout(() => { throw new Error('e2e boom') }, 0), true")
                (cdp/evaluate connection anna-1 "window.sampleReportRenderError('e2e render boom'), true")
                (is (= 401 (first (get-text (str origin "/groundwork/errors?since=0") nil))))
                (let [find-kept (fn [kind]
                                  (loop [tries 50]
                                    (let [[_ body] (get-text (str origin "/groundwork/errors?since=0") "the-errors-token")
                                          found    (some #(when (and (= "browser/error" (get % "event"))
                                                                     (= kind (get-in % ["data" "browser/kind"])))
                                                            %)
                                                         (json/read-value body))]
                                      (if (or found (zero? tries)) found (do (Thread/sleep 100) (recur (dec tries)))))))
                      uncaught  (find-kept "uncaught")
                      render    (find-kept "render")]
                  (is (str/includes? (str (get-in uncaught ["data" "browser/message"])) "e2e boom"))
                  (is (= (str anna) (get-in uncaught ["context" "person-id"])) "with who was asking")
                  (is (= "e2e render boom" (get-in render ["data" "browser/message"])) "report-browser-error!, :kind :render")
                  (is (= ["e2e-1" "e2e-1"] (map #(get-in % ["data" "browser/version"]) [uncaught render]))
                      "with the page's version")))
              (testing "7. /metrics, only with its token: bridge's messages, groundwork-postgres's query times, groundwork-logs's lines"
                (is (= 401 (first (get-text (str origin "/metrics") nil))))
                (let [text (metrics)]
                  (is (pos? (or (read-metric text "groundwork_bridge_messages_total{name=\"orders/of-shop\",outcome=\"ok\",pipe=\"http\"}") 0)))
                  (is (pos? (or (read-metric text "groundwork_bridge_messages_total{name=\"orders/add\",outcome=\"ok\",pipe=\"http\"}") 0)))
                  (is (pos? (or (read-metric text "groundwork_postgres_query_seconds_count{query=\"sample: the orders of a shop\"}") 0)))
                  (is (pos? (or (read-metric text "groundwork_logs_lines_total{level=\"info\"}") 0)))
                  (is (pos? (or (read-metric text "groundwork_logs_lines_total{level=\"error\"}") 0)) "the browser's error among them")))
              (testing "9. a module loaded on demand: its stylesheet in before its code"
                (cdp/click! connection anna-1 "#to-reports")
                (is (= "Reports" (cdp/wait-for connection anna-1 "document.querySelector('#reports h1')?.textContent || null" 10000)))
                (let [sent     (cdp/list-events connection (:session-id anna-1) "Network.requestWillBeSent")
                      finished (cdp/list-events connection (:session-id anna-1) "Network.loadingFinished")
                      find-one #(some (fn [event] (when (re-find % (get-in event [:params :request :url])) (:params event))) sent)
                      css      (find-one #"/css/reports\.[0-9A-F]+\.css$")
                      js       (find-one #"/js/reports\.[0-9A-F]+\.js$")
                      css-done (some #(when (= (:requestId css) (get-in % [:params :requestId])) (:params %)) finished)]
                  (is (and css js) "both asked for")
                  (is (< (:timestamp css-done) (:timestamp js)) "the stylesheet had loaded when the code was asked for")
                  (is (= "rgb(1, 2, 3)" (cdp/evaluate connection anna-1 "window.sampleReportsColourAtLoad"))
                      "its rules applied when its code first ran"))
                (cdp/evaluate connection anna-1 "history.back(), true")
                (is (cdp/wait-for connection anna-1 "document.querySelector('#orders') !== null" 5000)))
              (testing "10. the unsaved guard holds a navigation"
                (cdp/type-text! connection anna-1 "#note" "not saved")
                (cdp/click! connection anna-1 "#to-reports")
                (Thread/sleep 500)
                (is (= ["There is an unsaved note. Leave anyway?"] @dialogs) "the person is asked")
                (is (= (str "/shops/" annas-shop "/orders") (cdp/evaluate connection anna-1 "location.pathname"))
                    "and, saying no, stays")
                (is (true? (cdp/evaluate connection anna-1 "document.querySelector('#reports') === null && document.querySelector('#orders') !== null"))))
              (testing "11. a dropped sse line is closed by the next ping"
                (let [open-lines #(read-metric (metrics) "groundwork_bridge_open_lines{pipe=\"sse\"}")
                      before     (open-lines)
                      bob-2      (cdp/open-page! connection bobs)]
                  (cdp/go-to! connection bob-2 (str origin "/shops/" bobs-shop "/orders"))
                  (is (= ["b-seed" "b-new"] (wait-for-notes connection bob-2 ["b-seed" "b-new"] 10000)))
                  (is (= (inc before) (loop [tries 50] (let [n (open-lines)] (if (or (= n (inc before)) (zero? tries)) n (do (Thread/sleep 100) (recur (dec tries))))))))
                  (cdp/close-page! connection bob-2)
                  (let [started (System/currentTimeMillis)
                        after   (loop [tries 60] (let [n (open-lines)] (if (or (= n before) (zero? tries)) n (do (Thread/sleep 100) (recur (dec tries))))))]
                    (is (= before after) "the gauge back down")
                    (is (< (- (System/currentTimeMillis) started) 3000) "within a ping or two (:ping-every-ms 1000)"))))
              (testing "12. a page that starts with its module: opened fresh, the shell links its files and its root's at once"
                (let [anna-3 (cdp/open-page! connection annas)]
                  (cdp/go-to! connection anna-3 (str origin "/reports"))
                  (is (= "Reports" (cdp/wait-for connection anna-3 "document.querySelector('#reports h1')?.textContent || null" 10000)))
                  (is (re-matches #"/css/main\.[0-9A-F]+\.css /css/reports\.[0-9A-F]+\.css"
                                  (cdp/evaluate connection anna-3 "[...document.querySelectorAll('head link[rel=stylesheet]')].map(l => new URL(l.href).pathname).join(' ')"))
                      "the root's bundle, then the module's")
                  (is (re-matches #"/js/main\.[0-9A-F]+\.js /js/reports\.[0-9A-F]+\.js"
                                  (cdp/evaluate connection anna-3 "[...document.querySelectorAll('head script[src]')].map(s => new URL(s.src).pathname).join(' ')"))
                      "and their code, in the shell, the root first")
                  (cdp/close-page! connection anna-3)))
              (testing "13a. the offline copy: the worker takes the orders page, keeps its files, the page and the notices"
                (is (= 200 (first (get-text (str origin "/groundwork/offline-worker.js") nil))))
                (is (= "/shops/" (cdp/wait-for connection anna-1 "navigator.serviceWorker.controller ? (async () => (await navigator.serviceWorker.getRegistration()).scope.replace(location.origin, ''))() : null" 15000))
                    "registered at the page's scope, and controlling it")
                (is (true? (cdp/wait-for connection anna-1 (str "(async () => { const n = (await caches.keys()).find(k => k.startsWith('groundwork-offline-answers-'));"
                                                                " if (!n) return null; const c = await caches.open(n);"
                                                                " return (await c.keys()).length === 1 ? true : null })()")
                                         15000))
                    "the notices kept once (asked again through the worker when it took over); not the orders, which are Anna's")
                (is (true? (cdp/wait-for connection anna-1 (str "(async () => { const n = (await caches.keys()).find(k => k.startsWith('groundwork-offline-code-'));"
                                                                " if (!n) return null; const p = (await (await caches.open(n)).keys()).map(r => new URL(r.url).pathname);"
                                                                " return p.some(x => x.startsWith('/js/reports.')) ? true : null })()")
                                         15000))
                    "the module it loads on demand, downloaded when it installed")
                (is (= "en.json" (cdp/wait-for connection bob-1 (str "(async () => { const n = (await caches.keys()).find(k => k.startsWith('groundwork-offline-code-'));"
                                                                     " if (!n) return null; const p = (await (await caches.open(n)).keys()).map(r => new URL(r.url).pathname);"
                                                                     " return p.filter(x => x.includes('/i18n/')).map(x => x.split('/').pop()).sort().join() || null })()")
                                               15000))
                    "Bob reads English only: the English catalog, not the German one"))
              (testing "8. ready 200; 503 while stopping"
                (is (= 200 (first (get-text (str origin "/health/ready") nil))))
                (let [stopping (future (main/stop-app! running))]
                  (reset! stopped? true)
                  (Thread/sleep 500)
                  (is (= [503 "{\"status\":\"not-ready\",\"version\":\"e2e-1\",\"reason\":\"the app is stopping\"}"]
                         (get-text (str origin "/health/ready") nil)))
                  @stopping
                  (is (= "broken" (cdp/wait-for connection anna-1 "(l => l === 'broken' ? l : null)(document.querySelector('#line')?.dataset.line)" 10000))
                      "the open page's :on-line-change heard the line break")))
              (testing "13b. the server gone, the orders page opens from the copy, in a new tab: its texts, the notices; the app told"
                (let [anna-5 (cdp/open-page! connection annas)]
                  (is (nil? (:errorText (cdp/go-to! connection anna-5 (str origin "/shops/" annas-shop "/orders"))))
                      "the navigation answered, by the worker: the server is gone")
                  (is (= "Orders of my shop" (cdp/wait-for connection anna-5 "document.querySelector('#title')?.textContent || null" 15000))
                      "the page, its code and its texts, from the copy")
                  (is (= "Closed Monday,Open late"
                         (cdp/wait-for connection anna-5 "(t => t || null)([...document.querySelectorAll('#notices li')].map(l => l.textContent).join(','))" 10000))
                      "the notices, from the saved answer")
                  (is (re-matches #"\d{4}-\d\d-\d\dT.*Z"
                                  (str (cdp/wait-for connection anna-5 "document.querySelector('#offline-copy')?.dataset.savedAt || null" 10000)))
                      "the app heard an answer came from the copy, and when it was saved")
                  (is (= [] (list-notes connection anna-5)) "Anna's orders were never kept"))))
            (finally
              (cdp/quit! connection)
              (when-not @stopped? (main/stop-app! running)))))
        (finally
          (postgres/stop-pool! owner-pool)
          (doseq [file (reverse (file-seq (io/file files-folder)))]
            (io/delete-file file true)))))))
