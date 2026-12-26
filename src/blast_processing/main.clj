(ns blast-processing.main
  "The command line. See the readme."
  (:require [blast-processing.benchmark :as benchmark]
            [blast-processing.cdl :as cdl]
            [blast-processing.collection :as collection]
            [blast-processing.formats :as formats]
            [blast-processing.listings :as listings]
            [blast-processing.maps :as maps]
            [blast-processing.matrix :as matrix]
            [blast-processing.race :as race]
            [blast-processing.rom :as rom]
            [blast-processing.scan :as scan]
            [blast-processing.search :as search]
            [blast-processing.site :as site]
            [blast-processing.swaps :as swaps]
            [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nes.bytes :as bytes]))

(def usage
  "Usage:

  clojure -M:run annotate GAME.nes [--log LOG] [--names GAME.debug.edn] [--out out]
      Write GAME.gff3 and GAME.faa, and with a log, GAME.bedgraph. The log can
      be a .cdl file from FCEUX or Mesen 2, or a full log from nes-cljs, which
      also makes GAME.bed.

  clojure -M:run add GAME.nes ... [--log LOG] [--names GAME.debug.edn] [--as NAME]
      Add games' subroutines to your collection. A log or names file beside
      the game, with the same name, is used without asking.

  clojure -M:run add-listing FOLDER ...
      Add games from disassembly listings instead of ROMs: the folders of
      github.com/cyneprepou4uk/NES-Games-Disassembly.

  clojure -M:run add-atlas ROMATLAS ROMS
      Add every game that has a map in ROMATLAS, a copy of
      github.com/weisserw/romatlas, and a ROM in the folder ROMS (.nes or .zip).

  clojure -M:run add-metroid METROID.nes DISASSEMBLY
      Add Metroid, using a copy of github.com/nmikstas/metroid-disassembly.

  clojure -M:run list
      The games in the collection.

  clojure -M:run remove NAME
      Take a game out of it. The ROM isn't touched.

  clojure -M:run search GAME:ROUTINE [--evalue 0.001] [--show 1]
      Where else does this subroutine appear? ROUTINE is a name, or a place
      in the ROM as in hopper:00010. --show is how many to line up beside it.

  clojure -M:run search GAME [--evalue 0.001]
      What does this game share with the others?

  The collection is the folder called collection, or say --collection DIR.

  clojure -M:run scan 'C9 FF F0 ?? 29 C0' ROMS
      Look for some bytes in every ROM in a folder. ?? is any byte.

  clojure -M:run matrix [--letters LETTERS.edn] [--out FILE]
      The learned scores, as a table for letters like BLOSUM62. LETTERS.edn is
      a spelling to use instead of ours, as in
      {:lda \\K, [:lda :imm] \\R, [:lda :abs :picture] \\W}

  clojure -M:run learn [--out FILE]
      Count the swaps in the collection's games again. Takes a minute or two.

  clojure -M:run race [--blosum BLOSUM62]
      See how the learned scores do on companies they weren't learned from.

  clojure -M:run site-data ROMS [--out site/src/data]
      Work out the website's data again, from the collection.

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

(defn- load-game [path log-path names-path & [id]]
  (let [game (rom/load-rom path id)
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

;; ---------------------------------------------------------------------------
;; The collection

(defn- collection-dir [options] (get options "--collection" "collection"))

(defn- number-option [options option default]
  (if-let [text (options option)]
    (let [n (parse-double text)]
      (if (and n (<= 0 n)) n (throw (ex-info (str option " needs a number") {:usage true}))))
    default))

(defn- beside
  "The file next to the game at `path` with one of these extensions."
  [path extensions]
  (first (filter #(.exists (io/file %)) (map #(str (str/replace path #"(?i)(\.nes)?(\.zip)?$" "") %) extensions))))

(defn add [args]
  (let [[paths options] (parse-args args #{"--log" "--names" "--as" "--collection"})]
    (when (empty? paths) (throw (ex-info "add needs a game" {:usage true})))
    (when (and (next paths) (some options ["--log" "--names" "--as"]))
      (throw (ex-info "--log, --names and --as are for one game at a time" {:usage true})))
    (doseq [path paths
            :let [log-path (or (options "--log")
                               (beside path [".code-log.tsv" ".fceux.cdl" ".mesen.cdl" ".cdl"]))
                  names-path (or (options "--names") (beside path [".debug.edn"]))
                  {:keys [rom log routines]} (load-game path log-path names-path (options "--as"))
                  done (collection/add! (collection-dir options) rom log routines)]]
      (println (name done) (:id rom) (str "(" (count routines) " subroutines"
                                          (when log-path (str ", log " log-path))
                                          (when names-path (str ", names " names-path)) ")"))
      (when (and (not log) (> (bytes/size (:prg rom)) 32768))
        (println "  It's a big game that swaps banks of ROM, so without a log most of it can't be found.")))))

(defn add-listing [args]
  (let [[folders options] (parse-args args #{"--collection"})]
    (when (empty? folders) (throw (ex-info "add-listing needs a folder" {:usage true})))
    (doseq [folder folders
            :let [{:keys [rom log routines]} (listings/load-listing folder)
                  done (collection/add! (collection-dir options) rom log routines)]]
      (println (name done) (:id rom) (str "(" (count routines) " subroutines)")))))

(defn add-atlas [args]
  (let [[[atlas roms & extra] options] (parse-args args #{"--collection"})
        _ (when (or (nil? roms) extra)
            (throw (ex-info "add-atlas needs a copy of ROMAtlas, and a folder of ROMs" {:usage true})))
        games (maps/atlas atlas roms)
        ready (filter :load games)]
    (when (empty? games) (throw (ex-info (str "There are no NES maps in " atlas) {})))
    ;; a few at a time, as they're big
    (doseq [some-games (partition-all 8 ready)
            [id {:keys [rom log routines]}] (pmap (juxt :id #((:load %))) some-games)]
      (try
        (println (name (collection/add! (collection-dir options) rom log routines)) id
                 (str "(" (count routines) " subroutines)"))
        ;; the same game might be there from a listing or a log
        (catch clojure.lang.ExceptionInfo e (println "skipped" id "-" (ex-message e)))))
    (println (count ready) "of the" (count games) "games in ROMAtlas have a matching ROM in" roms)))

(defn add-metroid [args]
  (let [[[path folder & extra] options] (parse-args args #{"--collection"})
        _ (when (or (nil? folder) extra)
            (throw (ex-info "add-metroid needs the ROM, and the disassembly's folder" {:usage true})))
        {:keys [rom log routines]} (maps/load-metroid "metroid" (rom/read-file path) folder)]
    (println (name (collection/add! (collection-dir options) rom log routines))
             "metroid" (str "(" (count routines) " subroutines)"))))

(defn list-games [args]
  (let [[extra options] (parse-args args #{"--collection"})
        _ (when (seq extra) (throw (ex-info "list takes no games" {:usage true})))
        games (collection/games (collection-dir options))]
    (if (empty? games)
      (println "The collection is empty. Put games in it with add.")
      (do
        (doseq [{:keys [id mapper log routines]} games]
          (println (format "%-24s mapper %-3d %5d subroutines, %4d with names, %s" id mapper (count routines)
                           (count (filter :name routines)) (case log
                                                             nil "no log"
                                                             :listing "from a listing"
                                                             :map "from a map"
                                                             (str "log from " (name log))))))
        (println (count games) "games," (reduce + (map (comp count :routines) games)) "subroutines")))))

(defn remove-game [args]
  (let [[[id & extra] options] (parse-args args #{"--collection"})]
    (when (or (nil? id) extra) (throw (ex-info "remove takes one game's name" {:usage true})))
    (collection/remove! (collection-dir options) id)
    (println "removed" id)))

(defn- search-routines
  "Where else do these routines appear? Their own game counts too."
  [games queries {:keys [evalue show]}]
  (doseq [query queries
          :let [hits (search/search [query] (mapcat :routines games) evalue)
                names (into {} (for [g games]
                                 [(:id g) (into {} (keep #(when (:name %) [(:cpu-addr %) (:name %)])) (:routines g))]))]]
    (println (str (search/label query) ", " (count (:listing query)) " instructions"))
    (when (< (count (:listing query)) search/shortest)
      (println "It's too short to search for relatives of, so these are only copies."))
    (if (empty? hits)
      (println "Nothing like it in the collection.")
      (doseq [hit hits] (println (format "  %-40s %s" (search/label (:found hit)) (search/describe hit)))))
    (doseq [hit (take show hits)]
      (println)
      (run! println (search/side-by-side hit names)))))

(defn- search-game
  "What does this game share with each of the others?"
  [games id {:keys [evalue]}]
  (let [mine? #(= id (:id %))
        queries (filter #(>= (count (:listing %)) search/shortest) (search/pick games id))
        hits (search/search queries (mapcat :routines (remove mine? games)) evalue)]
    (println id "has" (count queries) "subroutines of" search/shortest "instructions or more.")
    (doseq [{other :id} (remove mine? games)
            ;; hits come closest first, so the first for a routine is its best
            :let [best (->> hits
                            (filter #(= other (:game (:found %))))
                            (group-by (comp :id :query))
                            vals
                            (map first)
                            (sort-by #(or (:evalue %) ##Inf)))]]
      (println (str "\n" other ": " (count best) " of them have a relative here"))
      (doseq [hit best]
        (println (format "  %-34s %-40s %s" (search/label (:query hit)) (search/label (:found hit))
                         (search/describe hit)))))))

(defn search [args]
  (let [[[wanted & extra] options] (parse-args args #{"--evalue" "--show" "--collection"})
        _ (when (or (nil? wanted) extra) (throw (ex-info "search takes one GAME or GAME:ROUTINE" {:usage true})))
        games (collection/games (collection-dir options))
        settings {:evalue (number-option options "--evalue" 0.001)
                  :show (number-option options "--show" 1)}
        queries (search/pick games wanted)]
    (if (re-find #"[:|]" wanted)
      (search-routines games queries settings)
      (search-game games wanted settings))))

(defn site-data [args]
  (let [[[roms & extra] options] (parse-args args #{"--collection" "--out"})
        _ (when (or (nil? roms) extra) (throw (ex-info "site-data needs a folder of ROMs" {:usage true})))
        folder (get options "--out" "site/src/data")
        credits (json/read-str (slurp (io/file folder "games.json")) :key-fn keyword)]
    (site/write! (site/build (collection/games (collection-dir options)) credits roms) folder)
    (println "wrote the website's data to" folder)))

(defn scan-roms [args]
  (let [[[pattern folder & extra] _] (parse-args args #{})
        _ (when (or (nil? folder) extra)
            (throw (ex-info "scan needs a pattern in quotes, and a folder of ROMs" {:usage true})))
        {:keys [roms hits]} (scan/scan (scan/parse-pattern pattern) folder)]
    (doseq [{:keys [name places]} hits]
      (println (format "%-55s %s%s" name (str/join " " (map #(format "%05X" %) (take 8 places)))
                       (if (> (count places) 8) " ..." ""))))
    (println (count hits) "of" roms "ROMs")))

;; ---------------------------------------------------------------------------
;; Learned scores

(defn- output [options text]
  (if-let [file (options "--out")]
    (do (spit file text) (println "wrote" file))
    (print text)))

(defn- options-only [args known]
  (let [[extra options] (parse-args args known)]
    (when (seq extra) (throw (ex-info (str "Not expected: " (first extra)) {:usage true})))
    options))

(defn show-matrix [args]
  (let [options (options-only args #{"--letters" "--out"})
        letters (if-let [file (options "--letters")]
                  (matrix/spelling-from (edn/read-string (slurp file)))
                  matrix/our-letters)]
    (output options (matrix/as-text (matrix/letter-scores (matrix/learned) letters)))))

(defn- all-families [options]
  (let [prepared (swaps/prepare (collection/games (collection-dir options)) swaps/shortest)
        _ (when (empty? (:routines prepared)) (throw (ex-info "The collection is empty." {})))
        families (swaps/families prepared)]
    (binding [*out* *err*]
      (println (count (:routines prepared)) "routines," (count families) "families"))
    [prepared families]))

(defn learn [args]
  (let [options (options-only args #{"--collection" "--out"})
        [prepared families] (all-families options)
        {:keys [background swaps]} (swaps/learn prepared families)
        rounded (fn [m] (str/join "\n  " (for [[k v] (sort-by (comp str key) m)]
                                           (str (pr-str k) " " (format "%.6f" (double v))))))]
    (output options (str ";; Made by `learn`. See blast-processing.swaps.\n"
                         "{:background\n {" (rounded background) "}\n\n :swaps\n {" (rounded swaps) "}}\n"))))

(defn run-race [args]
  (let [options (options-only args #{"--collection" "--blosum"})
        [prepared families] (all-families options)
        {:keys [tries results]} (race/run prepared families (options "--blosum"))]
    (doseq [[length found] results]
      (println (str "\nFrom " length " instructions, the relative is found in " tries " tries:"))
      (doseq [[name n] found]
        (println (format "  %-28s %4d (%.0f%%)" name n (/ (* 100.0 n) tries)))))))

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
    (doseq [[wanted found] (take 15 (:misses (first (filter :misses methods))))]
      (println "   " wanted "->" (or found "no hit, or one with no name")))))

(defn -main [& [command & args]]
  (try
    (case command
      "annotate" (annotate args)
      "add" (add args)
      "add-listing" (add-listing args)
      "add-atlas" (add-atlas args)
      "add-metroid" (add-metroid args)
      "list" (list-games args)
      "remove" (remove-game args)
      "search" (search args)
      "scan" (scan-roms args)
      "site-data" (site-data args)
      "matrix" (show-matrix args)
      "learn" (learn args)
      "race" (run-race args)
      "benchmark" (benchmark args)
      (throw (ex-info "Say what to do: annotate, add, add-listing, add-atlas, add-metroid, list, remove, search, scan, matrix, learn, race, benchmark or site-data" {:usage true})))
    (shutdown-agents)
    (catch clojure.lang.ExceptionInfo e
      (binding [*out* *err*]
        (println (ex-message e))
        (when (:usage (ex-data e)) (println) (println usage)))
      (System/exit 1))
    (catch java.io.FileNotFoundException e
      (binding [*out* *err*] (println "Can't read" (ex-message e)))
      (System/exit 1))))
