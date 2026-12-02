(ns prophet.sources
  "The source repositories to ingest, and how each one is brought up to date.
   Runs under Babashka and the JVM."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]))

(defn listed
  "Entries of resources/sources.edn: {:config :git [:branch] [:dir-env]}."
  []
  (edn/read-string (slurp (io/resource "sources.edn"))))

(defn source-dir
  "Local clone of a source: the directory its :dir-env names, else <cache-root>/<config>."
  [{:keys [config dir-env]} env cache-root]
  (or (get env dir-env) (str cache-root "/" config)))

(defn sync-commands
  "Git commands that bring the clone at `dir` to the tip of its branch. A present
   clone is only fast-forwarded, so a dirty or diverged clone stops the sync."
  [{:keys [git branch] :or {branch "main"}} dir exists?]
  (if exists?
    [["git" "-C" dir "fetch" "--quiet" "origin"]
     ["git" "-C" dir "merge" "--ff-only" (str "origin/" branch)]]
    [["git" "clone" "--quiet" "--branch" branch git dir]]))
