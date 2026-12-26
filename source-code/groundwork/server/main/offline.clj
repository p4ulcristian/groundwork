(ns groundwork.server.main.offline
  "The offline copy: the pages the :offline settings name, with their
   files and the questions groundwork-access names the same for everyone,
   kept on the device by a service worker, so they open and answer on a
   bad connection or none (decisions/2026-12-04-a-page-may-keep-an-offline-copy.md).

   The worker is one script at worker-path, made at the start from the
   running build (offline_worker.js with its CONFIG put in): its build id,
   the pages' address patterns (with each language's prefix), the files to
   download when it installs (each offline page's module and the modules
   it loads on demand, with those they depend on, as browser-build's
   files-for-page lists them), each language's catalog, of which it keeps
   the ones a page says it reads in (list-catalogs-of-page: the page's
   language's and the fallback's, never the other languages'), the kept
   questions, the outside files, how long the server has before a saved copy answers and how many entries
   each cache holds. A new build changes the script, so the browser takes
   the new worker at the next visit to a page it controls.

   With :offline :none the same address answers a worker that drops its
   caches and unregisters itself: a browser that had the copy loses it at
   its next visit, the way the copy is switched off everywhere.

   The page shell tells the browser half the scope of the page it is on
   (offline-scope: the address's language prefix and its fixed part, up to
   its first param, /de/shops/ for /de/shops/:shop-id/orders), or nil, and
   the browser half registers the worker there, or takes off any worker
   that still controls a page no longer offline.

     :offline {:pages         {:orders/page {:also-modules [:reports]}}   ; page name -> the modules it loads on demand
               :wait-ms       3000                                       ; the server's time to start answering
               :most-kept     {:pages 20 :code 400 :answers 400 :outside 600}
               :outside-files [{:host \"cdn.example.com\" :path-prefixes [\"/models/\"] :way :saved-first}]}"
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [groundwork-access.api :as access]
   [groundwork-browser-build.page :as browser-page]
   [groundwork-languages.api :as languages]
   [groundwork.server.main.module-texts :as module-texts]
   [jsonista.core :as json])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security MessageDigest)))

(def worker-path
  "Where the worker is served: fixed, so a browser that had it can always be
   given the one that removes it."
  "/groundwork/offline-worker.js")

(def settings-shape
  "The :offline part of the settings: :none, no page keeps a copy (and a
   browser that kept one drops it), or every key required:
   :pages, each offline page by its name, with :also-modules, the modules
   it loads on demand (browser-build's load-module!), downloaded with it;
   :wait-ms, how long the server has to start answering before a saved copy
   answers instead; :most-kept, how many entries each cache holds, the
   oldest dropped past it: :pages (page addresses), :code (the site's
   files), :answers (kept questions), :outside (outside files);
   :outside-files, other sites' files kept, each a :host, its
   :path-prefixes and its :way: :saved-first, the saved copy whenever there
   is one, only for files whose name changes with their content (a
   content-named store); :fresh-first, as an offline page, for files
   overwritten in place (a thumbnail). Only files asked for with CORS
   (crossorigin on an <img>): an opaque answer can't be checked, and weighs
   megabytes in the browser's quota."
  [:or [:= :none]
   [:map {:closed true}
    [:pages [:map-of :keyword [:map {:closed true} [:also-modules [:vector :keyword]]]]]
    [:wait-ms [:int {:min 0}]]
    [:most-kept [:map {:closed true}
                 [:pages [:int {:min 1}]]
                 [:code [:int {:min 1}]]
                 [:answers [:int {:min 1}]]
                 [:outside [:int {:min 1}]]]]
    [:outside-files [:vector [:map {:closed true}
                              [:host [:string {:min 1}]]
                              [:path-prefixes [:vector {:min 1} [:re #"^/.*"]]]
                              [:way [:enum :saved-first :fresh-first]]]]]]])

(defn find-problems
  "What the settings' shape can't see: an offline page the app doesn't
   have, a module the build doesn't have; each a message."
  [{:keys [pages]} app-pages browser-modules]
  (when (map? pages)
    (concat (for [page-name (keys pages)
                  :when (not (contains? app-pages page-name))]
              (str ":offline names the page " page-name ", which the app's :pages doesn't have"))
            (for [[page-name {:keys [also-modules]}] pages
                  module also-modules
                  :when (not (contains? browser-modules module))]
              (str ":offline's " page-name " names the module " (pr-str module) ", which :browser-modules doesn't have")))))

;; ---------------------------------------------------------------------------
;; Addresses

(defn- fixed-part
  "An address up to its first param: \"/shops/:shop-id/orders\" -> \"/shops/\",
   \"/reports\" -> \"/reports\"."
  [address]
  (let [i (str/index-of address "/:")]
    (if i (subs address 0 (inc i)) address)))

(defn- quote-regex [text]
  (str/replace text #"[.*+?^${}()|\[\]\\]" #(str "\\" %)))

(defn make-address-pattern
  "A page's address as a JavaScript regular expression's text, matching
   it with or without a language's prefix: \"/shops/:shop-id/orders\" with
   [\"/de\"] -> ^(?:/de)?/shops/[^/]+/orders$."
  [address prefixes]
  (str "^"
       (when (seq prefixes) (str "(?:" (str/join "|" (map quote-regex prefixes)) ")?"))
       (str/join "/" (map #(if (str/starts-with? % ":") "[^/]+" (quote-regex %)) (str/split address #"/" -1)))
       "$"))

(defn list-language-prefixes
  "Each language's address prefix but the default's (none), of the
   languages that show here: [\"/de\"]."
  [language-settings]
  (vec (keep (fn [code]
               (let [prefix (str/replace (languages/make-path-in-language language-settings "/" code) #"/$" "")]
                 (when-not (str/blank? prefix) prefix)))
             (languages/list-live-languages language-settings))))

(defn settings-in-use
  "The :offline settings that apply: :none while the browser build is
   watched (development, {:watch …}), else the settings as they are. A
   development build's files keep their names across compiles, and the
   worker answers a slow server (one compiling) from its saved copy: a
   page would run the code from before the last compile
   (decisions/2026-12-15-no-offline-copy-while-the-browser-build-watches.md)."
  [settings]
  (if (= :built (:browser-build settings)) (:offline settings) :none))

(defn find-offline-scope
  "The scope the worker is registered with on this page: the address's
   language prefix and its fixed part, or nil for a page that keeps no copy."
  [offline-settings page address-language language-settings]
  (when (and (map? offline-settings) page (contains? (:pages offline-settings) (:name page)))
    (str (when address-language
           (str/replace (languages/make-path-in-language language-settings "/" address-language) #"/$" ""))
         (fixed-part (:address page)))))

;; ---------------------------------------------------------------------------
;; The worker

(defn- sha-256-hex [^String text]
  (let [digest (.digest (MessageDigest/getInstance "SHA-256") (.getBytes text StandardCharsets/UTF_8))]
    (apply str (map #(format "%02x" (bit-and % 0xff)) digest))))

(defn list-files-of-pages
  "The files the offline pages need, in order, each once: per page, its
   module's and each :also-modules' (with those they depend on), as
   files-for-page lists them, the stylesheets before the scripts."
  [{:keys [pages]} app-pages files-folder]
  (->> (for [[page-name {:keys [also-modules]}] (sort-by key pages)
             module (cons (get-in app-pages [page-name :module]) also-modules)
             :let [{:keys [stylesheets scripts]} (browser-page/files-for-page {:files-folder files-folder :module module})]
             file (concat stylesheets scripts)
             ;; browser-build before 0.6 lists \"/css/\" for a module without styles
             :when (not (str/ends-with? file "/"))]
         file)
       distinct
       vec))

(defn list-catalogs-of-page
  "The addresses of the catalogs a page in `language` reads: its own, and
   the fallback language's when that is another. The page hands them to the
   worker, which keeps those and no other language's."
  [{:keys [fallback-language] :as language-settings} language]
  (let [read? (set [language fallback-language])]
    (into []
          (comp (filter (comp read? :language)) (map :address))
          (languages/list-catalog-files language-settings))))

(defn make-worker-config
  "What the worker is made with (offline_worker.js's CONFIG), as data:
   every value read once, at the start."
  [{:keys [wait-ms most-kept outside-files] :as offline-settings}
   {:keys [app-pages handlers tables scope-kinds files-folder http-address language-settings module-texts hashed-name-min-hex-digits]}]
  (let [prefixes (list-language-prefixes language-settings)
        config   {:http                   http-address
                  :waitMs                 wait-ms
                  :mostKept               most-kept
                  :hashedNameMinHexDigits hashed-name-min-hex-digits
                  :pages                  (vec (for [page-name (sort (keys (:pages offline-settings)))]
                                                 (make-address-pattern (get-in app-pages [page-name :address]) prefixes)))
                  :files                  (list-files-of-pages offline-settings app-pages files-folder)
                  :catalogs               (mapv :address (module-texts/list-catalogs language-settings module-texts))
                  :kept                   (mapv #(subs (str %) 1)
                                                (access/list-reads-the-same-for-everyone handlers {:tables tables :scope-kinds scope-kinds}))
                  :outsideFiles           (mapv (fn [{:keys [host path-prefixes way]}] {:host host :pathPrefixes path-prefixes :way (name way)})
                                                outside-files)}]
    (assoc config :build (subs (sha-256-hex (json/write-value-as-string config)) 0 16))))

(def ^:private worker-template
  (delay (slurp (io/resource "groundwork/server/main/offline_worker.js"))))

(def removing-worker
  "The worker :offline :none serves: drops the caches and unregisters
   itself; the windows it controls go to the network from their next load."
  (str "/* groundwork's offline copy, switched off: this worker removes itself (groundwork.server.main.offline). */\n"
       "'use strict';\n"
       "self.addEventListener('install', () => self.skipWaiting());\n"
       "self.addEventListener('activate', event => event.waitUntil((async () => {\n"
       "  for (const name of await caches.keys()) if (name.startsWith('groundwork-offline-')) await caches.delete(name);\n"
       "  await self.registration.unregister();\n"
       "})()));\n"))

(defn make-worker-text
  "The worker's script: offline_worker.js with the config in, or the
   removing worker for :none."
  [config]
  (if config
    (str/replace @worker-template "CONFIG_JSON" (json/write-value-as-string config))
    removing-worker))

(defn make-worker-route
  "The worker's GET, at worker-path: its script, asked again each time
   (no-cache; a browser checks it at each visit anyway), allowed to
   control any scope on the site (Service-Worker-Allowed: /)."
  [text]
  [worker-path {:get {:handler (fn [_request]
                                 {:status  200
                                  :headers {"content-type"           "text/javascript; charset=utf-8"
                                            "cache-control"          "no-cache"
                                            "x-content-type-options" "nosniff"
                                            "service-worker-allowed" "/"}
                                  :body    text})}}])
