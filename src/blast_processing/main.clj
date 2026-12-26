(ns blast-processing.main
  "The command line. See the readme."
  (:require [blast-processing.benchmark :as benchmark]
            [blast-processing.cdl :as cdl]
            [blast-processing.formats :as formats]
            [blast-processing.rom :as rom]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def usage
  "Usage:

  clojure -M:run annotate GAME.nes [--log LOG] [--names GAME.debug.edn] [--out out]
      Write GAME.gff3 and GAME.faa, and with a log, GAME.bedgraph. The log can
      be a .cdl file from FCEUX or Mesen 2, or a full log from nes-cljs, which
      also makes GAME.bed.

  clojure -M:run benchmark GAME.nes GAME.nes ... [--blast-bin DIR]
      Search each game for the others' named routines with BLAST. Each game
      needs a GAME.debug.edn beside it.")

(defn- parse-args
  "[files {\"--option\" value}]"
  [args known]
  (loop [[a & more] args files [] options {}]
    (cond (nil? a) [files options]
          (str/starts-with? a "--")
          (if (and (known a) (seq more))
            (recur (next more) files (assoc options a (first more)))
            (throw (ex-info (str "Unknown option, or one with no value: " a) {:usage true})))
          :else (recur more (conj files a) options))))

(defn- load-game [path log-path names-path]
  (let [game (rom/load-rom path)
        log (when log-path (cdl/parse (rom/read-file log-path) game))]
    {:rom game :log log
     :routines (rom/find-routines game log (when names-path (rom/load-names names-path)))}))

(defn annotate [args]
  (let [[[path & extra] options] (parse-args args #{"--log" "--names" "--out"})
        _ (when (or (nil? path) extra) (throw (ex-info "annotate takes one game" {:usage true})))
        {:keys [rom log routines]} (load-game path (options "--log") (options "--names"))
        out (io/file (get options "--out" "out"))
        write (fn [extension text]
                (let [f (io/file out (str (:id rom) extension))]
                  (io/make-parents f)
                  (spit f text)
                  (println "wrote" (str f))))]
    (println (count routines) "subroutines" (if log (str "(with a log from " (name (:kind log)) ")") "(no log)"))
    (write ".gff3" (formats/gff3 rom routines log))
    (write ".faa" (formats/protein-fasta routines))
    (when log (write ".bedgraph" (formats/bedgraph rom log)))
    (when (= :nes-cljs (:kind log)) (write ".bed" (formats/bed rom log)))))

(defn benchmark [args]
  (let [[paths options] (parse-args args #{"--blast-bin"})
        _ (when (< (count paths) 2) (throw (ex-info "benchmark needs at least two games" {:usage true})))
        games (mapv #(load-game % nil (str/replace % #"\.nes$" ".debug.edn")) paths)
        {:keys [with-answer identical searches methods] :as result} (benchmark/run games (options "--blast-bin"))]
    (doseq [[id n named] (:games result)] (println (format "%-12s %3d routines, %3d with names" id n named)))
    (println (format "\n%d searches. In %d the routine is there to be found; %d of those are the same bytes.\n"
                     searches with-answer identical))
    (doseq [{:keys [method right right-strong] :as m} methods]
      (println (format "%-40s best hit right: %d of %d (%.0f%%)" method right with-answer (* 100.0 (/ right with-answer))))
      (when right-strong
        (println (format "    right with E <= 0.001: %d; same when the routine isn't there: %d of %d; shuffled routines: %d of %d"
                         right-strong (:strong-without-answer m) (:no-answer m) (:shuffled-strong m) (:shuffled m)))))
    (println "\nWrong (wanted -> found), BLAST as it comes:")
    (doseq [[wanted found] (take 15 (:misses (second methods)))]
      (println "   " wanted "->" (or found "no hit, or one with no name")))))

(defn -main [& [command & args]]
  (try
    (case command
      "annotate" (annotate args)
      "benchmark" (benchmark args)
      (throw (ex-info "Say what to do: annotate or benchmark" {:usage true})))
    (shutdown-agents)
    (catch clojure.lang.ExceptionInfo e
      (binding [*out* *err*]
        (println (ex-message e))
        (when (:usage (ex-data e)) (println) (println usage)))
      (System/exit 1))
    (catch java.io.FileNotFoundException e
      (binding [*out* *err*] (println "Can't read" (ex-message e)))
      (System/exit 1))))
