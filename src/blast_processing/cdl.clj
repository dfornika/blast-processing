(ns blast-processing.cdl
  "Reading code/data logs: .cdl files, and nes-cljs's full log.

  An emulator writes one while a game is played: a byte of flags for every
  byte of the ROM, saying whether it ran as code or was read as data. The
  file has no instructions in it, only the flags, so it's no use without
  the ROM it was made from.

  Two kinds are read here. They share most bits, but not bits 2 and 3:

    bit        FCEUX (and nes-cljs)            Mesen 2
    0  $01     ran as code                     ran as code
    1  $02     read as data                    read as data
    2  $04  \\  which 8 KB window of CPU        something jumps here
    3  $08  /  memory it was seen in           a subroutine starts here
    4  $10     jumped to indirectly            -
    5  $20     read indirectly                 -
    6  $40     played as a sound sample        -
    7  $80     ran or read below $8000         played as a sound sample

  Mesen's starts with 'CDLv2' and a checksum of the PRG ROM. FCEUX's has no
  header at all, so any other file of the right size is taken to be one.

  The full log from nes-cljs is a table (nes.code-log-files describes it) and
  has everything either of those does, and more: call counts, and what ran
  in the NMI handler. Nothing has to be worked out or guessed.

  Sources: FCEUX's src/debug.cpp (LogCDData), and Mesen 2's
  Core/Debugger/CodeDataLogger.cpp and DebugTypes.h, and
  Core/NES/NesTypes.h."
  (:require [nes.bytes :as bytes]
            [nes.code-log :as cl]
            [nes.code-log-files :as files]
            [zeropage.disasm :as disasm]))

(def mesen-magic (mapv int "CDLv2"))
(def mesen-header-size 9)
(def mesen-subroutine 0x08)
(def mesen-sample 0x80)

(defn- mesen? [file]
  (and (>= (bytes/size file) mesen-header-size)
       (= mesen-magic (mapv #(bytes/at file %) (range 5)))))

(defn- checksum-in-header [file]
  (reduce (fn [n i] (bit-or n (bit-shift-left (bytes/at file (+ 5 i)) (* 8 i)))) 0 (range 4)))

(defn- flag? [byte flag] (pos? (bit-and byte flag)))

;; ---------------------------------------------------------------------------
;; Filling in what each kind of file leaves out

(defn- guess-window
  "Which 8 KB window (0-3, from $8000) PRG offset `i` is seen in. Mesen's
  file doesn't say. For games of 32 KB or less there's only one sensible
  answer. For bigger ones this is a guess: the last bank at the top of
  memory, and every other bank at $8000."
  [prg-size bank-size i]
  (cond
    (= prg-size 16384) (+ 2 (quot i 8192))
    (<= prg-size 32768) (quot i 8192)
    :else (let [within (quot (mod i bank-size) 8192)
                last-bank? (>= i (- prg-size bank-size))]
            (if last-bank?
              (+ (- 4 (quot bank-size 8192)) within)
              within))))

(defn- instruction-size [prg i]
  (:size (disasm/decode (fn [a] (when (< a (bytes/size prg)) (bytes/at prg a))) i)))

(defn- instruction-starts
  "Where instructions start, as a set of PRG offsets. Neither file says so,
  but it follows: the first byte of a stretch of code has to start an
  instruction, and its length says where the next one is."
  [prg flags]
  (let [n (bytes/size flags)
        code? #(flag? (bytes/at flags %) cl/flag-code)]
    (loop [i 0 starts (transient #{})]
      (cond (>= i n) (persistent! starts)
            (code? i) (recur (long (+ i (instruction-size prg i))) (conj! starts i))
            :else (recur (inc i) starts)))))

(defn- ->log
  "The two arrays nes.inspect.routines wants (see nes.code-log)."
  [{:keys [prg bank-size]} raw kind]
  (let [n (bytes/size prg)
        starts (instruction-starts prg raw)
        flags (bytes/make n)
        extra (bytes/make n)]
    (dotimes [i n]
      (let [b (bytes/at raw i)
            start? (contains? starts i)
            window (if (= kind :mesen)
                     (bit-shift-left (guess-window n bank-size i) 2)
                     (bit-and b 0x0C))]
        (when (flag? b (bit-or cl/flag-code cl/flag-data))
          (bytes/put! flags i
                      (bit-or (bit-and b (bit-or cl/flag-code cl/flag-data))
                              window
                              (if (= kind :mesen)
                                (if (flag? b mesen-sample) cl/flag-sample 0)
                                (bit-or (bit-and b (bit-or cl/flag-indirect-data cl/flag-sample))
                                        ;; FCEUX puts this on every byte of the
                                        ;; instruction: only the first is a target
                                        (if start? (bit-and b cl/flag-indirect-code) 0))))))
        (when start?
          (bytes/put! extra i
                      (bit-or cl/extra-instruction
                              (if (and (= kind :mesen) (flag? b mesen-subroutine))
                                cl/extra-subroutine 0))))))
    {:kind kind :flags flags :extra extra}))

(defn- parse-table [file {:keys [prg sha1]}]
  (let [log (files/read-table (String. ^bytes file "UTF-8"))]
    (when-not (and (= sha1 (:rom-sha1 log)) (= (bytes/size prg) (bytes/size (:flags log))))
      (throw (ex-info "This log was made from another game, or another version of it."
                      {:log (:rom-sha1 log) :rom sha1})))
    (assoc log :kind :nes-cljs)))

(defn- parse-cdl [file {:keys [prg chr-size] :as rom}]
  (let [kind (if (mesen? file) :mesen :fceux)
        body (if (= kind :mesen) (bytes/slice file mesen-header-size) file)
        prg-size (bytes/size prg)
        size (bytes/size body)]
    (when-not (contains? #{prg-size (+ prg-size chr-size)} size)
      (throw (ex-info (str "This log covers " size " bytes, but the ROM has " prg-size
                           " bytes of program and " chr-size " of graphics. Is it from another game?")
                      {:log-size size :prg-size prg-size :chr-size chr-size})))
    (when (= kind :mesen)
      (when (not= (checksum-in-header file) (files/crc32 prg))
        (throw (ex-info "This log's checksum doesn't match the ROM. It was made from another game, or another version of it."
                        {:log (checksum-in-header file) :rom (files/crc32 prg)}))))
    (->log rom body kind)))

(defn- table? [file]
  (files/table? (String. ^bytes (bytes/slice file 0 (min 64 (bytes/size file))) "UTF-8")))

(defn parse
  "Read a log (`file`, a byte array) that goes with `rom` (from
  blast-processing.rom). Returns {:kind :flags :extra}, with :kind :fceux,
  :mesen or :nes-cljs, and for that last one, :calls and :frames too.
  Throws if the log can't belong to that ROM."
  [file rom]
  (if (table? file) (parse-table file rom) (parse-cdl file rom)))
