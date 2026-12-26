(ns groundwork.server.main.module-texts
  "Which of a language's texts a page is sent. One catalog holds every
   text the product has, and the browser fetches it whole; an app whose
   pages start with different modules (a shop's back office, its customers'
   pages) can say which texts a module never shows, its :module-texts:

     {:shop-front {:leave-out [\"office.\" \"emails/\"] :but-keep [\"office.menu/\"]}}

   A page starting with :shop-front then fetches a catalog without the keys
   that start with one of :leave-out and none of :but-keep, at an address
   of its own, /<catalogs-path>/for/shop-front/<language>.json; every other
   module's page fetches the whole one. The app's :module-texts may be
   missing: every page fetches the whole. The server's own tr has every
   text always.

   A move to a page of another module is not a load, and brings no texts: an
   app that leaves a module's texts out loads the other module's pages whole
   (the browser start's :on-move)."
  (:require
   [clojure.string :as str]
   [groundwork-languages.api :as languages]
   [jsonista.core :as json]
   [malli.core :as malli]
   [malli.error :as malli-error]))

(def module-texts-shape
  "An app's :module-texts: by module, the starts of the keys its pages never
   show, and the starts of those among them they do."
  [:maybe
   [:map-of :keyword
    [:map {:closed true}
     [:leave-out [:vector {:min 1} [:string {:min 1}]]]
     [:but-keep [:vector [:string {:min 1}]]]]]])

(defn find-problems
  "What is wrong with an app's :module-texts, as text; none for nil."
  [module-texts known-modules]
  (if-let [explanation (malli/explain module-texts-shape module-texts)]
    [(str ":module-texts: " (pr-str (malli-error/humanize explanation)))]
    (for [module (sort (keys module-texts))
          :when (not (contains? known-modules module))]
      (str ":module-texts names the module " (pr-str module) ", which :browser-modules doesn't have"))))

(defn languages-of-page
  "groundwork-languages's settings as a page starting with `module` has them:
   its catalogs where its own are."
  [languages module-texts module]
  (cond-> languages
    (contains? module-texts module) (update :catalogs-path str "/for/" (name module))))

(defn leave-out
  "A catalog's JSON text without the texts `module` never shows."
  [catalog-text {:keys [leave-out but-keep]}]
  (let [starts-with-one? (fn [k starts] (some #(str/starts-with? k %) starts))]
    (json/write-value-as-string
     (into (sorted-map)
           (remove (fn [[k _]] (and (starts-with-one? k leave-out) (not (starts-with-one? k but-keep)))))
           (json/read-value catalog-text)))))

(defn list-catalogs
  "Every catalog a page may fetch: [{:language :resource :address :make-text}
   …], the whole ones, then each module's own. make-text makes what is sent
   of the resource's text."
  [languages module-texts]
  (into (mapv #(assoc % :make-text identity) (languages/list-catalog-files languages))
        (for [[module texts-of-module] (sort-by key module-texts)
              [whole own] (map vector
                               (languages/list-catalog-files languages)
                               (languages/list-catalog-files (languages-of-page languages module-texts module)))]
          (assoc own :resource (:resource whole) :make-text #(leave-out % texts-of-module)))))
