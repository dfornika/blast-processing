(ns blast-processing.align
  "Comparing two subroutines directly, with scoring made for 6502 code: the
  yardstick to hold BLAST up against. It's the same kind of alignment BLAST
  does (Smith-Waterman), but it sees the instructions themselves, not the
  20 letters they get squeezed into."
  (:require [blast-processing.spelling :as spelling]))

(defn token
  "An instruction with its address taken out: [mnemonic kind-of-operand].
  Hardware registers stay as they are, as numbers."
  [{:keys [mnemonic mode operand] :as instruction}]
  [mnemonic
   (cond (= mode :imm) :constant
         (= mode :rel) :branch
         (#{:jmp :jsr} mnemonic) :code
         (nil? operand) nil
         (spelling/hardware instruction) (if (< operand 0x4000) (+ 0x2000 (bit-and operand 7)) operand)
         (>= operand 0x8000) :rom
         :else :ram)])

(def ^:private family
  (into {} (for [[f ms] {:load [:lda :ldx :ldy] :store [:sta :stx :sty]
                         :compare [:cmp :cpx :cpy :bit]
                         :branch [:bne :beq :bcc :bcs :bpl :bmi :bvc :bvs]
                         :count [:inx :iny :dex :dey :inc :dec]
                         :shift [:asl :lsr :rol :ror] :logic [:and :ora :eor]
                         :math [:adc :sbc] :copy [:tax :tay :txa :tya :tsx :txs]
                         :stack [:pha :pla :php :plp]}
                 m ms]
             [m f])))

(def ^:private gap 5)

(defn- pair-score [[m1 o1 :as a] [m2 o2 :as b]]
  (cond (= a b) (if (number? o1) 9 5)
        (and (or (number? o1) (number? o2)) (not= o1 o2)) -5
        (= m1 m2) 2
        (and (family m1) (= (family m1) (family m2))) 0
        :else -4))

(defn- next-row
  "One row of the Smith-Waterman table: the best score of an alignment
  ending at instruction `x` and each of `ys`, from the row `above`."
  [x ys above]
  (let [n (count ys)]
    (loop [j 0 row [0]]
      (if (= j n)
        row
        (recur (inc j)
               (conj row (max 0
                              (+ (nth above j) (pair-score x (nth ys j)))
                              (- (nth above (inc j)) gap)
                              (- (nth row j) gap))))))))

(defn- first-row [ys] (vec (repeat (inc (count ys)) 0)))

(defn- best-local-score [xs ys]
  (loop [xs (seq xs) above (first-row ys) best 0]
    (if-not xs
      best
      (let [row (next-row (first xs) ys above)]
        (recur (next xs) row (reduce max best row))))))

(defn alignment
  "The best way to line up part of `xs` with part of `ys` (vectors of
  tokens): [[i j] ...], with nil where one has an instruction the other
  doesn't."
  [xs ys]
  (let [rows (vec (reductions (fn [above x] (next-row x ys above)) (first-row ys) xs))
        score (fn [i j] (nth (nth rows i) j))
        [_ i j] (reduce (fn [best i]
                          (reduce (fn [[top :as best] j]
                                    (if (> (score i j) top) [(score i j) i j] best))
                                  best (range (inc (count ys)))))
                        [0 0 0] (range (inc (count xs))))]
    ;; follow the scores back from the best one to where it started
    (loop [i i j j pairs ()]
      (let [here (score i j)]
        (cond (zero? here) (vec pairs)
              (= here (+ (score (dec i) (dec j)) (pair-score (nth xs (dec i)) (nth ys (dec j)))))
              (recur (dec i) (dec j) (conj pairs [(dec i) (dec j)]))
              (= here (- (score (dec i) j) gap)) (recur (dec i) j (conj pairs [(dec i) nil]))
              :else (recur i (dec j) (conj pairs [nil (dec j)])))))))

(defn- self-score [tokens] (reduce + (map #(pair-score % %) tokens)))

(defn similarity
  "How alike two routines (as tokens) are, from 0 to 1. 1 means the same
  instructions; a short routine inside a long one scores low."
  [a b]
  (/ (best-local-score a b) (double (max 1 (self-score a) (self-score b)))))

(defn alike?
  "Is `similarity` at least `least`? Quicker than working it out when one
  routine is so much longer that it can't be."
  [a b least]
  (let [[shorter longer] (sort [(self-score a) (self-score b)])]
    (and (>= shorter (* least longer))
         (>= (similarity a b) least))))
