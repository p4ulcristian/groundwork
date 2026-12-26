(ns groundwork.server.main.module-texts-test
  "A module's pages are sent its texts without the ones they never show; the
   other pages, and an app that says nothing, everything. No database, no
   browser."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork.server.main.module-texts :as module-texts]
   [groundwork.server.main.offline :as offline]
   [groundwork.server.main.page :as page]
   [jsonista.core :as json]))

(def ^:private language-settings
  {:languages [{:code "en" :name "English"} {:code "de" :name "Deutsch"}] :default "en" :cookie-name nil
   :preview-languages [] :fallback-language "en" :catalogs-path "groundwork_test/sample/i18n"})

(def ^:private texts
  {:shop {:leave-out ["office." "emails/"] :but-keep ["office.menu/"]}})

(deftest what-a-module-never-shows-is-left-out
  (is (= {"office.menu/open" "Open" "officer/name" "Name" "shop/buy" "Buy"}
         (json/read-value (module-texts/leave-out
                           (json/write-value-as-string {"office.menu/open" "Open" "office.stock/cure" "Cure" "emails/hello" "Hello"
                                                        "officer/name" "Name" "shop/buy" "Buy"})
                           (:shop texts))))))

(deftest each-modules-catalog-has-its-address
  (let [addresses #(mapv :address (module-texts/list-catalogs language-settings %))]
    (is (= ["/groundwork_test/sample/i18n/en.json" "/groundwork_test/sample/i18n/de.json"] (addresses nil)))
    (is (= ["/groundwork_test/sample/i18n/en.json" "/groundwork_test/sample/i18n/de.json"
            "/groundwork_test/sample/i18n/for/shop/en.json" "/groundwork_test/sample/i18n/for/shop/de.json"]
           (addresses texts))))
  (testing "a page fetches from where its module's are, by the settings it carries"
    (let [of-page #(offline/list-catalogs-of-page (module-texts/languages-of-page language-settings texts %) "de")]
      (is (= ["/groundwork_test/sample/i18n/for/shop/en.json" "/groundwork_test/sample/i18n/for/shop/de.json"] (of-page :shop)))
      (is (= ["/groundwork_test/sample/i18n/en.json" "/groundwork_test/sample/i18n/de.json"] (of-page :office))))))

(deftest a-modules-catalog-is-served
  (let [whole    (json/read-value (slurp "test-code/groundwork_test/sample/i18n/en.json"))
        out      (first (str/split (first (sort (keys whole))) #"/"))
        routes   (into {} (page/make-catalog-routes language-settings {:shop {:leave-out [(str out "/")] :but-keep []}} false))
        get-text (fn [address] (:body ((get-in routes [address :get :handler]) {:request-method :get :headers {}})))]
    (is (= whole (json/read-value (get-text "/groundwork_test/sample/i18n/en.json"))) "the whole one stays")
    (is (= (into {} (remove #(str/starts-with? (key %) (str out "/"))) whole)
           (json/read-value (get-text "/groundwork_test/sample/i18n/for/shop/en.json"))))))

(deftest a-mistake-is-named
  (is (empty? (module-texts/find-problems nil #{:shop})))
  (is (empty? (module-texts/find-problems texts #{:shop})))
  (is (= [":module-texts names the module :shop, which :browser-modules doesn't have"] (module-texts/find-problems texts #{:office})))
  (is (str/includes? (first (module-texts/find-problems {:shop {:leave-out []}} #{:shop})) ":but-keep")))
