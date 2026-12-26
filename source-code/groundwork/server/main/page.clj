(ns groundwork.server.main.page
  "The page shell: the one HTML page every page address answers, which
   loads the app's code and styles and carries what the browser needs to
   start, as JSON in a script tag:

     <script type=\"application/json\" id=\"groundwork-settings\">
       {\"version\":\"2026-10-22.1\",
        \"addresses\":{\"http\":\"/groundwork/http\",\"sse\":\"/groundwork/sse\",\"ws\":\"/groundwork/ws\"},
        \"sse-reconnect-after-ms\":3000,
        \"ws-reopen-after-ms\":1000,
        \"groundwork-live-updates\":{\"gather-changes-ms\":50,\"keep-unwatched-answers-ms\":300000,\"ask-again-at-most-every-ms\":2000},
        \"groundwork-shaped-json\":{\"most-shapes-kept\":1000,\"most-keys-kept\":10000},
        \"retry-writes\":{\"times\":2,\"wait-ms\":1000},
        \"visitor-path\":\"/groundwork/visitor\",
        \"pages\":{\"orders/page\":{\"address\":\"/orders/:order-id\",\"title\":\"Order\"}}}
     </script>

   The browser reads it (groundwork.browser.main); the pages, the
   addresses, the sse and ws reopen delays, the question store's settings
   (groundwork-live-updates's), the browser's groundwork-shaped-json settings (:browser-shaped-json, all but
   :exact-decimals, which the app's browser start hands in), the write
   retries, the visitor route's path (:visitors), the languages
   (groundwork-languages's settings) and the request's language, and each module's stylesheet bundle (for browser-build's
   load-module!) are said once, on the server. The JSON is written by the
   app's shaper.

   A page starts with the module it names (:module, one of the app's
   :browser-modules; the not-found page with the app's :not-found-module):
   the shell links its stylesheet bundle and script-tags its code, and
   those of every module it depends on, root first, as browser-build's
   files-for-page reads them from the build's manifests, once per module.
   Any other module is loaded on demand, by browser-build's load-module!.

   The page is in the request's language (groundwork-languages's
   find-language-of-request: the address's prefix, the cookie,
   Accept-Language, the default): <html lang>, and with more than one
   language the alternate links, the same page in each, at the app's
   origin (the :access settings' :allowed-origin).

   What only the app knows, per page and per request, is the app's
   :render-page, (fn [request page {:keys [nonce asker transaction catalog-addresses]}]),
   which answers a page or a redirect, every key written out:

     {:answer      :page
      :status      200                          ; 404 for the not-found page
      :title       \"Orders | Shop\"              ; the <title>, escaped here
      :description \"Every order, by status\"     ; the description meta, escaped here; nil for none
      :head-html   \"<link rel=\\\"canonical\\\" …>\"  ; the app's own head tags, as they are
      :body-html   \"<main>…</main>\"}             ; inside #app, as it is, replaced when the app draws

     {:answer   :redirect                       ; signed out, not a member here, a page moved
      :status   303                             ; 301, 302, 303, 307 or 308
      :location \"/login?next=%2Forders\"}        ; the Location header, as it is; no shell, never cached

   page is the page the address names ({:name :address :title :module
   :frame-ancestors}), or nil for a GET no route and no file answers (the
   not-found page). nonce is the request's, nil unless the
   :content-security-policy says :nonce? true; the shell puts it on its
   own scripts, the app on the scripts in its head-html. render-page runs
   in one read-only transaction as the request's asker, held by the gates
   (groundwork-access's run-as-asker-of-request!, which looks the asker up
   once, as its first statement): asker is who it found, {:person-id
   :visitor-id :session-flags :token-id :outside-issuer} (the session's
   cookie, or a token), and transaction that transaction, for a body that
   reads rows. A request groundwork-access refuses runs no render-page: an
   outside issuer's token that failed its check is answered 401
   (WWW-Authenticate: Bearer error=\"invalid_token\"), a cookie and a token
   at once 403, each with its reason's text in the request's language.
   catalog-addresses is where the browser fetches the page's texts, its
   language's catalog and the fallback's, for an app whose head asks for
   them before its code runs.
   The app escapes what it puts in head-html and body-html.

   Who may frame a page is the page's :frame-ancestors (the not-found
   page's the app's :not-found-frame-ancestors), every page writing it out:
   :own-site, only the app's own pages (X-Frame-Options: SAMEORIGIN and
   the policy's frame-ancestors 'self'); :no-site, none (DENY, 'none');
   :any-site, any site's (neither header says a word: a shop's page embeds
   it). The :content-security-policy setting names no frame-ancestors
   of its own: the page's are added to it, or sent alone when it is :none.

   How the scripts load is the :page settings' :script-loading.
   :deferred-tags writes a <script defer> for each. :fetched-with-progress
   writes one inline script instead, which knows each file's size in the
   build (read per request, so a watched build's new sizes count), fetches
   them all at once and tells the page how far they are, in bytes, as they
   arrive:

     window.addEventListener('groundwork:script-progress',
                             e => e.detail)   // {loaded: 412000, total: 1830000}

   then, once they are all in and the page is parsed, adds their <script>
   tags in order (async false keeps the order), which the browser takes
   from its cache: one download, the size known before the first byte. A
   fetch that fails is not counted and its tag still goes in, so the page
   loads as a plain script tag would. A script tag's own download says
   nothing to the page, which is why the fetch is there. The tags it adds
   carry the request's nonce, and the strict-dynamic policies trust them
   anyway (the nonced script adds them). Nothing may preload the same
   files as scripts: a preload and a fetch don't share a download.

   The same mode keeps the page from starting unstyled. A small inline
   script before the shell's stylesheet links notes how each stylesheet
   link's load went, its load or error event (a 404, a dropped
   connection, a reset stream: the event is the one sign every browser
   gives; Chrome and WebKit hand a failed link an empty sheet, and WebKit
   fires the event only after the page is parsed). The loader waits for
   each of the shell's own to be told of (the page's load event at the
   latest), links the ones that failed again, once, and the scripts go
   in only once that second try has loaded or failed too, telling the
   page either way:

     window.addEventListener('groundwork:stylesheet-retry',
                             e => e.detail)   // {href: '/css/app.1F2A….css', ok: true}

   A browser retries no stylesheet by itself, and a hashed bundle a
   first visit lost is otherwise gone until the next load. :deferred-tags
   writes no inline script and retries nothing.

   Fixed, not settings: the shell is never cached (no-store), so a new
   version's scripts are what the next load gets; nosniff, since every
   file goes out with its type; UTF-8; the app's element is #app. The rest
   is the :page settings: the viewport, the content security policy (and
   whether it carries a nonce), the referrer policy and how the scripts
   load; and the page's own framing."
  (:require
   [groundwork-access.api :as access]
   [groundwork-browser-build.page :as browser-page]
   [groundwork-languages.api :as languages]
   [groundwork.server.main.asker :as asker]
   [groundwork.server.main.module-texts :as module-texts]
   [groundwork.server.main.offline :as offline]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [malli.core :as malli]
   [malli.error :as malli-error]
   [groundwork-shaped-json.api :as shaped-json])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security MessageDigest SecureRandom)
   (java.util Base64)
   (org.owasp.encoder Encode)))

(defn- escape-html
  "Text in HTML, an element's or a quoted attribute's, by OWASP's
   Encode/forHtml: & < > \" ' each as its entity."
  [text]
  (Encode/forHtml (str text)))

(defn- write-json-as-json-string
  "JSON text as a JSON string, by OWASP's Encode/forJson, for the settings'
   <script type=\"application/json\">: its \" and \\ escaped, and < > &
   as \\u003c \\u003e \\u0026, so nothing in it ends the element or opens a
   comment. The browser reads it with JSON.parse twice: the string, then
   the JSON in it."
  [json-text]
  (str "\"" (Encode/forJson json-text) "\""))

(defn find-files-of-page-modules
  "The files a page that starts with each module links, {module
   {:stylesheets [...] :scripts [...]}}, for every module a page names and
   the not-found page's, read once from the build's manifests by
   browser-build's files-for-page (groundwork-browser-build.page, the one
   reader of them): while watching the plain names, released the hashed
   ones, each module with every module it depends on, in dependency order.
   While watching, read after the watch's first compile (start-watching!
   has returned). No build in the files folder, or a module the build
   doesn't have, throws, named."
  [{{{:keys [folder]} :files} :page} modules]
  (into {} (map (fn [module] [module (browser-page/files-for-page {:files-folder folder :module module})]))
        (distinct modules)))

(defn make-browser-settings
  "What the browser needs to start, the same for every request: the
   version, the three addresses and the sse and ws reopen delays (from the
   :bridge settings), the question store's settings (the :live-updates
   settings' :store), the browser's groundwork-shaped-json settings (:browser-shaped-json), how a
   write that got no answer is retried (the :run-once settings'
   :retry-writes), where a visitor's session is started (the :visitors
   settings' :path), the languages (groundwork-languages's settings), every
   module's stylesheet bundle, for browser-build's load-module! (its
   stylesheets-for-load-module, read once from the build's manifests), the
   pages, without their :frame-ancestors, which only the server's headers
   say. The request's :language is added per request, and its
   :offline-scope: where the offline copy's worker is registered on this
   page, or nil for a page that keeps no copy, and :offline-catalogs: the
   catalogs that copy keeps, the page's language's and the fallback's
   (groundwork.server.main.offline)."
  [{:keys [version live-updates browser-shaped-json run-once languages visitors]
    {:keys [addresses sse-reconnect-after-ms ws-reopen-after-ms]} :bridge
    {{:keys [folder]} :files} :page}
   pages]
  {:version version :addresses addresses :sse-reconnect-after-ms sse-reconnect-after-ms
   :ws-reopen-after-ms ws-reopen-after-ms :live-updates (:store live-updates) :shaped-json browser-shaped-json
   :retry-writes (:retry-writes run-once) :visitor-path (:path visitors) :languages languages
   :module-stylesheets (browser-page/stylesheets-for-load-module {:files-folder folder})
   :pages (update-vals pages #(dissoc % :frame-ancestors))})

(def rendered-page-shape
  "What the app's :render-page answers, every key required: a page
   (:answer :page), drawn in the shell, or a redirect (:answer :redirect),
   answered with its status and Location and no shell."
  [:multi {:dispatch :answer}
   [:page [:map {:closed true}
           [:answer [:= :page]]
           [:status [:int {:min 200 :max 599}]]
           [:title :string]
           [:description [:maybe :string]]
           [:head-html :string]
           [:body-html :string]]]
   [:redirect [:map {:closed true}
               [:answer [:= :redirect]]
               [:status [:enum 301 302 303 307 308]]
               [:location :string]]]])

(defn- check-rendered-page [page-name rendered]
  (when-let [explanation (malli/explain rendered-page-shape rendered)]
    (throw (ex-info (str "render-page's answer for " (pr-str page-name) " has problems: "
                         (pr-str (malli-error/humanize explanation)))
                    {:type :groundwork.server.main/bad-rendered-page :page page-name
                     :errors (malli-error/humanize explanation)})))
  rendered)

(defn- make-nonce
  "16 random bytes, base64: one request's CSP nonce."
  [^SecureRandom random]
  (let [bytes (byte-array 16)]
    (.nextBytes random bytes)
    (.encodeToString (Base64/getEncoder) bytes)))

(defn- nonce-attribute [nonce]
  (if nonce (str " nonce=\"" (escape-html nonce) "\"") ""))

(def ^:private stylesheet-watch
  "The inline script :fetched-with-progress writes before the shell's
   stylesheet links: how each stylesheet link's load went, by href as
   written, on window.groundworkStylesheets ({'/css/base.css': 'load',
   '/css/app.css': 'error'}), for the loader. The events don't bubble, and
   an element's load event never reaches window (the HTML standard stops
   a load event's path at the document), so a capturing listener on the
   document hears them. On window it heard only errors, and the loader
   waited for the whole page's load (every tracker and image) before the
   code ran (Iron Rainbow, 2026-12-20: 0.7 s on every first load)."
  (str "(function () {\n"
       "  var seen = window.groundworkStylesheets = {};\n"
       "  function note(e) {\n"
       "    var t = e.target;\n"
       "    if (t && t.tagName === 'LINK' && t.rel === 'stylesheet') seen[t.getAttribute('href')] = e.type;\n"
       "  }\n"
       "  document.addEventListener('load', note, true);\n"
       "  document.addEventListener('error', note, true);\n"
       "})();\n"))

(def ^:private script-loader
  "The inline script :fetched-with-progress writes after the links, FILES
   in place of the files' JSON ([{\"src\": \"/js/base.js\", \"bytes\": 2048}, …])
   and SHEETS in place of the shell's stylesheet links' hrefs
   ([\"/css/base.css\", …]): fetch the files, count the bytes as they
   arrive, tell the page; wait for each of the shell's stylesheets to say
   how its load went (stylesheet-watch's note, or its event when it
   comes: it can still be on its way when this script runs; the page's
   load event at the latest, for a browser that says nothing), link the
   ones that failed again, once, after their old link, telling the page
   how that went; then add the script tags in order once all are in, the
   retries are settled and the page is parsed."
  (str "(function () {\n"
       "  var files = FILES, sheets = SHEETS, total = 0, loaded = 0;\n"
       "  var nonce = document.currentScript && document.currentScript.nonce;\n"
       "  var seen = window.groundworkStylesheets || {};\n"
       "  files.forEach(function (f) { total += f.bytes; });\n"
       "  function tellSheet(href, ok) {\n"
       "    window.dispatchEvent(new CustomEvent('groundwork:stylesheet-retry', {detail: {href: href, ok: ok}}));\n"
       "  }\n"
       "  function settled(href) {\n"
       "    return new Promise(function (done) {\n"
       "      if (seen[href] || document.readyState === 'complete') return done(seen[href] || 'load');\n"
       "      function finish(how) {\n"
       "        document.removeEventListener('load', on, true); document.removeEventListener('error', on, true);\n"
       "        window.removeEventListener('load', atLoad); done(how);\n"
       "      }\n"
       "      function on(e) { var t = e.target; if (t && t.tagName === 'LINK' && t.getAttribute('href') === href) finish(e.type); }\n"
       "      function atLoad() { finish(seen[href] || 'load'); }\n"
       "      document.addEventListener('load', on, true); document.addEventListener('error', on, true);\n"
       "      window.addEventListener('load', atLoad);\n"
       "    });\n"
       "  }\n"
       "  function relink(href) {\n"
       "    return settled(href).then(function (how) {\n"
       "      if (how !== 'error') return;\n"
       "      var links = document.querySelectorAll('link[rel=\"stylesheet\"]'), old = null;\n"
       "      for (var i = 0; i < links.length; i++) {\n"
       "        if (links[i].getAttribute('href') === href) old = links[i];\n"
       "      }\n"
       "      return new Promise(function (done) {\n"
       "        var l = document.createElement('link');\n"
       "        l.rel = 'stylesheet'; l.href = href;\n"
       "        l.onload = function () { tellSheet(href, true); done(); };\n"
       "        l.onerror = function () { tellSheet(href, false); done(); };\n"
       "        if (old) old.parentNode.insertBefore(l, old.nextSibling);\n"
       "        else document.head.appendChild(l);\n"
       "      });\n"
       "    });\n"
       "  }\n"
       "  function tell() {\n"
       "    window.dispatchEvent(new CustomEvent('groundwork:script-progress',\n"
       "                                         {detail: {loaded: Math.min(loaded, total), total: total}}));\n"
       "  }\n"
       "  function count(f) {\n"
       "    return fetch(f.src, {credentials: 'same-origin'}).then(function (r) {\n"
       "      if (!r.ok || !r.body) return;\n"
       "      var reader = r.body.getReader();\n"
       "      function pump() {\n"
       "        return reader.read().then(function (s) {\n"
       "          if (s.done) return;\n"
       "          loaded += s.value.length; tell(); return pump();\n"
       "        });\n"
       "      }\n"
       "      return pump();\n"
       "    }).catch(function () {});\n"
       "  }\n"
       "  var parsed = new Promise(function (done) {\n"
       "    if (document.readyState !== 'loading') done();\n"
       "    else document.addEventListener('DOMContentLoaded', done);\n"
       "  });\n"
       "  tell();\n"
       "  Promise.all([Promise.all(files.map(count)), Promise.all(sheets.map(relink)), parsed]).then(function () {\n"
       "    files.forEach(function (f) {\n"
       "      var s = document.createElement('script');\n"
       "      s.src = f.src; s.async = false;\n"
       "      if (nonce) s.nonce = nonce;\n"
       "      document.head.appendChild(s);\n"
       "    });\n"
       "  });\n"
       "})();\n"))

(defn- size-of-script
  "The bytes of a served script path (/js/…) in the build's files folder:
   what a fetch of it counts (the body as decoded, so the file's own
   size, however it is compressed on the way)."
  [folder path]
  (.length (io/file folder (subs path 1))))

(defn make-stylesheet-watch
  "What goes before the shell's stylesheet links, as the :page settings'
   :script-loading says: nothing (:deferred-tags), or the nonced inline
   script that notes the links that fail (:fetched-with-progress)."
  [{{:keys [script-loading]} :page} nonce]
  (case script-loading
    :deferred-tags         ""
    :fetched-with-progress (str "<script" (nonce-attribute nonce) ">\n" stylesheet-watch "</script>\n")))

(defn make-script-tags
  "The page module's scripts as the :page settings' :script-loading says:
   a <script defer> each (:deferred-tags), or the one inline loader with
   each file's size and the shell's stylesheet hrefs, the ones it links
   again when make-stylesheet-watch's script noted them lost
   (:fetched-with-progress), its JSON escaped by OWASP's
   Encode/forJavaScript (nothing in it ends the element)."
  [{{:keys [script-loading] {:keys [folder]} :files} :page} {:keys [stylesheets scripts]} nonce]
  (case script-loading
    :deferred-tags
    (str/join (map #(str "<script src=\"" (escape-html %) "\"" (nonce-attribute nonce) " defer></script>\n") scripts))
    :fetched-with-progress
    (let [files  (str "[" (str/join ", " (map #(str "{\"src\": \"" (Encode/forJavaScript %) "\", \"bytes\": "
                                                   (size-of-script folder %) "}")
                                             scripts))
                      "]")
          sheets (str "[" (str/join ", " (map #(str "\"" (Encode/forJavaScript %) "\"") stylesheets)) "]")]
      (str "<script" (nonce-attribute nonce) ">\n"
           (-> script-loader (str/replace "FILES" files) (str/replace "SHEETS" sheets))
           "</script>\n"))))

(defn make-page-html
  "The shell, in the request's language, with the alternate links
   (groundwork-languages's, [] with one language), the page module's files
   (files-for-page's {:stylesheets :scripts}, the stylesheets watched as
   make-stylesheet-watch writes it, the scripts loaded as
   make-script-tags writes them) and the app's rendered page: its title
   and description escaped, its head and body HTML as they are."
  [shaper {{:keys [viewport]} :page :as settings} {:keys [stylesheets] :as files} browser-settings language alternate-links
   {:keys [title description head-html body-html]} nonce]
  (str "<!doctype html>\n"
       "<html lang=\"" (escape-html language) "\">\n<head>\n"
       "<meta charset=\"utf-8\">\n"
       "<meta name=\"viewport\" content=\"" (escape-html viewport) "\">\n"
       "<title>" (escape-html title) "</title>\n"
       (when description (str "<meta name=\"description\" content=\"" (escape-html description) "\">\n"))
       (str/join (map #(str "<link rel=\"alternate\" hreflang=\"" (escape-html (:hreflang %))
                            "\" href=\"" (escape-html (:href %)) "\">\n")
                      alternate-links))
       (make-stylesheet-watch settings nonce)
       (str/join (map #(str "<link rel=\"stylesheet\" href=\"" (escape-html %) "\">\n") stylesheets))
       head-html
       "<script type=\"application/json\" id=\"groundwork-settings\"" (nonce-attribute nonce) ">"
       (write-json-as-json-string (shaped-json/turn-data-into-json-text shaper browser-settings))
       "</script>\n"
       (make-script-tags settings files nonce)
       "</head>\n<body>\n<div id=\"app\">" body-html "</div>\n</body>\n</html>\n"))

(def frame-ancestors
  "Who may frame a page, by its :frame-ancestors: the X-Frame-Options
   header (nil: none) and the content security policy's frame-ancestors
   (nil: none), for the browsers that read only the older header and the
   ones that read the policy."
  {:own-site {:frame-options "SAMEORIGIN" :policy "frame-ancestors 'self'"}
   :no-site  {:frame-options "DENY" :policy "frame-ancestors 'none'"}
   :any-site {:frame-options nil :policy nil}})

(defn- make-policy
  "The content security policy's text for a page: the settings' (this
   request's nonce in place of {nonce}) with the page's frame-ancestors
   added, the settings' alone, the frame-ancestors alone, or nil."
  [content-security-policy nonce framing-policy]
  (let [settings-policy (when (map? content-security-policy)
                          (cond-> (:policy content-security-policy)
                            nonce (str/replace "{nonce}" nonce)))]
    (some->> [settings-policy framing-policy] (remove nil?) seq (str/join "; "))))

(defn- make-headers
  "The shell's headers; the content security policy with this request's
   nonce in place of {nonce} when it carries one, and the page's
   frame-ancestors (the X-Frame-Options header with them)."
  [{{:keys [content-security-policy referrer-policy]} :page} nonce page-frame-ancestors]
  (let [{:keys [frame-options policy]} (get frame-ancestors page-frame-ancestors)
        full-policy                    (make-policy content-security-policy nonce policy)]
    (cond-> {"content-type"           "text/html; charset=utf-8"
             "cache-control"          "no-store"
             "x-content-type-options" "nosniff"
             "referrer-policy"        referrer-policy}
      full-policy   (assoc "content-security-policy" full-policy)
      frame-options (assoc "x-frame-options" frame-options))))

(defn- find-page-of-request [pages request]
  (when-let [page-name (get-in request [:reitit.core/match :data :name])]
    (assoc (get pages page-name) :name page-name)))

(defn- render-as-asker
  "The app's render-page in one read-only transaction as the request's
   asker, found once in it (groundwork-access's run-as-asker-of-request!):
   {:rendered …}, checked; or {:refused reason} for a request
   groundwork-access refuses, before render-page runs. A refusal render-page
   itself throws is the app's, thrown on. catalog-addresses: where the
   page's browser fetches its texts, for a head that asks for them early."
  [{:keys [pool settings scope-kinds log render-page]} request page nonce catalog-addresses]
  (let [rendering? (volatile! false)]
    (try
      {:rendered (access/run-as-asker-of-request!
                  pool request {:settings (:access settings) :read-only? true :scope-kinds scope-kinds :log log}
                  (fn [transaction asker]
                    (vreset! rendering? true)
                    (check-rendered-page (:name page)
                                         (render-page request page {:nonce nonce :asker asker :transaction transaction
                                                                    :catalog-addresses catalog-addresses}))))}
      (catch clojure.lang.ExceptionInfo e
        (if (and (not @rendering?) (= :groundwork-access/refused-request (:type (ex-data e))))
          {:refused (:reason (ex-data e))}
          (throw e))))))

(defn make-page-handler
  "A Ring handler answering every page address with the shell, in the
   request's language (put on the request by wrap-languages), its JSON
   written by the app's shaper, the app's render-page's head and body in it
   (run in one read-only transaction as the request's asker, looked up
   once), the files of the page's :module linked and script-tagged (with
   every module it depends on), its framing by its :frame-ancestors; a GET
   of an address no page has (no route, no file) is the not-found page
   (page nil), which starts with the not-found-module and is framed by
   not-found-frame-ancestors, anything else there 404 with no body. A
   request groundwork-access refuses is answered by asker's
   answer-refused-request (401 for an outside token that failed its check,
   403 else), no render-page run. The files it lists are read once per
   module (find-files-of-page-modules). parts: {:shaper :settings
   :browser-settings :pages :not-found-module :not-found-frame-ancestors
   :render-page :pool :log :scope-kinds}."
  [{:keys [shaper settings browser-settings pages not-found-module not-found-frame-ancestors module-texts] :as parts}]
  (let [files-of-modules (find-files-of-page-modules settings (conj (mapv :module (vals pages)) not-found-module))
        origin      (get-in settings [:access :allowed-origin])
        nonce?      (true? (get-in settings [:page :content-security-policy :nonce?]))
        random      (SecureRandom.)]
    (fn [{:groundwork.server.main/keys [language path address-language] :as request}]
      (if-not (= :get (:request-method request))
        {:status 404 :headers {} :body ""}
        (let [page                       (find-page-of-request pages request)
              languages-here             (module-texts/languages-of-page (:languages settings) module-texts
                                                                         (if page (:module page) not-found-module))
              nonce                      (when nonce? (make-nonce random))
              {:keys [rendered refused]} (render-as-asker parts request page nonce
                                                                          (offline/list-catalogs-of-page languages-here language))]
          (cond
            refused
            (asker/answer-refused-request refused {})

            (= :redirect (:answer rendered))
            {:status  (:status rendered)
             :headers {"location" (:location rendered) "cache-control" "no-store"}
             :body    ""}

            :else
            {:status  (:status rendered)
             :headers (make-headers settings nonce (if page (:frame-ancestors page) not-found-frame-ancestors))
             :body    (make-page-html shaper settings (get files-of-modules (if page (:module page) not-found-module))
                                      (assoc browser-settings
                                             :language language
                                             :languages languages-here
                                             :offline-scope (offline/find-offline-scope (offline/settings-in-use settings) page address-language
                                                                                        (:languages settings))
                                             :offline-catalogs (offline/list-catalogs-of-page languages-here language))
                                      language (languages/make-alternate-links (:languages settings) origin path)
                                      rendered nonce)}))))))

(defn- make-entity-tag
  "A text's version for the browser's cache: the start of its SHA-256."
  [^String text]
  (let [digest (.digest (MessageDigest/getInstance "SHA-256") (.getBytes text StandardCharsets/UTF_8))]
    (str "\"" (subs (apply str (map #(format "%02x" (bit-and % 0xff)) digest)) 0 32) "\"")))

(defn- has-entity-tag?
  "Whether the request says the browser has the text of this tag: its
   if-none-match names it, whole or weakened (W/, what a proxy that
   compresses makes of it)."
  [request tag]
  (boolean (some-> (get-in request [:headers "if-none-match"]) (str/includes? tag))))

(defn make-catalog-routes
  "A GET for each language's catalog (groundwork-languages's list-catalog-files), at
   the address the browser fetches it from, answered with the classpath
   file the server reads, as it is, and one for each module the app leaves
   texts out of (its :module-texts, groundwork.server.main.module-texts): JSON, asked again each time
   (no-cache), so a deploy's new texts are what the next fetch gets; a
   browser that has them already (its if-none-match names their etag) is
   answered 304, no body. Read
   once, or on every fetch where the place watches its files
   (`watching?`, development), so an edited catalog is what the next page
   load gets (groundwork-languages's decision
   2026-11-13-a-watching-place-reads-edited-catalogs-again)."
  [languages module-texts watching?]
  (vec (for [{:keys [resource address make-text]} (module-texts/list-catalogs languages module-texts)
             :let [read (fn []
                          (let [text (make-text (slurp (io/resource resource)))]
                            {:status  200
                             :headers {"content-type"           "application/json; charset=utf-8"
                                       "cache-control"          "no-cache"
                                       "etag"                   (make-entity-tag text)
                                       "x-content-type-options" "nosniff"}
                             :body    text}))
                   once (when-not watching? (read))]]
         [address {:get {:handler (fn [request]
                                    (let [{:keys [headers] :as answer} (or once (read))]
                                      (if (has-entity-tag? request (get headers "etag"))
                                        {:status 304 :headers (dissoc headers "content-type") :body nil}
                                        answer)))}}])))

(defn wrap-languages
  "The Ring handler, each request first given its language and its path
   without the language's prefix (groundwork-languages's find-language-of-request):
   :uri becomes that path, for routing, and the request carries
   :groundwork.server.main/language, :groundwork.server.main/path and
   :groundwork.server.main/address-language, the language the address's
   prefix names (nil without one: the language then came from the cookie,
   the browser or the default). A page every visitor gets alike, which a
   shared cache may keep, is drawn in the address's language, never the
   visitor's. The handler runs with the texts and that language bound
   (groundwork-languages's with-language), so a (languages/tr key args) in
   it is in the request's language; work it hands to a thread Clojure
   didn't start binds its own. texts-now gives the texts
   (groundwork-languages's make-texts-reader): the same ones every
   request, or, where the place watches its files, the catalogs as they
   are now."
  [handler languages texts-now]
  (fn [request]
    (let [{:keys [language path]} (languages/find-language-of-request languages request)]
      (languages/with-language (texts-now) language
        (handler (assoc request
                        :uri path
                        :groundwork.server.main/language language
                        :groundwork.server.main/path path
                        :groundwork.server.main/address-language
                        (:language (languages/split-language-from-path languages (:uri request)))))))))
