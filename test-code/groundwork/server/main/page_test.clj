(ns groundwork.server.main.page-test
  "The catalogs' GETs: each language's texts, with the version a browser
   that has them already is answered 304 for. No database, no browser."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [groundwork.server.main.page :as page]))

(def ^:private language-settings
  {:languages [{:code "en" :name "English"} {:code "de" :name "Deutsch"}] :default "en" :cookie-name nil
   :preview-languages [] :fallback-language "en" :catalogs-path "groundwork_test/sample/i18n"})

(defn- get-catalog [watching? address headers]
  (let [routes (into {} (page/make-catalog-routes language-settings nil watching?))]
    ((get-in routes [address :get :handler]) {:request-method :get :headers headers})))

(deftest texts-a-browser-has-are-not-sent-again
  (doseq [watching? [false true]]
    (testing (str "watching its files: " watching?)
      (let [english (get-catalog watching? "/groundwork_test/sample/i18n/en.json" {})
            tag     (get-in english [:headers "etag"])]
        (is (= 200 (:status english)))
        (is (str/starts-with? (:body english) "{"))
        (is (= "no-cache" (get-in english [:headers "cache-control"])) "asked every time")
        (is (re-matches #"\"[0-9a-f]{32}\"" tag))
        (doseq [has [tag (str "W/" tag) (str "\"other\", " tag)]]
          (let [again (get-catalog watching? "/groundwork_test/sample/i18n/en.json" {"if-none-match" has})]
            (is (= [304 nil tag] [(:status again) (:body again) (get-in again [:headers "etag"])]) has)))
        (is (= 200 (:status (get-catalog watching? "/groundwork_test/sample/i18n/en.json" {"if-none-match" "\"older\""}))))
        (is (= 200 (:status (get-catalog watching? "/groundwork_test/sample/i18n/de.json" {"if-none-match" tag}))) "another language's texts")))))
