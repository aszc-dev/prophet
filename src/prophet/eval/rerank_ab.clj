(ns prophet.eval.rerank-ab
  "A/B acceptance for the rerank stage (the BRIEF's outcome gate). Runs the retrieval
   gold set twice on the SAME built index — rerank OFF (fusion floor) and rerank ON —
   and emits one scorecard: recall@{1,3,10} and MRR (overall/EN/PL), per-query MRR
   deltas, and added search latency p50/p95. Unit tests prove the mechanism; THIS proves
   retrieval quality on the real corpus, which is the only thing that justifies adopting
   a new runtime dependency.

   OFF vs ON is toggled in-process via `rerank/*disabled*`; ON additionally needs a
   reachable endpoint (SLAYER_RERANK_URL), else it degrades to OFF and is flagged."
  (:require [prophet.eval.retrieval :as retrieval]
            [prophet.index.query :as query]
            [prophet.index.rerank :as rerank]))

(def ^:private k 10)

(defn- rank-of [expect ids]
  (->> ids (map-indexed vector)
       (some (fn [[i id]] (when (expect id) (inc i))))))

(defn- score
  "One timed gold entry: search, find the first expected hit's rank, record latency."
  [search-fn {:keys [q expect lang]}]
  (let [t0   (System/nanoTime)
        res  (search-fn q {:limit k})
        ms   (/ (- (System/nanoTime) t0) 1e6)
        rank (rank-of (set expect) (map :id res))]
    {:q q :lang (or lang :unknown) :rank rank :rr (if rank (/ 1.0 rank) 0.0) :ms ms}))

(defn- run [search-fn gold]
  (mapv #(score search-fn %) gold))

(defn- recall-at [rows n]
  (/ (double (count (filter #(when-let [r (:rank %)] (<= r n)) rows)))
     (max 1 (count rows))))

(defn- mrr [rows] (/ (reduce + (map :rr rows)) (max 1 (count rows))))

(defn- agg [rows]
  {:n (count rows) :r1 (recall-at rows 1) :r3 (recall-at rows 3)
   :r10 (recall-at rows 10) :mrr (mrr rows)})

(defn- by-lang [rows]
  (into (sorted-map) (map (fn [[l rs]] [l (agg rs)])) (group-by :lang rows)))

(defn- pctl [xs p]
  (if (empty? xs) 0.0
      (let [s (vec (sort xs))
            i (min (dec (count s)) (int (Math/floor (* p (count s)))))]
        (nth s i))))

(defn report
  "Pure scorecard data for an OFF row-set and an ON row-set (paired by query order)."
  [off on]
  {:off {:overall (agg off) :by-lang (by-lang off)
         :lat-p50 (pctl (map :ms off) 0.50) :lat-p95 (pctl (map :ms off) 0.95)}
   :on  {:overall (agg on) :by-lang (by-lang on)
         :lat-p50 (pctl (map :ms on) 0.50) :lat-p95 (pctl (map :ms on) 0.95)}
   :per-query (mapv (fn [o n] {:q (:q o) :lang (:lang o)
                               :rr-off (:rr o) :rr-on (:rr n)
                               :d (- (:rr n) (:rr o))})
                    off on)})

(defn- fmt [x] (format "%.3f" (double x)))
(defn- d3 [x] (format "%+.3f" (double x)))

(defn print-report! [{:keys [off on per-query]}]
  (let [oo (:overall off) no (:overall on)
        lang-row (fn [m l] (get-in m [:by-lang l]))
        en-o (lang-row off :en) en-n (lang-row on :en)
        pl-o (lang-row off :pl) pl-n (lang-row on :pl)]
    (println)
    (println "=== Rerank A/B (outcome gate) ===")
    (println (format "queries: %d   rerank model: %s   pool: %d"
                     (:n oo) rerank/default-model (rerank/pool-size)))
    (println)
    (println "| metric                | OFF    | ON     | Δ       |")
    (println "|-----------------------|--------|--------|---------|")
    (let [row (fn [label fo fn*]
                (println (format "| %-21s | %-6s | %-6s | %-7s |"
                                 label (fmt fo) (fmt fn*) (d3 (- fn* fo)))))]
      (row "recall@10 (overall)" (:r10 oo) (:r10 no))
      (when (and en-o en-n) (row "recall@10 (EN)" (:r10 en-o) (:r10 en-n)))
      (when (and pl-o pl-n) (row "recall@10 (PL)" (:r10 pl-o) (:r10 pl-n)))
      (row "recall@3 (overall)" (:r3 oo) (:r3 no))
      (row "MRR (overall)" (:mrr oo) (:mrr no))
      (when (and en-o en-n) (row "MRR (EN)" (:mrr en-o) (:mrr en-n)))
      (when (and pl-o pl-n) (row "MRR (PL)" (:mrr pl-o) (:mrr pl-n))))
    (println (format "| %-21s | %-6s | %-6s | %-7s |"
                     "latency p50 (ms)" (fmt (:lat-p50 off)) (fmt (:lat-p50 on))
                     (d3 (- (:lat-p50 on) (:lat-p50 off)))))
    (println (format "| %-21s | %-6s | %-6s | %-7s |"
                     "latency p95 (ms)" (fmt (:lat-p95 off)) (fmt (:lat-p95 on))
                     (d3 (- (:lat-p95 on) (:lat-p95 off)))))
    (println)
    (println "per-query reciprocal-rank deltas (only non-zero shown):")
    (doseq [{:keys [q lang d rr-off rr-on]} per-query :when (not (zero? d))]
      (println (format "  %s %s  %s -> %s  (%s)" (d3 d) (name lang) (fmt rr-off) (fmt rr-on) q)))
    (println)))

;; --- gate ------------------------------------------------------------------
;; Adopt the reranker only if it lifts ordering without regressing recall.

(def gate
  "Adoption thresholds. ΔMRR is the lift bar; recall must not regress below the
   committed floors (the rerank can only reorder a fixed pool, so a drop means it
   demoted a real hit); added p95 latency must fit the interactive MCP budget."
  {:min-dmrr 0.03 :r10 0.95 :en-r10 0.90 :pl-r10 1.00 :max-add-p95 400.0})

(defn gate-checks [{:keys [off on]}]
  (let [oo (:overall off) no (:overall on)
        en-n (get-in on [:by-lang :en :r10])
        pl-n (get-in on [:by-lang :pl :r10])
        dmrr (- (:mrr no) (:mrr oo))
        add-p95 (- (:lat-p95 on) (:lat-p95 off))]
    [{:metric :d-mrr        :got dmrr        :need (:min-dmrr gate) :ok (>= dmrr (:min-dmrr gate))}
     {:metric :no-r10-regr  :got (:r10 no)   :need (:r10 oo)        :ok (>= (:r10 no) (:r10 oo))}
     {:metric :r10-floor    :got (:r10 no)   :need (:r10 gate)      :ok (>= (:r10 no) (:r10 gate))}
     {:metric :en-r10-floor :got (or en-n 0) :need (:en-r10 gate)   :ok (>= (or en-n 0) (:en-r10 gate))}
     {:metric :pl-r10-floor :got (or pl-n 0) :need (:pl-r10 gate)   :ok (>= (or pl-n 0) (:pl-r10 gate))}
     {:metric :add-p95-ms   :got add-p95     :need (:max-add-p95 gate) :ok (<= add-p95 (:max-add-p95 gate))}]))

(defn gate!
  "Score the gold set OFF then ON (same index) and print the scorecard + gate verdict.
   Returns {:pass bool :report ... :checks ...}. Warns if ON degrades to OFF because no
   endpoint is reachable (then the gate cannot pass — a no-op rerank can't lift MRR)."
  []
  (let [gold (->> (retrieval/load-gold retrieval/*gold-path*)
                  (remove :expect-fail)) ; known-failing entries are excluded from the aggregate (matches eval:gate)
        off  (binding [rerank/*disabled* true]  (run query/search gold))
        _    (when-not (binding [rerank/*disabled* false] (rerank/active?))
               (binding [*out* *err*]
                 (println "WARN: SLAYER_RERANK_URL unset/unreachable — ON run is inert (== OFF).")))
        on   (binding [rerank/*disabled* false] (run query/search gold))
        rep  (report off on)
        checks (gate-checks rep)
        pass (every? :ok checks)]
    (print-report! rep)
    (println "=== gate ===")
    (doseq [{:keys [metric got need ok]} checks]
      (println (format "  [%s] %-13s %s  (need %s %s)"
                       (if ok "PASS" "FAIL") (name metric) (fmt got)
                       (if (= metric :add-p95-ms) "≤" "≥") (fmt need))))
    (println (if pass "GATE: PASS — adopt" "GATE: FAIL — keep inert, record negative result"))
    {:pass pass :report rep :checks checks}))
