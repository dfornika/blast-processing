(ns blast-processing.annotate-test
  (:require [blast-processing.align :as align]
            [blast-processing.cdl :as cdl]
            [blast-processing.formats :as formats]
            [blast-processing.rom :as rom]
            [blast-processing.spelling :as spelling]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [nes.bytes :as bytes]
            [nes.code-log :as cl]
            [nes.code-log-files :as files]))

(def program
  "A 16 KB game at $C000: {offset bytes}."
  {0x00 [0x20 0x10 0xC0          ; reset: JSR $C010
         0x4C 0x00 0xC0]         ;        JMP $C000
   0x10 [0xAD 0x02 0x20          ; wait:  LDA $2002
         0x10 0xFB               ;        BPL wait
         0xBD 0x20 0xC0          ;        LDA $C020,X
         0x4C 0x30 0xC0]         ;        JMP $C030
   0x20 [1 2 3 4]                ; a table
   0x30 [0x85 0x10 0x60]         ;        STA $10 / RTS
   0x40 [0x40]                   ; nmi, irq: RTI
   0x3FFA [0x40 0xC0 0x00 0xC0 0x40 0xC0]})

(def prg
  (let [a (bytes/make 16384)]
    (doseq [[at bs] program] (bytes/copy-into! a (bytes/from bs) at))
    a))

(def nes-file
  (let [a (bytes/make (+ 16 16384 8192))]
    (bytes/copy-into! a (bytes/from [0x4E 0x45 0x53 0x1A 1 1 0 0]) 0)
    (bytes/copy-into! a prg 16)))

(def game (rom/parse "tiny" nes-file))

(defn- flags [& ranges]
  (let [a (bytes/make (+ 16384 8192))]
    (doseq [[start end flag] ranges, i (range start end)] (bytes/put! a i flag))
    a))

;; the same playthrough, as each emulator would write it (window 2 is $C000)
(def fceux-file (flags [0x00 0x06 0x09] [0x10 0x1B 0x09] [0x20 0x24 0x0A] [0x30 0x33 0x09]))
(def mesen-body (flags [0x00 0x06 0x01] [0x10 0x1B 0x01] [0x10 0x11 0x09] [0x20 0x24 0x02] [0x30 0x33 0x01]))

(defn- mesen-file [crc]
  (let [a (bytes/make (+ 9 (bytes/size mesen-body)))]
    (bytes/copy-into! a (bytes/from (concat (map int "CDLv2") (for [i (range 4)] (bit-and 0xFF (bit-shift-right crc (* 8 i)))))) 0)
    (bytes/copy-into! a mesen-body 9)))

(deftest reading-logs
  (let [f (cdl/parse fceux-file game)
        m (cdl/parse (mesen-file (files/crc32 prg)) game)
        starts (fn [log bit] (filterv #(pos? (bit-and bit (bytes/at (:extra log) %))) (range 16384)))]
    (is (= [:fceux :mesen] [(:kind f) (:kind m)]))
    (testing "both kinds come out as the same flags"
      (is (= (bytes/->vec (:flags f)) (bytes/->vec (:flags m)))))
    (testing "instruction starts are worked out from the code"
      (is (= [0 3 0x10 0x13 0x15 0x18 0x30 0x32] (starts f cl/extra-instruction) (starts m cl/extra-instruction))))
    (testing "only Mesen's says where subroutines start"
      (is (= [] (starts f cl/extra-subroutine)))
      (is (= [0x10] (starts m cl/extra-subroutine))))))

(deftest a-game-with-no-graphics-rom
  (is (= :fceux (:kind (cdl/parse (bytes/make 16384) (assoc game :chr-size 0))))))

(deftest an-indirect-jump-marks-one-start
  (let [log (cdl/parse (flags [0x10 0x13 0x19]) game)]
    (is (= [0x10] (filterv #(pos? (bit-and cl/flag-indirect-code (bytes/at (:flags log) %))) (range 16384))))))

(deftest mesen-samples
  (let [file (mesen-file (files/crc32 prg))]
    (bytes/put! file (+ 9 0x20) 0x82)
    (is (pos? (bit-and cl/flag-sample (bytes/at (:flags (cdl/parse file game)) 0x20))))))

(deftest mesen-jump-tables
  (let [file (mesen-file (files/crc32 prg))
        mark! (fn [i] (bytes/put! file (+ 9 i) (bit-or 4 (bytes/at file (+ 9 i)))))]
    (run! mark! [0x00     ; the JMP at 3 goes here
                 0x10     ; the BPL at 13 goes here, and it's a subroutine
                 0x18])   ; nothing says it goes here
    (is (= [0x18] (filterv #(pos? (bit-and cl/flag-indirect-code (bytes/at (:flags (cdl/parse file game)) %)))
                           (range 0x40))))))

(deftest where-mesen-saw-each-bank
  ;; an MMC3 game of eight 8 KB banks. The last, at $E000, calls the others.
  (let [prg (bytes/make 65536)
        raw (bytes/make 65536)
        put! (fn [at flag bs]
               (bytes/copy-into! prg (bytes/from bs) at)
               (dotimes [i (count bs)] (bytes/put! raw (+ at i) (if (zero? i) flag 1))))
        last-bank (* 7 8192)]
    (put! last-bank 1 [0x20 0x10 0xA0  0x20 0x20 0xC0  0x20 0x30 0xA0  0x4C 0x00 0xE0])
    (put! 0x10 9 [0x60])                       ; bank 0, called at $A010
    (put! (+ 8192 0x20) 9 [0x60])              ; bank 1, called at $C020
    (put! (+ (* 2 8192) 0x30) 9 [0x60])        ; bank 2, called at $A030
    (put! (+ (* 3 8192) 0x40) 1 [0x60])        ; bank 3 ran, but nothing says where
    (is (= [1 2 1 1 1 1 1 3] (cdl/bank-places prg 8192 raw [0x10 (+ 8192 0x20) (+ (* 2 8192) 0x30) (+ (* 3 8192) 0x40)
                                                            last-bank (+ last-bank 3) (+ last-bank 6) (+ last-bank 9)])))))

(deftest logs-from-other-games
  (is (thrown-with-msg? Exception #"another game" (cdl/parse (bytes/make 32768) game)))
  (is (thrown-with-msg? Exception #"checksum" (cdl/parse (mesen-file 12345) game))))

(defn- full-log
  "The same playthrough again, as nes-cljs would write it."
  [sha1]
  (let [calls (bytes/make-words 16384)]
    (bytes/put-word! calls 0x10 1234)
    (.getBytes ^String (files/table (assoc (cdl/parse (mesen-file (files/crc32 prg)) game) :calls calls :frames 60)
                                    {:sha1 sha1 :mapper 0}))))

(deftest the-full-log
  (let [f (cdl/parse (full-log (:sha1 game)) game)
        m (cdl/parse (mesen-file (files/crc32 prg)) game)]
    (is (= :nes-cljs (:kind f)))
    (is (= (bytes/->vec (:flags m)) (bytes/->vec (:flags f))))
    (is (= (bytes/->vec (:extra m)) (bytes/->vec (:extra f))))
    (is (str/includes? (formats/gff3 game (rom/find-routines game f nil) f) "ID=tiny|00010;cpu_address=$C010;instructions=6;found_by=jsr-target;touches=ppu;ran=1.00;calls=1234"))
    (testing "as BED"
      (is (= ["tiny.prg\t0\t3\tcode:instruction\t0\t."
              "tiny.prg\t3\t6\tcode:instruction\t0\t."
              "tiny.prg\t16\t19\tcode:instruction,subroutine\t1000\t."]
             (take 3 (str/split-lines (formats/bed game f))))))
    (is (thrown-with-msg? Exception #"another game" (cdl/parse (full-log "abc") game)))))

(def log (cdl/parse fceux-file game))
(def found (rom/find-routines game log {0xC010 "wait; then load"}))
(def wait-routine (first (filter #(= 0x10 (:prg-offset %)) found)))

(deftest spelling
  (is (= "WMQGDP" (spelling/protein (:listing wait-routine))))
  (testing "every letter is one BLAST knows"
    (is (every? (set "ACDEFGHIKLMNPQRSTVWYX") (keys spelling/alphabet)))
    (is (= 21 (count spelling/alphabet))))
  (testing "$4017 is the controllers when read, sound when written"
    (is (= \C (spelling/letter {:mnemonic :lda :mode :abs :operand 0x4017})))
    (is (= \H (spelling/letter {:mnemonic :sta :mode :abs :operand 0x4017}))))
  (testing "a constant that looks like a register isn't one"
    (is (= \K (spelling/letter {:mnemonic :lda :mode :imm :operand 0x16})))))

(deftest gff3
  (let [text (formats/gff3 game found log)
        rows (map #(str/split % #"\t") (remove #(str/starts-with? % "#") (str/split-lines text)))
        row (first (filter #(str/includes? (last %) "ID=tiny|00010;") rows))]
    (is (str/starts-with? text "##gff-version 3\n##sequence-region tiny.prg 1 16384\n"))
    (is (every? #(= 9 (count %)) rows))
    (testing "counts from 1, and includes the end"
      (is (= ["17" "51"] (subvec row 3 5))))
    (is (str/includes? (last row) "Name=wait%3B then load;cpu_address=$C010;instructions=6"))
    (is (str/includes? (last row) "ran=1.00"))
    (testing "a routine in two pieces has two blocks"
      (is (= [["17" "27"] ["49" "51"]]
             (for [r rows :when (= "code_block" (nth r 2))] (subvec r 3 5)))))
    (is (= [["33" "36"]] (for [r rows :when (= "data" (nth r 2))] (subvec r 3 5))))))

(deftest fasta
  (is (= ">a b\nAAA\n" (formats/fasta-entry "a" "b" "AAA")))
  (is (= [2 60 5] (map count (str/split-lines (formats/fasta-entry "a" "" (repeat 65 \A))))))
  (is (str/includes? (formats/protein-fasta found) ">tiny|00010 wait; then load $C010\nWMQGDP\n")))

(deftest bedgraph
  (is (= ["tiny.prg\t0\t6\t1" "tiny.prg\t16\t27\t1" "tiny.prg\t32\t36\t2" "tiny.prg\t48\t51\t1"]
         (rest (str/split-lines (formats/bedgraph game log))))))

(deftest alignment
  (let [tokens (mapv align/token (:listing wait-routine))]
    (is (= 1.0 (align/similarity tokens tokens)))
    (is (< 0.2 (align/similarity tokens (subvec tokens 0 3)) 0.8))
    (is (zero? (align/similarity [[:nop nil]] [[:rts nil]])))
    (testing "alike enough"
      (is (align/alike? tokens tokens 1.0))
      (is (align/alike? tokens (subvec tokens 0 5) 0.6))
      (is (not (align/alike? tokens (subvec tokens 0 3) 0.6)) "too short to be")
      (is (not (align/alike? tokens (vec (reverse tokens)) 0.6)) "the same instructions, in another order"))
    (testing "lined up"
      (is (= (map #(vector % %) (range 6)) (align/alignment tokens tokens)))
      (is (= [] (align/alignment [[:nop nil]] [[:rts nil]])))
      (testing "a stretch in the middle"
        (is (= [[2 0] [3 1] [4 2]] (align/alignment tokens (subvec tokens 2 5)))))
      (testing "with an instruction missing from one"
        (is (= [[0 0] [1 1] [2 2] [3 nil] [4 3] [5 4]]
               (align/alignment tokens (into (subvec tokens 0 3) (subvec tokens 4)))))))))
