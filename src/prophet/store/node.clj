(ns prophet.store.node
  "The md+YAML note store — the source of truth. Nodes are plain maps; on disk
   they are YAML frontmatter + a prose body (## State, ## Observations).
   Append-only: updates append observations; replaced facts are superseded with a
   pointer; nothing is hard-deleted (see docs/store.md)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [clj-yaml.core :as yaml]
            [clojure.data.json :as json]
            [prophet.util :as util]))

(def ^:dynamic *kb-root*
  "Filesystem root of the note store; all node paths resolve under it."
  "kb")

;; --- frontmatter <-> map ---------------------------------------------------

(def ^:private fm-keys
  "Frontmatter keys, in canonical on-disk order (docs/store.md)."
  [:id :type :title :status :superseded_by :moc :tags :visibility
   :source_key :aliases :provenance :links :definition
   :content_hash :embedding_hash :updated])

(defn- ordered-frontmatter [node]
  (reduce (fn [m k] (if (contains? node k) (assoc m k (get node k)) m))
          (array-map) fm-keys))

(defn- render-data [data]
  (json/write-str (into (sorted-map) data) :escape-unicode false :escape-slash false))

(defn- render-observation [{:keys [date ref text kind data superseded_by]}]
  (str "- " (when (seq (str date)) (str date " ")) "[" ref "] "
       (when (and kind (seq (str (name kind)))) (str "{" (name kind) "} "))
       text
       (when data (str "\n  data: " (render-data data)))
       (when superseded_by (str "\n  superseded_by: " superseded_by))))

(defn- render-body [{:keys [definition state observations]}]
  (str "\n"
       (when (seq (str definition))
         (str "## Definition (draft — grounded in the provenance below)\n\n"
              definition "\n\n"))
       "## State (synthesized — claims only from the observations below)\n\n"
       (or state "_pending synthesis_") "\n\n"
       "## Observations (append-only; every line carries a ref)\n\n"
       (str/join "\n" (map render-observation observations))
       "\n"))

(defn node->md
  "Node map -> on-disk note string: ordered YAML frontmatter + rendered prose body."
  [node]
  (str "---\n"
       (yaml/generate-string (ordered-frontmatter node) :dumper-options {:flow-style :block})
       "---\n"
       (render-body node)))

;; An observation line is `- <date>? [<ref>] {<kind>}? <text>`. Date and kind are
;; both optional: prose extractors emit kind-less observations, JSON-derived ones
;; carry a closed :kind. Parsing kind only when present keeps the round
;; trip byte-identical for kind-less observations (no spurious :kind key).
(def ^:private obs-re #"^- (?:(\S+) )?\[([^\]]+)\] (?:\{([a-z]+)\} )?(.*)$")

(def ^:private obs-attr-re #"^  (data|superseded_by): (.*)$")

(defn- parse-observation [line]
  (when-let [[_ date ref kind text] (re-matches obs-re line)]
    (cond-> {:date date :ref ref :text text}
      kind (assoc :kind (keyword kind)))))

(defn- with-attribute [obs line]
  (if-let [[_ attr value] (re-matches obs-attr-re line)]
    (assoc obs (keyword attr) (if (= "data" attr)
                                (json/read-str value :key-fn keyword)
                                value))
    obs))

(defn- parse-observations [lines]
  (reduce (fn [acc line]
            (if-let [obs (parse-observation line)]
              (conj acc obs)
              (cond-> acc
                (seq acc) (update (dec (count acc)) with-attribute line))))
          [] lines))

(defn md->node
  "Parse an on-disk note back into a node map (frontmatter + observations).
   Observations are read only from the `## Observations` section: synthesized State
   lines share the `- [ref] text` shape, so scanning the whole body would re-ingest
   them as phantom observations (and churn the store on the next pass)."
  [^String content]
  (let [[_ fm body] (re-matches #"(?s)---\n(.*?)\n---\n(.*)" content)
        front    (yaml/parse-string fm :keywords true)
        obs-body (or (second (re-find #"(?s)\n## Observations[^\n]*\n(.*)$" (or body "")))
                     "")
        obs      (parse-observations (str/split-lines obs-body))]
    (assoc front :observations obs :body (or body ""))))

;; --- paths -----------------------------------------------------------------

(defn node-path
  "Node -> the File a new note is created at: <type>/<slug>-<id-tail>.md."
  [{:keys [id type title]}]
  (io/file *kb-root* (name type)
           (str (util/slug title) "-" (subs id (max 0 (- (count id) 8))) ".md")))

;; --- reading the store (for id reuse + index rebuild) ----------------------

(defn all-notes
  "Seq of {:file :node} for every note currently in the store."
  []
  (let [root (io/file *kb-root*)]
    (when (.isDirectory root)
      (->> (file-seq root)
           (filter #(and (.isFile %) (str/ends-with? (.getName %) ".md")))
           (map (fn [f] {:file f :node (md->node (slurp f))}))))))

(defn by-source-key
  "Existing {:file :node} for a natural source key, or nil. Keeps ULIDs stable across
   re-ingest without re-minting (the store, not a side table, is authoritative)."
  [source-key]
  (some (fn [note] (when (= (:source_key (:node note)) source-key) note))
        (all-notes)))

;; --- writing ---------------------------------------------------------------

(defn- ensure-id
  "Give the node a stable id: reuse the existing node's id for this source key,
   else derive one deterministically from the source key (so a regenerated store
   reproduces it), falling back to a random ULID only when there is
   no source key."
  [node stored]
  (if stored
    (assoc node :id (:id (:node stored)))
    (assoc node :id (or (:id node)
                        (some-> (:source_key node) util/stable-ulid)
                        (util/ulid)))))

(defn- canonical
  "Representation-independent form for hashing. Collapses the two shapes a node can
   take — fresh extraction (vectors, plain maps, keyword values like :git) and
   clj-yaml parse output (LazySeq, OrderedMap, string values like \"git\") — to one
   canonical shape, so the content-hash does not flip between ingest passes.
   Keywords (keys and values) become their name; seqs become vectors; maps become
   key-sorted; an empty string collapses to nil, so a value absent on disk (parsed
   back as nil — e.g. an observation with no date) hashes the same as a fresh
   extraction's \"\" and re-ingest converges in one pass."
  [x]
  (walk/postwalk
   (fn [n]
     (cond
       (keyword? n)                             (name n)
       (= "" n)                                 nil
       (and (sequential? n) (not (vector? n)))  (vec n)
       (map? n)                                 (into (sorted-map) n)
       :else n))
   x))

(defn- ref-identity
  "SHA-independent identity of a provenance ref: `git:<repo>@<sha>:<rest>` collapses
   to `git:<repo>:<rest>`, so the same file location pinned at a different commit
   maps to one identity. Non-git refs are returned unchanged."
  [ref]
  (str/replace (str ref) #"^(git:[^@]+)@[^:]+:" "$1:"))

(defn- obs-identity
  "Identity of an observation for dedup: SHA-independent ref + date + text. The
   commit sha is provenance metadata, not part of what the observation says, so the
   same fact re-ingested at a newer HEAD is the same observation. A structured
   observation is identified by its data instead of its rendered text."
  [{:keys [ref date text data superseded_by]}]
  (if data
    [(ref-identity ref) (canonical data) superseded_by]
    [(ref-identity ref) (str date) text superseded_by]))

(defn- reconcile
  "An observation on disk as it stands after this pass: closed ones are left alone,
   re-seen ones take the newest pin, and a measurement whose data changed is closed."
  [fresh-by-identity fresh-data-by-ref {:keys [ref data superseded_by] :as obs}]
  (or (when superseded_by obs)
      (fresh-by-identity (obs-identity obs))
      (when-let [successor (and data (fresh-data-by-ref (ref-identity ref)))]
        (assoc obs :superseded_by (:ref successor)))
      obs))

(defn merge-observations
  "Append-only union of observation lists, deduped by `obs-identity`, existing order
   kept. The same fact re-pinned at a newer commit collapses to the freshest pin. A
   structured observation whose data changed under the same ref stays, marked
   superseded by the new one."
  [existing-obs new-obs]
  (let [by-identity (into {} (map (juxt obs-identity identity)) new-obs)
        data-by-ref (into {} (comp (filter :data) (map (juxt (comp ref-identity :ref) identity)))
                          new-obs)]
    (->> (concat (map #(reconcile by-identity data-by-ref %) existing-obs) new-obs)
         (reduce (fn [[seen acc] o]
                   (let [k (obs-identity o)]
                     (if (seen k) [seen acc] [(conj seen k) (conj acc o)])))
                 [#{} []])
         second)))

(defn upsert!
  "Materialize a node to disk. Observations merge append-only with any already on
   disk; the rest of the node reflects current state. Content-hash over the
   meaningful payload skips no-op writes. Returns {:status :created|:updated|
   :unchanged :node :file}."
  [node]
  (let [stored   (some-> (:source_key node) by-source-key)
        node     (ensure-id node stored)
        file     (or (:file stored) (node-path node))
        existing (when (.exists file) (md->node (slurp file)))
        node     (cond-> node
                   existing (assoc :observations
                                   (merge-observations (:observations existing)
                                                       (:observations node)))
                   ;; A grounded definition on disk is knowledge (append-only): a
                   ;; writer that does not supply one (e.g. glossary:build) must not
                   ;; drop it. glossary:define is the only writer that sets it.
                   (and existing (seq (str (:definition existing)))
                        (not (seq (str (:definition node)))))
                   (assoc :definition (:definition existing)))
        payload  (pr-str (canonical (select-keys node [:type :title :status :provenance
                                                       :links :moc :tags :aliases
                                                       :definition :observations])))
        hash     (util/sha256 payload)
        node     (assoc node :content_hash hash)]
    (if (= (:content_hash existing) hash)
      {:status :unchanged :node node :file file}
      (let [node (assoc node :updated (str (java.time.Instant/now)))]
        (io/make-parents file)
        (spit file (node->md node))
        {:status (if existing :updated :created) :node node :file file}))))
