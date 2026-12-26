(ns blast-processing.maps
  "Reading games from maps other people made of them, together with the ROM.

  A map says which bytes of a ROM are code, and where in CPU memory they
  go. That's what a code/data log says too, but a map covers the whole game,
  not only what someone played. Two kinds are read here:

  - ROMAtlas (github.com/weisserw/romatlas) has a map.json for each of
    hundreds of games. Its maps say where code is, but seldom where a
    subroutine starts, or what it's called.
  - The Metroid disassembly (github.com/nmikstas/metroid-disassembly) has an
    address on every line of code, and names:

        CheckPPUWrite:
        LC2CA:  LDA PPUDataPending      ;"
  (:require [blast-processing.cdl :as cdl]
            [blast-processing.rom :as rom]
            [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nes.bytes :as bytes]
            [nes.code-log :as cl])
  (:import [java.security MessageDigest]))

;; ---------------------------------------------------------------------------
;; From places where instructions start, to a log

(defn- leads-to
  "Where an instruction can go next: offsets, as far as one bank can tell.
  `there` gives the offset of a [bank address]."
  [{:keys [at mnemonic mode operand size]} bank there]
  (cond-> []
    (not (#{:rts :rti :brk :jmp} mnemonic)) (conj (+ at size))
    (= :rel mode) (conj (+ at size (if (< operand 128) operand (- operand 256))))
    (or (= :jsr mnemonic) (and (= :jmp mnemonic) (= :abs mode))) (conj (there [bank operand]))))

(defn reached-from-afar
  "The instructions nothing nearby leads to: the one before doesn't run on
  into them, and nothing in the same bank branches, jumps or calls there.
  Yet they're code, so something gets there: a call from another bank, or a
  jump table. Either way, a subroutine starts there.

  A subroutine can also loop back to its own start. So once everything is
  followed from the starts we have, the first instruction not yet reached is
  another, and so on until there are none left.

  `code` is {offset instruction}, each with its :at and :address."
  [code bank-size]
  (let [bank #(quot % bank-size)
        there (into {} (map (fn [{:keys [at address]}] [[(bank at) address] at])) (vals code))
        next-from (into {} (map (fn [[at i]] [at (filter code (leads-to i (bank at) there))])) code)
        led-to (into #{} (mapcat val) next-from)
        follow (fn [reached from]
                 (loop [todo [from] reached reached]
                   (if-let [at (peek todo)]
                     (if (reached at)
                       (recur (pop todo) reached)
                       (recur (into (pop todo) (next-from at)) (conj reached at)))
                     reached)))
        in-order (sort (keys code))
        starts (into #{} (remove led-to) in-order)]
    (loop [[at & more] in-order, reached (reduce follow #{} starts), starts starts]
      (cond (nil? at) starts
            (reached at) (recur more reached starts)
            :else (recur more (follow reached at) (conj starts at))))))

(defn- ->log
  "A log like the ones in blast-processing.cdl, from {offset cpu-address}
  for the start of each instruction. Everything else is marked as data."
  [{:keys [prg bank-size]} starts]
  (let [n (bytes/size prg)
        code (into {} (for [[at address] starts]
                        [at (assoc (cdl/instruction-at prg at) :at at :address address)]))
        starts? (reached-from-afar code bank-size)
        flags (bytes/make n)
        extra (bytes/make n)]
    (dotimes [i n] (bytes/put! flags i cl/flag-data))
    (doseq [[at {:keys [size address]}] code]
      (dotimes [i size]
        (when (< (+ at i) n)
          (bytes/put! flags (+ at i) (bit-or cl/flag-code (bit-shift-left (quot (- address 0x8000) 8192) 2)))))
      (bytes/put! extra at cl/extra-instruction))
    ;; last, as code can overlap code
    (doseq [at starts?] (bytes/put! flags at (bit-or (bytes/at flags at) cl/flag-indirect-code)))
    {:kind :map :flags flags :extra extra}))

(defn- load-game [rom starts names]
  (let [log (->log rom starts)]
    {:rom rom :log log
     :routines (mapv #(assoc % :name (names (:prg-offset %))) (rom/find-routines rom log nil))}))

;; ---------------------------------------------------------------------------
;; ROMAtlas

(defn- sha256 [^bytes data]
  (str/join (map #(format "%02x" %) (.digest (MessageDigest/getInstance "SHA-256") data))))

(defn- tidied
  "The .nes file, and versions of it with a tidier header. Dumping tools used
  to sign their names in the header's spare bytes, and could get its flags
  for mirroring and saving wrong. That changes the checksum, but not the
  program."
  [^bytes file]
  (cons file
        (for [flags-7 (let [mapper (bit-and (bytes/at file 7) 0xF0)] [mapper (bit-or mapper 8)])
              flags-6 (let [f (bytes/at file 6)] [f (bit-xor f 1) (bit-xor f 2)])]
          (let [copy (aclone file)]
            (bytes/put! copy 6 flags-6)
            (bytes/put! copy 7 flags-7)
            (doseq [i (range 8 16)] (bytes/put! copy i 0))
            copy))))

(defn- ines? [file] (and (> (bytes/size file) 16) (= [0x4E 0x45 0x53 0x1A] (mapv #(bytes/at file %) (range 4)))))

(defn- roms-in [path]
  (filter ines? (when (re-find #"(?i)\.(nes|zip)$" (str path)) (rom/files-in path))))

(defn each-rom
  "(f path bytes) for every ROM in `folder`, in order."
  [folder f]
  (->> (sort (filter #(.isFile ^java.io.File %) (.listFiles (io/file folder))))
       (pmap (fn [path] (mapv #(f path %) (roms-in path))))
       (apply concat)
       vec))

(defn find-roms
  "{checksum path} for the ROMs in `folder`, by each checksum they might be
  known by."
  [folder]
  (->> (each-rom folder (fn [path file] (mapv #(vector (sha256 %) path) (tidied file))))
       (apply concat)
       (reduce (fn [m [k path]] (if (m k) m (assoc m k path))) {})))

(defn- atlas-games
  "The games in a copy of ROMAtlas: {:id :checksum :map}"
  [atlas]
  (vec (for [folder (sort (.listFiles (io/file atlas "atlas" "nes")))
             :let [about (io/file folder "archive.json"), map-file (io/file folder "maps" "current.json")]
             :when (and (.exists about) (.exists map-file))]
         {:id (.getName ^java.io.File folder)
          :checksum (get (json/read-str (slurp about)) "rom_sha256")
          :map map-file})))

(defn- starts-in
  "{offset cpu-address} for the instructions in a map's stretches of code."
  [{:keys [prg header-size]} regions]
  (into {}
        (for [{:strs [kind offset length views]} regions
              :let [from (- offset header-size)
                    address (get (first views) "cpu_address")]
              ;; code that runs from RAM has an address below $8000: we can't use it
              :when (and (= "Code" kind) address (>= address 0x8000) (<= 0 from (+ from length) (bytes/size prg)))
              at (take-while #(< % (+ from length)) (iterate #(+ % (:size (cdl/instruction-at prg %))) from))]
          [at (+ address (- at from))])))

(defn load-mapped
  "A game from its .nes file and its map."
  [id file map-file]
  (let [rom (rom/parse id file)
        regions (get (json/read-str (slurp map-file)) "regions")
        names (into {} (for [{:strs [kind offset label]} regions :when (and label (= "Code" kind))]
                         [(- offset (:header-size rom)) label]))]
    (load-game rom (starts-in rom regions) names)))

(defn atlas
  "The games in a copy of ROMAtlas that there's a ROM for in `roms`:
  [{:id :load}], where :load is a function that reads the game."
  [atlas roms]
  (let [found (find-roms roms)]
    (for [{:keys [id checksum map]} (atlas-games atlas)
          :let [path (found checksum)]]
      {:id id
       :load (when path
               #(load-mapped id
                             (first (filter (fn [file] (some #{checksum} (clojure.core/map sha256 (tidied file)))) (roms-in path)))
                             map))})))

;; ---------------------------------------------------------------------------
;; Metroid

(def ^:private code-line #"^L([0-9A-Fa-f]{4}):[-+*]*\s*([A-Za-z]{3})(?:\s.*)?$")
(def ^:private name-line #"^([A-Za-z_]\w*):.*")

(defn parse-lines
  "The code in one bank of the Metroid disassembly: {:address :mnemonic
  :name}, with :name on lines that have one just before."
  [lines]
  (loop [[line & more] lines name nil out []]
    (if-not line
      out
      (if-let [[_ address mnemonic] (re-matches code-line line)]
        (recur more nil (conj out (cond-> {:address (Integer/parseInt address 16)
                                           :mnemonic (keyword (str/lower-case mnemonic))}
                                    name (assoc :name name))))
        (recur more
               (cond (re-find #"^L[0-9A-Fa-f]{4}:" line) nil ; data
                     (re-matches name-line line) (or name (second (re-matches name-line line)))
                     :else name)
               out)))))

(defn- fill-gaps
  "Put back instructions missing between two that are there."
  [prg starts]
  (into starts
        (for [[at address] starts
              :let [following (take 4 (rest (iterate (fn [{:keys [at address size mnemonic]}]
                                                       (assoc (cdl/instruction-at prg (+ at size))
                                                              :at (+ at size) :address (+ address size)
                                                              :ended? (#{:rts :rti :brk :jmp} mnemonic)))
                                                     (assoc (cdl/instruction-at prg at) :at at :address address))))
                    missing (take-while #(not (or (starts (:at %)) (:ended? %))) following)]
              ;; only if it leads somewhere we know
              :when (< (count missing) 4)
              :let [end (nth following (count missing))]
              :when (starts (:at end))
              {:keys [at address]} missing]
          [at address])))

(defn load-metroid
  "Metroid, from its .nes file and a copy of the disassembly's folder."
  [id file folder]
  (let [{:keys [prg] :as rom} (rom/parse id file)
        code (for [bank (range 8)
                   :let [source (io/file folder (format "Source_Files/Bank%02d.asm" bank))]
                   line (with-open [in (io/reader source)] (parse-lines (line-seq in)))
                   :when (>= (:address line) 0x8000)]
               (assoc line :at (+ (* 16384 bank) (mod (:address line) 16384))))
        right? #(= (:mnemonic %) (:mnemonic (cdl/instruction-at prg (:at %))))
        wrong (remove right? code)
        ;; a few addresses in it have typing mistakes
        code (filter right? code)]
    (when (> (count wrong) 100)
      (throw (ex-info (str (count wrong) " of the disassembly's instructions aren't in this ROM. Is it another version?")
                      {:wrong (vec (take 5 wrong))})))
    (load-game rom
               (fill-gaps prg (into {} (map (juxt :at :address)) code))
               (into {} (keep #(when (:name %) [(:at %) (:name %)])) code))))
