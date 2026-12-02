(ns prophet.sources-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [prophet.sources :as sources]))

(def ^:private lab {:config "lab" :git "https://example.org/lab.git"})

(deftest a-source-lives-in-the-cache-unless-its-env-names-a-clone
  (testing "no override: the cache"
    (is (= "/cache/lab" (sources/source-dir lab {} "/cache"))))
  (testing "an env override set: that clone"
    (is (= "/work/lab"
           (sources/source-dir (assoc lab :dir-env "LAB_SRC") {"LAB_SRC" "/work/lab"} "/cache"))))
  (testing "an env override named but unset: the cache"
    (is (= "/cache/lab" (sources/source-dir (assoc lab :dir-env "LAB_SRC") {} "/cache")))))

(deftest a-missing-source-is-cloned-and-a-present-one-only-fast-forwarded
  (is (= [["git" "clone" "--quiet" "--branch" "main" "https://example.org/lab.git" "/cache/lab"]]
         (sources/sync-commands lab "/cache/lab" false)))
  (is (= [["git" "-C" "/cache/lab" "fetch" "--quiet" "origin"]
          ["git" "-C" "/cache/lab" "merge" "--ff-only" "origin/trunk"]]
         (sources/sync-commands (assoc lab :branch "trunk") "/cache/lab" true))))

(deftest every-listed-source-has-a-config
  (doseq [{:keys [config git]} (sources/listed)]
    (is (re-matches #"https://.+" git) config)
    (is (some? (io/resource (str "sources/" config ".edn"))) config)))
