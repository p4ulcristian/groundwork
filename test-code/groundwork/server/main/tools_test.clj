(ns groundwork.server.main.tools-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [groundwork-bridge.api :as bridge]
   [groundwork.server.main.tools :as tools]
   [malli.core :as malli]))

(def ^:private settings
  [:map {:closed true}
   [:version :string]
   [:server [:multi {:dispatch (fn [server] (if (contains? server :path) :at-a-path :at-a-port))}
             [:at-a-port [:map {:closed true} [:port :int] [:threads [:map [:max :int]]]]]
             [:at-a-path [:map {:closed true} [:path :string] [:threads [:map [:max :int]]]]]]]
   [:mail [:and [:map [:from :string]] [:fn (constantly true)]]]])

(defn- form-at [path] (some-> (tools/shape-at settings path) malli/form))

(deftest the-shape-of-a-setting-at-a-path
  (is (= :string (form-at [:version])))
  (is (= :string (form-at [:mail :from])) "through a shape that is a map and a check of it")
  (testing "a part that is one of several maps: a key of any of them is found"
    (is (= :int (form-at [:server :port])))
    (is (= :string (form-at [:server :path])))
    (is (= :int (form-at [:server :threads :max])) "one every alternative has"))
  (testing "no setting there"
    (is (nil? (form-at [:nope])))
    (is (nil? (form-at [:server :nope])))
    (is (nil? (form-at [:version :deeper])))
    (is (nil? (form-at [:nope :deeper]))))
  (is (= (malli/form settings) (form-at [])) "no path: the whole"))

(deftest bridges-own-settings
  ;; bridge's server listens at a port or at a path, and its settings name one
  (is (some? (tools/shape-at bridge/settings-shape [:ping-every-ms])))
  (is (some? (tools/shape-at bridge/settings-shape [:port])))
  (is (some? (tools/shape-at bridge/settings-shape [:unix-socket])))
  (is (some? (tools/shape-at bridge/settings-shape [:threads :max])) "under a map with a check of it")
  (is (nil? (tools/shape-at bridge/settings-shape [:nope]))))
