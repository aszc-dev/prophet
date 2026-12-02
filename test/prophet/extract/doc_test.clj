(ns prophet.extract.doc-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [prophet.extract.doc :as doc]))

(defn- extract [body]
  (first (doc/extract {:body body
                       :ref  "git:demo@sha1:notes/emergence.md"
                       :meta {:repo "demo" :path "notes/emergence.md"}})))

(deftest a-broken-frontmatter-keeps-the-document
  (let [warnings (java.io.StringWriter.)
        node     (binding [*err* warnings]
                   (extract (str "---\n"
                                 "title: \"Emergence — can „at once\" be removed?\"\n"
                                 "---\n"
                                 "# Emergence\n\nLead paragraph.\n\n## Finding\n\nText.\n")))]
    (testing "the title falls back to the H1 and the prose is kept"
      (is (= "Emergence" (:title node)))
      (is (str/ends-with? (:text (first (:observations node))) "Lead paragraph."))
      (is (= "Finding — Text." (:text (second (:observations node))))))
    (testing "the broken file is named on stderr"
      (is (str/includes? (str warnings) "notes/emergence.md")))))
