(ns blast-processing.collection
  "The collection: the subroutines of every game you've added, kept so they
  can be searched.

  It's a folder with one text file (EDN) for each game. A file has the
  machine code of the game's subroutines, so treat it like a ROM: keep it
  to yourself. The code is kept, rather than its spelling as a protein, so
  that the spelling can change without adding every game again."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [zeropage.disasm :as disasm]))

(def ^:private version 1)

;; ---------------------------------------------------------------------------
;; Code as text, and back

(defn pack
  "A listing as text: a [prg-offset cpu-address \"AD0220 10FB\"] for each
  unbroken stretch, with its instructions in hex."
  [listing]
  (->> listing
       (reduce (fn [out {:keys [prg-offset addr size bytes]}]
                 (let [hex (apply str (map #(format "%02X" %) bytes))
                       [start cpu code end] (peek out)]
                   (if (= end prg-offset)
                     (conj (pop out) [start cpu (conj code hex) (+ end size)])
                     (conj out [prg-offset addr [hex] (+ prg-offset size)]))))
               [])
       (mapv (fn [[start cpu code]] [start cpu (str/join " " code)]))))

(defn unpack
  "The listing `pack` was given, or the parts of it we use."
  [stretches]
  (vec
   (for [[start cpu code] stretches
         :let [instructions (for [hex (str/split code #" ")]
                              (mapv #(Integer/parseInt (apply str %) 16) (partition 2 hex)))]
         [bytes at] (map vector instructions (reductions + 0 (map count instructions)))
         :let [addr (+ cpu at)]]
     (assoc (disasm/decode #(get bytes (- % addr)) addr) :prg-offset (+ start at)))))

;; ---------------------------------------------------------------------------
;; The folder

(defn- game-file [dir id] (io/file dir (str id ".edn")))

(defn- game-files [dir]
  (sort (filter #(str/ends-with? (.getName ^java.io.File %) ".edn") (.listFiles (io/file dir)))))

(defn- read-game [file]
  (let [game (edn/read-string (slurp file))]
    (when-not (= version (:version game))
      (throw (ex-info (str file " isn't a game this version can read. Remove it, and add the game again.") {})))
    game))

(defn- read-heading
  "Just the :id and :sha1 of a game, from the top of its file."
  [file]
  (with-open [in (io/reader file)]
    (edn/read-string (str (str/join " " (take 3 (line-seq in))) "}"))))

(defn- unpack-game [game]
  (update game :routines
          (partial mapv #(-> % (assoc :game (:id game) :listing (unpack (:code %))) (dissoc :code)))))

(defn games
  "Every game in the collection, by name: {:id :sha1 :mapper :log
  :routines}. Routines are as rom/find-routines gives them, with fewer
  keys, and :game, the id of the game they're from."
  [dir]
  (vec (pmap (comp unpack-game read-game) (game-files dir))))

(defn add!
  "Put a game in the collection. Adding the same ROM again replaces what
  was there (to use a longer log, say). Returns :added or :replaced."
  [dir {:keys [id sha1 mapper]} log routines]
  (doseq [file (game-files dir)
          :let [other (read-heading file)]]
    (cond (and (= id (:id other)) (not= sha1 (:sha1 other)))
          (throw (ex-info (str "There's a different game called " id " in the collection. "
                               "Remove it first, or give this one another name with --as.") {}))
          (and (= sha1 (:sha1 other)) (not= id (:id other)))
          (throw (ex-info (str id " is already in the collection, as " (:id other) ".") {}))))
  (let [file (game-file dir id)
        there? (.exists file)]
    (io/make-parents file)
    (spit file
          (str "{:version " version "\n"
               " :id " (pr-str id) "\n :sha1 " (pr-str sha1) "\n :mapper " (pr-str mapper) "\n"
               " :log " (pr-str (:kind log)) "\n :routines\n ["
               (str/join "\n  "
                         (for [{:keys [prg-offset cpu-addr name ran? listing] routine-id :id} routines]
                           (pr-str (cond-> {:id routine-id :prg-offset prg-offset :cpu-addr cpu-addr}
                                     name (assoc :name name)
                                     log (assoc :ran? ran?)
                                     true (assoc :code (pack listing))))))
               "]}\n"))
    (if there? :replaced :added)))

(defn remove!
  "Take a game out of the collection. The ROM itself isn't touched."
  [dir id]
  (let [file (first (filter #(= (str id ".edn") (.getName ^java.io.File %)) (game-files dir)))]
    (when-not file
      (throw (ex-info (str "There's no game called " id " in the collection.") {})))
    (io/delete-file file)))
