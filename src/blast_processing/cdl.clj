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
(def mesen-jump-target 0x04)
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

(defn instruction-at
  "The instruction at PRG offset `i`, wherever that is in CPU memory."
  [prg i]
  (disasm/decode (fn [a] (let [j (+ i a)] (when (< j (bytes/size prg)) (bytes/at prg j)))) 0))

(defn- instruction-starts
  "Where instructions start, as a set of PRG offsets. Neither file says so,
  but it follows: the first byte of a stretch of code has to start an
  instruction, and its length says where the next one is."
  [prg flags]
  (let [n (bytes/size flags)
        code? #(flag? (bytes/at flags %) cl/flag-code)]
    (loop [i 0 starts (transient #{})]
      (cond (>= i n) (persistent! starts)
            (code? i) (recur (long (+ i (:size (instruction-at prg i)))) (conj! starts i))
            :else (recur (inc i) starts)))))

(defn bank-places
  "Where in CPU memory each bank of a big game was: a vector of places,
  counted in banks from $8000. Mesen's file doesn't say, but the code gives
  it away. The log marks where every called subroutine starts, and
  something had to call it, by an address in the place where the bank
  really was. So a bank goes where the most of its subroutines have a JSR
  somewhere in the log naming that address.

  When that doesn't settle it (the bank only had data in it, say), it goes
  where most of the others went. The last bank goes at the top, as on most
  cartridges."
  [prg bank-size raw starts]
  (let [places (quot 32768 bank-size)
        banks (quot (bytes/size prg) bank-size)
        called (into #{} (comp (map #(instruction-at prg %))
                               (filter #(= :jsr (:mnemonic %)))
                               (map :operand))
                     starts)
        subroutines (group-by #(quot % bank-size) (filter #(flag? (bytes/at raw %) mesen-subroutine) starts))
        found (vec (for [bank (range banks)
                         :let [votes (for [place (range places)]
                                       (count (filter #(called (+ 0x8000 (* place bank-size) (mod % bank-size)))
                                                      (subroutines bank))))
                               most (apply max votes)]]
                     (when (and (pos? most) (= 1 (count (filter #{most} votes))))
                       (.indexOf ^java.util.List votes most))))
        usual (if-let [known (seq (remove nil? (butlast found)))]
                (key (apply max-key val (sort (frequencies known))))
                0)]
    (vec (for [bank (range banks)]
           (or (found bank)
               (if (= bank (dec banks)) (dec places) usual))))))

(defn- mesen-windows
  "A function from a PRG offset to the 8 KB window (0-3, from $8000) it was
  seen in. Games of 32 KB or less always have the same ROM in the same
  place."
  [prg bank-size raw starts]
  (let [size (bytes/size prg)]
    (cond
      (= size 16384) #(+ 2 (quot % 8192))
      (<= size 32768) #(quot % 8192)
      :else (let [places (bank-places prg bank-size raw starts)
                  windows (quot bank-size 8192)]
              #(+ (* windows (places (quot % bank-size))) (quot (mod % bank-size) 8192))))))

(defn- jumped-to-indirectly
  "The PRG offsets reached through a jump table, or some other address
  worked out by the game. Mesen marks everywhere that was jumped to, but
  doesn't say how. So it's the marked places that no branch or JMP in the
  log names."
  [prg raw starts window-of]
  (let [jumps (map #(assoc (instruction-at prg %) :at %) starts)
        branched-to (into #{} (comp (filter #(= :rel (:mode %)))
                                    (map (fn [{:keys [at operand]}]
                                           (+ at 2 (if (< operand 128) operand (- operand 256))))))
                          jumps)
        jumped-to (into #{} (comp (filter #(and (= :jmp (:mnemonic %)) (= :abs (:mode %))))
                                  (map :operand))
                        jumps)
        address #(+ 0x8000 (* 8192 (window-of %)) (mod % 8192))]
    (into #{} (filter #(and (= mesen-jump-target
                               (bit-and (bytes/at raw %) (bit-or mesen-jump-target mesen-subroutine)))
                            (not (branched-to %))
                            (not (jumped-to (address %)))))
          starts)))

(defn- ->log
  "The two arrays nes.inspect.routines wants (see nes.code-log)."
  [{:keys [prg bank-size]} raw kind]
  (let [n (bytes/size prg)
        starts (instruction-starts prg raw)
        window-of (when (= kind :mesen) (mesen-windows prg bank-size raw starts))
        indirect? (if (= kind :mesen) (jumped-to-indirectly prg raw starts window-of) #{})
        flags (bytes/make n)
        extra (bytes/make n)]
    (dotimes [i n]
      (let [b (bytes/at raw i)
            start? (contains? starts i)
            window (if (= kind :mesen)
                     (bit-shift-left (window-of i) 2)
                     (bit-and b 0x0C))]
        (when (flag? b (bit-or cl/flag-code cl/flag-data))
          (bytes/put! flags i
                      (bit-or (bit-and b (bit-or cl/flag-code cl/flag-data))
                              window
                              (if (= kind :mesen)
                                (bit-or (if (flag? b mesen-sample) cl/flag-sample 0)
                                        (if (indirect? i) cl/flag-indirect-code 0))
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
    (when-not (or (= size prg-size) (= size (+ prg-size chr-size)))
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
