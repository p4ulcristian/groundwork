(ns groundwork.server.main.offline-test
  "The offline copy's server half: its settings, the scope a page registers
   its worker at, the worker made from a build (a manifest written by hand)
   and the handlers. No database, no browser; the worker's script is
   checked by node when there is one."
  (:require
   [clojure.java.io :as io]
   [clojure.java.shell :as shell]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork-access.api :as access]
   [groundwork.server.main.offline :as offline]
   [jsonista.core :as json]
   [malli.core :as malli])
  (:import
   (java.nio.file Files)
   (java.nio.file.attribute FileAttribute)))

(def ^:private language-settings
  {:languages [{:code "en" :name "English"} {:code "de" :name "Deutsch"}] :default "en" :cookie-name nil
   :preview-languages [{:code "hu" :name "Magyar"}] :fallback-language "en" :catalogs-path "i18n"})

(def ^:private app-pages
  {:orders/page  {:address "/shops/:shop-id/orders" :title "Orders" :module :main :frame-ancestors :own-site}
   :catalog/page {:address "/catalog" :title "Catalog" :module :catalog :frame-ancestors :any-site}
   :reports/page {:address "/reports" :title "Reports" :module :reports :frame-ancestors :no-site}})

(def ^:private offline-settings
  {:pages         {:catalog/page {:also-modules [:viewer]}
                   :orders/page  {:also-modules []}}
   :wait-ms       3000
   :most-kept     {:pages 20 :code 400 :answers 400 :outside 600}
   :outside-files [{:host "cdn.example.com" :path-prefixes ["/models/" "/textures/"] :way :saved-first}
                   {:host "cdn.example.com" :path-prefixes ["/thumbnails/"] :way :fresh-first}]})

(deftest the-settings
  (is (malli/validate offline/settings-shape :none) ":none: no page keeps a copy")
  (is (malli/validate offline/settings-shape offline-settings))
  (is (not (malli/validate offline/settings-shape (dissoc offline-settings :wait-ms))) "every key written out")
  (is (not (malli/validate offline/settings-shape (assoc offline-settings :outside-files [{:host "cdn.example.com" :path-prefixes ["models/"] :way :saved-first}])))
      "a path prefix starts with /")
  (is (not (malli/validate offline/settings-shape (assoc offline-settings :outside-files [{:host "cdn.example.com" :path-prefixes ["/m/"]}])))
      "an outside file's way written out")
  (testing "a page or a module the app doesn't have, named"
    (is (= [":offline names the page :nosuch/page, which the app's :pages doesn't have"
            ":offline's :catalog/page names the module :viewer, which :browser-modules doesn't have"]
           (vec (offline/find-problems (assoc-in offline-settings [:pages :nosuch/page] {:also-modules []})
                                       app-pages #{:main :catalog :reports}))))
    (is (empty? (offline/find-problems offline-settings app-pages #{:main :catalog :reports :viewer})))
    (is (empty? (offline/find-problems :none app-pages #{})))))

(deftest the-addresses
  (testing "each language's prefix but the default's, the preview ones too"
    (is (= ["/de" "/hu"] (offline/list-language-prefixes language-settings))))
  (testing "a page's address as a pattern, with or without a prefix"
    (let [pattern (re-pattern (offline/make-address-pattern "/shops/:shop-id/orders" ["/de" "/hu"]))]
      (is (re-matches pattern "/shops/5a00/orders"))
      (is (re-matches pattern "/de/shops/5a00/orders"))
      (is (not (re-matches pattern "/fr/shops/5a00/orders")))
      (is (not (re-matches pattern "/shops/5a00/orders/7")))
      (is (not (re-matches pattern "/shops//orders")) "a param is never empty"))
    (is (= "^/catalog$" (offline/make-address-pattern "/catalog" [])) "one language: no prefix")
    (is (= "^(?:/de)?/a\\.b/[^/]+$" (offline/make-address-pattern "/a.b/:id" ["/de"])) "a dot is a dot"))
  (testing "the scope a page registers the worker at: the language's prefix and the fixed part"
    (let [page #(assoc (get app-pages %) :name %)]
      (is (= "/shops/" (offline/find-offline-scope offline-settings (page :orders/page) nil language-settings)))
      (is (= "/de/shops/" (offline/find-offline-scope offline-settings (page :orders/page) "de" language-settings)))
      (is (= "/catalog" (offline/find-offline-scope offline-settings (page :catalog/page) nil language-settings)))
      (is (nil? (offline/find-offline-scope offline-settings (page :reports/page) nil language-settings)) "a page that keeps none")
      (is (nil? (offline/find-offline-scope offline-settings nil nil language-settings)) "the not-found page")
      (is (nil? (offline/find-offline-scope :none (page :orders/page) nil language-settings))))))

(deftest a-pages-catalogs
  (is (= ["/i18n/en.json" "/i18n/de.json"] (offline/list-catalogs-of-page language-settings "de")) "its language's and the fallback's")
  (is (= ["/i18n/en.json"] (offline/list-catalogs-of-page language-settings "en")) "the fallback's own page: one"))

;; ---------------------------------------------------------------------------
;; The worker, from a build written by hand

(defn- make-built-folder
  "A files folder with a released build's manifests: main the root, catalog
   and viewer on it, reports on main."
  []
  (let [folder (str (Files/createTempDirectory "groundwork-offline" (make-array FileAttribute 0)))]
    (io/make-parents (io/file folder "js" "x"))
    (io/make-parents (io/file folder "css" "x"))
    (spit (io/file folder "js" "manifest.edn")
          (pr-str [{:module-id :main :output-name "main.0A1B2C3D4E5F60718293A4B5C6D7E8F9.js" :depends-on #{}}
                   {:module-id :catalog :output-name "catalog.1A1B2C3D4E5F60718293A4B5C6D7E8F9.js" :depends-on #{:main}}
                   {:module-id :viewer :output-name "viewer.2A1B2C3D4E5F60718293A4B5C6D7E8F9.js" :depends-on #{:main}}
                   {:module-id :reports :output-name "reports.3A1B2C3D4E5F60718293A4B5C6D7E8F9.js" :depends-on #{:main}}]))
    (spit (io/file folder "css" "manifest.edn")
          (pr-str [{:module-id :main :output-name "main.0A1B2C3D4E5F6071.css"}
                   {:module-id :catalog :output-name "catalog.1A1B2C3D4E5F6071.css"}]))
    folder))

(def ^:private scope-kinds
  (access/check-scope-kinds
   {:shop {:table :shops :parent nil :single? false
           :actions {:catalog/see #{:read} :orders/see #{:read} :orders/add #{:read :insert}}
           :roles {} :denies []}}))

(defn- table [k access]
  {:table k
   :columns [[(keyword (name k) "id") :uuid {:primary-key? true}]
             [(keyword (name k) "shop-id") :uuid {:references {:to :shop/id :on-delete :refuse :on-update :refuse :checked-at :statement}}]]
   :access access})

(def ^:private tables
  [{:table :shops :columns [[:shop/id :uuid {:primary-key? true}]] :access :public}
   (table :products [{:allow :catalog/see :only :all-of-the-action :to :anyone}])
   (table :orders [{:allow #{:orders/see :orders/add} :only :all-of-the-action :to [:member :orders/shop-id]}])])

(def ^:private handlers
  {:catalog/list   {:action :catalog/see :scope :no-scope}
   :orders/of-shop {:action :orders/see :scope [:shop :shop/id]}
   :orders/add     {:action :orders/add :scope [:shop :orders/shop-id]}})

(defn- make-config [folder]
  (offline/make-worker-config offline-settings
                              {:app-pages app-pages :handlers handlers :tables tables :scope-kinds scope-kinds
                               :files-folder folder :http-address "/groundwork/http"
                               :language-settings language-settings :hashed-name-min-hex-digits 8}))

(deftest the-worker-is-made-from-the-build
  (let [folder (make-built-folder)
        config (make-config folder)]
    (testing "the files: each page's module and those it loads on demand, with their roots, each once"
      (is (= ["/css/main.0A1B2C3D4E5F6071.css" "/css/catalog.1A1B2C3D4E5F6071.css"
              "/js/main.0A1B2C3D4E5F60718293A4B5C6D7E8F9.js" "/js/catalog.1A1B2C3D4E5F60718293A4B5C6D7E8F9.js"
              "/js/viewer.2A1B2C3D4E5F60718293A4B5C6D7E8F9.js"]
             (:files config))
          "catalog then viewer (orders/page's main is in already), not reports, which no offline page loads; no language's catalog"))
    (testing "the catalogs it may keep; which of them, each page says"
      (is (= ["/i18n/en.json" "/i18n/de.json" "/i18n/hu.json"] (:catalogs config))))
    (testing "only the questions the same for everyone, by groundwork-access"
      (is (= ["catalog/list"] (:kept config))))
    (testing "the pages, by address, with each language's prefix"
      (is (= [(offline/make-address-pattern "/catalog" ["/de" "/hu"])
              (offline/make-address-pattern "/shops/:shop-id/orders" ["/de" "/hu"])]
             (:pages config))))
    (is (= [{:host "cdn.example.com" :pathPrefixes ["/models/" "/textures/"] :way "saved-first"}
            {:host "cdn.example.com" :pathPrefixes ["/thumbnails/"] :way "fresh-first"}]
           (:outsideFiles config)))
    (is (= [3000 "/groundwork/http" 8] ((juxt :waitMs :http :hashedNameMinHexDigits) config)))
    (testing "the build id: the same build, the same id; another, another"
      (is (re-matches #"[0-9a-f]{16}" (:build config)))
      (is (= (:build config) (:build (make-config folder))))
      (spit (io/file folder "js" "manifest.edn")
            (str/replace (slurp (io/file folder "js" "manifest.edn")) "viewer.2A" "viewer.9A"))
      (is (not= (:build config) (:build (make-config folder))) "a module's new hash is a new worker"))
    (testing "the script: the config in, read back as it went in"
      (let [text (offline/make-worker-text config)]
        (is (not (str/includes? text "CONFIG_JSON")))
        (is (= (:build config)
               (get (json/read-value (second (re-find #"const CONFIG = (\{.*\});" text))) "build")))
        (when-let [node (some #(let [f (io/file % "node")] (when (.canExecute f) (str f)))
                              (str/split (or (System/getenv "PATH") "") #":"))]
          (let [file (io/file folder "worker.js")]
            (spit file text)
            (is (= 0 (:exit (shell/sh node "--check" (str file)))) "JavaScript node can parse")
            (spit file offline/removing-worker)
            (is (= 0 (:exit (shell/sh node "--check" (str file)))) "the removing worker too")))))))

(deftest switched-off-the-worker-removes-itself
  (let [text (offline/make-worker-text nil)]
    (is (= offline/removing-worker text))
    (is (str/includes? text "registration.unregister()"))
    (is (str/includes? text "caches.delete"))))

(deftest the-worker-route
  (let [[path {{:keys [handler]} :get}] (offline/make-worker-route "/* w */")
        {:keys [status headers body]} (handler {})]
    (is (= "/groundwork/offline-worker.js" path offline/worker-path))
    (is (= 200 status))
    (is (= "/* w */" body))
    (is (= "/" (get headers "service-worker-allowed")) "it may control any scope on the site")
    (is (= "no-cache" (get headers "cache-control")))
    (is (str/starts-with? (get headers "content-type") "text/javascript"))))

(deftest no-offline-copy-while-the-browser-build-watches
  (testing "a release build keeps the copy its settings say"
    (is (= {:pages {}} (offline/settings-in-use {:browser-build :built :offline {:pages {}}}))))
  (testing "a watched build: off, whatever :offline says, so pages register no worker and the address removes any"
    (is (= :none (offline/settings-in-use {:browser-build {:watch {}} :offline {:pages {}}})))
    (is (nil? (offline/find-offline-scope (offline/settings-in-use {:browser-build {:watch {}} :offline {:pages {:orders/page {}}}})
                                          {:name :orders/page :address "/orders"} nil nil)))
    (is (= offline/removing-worker (offline/make-worker-text nil)))))
