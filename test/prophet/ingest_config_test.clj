(ns prophet.ingest-config-test
  "The deploy bug was ingesting slayer with the Hugo default kind-rules
   instead of the slayer config, yielding ~0 nodes. These encode the root cause:
   slayer's JSON lives under public/data/, which only the slayer rules classify."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [prophet.adapters.repo :as repo]
            [prophet.ingest :as ingest]
            [prophet.index.embed :as embed]
            [prophet.store.node :as store]))

(def ^:private fixture "test/resources/slayer-fixture")
(def ^:private slayer-rules (:kind-rules (ingest/load-config "slayer")))

(deftest classify-public-data-json-needs-slayer-rules
  (testing "slayer rules classify public/data/*.json as :json"
    (is (= :json (repo/classify slayer-rules "public/data/datasety.json"))))
  (testing "the Hugo defaults do NOT — this is exactly why the default ingest was empty"
    (is (nil? (repo/classify repo/default-kind-rules "public/data/datasety.json")))))

(deftest load-config-is-explicit-never-derived
  (testing "a known source resolves to its config"
    (is (= "slayer" (:shortname (ingest/load-config "slayer")))))
  (testing "an unknown name throws rather than falling back to defaults"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown source config"
                          (ingest/load-config "no-such-source")))))

(deftest ingest-needs-the-right-config
  (let [tmp (str (io/file (System/getProperty "java.io.tmpdir")
                          (str "prophet-icfg-" (System/nanoTime))))]
    (binding [embed/*disabled* true]
      (testing "with the slayer config the JSON datasets become typed nodes"
        (binding [store/*kb-root* (str tmp "/with")]
          (let [res   (ingest/ingest-repo! fixture "slayer")
                types (set (map #(str (:type (:node %))) (store/all-notes)))]
            (is (pos? (:nodes res)))
            (is (contains? types "dataset") "datasety.json -> :dataset nodes"))))
      (testing "an unknown config fails the ingest loudly — no silent near-empty
                corpus from a derived/wrong name"
        (binding [store/*kb-root* (str tmp "/unknown")]
          (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown source config"
                                (ingest/ingest-repo! fixture "slayer-fixture"))))))))

(deftest source-key-prefix-comes-from-the-config-not-the-dir
  (testing "ingesting a dir named 'slayer-fixture' under config 'slayer' keys on
            'slayer:' — so source_keys and provenance refs are stable regardless
            of the clone directory name (the gold-set/Gate-B trap)"
    (let [tmp (str (io/file (System/getProperty "java.io.tmpdir")
                            (str "prophet-sk-" (System/nanoTime))))]
      (binding [embed/*disabled* true
                store/*kb-root* (str tmp "/sk")]
        (ingest/ingest-repo! fixture "slayer")
        (let [keys (keep (comp :source_key :node) (store/all-notes))]
          (is (seq keys))
          (is (some #(str/starts-with? % "slayer:") keys)
              "source_keys use the config shortname")
          (is (not-any? #(str/starts-with? % "slayer-fixture:") keys)
              "the clone-dir basename must not leak into source_keys"))))))

(deftest benchmark-results-become-benchmark-nodes
  (let [tmp (str (io/file (System/getProperty "java.io.tmpdir")
                          (str "prophet-bfa-" (System/nanoTime))))]
    (binding [embed/*disabled* true
              store/*kb-root* tmp]
      (ingest/ingest-repo! "test/resources/benchmarks-fixture" "benchmarks-fabryka-ai")
      (let [nodes (map :node (store/all-notes))]
        (is (= #{"benchmarks-fabryka-ai:benchmark/ifeval"
                 "benchmarks-fabryka-ai:benchmark/piqa"}
               (set (map :source_key nodes))))
        (is (= 2 (->> nodes
                      (filter #(= "piqa" (:title %)))
                      first
                      :observations
                      (filter #(= "result" (name (:kind %))))
                      count)))))))

(deftest benchmark-repo-docs-are-knowledge-but-the-product-ui-is-not
  (let [rules (:kind-rules (ingest/load-config "benchmarks-fabryka-ai"))]
    (is (= :doc (repo/classify rules "README.md")))
    (is (= :doc (repo/classify rules "research/benchmarks/ifeval/README.md")))
    (is (= :doc (repo/classify rules "benchmarks/docs/methodology.md")))
    (is (nil? (repo/classify rules "frontend-beta/docs/architecture.md")))
    (is (nil? (repo/classify rules "AGENTS.md")))
    (testing "per-study recipes wait until ranking can tell them from the benchmark"
      (is (nil? (repo/classify rules "research/studies/2026-10-lm-eval-benchmarks/benchmarks/piqa/RECIPE.md"))))))

(deftest track-docs-and-research-goal-are-knowledge-but-agent-and-test-files-are-not
  (let [rules (:kind-rules (ingest/load-config "fabryka-track"))]
    (is (= :doc (repo/classify rules "README.md")))
    (is (= :doc (repo/classify rules "docs/fast-ladder.md")))
    (is (= :doc (repo/classify rules "leaderboard/results/RESULTS.md")))
    (is (= :doc (repo/classify rules "src/fabryka_track/static/goal-250m.md")))
    (is (nil? (repo/classify rules "AGENTS.md")))
    (is (nil? (repo/classify rules "tests/fixtures/datasheet-real.md")))))

(deftest every-probierz-markdown-file-is-knowledge
  (let [rules (:kind-rules (ingest/load-config "probierz"))]
    (is (= :doc (repo/classify rules "README.md")))
    (is (= :doc (repo/classify rules "docs/20-Decyzje/D-DEC2-Fokus-Na-Slayerze.md")))
    (is (= :doc (repo/classify rules "benchmarks/d3-skladnia-v3/README.md")))
    (is (nil? (repo/classify rules "benchmarks/d3-skladnia-v3/items.jsonl")))))

(deftest every-micro-models-markdown-file-is-knowledge
  (let [rules (:kind-rules (ingest/load-config "micro-models"))]
    (is (= :doc (repo/classify rules "README.md")))
    (is (= :doc (repo/classify rules "obsidian-experts/docs/Wyniki.md")))
    (is (nil? (repo/classify rules "music-experts/src/train.py")))))
