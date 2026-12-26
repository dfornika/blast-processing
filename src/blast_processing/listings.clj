(ns blast-processing.listings
  "Reading games from disassembly listings, with no ROM needed.

  The listings are the ones in cyneprepou4uk's NES-Games-Disassembly
  (github.com/cyneprepou4uk/NES-Games-Disassembly), a folder for each game.
  Every line of code there still has its place in the .nes file, its CPU
  address and its bytes:

    sub_804F_write_to_ppu:
    C - - - - - 0x00805F 02:804F: 8D 06 20  STA $2006

  So the code can be put back where it was, and it comes with better
  evidence than a log: someone has worked out what's code and what isn't,
  where each bank goes, and what the routines are for.

  The data isn't all there (long stretches are in other files), so this
  isn't the ROM. What's left out is marked as data."
  (:require [blast-processing.rom :as rom]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nes.bytes :as bytes]
            [nes.code-log :as cl]
            [nes.inspect.routines :as routines]))

(def ^:private code-line
  "offset in the file, CPU address, bytes, then an instruction"
  #"^\S(?: \S){5} 0x([0-9A-F]{6}) [0-9A-F]{2}:([0-9A-F]{4}): ((?:[0-9A-F]{2} )+) *[A-Z]{3}(?: .*)?$")

(def ^:private label-line #"^([A-Za-z_]\w*):.*")

(defn- hex [text] (Integer/parseInt text 16))

(defn- entry?
  "Is this label the start of a subroutine? sub_ is called, ofs_ is in a
  jump table, and vec_ is where the CPU starts or is interrupted. The
  others (bra_, loc_, tbl_) are places inside one, or data."
  [label]
  (re-find #"^(sub|ofs|vec)_" label))

(defn parse-lines
  "The code in some lines of a listing: {:offset :address :bytes :name},
  with offsets into the .nes file, and :name on the first instruction of a
  subroutine."
  [lines]
  (loop [[line & more] lines name nil out []]
    (if-not line
      out
      (if-let [[_ offset address code] (re-matches code-line line)]
        (recur more nil (conj out (cond-> {:offset (hex offset) :address (hex address)
                                           :bytes (mapv hex (str/split (str/trim code) #" "))}
                                    name (assoc :name name))))
        (let [[_ label] (re-matches label-line line)]
          (recur more (if (and label (entry? label)) (or name label) name) out))))))

(defn- bank-files [folder]
  (sort (filter #(re-matches #"bank_.*\.asm" (.getName ^java.io.File %)) (.listFiles (io/file folder)))))

(defn load-listing
  "The game in `folder`: {:rom :log :routines}, like loading a ROM with a log."
  [folder]
  (let [file (io/file folder "header.bin")
        _ (when-not (and (.exists file) (seq (bank-files folder)))
            (throw (ex-info (str folder " isn't a disassembly: it needs a header.bin and bank_*.asm files") {})))
        header (rom/read-file file)
        size (* 16384 (bytes/at header 4))
        mapper (bit-or (bit-shift-right (bytes/at header 6) 4) (bit-and 0xF0 (bytes/at header 7)))
        id (-> (.getName (io/file folder)) str/lower-case (str/replace #"[^a-z0-9]+" "-") (str/replace #"^-|-$" ""))
        prg (bytes/make size)
        flags (bytes/make size)
        extra (bytes/make size)
        ;; code that gets copied to RAM has an address below $8000: we can't use it
        code (for [f (bank-files folder)
                   {:keys [offset address] :as line} (with-open [in (io/reader f)] (parse-lines (line-seq in)))
                   :let [at (- offset 16)]
                   :when (and (>= address 0x8000) (<= 0 at) (<= (+ at (count (:bytes line))) size))]
               (assoc line :at at))]
    (dotimes [i size] (bytes/put! flags i cl/flag-data))
    (doseq [{:keys [at address name] code :bytes} code]
      (bytes/copy-into! prg (bytes/from code) at)
      (dotimes [i (count code)]
        (bytes/put! flags (+ at i) (bit-or cl/flag-code (bit-shift-left (quot (- address 0x8000) 8192) 2))))
      (bytes/put! extra at (bit-or cl/extra-instruction (if name cl/extra-subroutine 0))))
    (let [names (into {} (keep #(when (:name %) [(:at %) (:name %)])) code)
          rom {:id id
               :sha1 (str "none, from a listing of " id)
               :mapper mapper
               :header-size 16
               :bank-size (routines/region-size mapper)
               :chr-size (* 8192 (bytes/at header 5))
               :prg prg}
          log {:kind :listing :flags flags :extra extra}]
      {:rom rom
       :log log
       :routines (mapv #(assoc % :name (names (:prg-offset %))) (rom/find-routines rom log nil))})))
