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
   :observations
   [{:kind        :result
     :per         :row
     :tmpl        "%s: %s %s ± %s (n=%s, %s)"
     :tmpl-fields [:model :metric :value :se :n :protocol]
     :fields      [:model :repo :revision :metric :value :se :n :unit :higher_is_better
                   :protocol :variant]}
    {:kind        :assessment
     :per         :group
     :anchor      "assessment"
     :tmpl        "%s: CodeSOTA %s"
     :tmpl-fields [:benchmark :codesota_status]
     :fields      [:codesota_status]}
    {:kind        :assessment
     :per         :row
     :anchor      "assessment"
     :tmpl        "%s %s: review %s. %s"
     :tmpl-fields [:model :metric :review_flag :review_notes]
     :fields      [:review_flag :review_notes]}]})

(defn- row [m]
  (merge {:benchmark "demo-qa" :legacy_id "T99" :model "model-1.0" :repo "Lab/Model-1.0"
          :revision "abc123" :metric "acc" :value 0.5 :se 0.01 :n 100 :unit "score"
          :higher_is_better true :protocol "run-1" :variant "float32"
          :codesota_status "verified" :review_flag "ok" :review_notes []}
         m))

(defn- extract [& rows]
  (records/extract {:body (str (str/join "\n" (map json/write-str rows)) "\n")
                    :ref  "git:demo@sha1:results/results.jsonl"
                    :meta {:repo "demo" :path "results/results.jsonl"}}
                   spec))

(def ^:private record-ref
  "git:demo@sha1:results/results.jsonl#demo-qa/model-1.0/acc/run-1/float32")

(def ^:private benchmark-ref "git:demo@sha1:results/results.jsonl#demo-qa")

(defn- of-kind [kind node]
  (filter #(= kind (:kind %)) (:observations node)))

(def ^:private results (partial of-kind :result))

(def ^:private assessments (partial of-kind :assessment))

(deftest one-node-per-group-with-a-record-per-row
  (let [[n :as nodes] (extract (row {}) (row {:model "model-1.1" :value 0.6}))]
    (is (= 1 (count nodes)))
    (is (= :benchmark (:type n)))
    (is (= "demo:benchmark/demo-qa" (:source_key n)))
    (is (= ["demo-qa" "T99"] (:aliases n)))
    (is (= ["model-1.0: acc 0.5 ± 0.01 (n=100, run-1)"
            "model-1.1: acc 0.6 ± 0.01 (n=100, run-1)"]
           (map :text (results n))))
    (is (= [0.5 0.6] (map #(get-in % [:data :value]) (results n))))
    (is (nil? (:state n)))))

(deftest same-model-in-two-setups-stays-two-records
  (let [[n] (extract (row {:variant "api"}) (row {:variant "vllm" :value 0.7}))]
    (is (= 2 (count (distinct (map :ref (results n))))))))

(deftest assessments-are-separate-from-the-measurement
  (let [[n] (extract (row {:review_flag "in_review" :review_notes ["first" "second"]}))]
    (testing "the measurement carries no assessment fields"
      (is (= [[record-ref nil]]
             (map (juxt :ref #(some (:data %) [:codesota_status :review_flag :review_notes]))
                  (results n)))))
    (testing "the benchmark and the measurement are assessed under their own refs"
      (is (= [[(str benchmark-ref "/assessment") {:codesota_status "verified"}]
              [(str record-ref "/assessment") {:review_flag  "in_review"
                                               :review_notes ["first" "second"]}]]
             (map (juxt :ref :data) (assessments n)))))
    (testing "list fields are readable in the text"
      (is (= ["demo-qa: CodeSOTA verified"
              "model-1.0 acc: review in_review. first; second"]
             (map :text (assessments n)))))))

(deftest one-benchmark-assessment-per-group-and-one-review-per-row
  (let [[n] (extract (row {}) (row {:model "model-1.1" :review_flag "in_review"}))]
    (testing "every measurement comes before any assessment"
      (is (= [:result :result :assessment :assessment :assessment]
             (map :kind (:observations n)))))
    (is (= ["verified"] (keep #(get-in % [:data :codesota_status]) (assessments n))))
    (is (= ["ok" "in_review"] (keep #(get-in % [:data :review_flag]) (assessments n))))))

(deftest a-review-without-notes-is-still-recorded
  (let [[n]    (extract (row {}))
        review (last (assessments n))]
    (is (= {:review_flag "ok" :review_notes []} (:data review)))
    (is (= "model-1.0 acc: review ok." (:text review)))))

(deftest rows-that-disagree-about-their-group-fail-loudly
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Conflicting group fields"
                        (extract (row {})
                                 (row {:model "model-1.1" :codesota_status "not-implemented"})))))

(deftest groups-may-differ-from-each-other
  (is (= ["not-implemented" "verified"]
         (->> (extract (row {:benchmark "b-qa" :codesota_status "verified"})
                       (row {:benchmark "a-qa" :codesota_status "not-implemented"}))
              (mapcat assessments)
              (keep #(get-in % [:data :codesota_status]))))))

(deftest record-identity-ignores-row-position
  (let [refs   (fn [nodes] (set (map :ref (mapcat :observations nodes))))
        before (extract (row {}))
        after  (extract (row {:model "model-1.1"}) (row {}))]
    (is (every? (refs after) (refs before)))))

(deftest missing-fields-are-explicit
  (let [[n] (extract (row {:repo nil :revision nil}))
        data (:data (first (results n)))]
    (testing "a null is recorded as unknown, never dropped or guessed"
      (is (= "unknown" (:repo data) (:revision data))))))

(deftest duplicate-record-key-fails-loudly
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Duplicate record key"
                        (extract (row {}) (row {:value 0.9})))))
