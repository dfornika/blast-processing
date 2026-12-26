(ns blast-processing.fast-align
  "Smith-Waterman alignment again, on arrays of numbers: about a billion
  steps a second, so every routine can be compared with every other.

  A routine is an int array, a number for each instruction. The scores are
  an int array too, `n` by `n`, where n is how many numbers there are. A gap
  costs the same for each instruction left out.")

(set! *warn-on-reflection* true)
(set! *unchecked-math* true)

(defn score
  "The score of the best local alignment of `a` and `b`. `row` is scratch
  space, longer than `b`: making a new one every time would be slow."
  [^ints a ^ints b ^ints scores n gap ^ints row]
  (let [n (long n), gap (long gap), la (alength a), lb (alength b)]
    (java.util.Arrays/fill row 0)
    (loop [i 0, best 0]
      (if (= i la)
        best
        (let [base (* n (aget a i))]
          (recur (inc i)
                 (long (loop [j 0, diagonal 0, left 0, best best]
                         (if (= j lb)
                           best
                           (let [above (long (aget row (inc j)))
                                 here (max 0
                                           (+ diagonal (long (aget scores (+ base (aget b j)))))
                                           (max (- above gap) (- left gap)))]
                             (aset row (inc j) (int here))
                             (recur (inc j) above here (max here best))))))))))))

(defn alignment
  "The best local alignment itself: [[i j] ...], with nil where one has an
  instruction the other doesn't."
  [^ints a ^ints b ^ints scores n gap]
  (let [n (long n), gap (long gap), la (alength a), lb (alength b)
        width (inc lb)
        table (int-array (* (inc la) width))
        at (fn ^long [^long i ^long j] (long (aget table (+ (* i width) j))))
        pair (fn ^long [^long i ^long j] (long (aget scores (+ (* n (aget a i)) (aget b j)))))]
    (dotimes [i la]
      (dotimes [j lb]
        (aset table (+ (* (inc i) width) (inc j))
              (int (max 0
                        (+ (long (at i j)) (long (pair i j)))
                        (max (- (long (at i (inc j))) gap) (- (long (at (inc i) j)) gap)))))))
    (let [top (long (reduce (fn [best k] (if (> (aget table (int k)) (aget table (int best))) k best))
                            0 (range (alength table))))]
      (loop [i (quot top width), j (rem top width), pairs ()]
        (let [here (long (at i j))]
          (cond (zero? here) (vec pairs)
                (= here (+ (long (at (dec i) (dec j))) (long (pair (dec i) (dec j)))))
                (recur (dec i) (dec j) (conj pairs [(dec i) (dec j)]))
                (= here (- (long (at (dec i) j)) gap)) (recur (dec i) j (conj pairs [(dec i) nil]))
                :else (recur i (dec j) (conj pairs [nil (dec j)]))))))))
