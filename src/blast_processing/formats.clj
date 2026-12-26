(ns blast-processing.formats
  "Writing what we know about a game as bioinformatics files.

  The program ROM plays the part of a chromosome, and positions are offsets
  into it. None of these files holds the ROM's contents."
  (:require [blast-processing.spelling :as spelling]
            [clojure.string :as str]
            [nes.bytes :as bytes]
            [nes.code-log :as cl]
            [nes.code-log-files :as files]))

(defn- lines [xs] (str (str/join "\n" xs) "\n"))

(defn sequence-id [rom] (str (:id rom) ".prg"))

(defn- runs
  "Neighbouring offsets with the same value, as [start end value], where
  `end` is one past the last. `value-at` is a function of the offset."
  [n value-at]
  (loop [i 1 start 0 value (value-at 0) out []]
    (cond (= i n) (conj out [start n value])
          (= value (value-at i)) (recur (inc i) start value out)
          :else (recur (inc i) i (value-at i) (conj out [start i value])))))

;; ---------------------------------------------------------------------------
;; GFF3

(defn- escape
  "GFF3 gives ; = & , % and control characters meanings of their own."
  [value]
  (str/replace (str value) #"[;=&,%\x00-\x1f]" #(format "%%%02X" (int (first %)))))

(defn- gff-line
  "One feature. `start` and `end` are offsets from 0, with `end` one past
  the last. GFF3 counts from 1 and includes the end, so only `start` moves."
  [rom type start end attributes]
  (str/join "\t" [(sequence-id rom) "blast-processing" type (inc start) end "." "." "."
                  (str/join ";" (for [[k v] attributes :when (some? v)]
                                  (str k "=" (if (coll? v)
                                               (str/join "," (map escape v))
                                               (escape v)))))]))

(defn blocks
  "The stretches of ROM a routine's instructions cover, as [start end].
  Most have one. More means there's something else in the middle."
  [{:keys [listing]}]
  (reduce (fn [out {:keys [prg-offset size]}]
            (let [[start end] (peek out)]
              (if (and end (<= prg-offset end))
                (conj (pop out) [start (max end (+ prg-offset size))])
                (conj out [prg-offset (+ prg-offset size)]))))
          [] listing))

(defn- coverage
  "How much of a routine ran, from 0 to 1."
  [{:keys [listing]} {:keys [extra]}]
  (let [ran (count (filter #(pos? (bit-and cl/extra-instruction (bytes/at extra (:prg-offset %)))) listing))]
    (format "%.2f" (double (/ ran (count listing))))))

(defn gff3
  "The subroutines, and with a log, the data the game read. A routine in
  several pieces has a `code_block` for each, like a gene and its exons."
  [rom routines log]
  (lines
   (concat
    ["##gff-version 3"
     (str "##sequence-region " (sequence-id rom) " 1 " (bytes/size (:prg rom)))
     (str "# SHA-1 of the ROM without its header: " (:sha1 rom))
     (str "# mapper: " (:mapper rom))]
    (for [{:keys [id name cpu-addr found-by tags] :as routine} routines
          :let [calls (when (:calls log) (bytes/word-at (:calls log) (:prg-offset routine)))
                pieces (blocks routine)
                start (first (first pieces))
                end (second (peek pieces))]
          line (cons (gff-line rom "subroutine" start end
                               [["ID" id]
                                ["Name" name]
                                ["cpu_address" (format "$%04X" cpu-addr)]
                                ["instructions" (count (:listing routine))]
                                ["found_by" (seq (sort (map clojure.core/name found-by)))]
                                ["touches" (seq (sort (map clojure.core/name tags)))]
                                ["ran" (when log (coverage routine log))]
                                ["calls" calls]])
                     (when (next pieces)
                       (map-indexed (fn [i [s e]]
                                      (gff-line rom "code_block" s e
                                                [["ID" (str id ".block" (inc i))] ["Parent" id]]))
                                    pieces)))]
      line)
    (when log
      (for [[start end data?] (runs (bytes/size (:prg rom))
                                    #(= cl/flag-data (bit-and 3 (bytes/at (:flags log) %))))
            :when data?]
        (gff-line rom "data" start end [["ID" (format "%s|data%05X" (:id rom) start)]]))))))

;; ---------------------------------------------------------------------------
;; FASTA

(defn fasta-entry [id description sequence]
  (lines (cons (str/trimr (str ">" id " " description))
               (map #(apply str %) (partition-all 60 sequence)))))

(defn protein-fasta
  "Every routine as a protein (see blast-processing.spelling)."
  [routines]
  (apply str (for [{:keys [id name cpu-addr listing]} routines]
               (fasta-entry id (str/join " " (remove nil? [name (format "$%04X" cpu-addr)]))
                            (spelling/protein listing)))))

;; ---------------------------------------------------------------------------
;; bedGraph and BED: both count from 0 and leave out the end, as we do

(defn bedgraph
  "What the log saw, as a track: 1 ran as code, 2 read as data, 3 both.
  Parts never touched are left out."
  [rom log]
  (lines
   (cons (str "track type=bedGraph name=\"" (:id rom) "\" description=\"1 code, 2 data, 3 both\"")
         (for [[start end value] (runs (bytes/size (:prg rom)) #(bit-and 3 (bytes/at (:flags log) %)))
               :when (pos? value)]
           (str/join "\t" [(sequence-id rom) start end value])))))

(defn bed
  "A nes-cljs log as BED: a line for each row, named after what was seen and
  its marks, as in `code:instruction,main`. The score is how many times a
  JSR went there, up to the 1000 that BED allows."
  [rom log]
  (let [[_ & rows] (remove #(str/starts-with? % "#")
                           (str/split-lines (files/table log {:sha1 (:sha1 rom) :mapper (:mapper rom)})))]
    (lines
     (for [row rows
           :let [[offset size _ seen marks calls] (str/split row #"\t")
                 start (parse-long offset)]]
       (str/join "\t" [(sequence-id rom) start (+ start (parse-long size))
                       (if (seq marks) (str seen ":" marks) seen)
                       (min 1000 (parse-long calls)) "."])))))
