(ns prophet.extract.records-test
  (:require [clojure.data.json :as json]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [prophet.extract.records :as records]))

(def ^:private spec
  {:node-type    :benchmark
   :group-by     :benchmark
   :moc          ["ewaluacja"]
   :aliases      [:benchmark :legacy_id]
   :key          [:benchmark :model :metric :protocol :variant]
   :kind         :result
   :tmpl         "%s: %s %s ± %s (n=%s, %s)"
   :tmpl-fields  [:model :metric :value :se :n :protocol]
   :fields       [:model :repo :revision :metric :value :se :n :unit :higher_is_better
                  :protocol :variant :codesota_status :review_flag]})

(defn- row [m]
  (merge {:benchmark "demo-qa" :legacy_id "T99" :model "model-1.0" :repo "Lab/Model-1.0"
          :revision "abc123" :metric "acc" :value 0.5 :se 0.01 :n 100 :unit "score"
          :higher_is_better true :protocol "run-1" :variant "float32"
          :codesota_status "verified" :review_flag "ok"}
         m))

(defn- extract [& rows]
  (records/extract {:body (str (str/join "\n" (map json/write-str rows)) "\n")
                    :ref  "git:demo@sha1:results/results.jsonl"
                    :meta {:repo "demo" :path "results/results.jsonl"}}
                   spec))

(deftest one-node-per-group-with-a-record-per-row
  (let [[n :as nodes] (extract (row {}) (row {:model "model-1.1" :value 0.6}))]
    (is (= 1 (count nodes)))
    (is (= :benchmark (:type n)))
    (is (= "demo:benchmark/demo-qa" (:source_key n)))
    (is (= ["demo-qa" "T99"] (:aliases n)))
    (is (= ["model-1.0: acc 0.5 ± 0.01 (n=100, run-1)"
            "model-1.1: acc 0.6 ± 0.01 (n=100, run-1)"]
           (map :text (:observations n))))
    (is (= [0.5 0.6] (map #(get-in % [:data :value]) (:observations n))))
    (is (nil? (:state n)))))

(deftest same-model-in-two-setups-stays-two-records
  (let [[n] (extract (row {:variant "api"}) (row {:variant "vllm" :value 0.7}))]
    (is (= 2 (count (distinct (map :ref (:observations n))))))))

(deftest record-identity-ignores-row-position
  (let [refs   (fn [nodes] (set (map :ref (mapcat :observations nodes))))
        before (extract (row {}))
        after  (extract (row {:model "model-1.1"}) (row {}))]
    (is (every? (refs after) (refs before)))))

(deftest missing-fields-are-explicit
  (let [[n] (extract (row {:repo nil :revision nil}))
        data (:data (first (:observations n)))]
    (testing "a null is recorded as unknown, never dropped or guessed"
      (is (= "unknown" (:repo data) (:revision data))))))

(deftest duplicate-record-key-fails-loudly
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Duplicate record key"
                        (extract (row {}) (row {:value 0.9})))))
