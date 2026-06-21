(ns prophet.rerank-test
  (:require [clojure.test :refer [deftest is testing]]
            [prophet.index.rerank :as rerank]))

;; Candidates are node-shaped maps; rerank permutes the seq and carries every key
;; (provenance/refs) through untouched (ADR-003). rerank-text derives the document
;; string from each candidate.

(def ^:private candidates
  [{:id "A" :title "alpha" :body "first"  :provenance [{:ref "git:r@1:a"}]}
   {:id "B" :title "beta"  :body "second" :provenance [{:ref "git:r@1:b"}]}
   {:id "C" :title "gamma" :body "third"  :provenance [{:ref "git:r@1:c"}]}])

(deftest inert-when-unconfigured
  (testing "disabled (no SLAYER_RERANK_URL) -> identity, input order preserved"
    (binding [rerank/*disabled* true]
      (is (= candidates (rerank/rerank "q" candidates))
          "inert rerank must return candidates identical and in input order"))))

(deftest reorders-by-score
  (testing "an injected scorer reorders candidates by score desc"
    ;; scorer: (fn [query texts] -> seq of scores aligned to texts)
    (let [scorer (fn [_q texts] (mapv {"alpha\nfirst" 0.1 "beta\nsecond" 0.9 "gamma\nthird" 0.5} texts))
          out    (rerank/rerank "q" candidates scorer)]
      (is (= ["B" "C" "A"] (mapv :id out)) "highest score first"))))

(deftest preserves-provenance
  (testing "reorder carries each node's :provenance through byte-identical"
    (let [scorer (fn [_q texts] (mapv {"alpha\nfirst" 0.1 "beta\nsecond" 0.9 "gamma\nthird" 0.5} texts))
          out    (rerank/rerank "q" candidates scorer)
          by-id  (into {} (map (juxt :id identity)) candidates)]
      (doseq [n out]
        (is (= (:provenance (by-id (:id n))) (:provenance n))
            (str "provenance of " (:id n) " must be unchanged by reorder"))))))

(deftest read-path-safe
  (testing "a scorer that throws -> input order, no exception (open-reads contract)"
    (let [boom (fn [_q _texts] (throw (ex-info "reranker hiccup" {})))]
      (is (= candidates (rerank/rerank "q" candidates boom)))))
  (testing "a scorer returning garbage (wrong arity) -> input order"
    (let [garbage (fn [_q _texts] [0.1])]
      (is (= candidates (rerank/rerank "q" candidates garbage))))))
