(ns prophet.index.rerank
  "Optional cross-encoder rerank stage, applied to the fused candidate pool at query
   time. When no endpoint is configured the stage is inert: `rerank` is identity on
   the candidate seq, so search behaves exactly as the FTS+graph fusion floor. Mirrors
   the inert-by-default seam of `prophet.index.embed`.

   The read path must never throw because of the reranker: a configured-but-unreachable
   endpoint, a malformed response, or a timeout logs once and falls back to fusion order
   (ADR-008/015 open-reads contract). Reranking only permutes the candidate seq; every
   candidate map is carried through untouched, so node provenance/refs are preserved
   byte-identical (ADR-003). The stage is query-time only and changes no stored data."
  (:require [clojure.data.json :as json])
  (:import [java.net URI]
           [java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers
            HttpResponse$BodyHandlers]
           [java.time Duration]))

(def default-model
  "Default reranker model — the local omlx deployment's MLX reranker. Overridable via
   SLAYER_RERANK_MODEL. Like the embedder, the model + runtime are the contract: scores
   are not interchangeable across runtimes (ADR-010 spirit)."
  "Qwen3-Reranker-0.6B-4bit")

(def default-pool
  "Candidates pulled from fusion before reranking (SLAYER_RERANK_POOL). Deeper than the
   typical `limit` so the cross-encoder can promote a buried-but-relevant hit; capped to
   keep one request well within the timeout."
  50)

(def ^:dynamic *disabled*
  "Force inert mode regardless of env. Defaults to inert when no endpoint is set; tests
   bind it true for determinism."
  (nil? (System/getenv "SLAYER_RERANK_URL")))

(def ^:dynamic *text-limit*
  "Max characters of node text sent per candidate. Bounds request size; the model
   `--auto-truncate`s anyway. Stable across runs (deterministic node->text)."
  512)

(defn- parse-pool [s]
  (when s (try (Long/parseLong (str s)) (catch Exception _ nil))))

(defn pool-size
  "Candidate pool size from SLAYER_RERANK_POOL, or the default."
  []
  (or (parse-pool (System/getenv "SLAYER_RERANK_POOL")) default-pool))

(defn config
  "Rerank endpoint config from env, or nil when unset/disabled (inert mode)."
  []
  (when-let [url (and (not *disabled*) (System/getenv "SLAYER_RERANK_URL"))]
    {:url     url
     :model   (or (System/getenv "SLAYER_RERANK_MODEL") default-model)
     :api-key (System/getenv "SLAYER_RERANK_API_KEY")}))

(defn active?
  "True when a reachable-looking rerank endpoint is configured (not inert)."
  []
  (some? (config)))

(defn rerank-text
  "Deterministic node->document text for scoring: title then the indexed body
   (state + observations), truncated to `*text-limit*`. The basis is fixed so the same
   corpus yields the same documents across runs."
  [candidate]
  (let [s (str (:title candidate) "\n" (or (:body candidate) ""))]
    (if (> (count s) *text-limit*) (subs s 0 *text-limit*) s)))

(defn- post-json [url api-key body]
  (let [client (-> (HttpClient/newBuilder) (.connectTimeout (Duration/ofSeconds 10)) .build)
        req    (-> (HttpRequest/newBuilder (URI/create url))
                   (.timeout (Duration/ofSeconds 30))
                   (.header "Content-Type" "application/json")
                   (cond-> api-key (.header "Authorization" (str "Bearer " api-key)))
                   (.POST (HttpRequest$BodyPublishers/ofString (json/write-str body)))
                   .build)
        resp   (.send client req (HttpResponse$BodyHandlers/ofString))]
    (when-not (= 200 (.statusCode resp))
      (throw (ex-info "rerank endpoint error" {:status (.statusCode resp) :body (.body resp)})))
    (json/read-str (.body resp) :key-fn keyword)))

(defn- endpoint-scorer
  "Default scorer: POST the omlx (Cohere-style) /v1/rerank and return scores aligned to
   `texts` input order. Request `{model, query, documents}` -> response
   `{results: [{index, relevance_score} ...]}`; map each result back to its document
   index, defaulting any missing index to 0.0."
  [{:keys [url model api-key]} query texts]
  (let [endpoint (str url (when-not (re-find #"/v1/rerank$" url) "/v1/rerank"))
        resp     (post-json endpoint api-key {:model model :query query :documents (vec texts)})
        by-idx   (into {} (map (fn [r] [(:index r) (or (:relevance_score r) (:score r))]))
                       (:results resp))]
    (mapv #(double (or (by-idx %) 0.0)) (range (count texts)))))

(defonce ^:private warned (atom false))

(defn- warn-once [msg]
  (when (compare-and-set! warned false true)
    (binding [*out* *err*] (println "[rerank]" msg))))

(defn rerank
  "Reorder `candidates` (node-shaped maps) by cross-encoder relevance to `query`,
   best-first, and return the permuted seq. Each candidate map is carried through
   untouched (provenance/refs preserved).

   2-arity uses the configured endpoint; when inert it is identity. 3-arity takes an
   explicit `scorer` (fn [query texts] -> scores aligned to texts) — used by tests and
   composable. Never throws on the read path: any error or malformed score set logs
   once and falls back to the input (fusion) order."
  ([query candidates]
   (if-let [cfg (config)]
     (rerank query candidates (partial endpoint-scorer cfg))
     candidates))
  ([query candidates scorer]
   (if (empty? candidates)
     candidates
     (try
       (let [texts  (mapv rerank-text candidates)
             scores (scorer query texts)]
         (if (and (sequential? scores)
                  (= (count scores) (count candidates))
                  (every? number? scores))
           (->> (map vector candidates scores)
                (sort-by (comp - double second))
                (mapv first))
           (do (warn-once "reranker returned malformed scores; using fusion order")
               candidates)))
       (catch Exception e
         (warn-once (str "reranker unavailable (" (.getMessage e) "); using fusion order"))
         candidates)))))
