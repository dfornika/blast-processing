(ns blast-processing.blast
  "Running NCBI BLAST+."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :refer [sh]]
            [clojure.string :as str]))

(defn- run-program [program & args]
  (let [{:keys [exit out err]}
        (try (apply sh program args)
             (catch java.io.IOException _
               (throw (ex-info (str "Can't find " program ". Install BLAST+ (see environment.yml), "
                                    "or say where it is with --blast-bin.")
                               {:program program}))))]
    (when-not (zero? exit)
      (throw (ex-info (str program " failed: " (str/trim err)) {:exit exit})))
    out))

(defn- program [bin name] (if bin (str (io/file bin name)) name))

(defn search
  "Every entry of the FASTA text `queries` against every one of `subjects`.
  Returns hits: {:query :subject :identity :length :evalue :bits}.
  `options` are more arguments for blastp."
  [bin queries subjects & options]
  (let [dir (.toFile (java.nio.file.Files/createTempDirectory
                      "blast-processing" (make-array java.nio.file.attribute.FileAttribute 0)))
        file #(str (io/file dir %))]
    (try
      (spit (file "queries.faa") queries)
      (spit (file "subjects.faa") subjects)
      (run-program (program bin "makeblastdb") "-in" (file "subjects.faa") "-dbtype" "prot" "-out" (file "db"))
      (vec (for [line (str/split-lines
                       (apply run-program (program bin "blastp") "-query" (file "queries.faa") "-db" (file "db")
                              "-outfmt" "6 qseqid sseqid pident length evalue bitscore"
                              "-max_target_seqs" "5000" "-num_threads" "4" options))
                 :when (seq line)
                 :let [[q s identity length evalue bits] (str/split line #"\t")]]
             {:query q :subject s :identity (parse-double identity) :length (parse-long length)
              :evalue (parse-double evalue) :bits (parse-double bits)}))
      (finally
        (doseq [f (reverse (file-seq dir))] (io/delete-file f true))))))
