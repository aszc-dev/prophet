(ns prophet.extract.records
  "Measurement rows (JSONL) -> one node per group, with one structured observation
   per row. A row's identity is its declared key, never its position in the file."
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

(defn- row->observation [{:keys [kind tmpl tmpl-fields fields] :as spec} ref row]
  {:date ""
   :ref  (str ref "#" (record-key spec row))
   :kind kind
   :text (apply format tmpl (map #(known (get row %)) tmpl-fields))
   :data (into {} (map (juxt identity #(known (get row %)))) fields)})

(defn- group->node [{:keys [node-type moc aliases] :as spec} {:keys [ref meta]} [group rows]]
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
   :observations (mapv #(row->observation spec ref %) rows)})

(defn extract
  "RawItem (kind :records) + its spec -> seq of nodes."
  [{:keys [body meta] :as item} spec]
  (let [rows (parse-rows body)]
    (assert-unique! (map #(record-key spec %) rows) (:path meta))
    (mapv #(group->node spec item %) (sort-by key (group-by (:group-by spec) rows)))))
