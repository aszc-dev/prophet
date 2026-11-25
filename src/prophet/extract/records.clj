(ns prophet.extract.records
  "Measurement rows (JSONL) -> one node per group, with the structured observations
   its spec declares per row or per group. A row's identity is its declared key,
   never its position in the file."
  (:require [clojure.data.json :as json]
            [clojure.string :as str]))

(defn- parse-rows [body]
  (->> (str/split-lines (or body ""))
       (remove str/blank?)
       (map #(json/read-str % :key-fn keyword))))

(defn- known [v] (if (nil? v) "unknown" v))

(defn- record-key [spec row]
  (str/join "/" (map #(known (get row %)) (:key spec))))

(defn- assert-unique! [ks path]
  (when-let [dups (seq (keep (fn [[k n]] (when (< 1 n) k)) (frequencies ks)))]
    (throw (ex-info "Duplicate record key" {:path path :keys (vec dups)}))))

(defn- shown [v] (if (sequential? v) (str/join "; " v) (known v)))

(defn- field-data [{:keys [fields]} row]
  (into {} (map (juxt identity #(known (get row %)))) fields))

(defn- assert-agreement! [observation-spec group rows]
  (let [variants (distinct (map #(field-data observation-spec %) rows))]
    (when (next variants)
      (throw (ex-info "Conflicting group fields" {:group group :variants (vec variants)})))))

(defn- row->observation [{:keys [kind anchor tmpl tmpl-fields] :as observation-spec} ref subject row]
  {:date ""
   :ref  (str ref "#" subject (when anchor (str "/" anchor)))
   :kind kind
   :text (str/trimr (apply format tmpl (map #(shown (get row %)) tmpl-fields)))
   :data (field-data observation-spec row)})

(defn- group->observations [spec ref group rows {:keys [per] :as observation-spec}]
  (case per
    :row   (map #(row->observation observation-spec ref (record-key spec %) %) rows)
    :group (do (assert-agreement! observation-spec group rows)
               [(row->observation observation-spec ref group (first rows))])))

(defn- group->node [{:keys [node-type moc aliases observations] :as spec} {:keys [ref meta]} [group rows]]
  {:type         node-type
   :title        group
   :status       :current
   :moc          (or moc [])
   :tags         []
   :visibility   :public
   :source_key   (str (:repo meta) ":" (name node-type) "/" group)
   :aliases      (->> (mapcat (fn [a] (map a rows)) aliases) (remove nil?) distinct vec)
   :provenance   [{:source :git :ref ref}]
   :links        {}
   :link_hints   {}
   :observations (into [] (mapcat #(group->observations spec ref group rows %)) observations)})

(defn extract
  "RawItem (kind :records) + its spec -> seq of nodes."
  [{:keys [body meta] :as item} spec]
  (let [rows (parse-rows body)]
    (assert-unique! (map #(record-key spec %) rows) (:path meta))
    (mapv #(group->node spec item %) (sort-by key (group-by (:group-by spec) rows)))))
