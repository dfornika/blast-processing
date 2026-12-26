(ns blast-processing.chance
  "Is a match any better than chance?

  BLAST answers with a formula, worked out for proteins. On code it's far too
  easily impressed, because code is full of idioms: programmers who never met
  wrote the same few instructions in the same order. So chance here means
  real code. We score the query against every routine in the collection. Most
  have nothing to do with it, and they show what an unremarkable score is for
  this query. (The FASTA program, older than BLAST, does this for proteins.)

  A match also has to beat the query with its instructions shuffled. Two
  routines that read the controllers both have a few rare instructions, and
  that alone can score well. But if they still do in any old order, it isn't
  the routine that's shared, only the job. (`shuffles`, `e-value-shuffled`)

  Two more things need care:

  - Longer routines score higher by luck, so scores are judged for their
    length.
  - An unrolled loop, the same few instructions pasted again and again, lines
    up with any other loop like it. Genomes have repeats too, and there they
    get masked. `mask` does the same: the first two copies count, and the
    rest score nothing.")

(def longest-repeat
  "The longest pattern `mask` looks for, in instructions."
  16)

(defn mask
  "`codes` with repeats after the second copy replaced by `blank`."
  ^ints [^ints codes blank]
  (let [n (alength codes)
        out (aclone codes)]
    (doseq [period (range 1 (inc longest-repeat))]
      (loop [i (long period), same 0]
        (when (< i n)
          (let [same (if (= (aget codes i) (aget codes (- i period))) (inc same) 0)]
            ;; a whole copy has gone by that's like the one before it
            (when (> same (max period 3)) (aset out i (int blank)))
            (recur (inc i) same)))))
    out))

(defn- line
  "The straight line through [x y] points, as {:a :b :spread}: y is about
  a + bx, give or take the spread."
  [points]
  (let [n (double (count points))
        mx (/ (reduce + (map first points)) n)
        my (/ (reduce + (map second points)) n)
        xx (reduce + (map (fn [[x _]] (* (- x mx) (- x mx))) points))
        xy (reduce + (map (fn [[x y]] (* (- x mx) (- y my))) points))
        b (if (pos? xx) (/ xy xx) 0.0)
        a (- my (* b mx))]
    {:a a :b b
     :spread (Math/sqrt (/ (reduce + (map (fn [[x y]] (let [d (- y a (* b x))] (* d d))) points)) n))}))

(defn- surprise
  "How far a score is above what's usual for its length, in spreads."
  [{:keys [a b spread]} [x y]]
  (/ (- y a (* b x)) (max spread 1.0)))

(def enough
  "With fewer routines than this to go on, `usual` falls back on `typical`.
  In a few small games, relatives can be a good part of everything there is,
  and then they'd look ordinary."
  200)

(defn typical
  "What's usual for a query with this log length, on average, in the games
  the scores were learned from. Rougher than looking at the query itself."
  [query-length]
  {:a (- 6.5 (* 0.1 query-length))
   :b (- (* 2.3 query-length) 0.5)
   :spread (+ 5.3 (* 2.2 query-length))})

(defn usual
  "What scores are usual for a query, from [log-length score] for each
  routine in the collection. Relatives would spoil it, so scores that stand
  out are left out, and it's worked out again."
  [query-length points]
  (if (< (count points) enough)
    (typical query-length)
    (let [without-standouts (fn [fit] (line (remove #(>= (surprise fit %) 5) points)))]
      (nth (iterate without-standouts (line points)) 3))))

(defn e-value
  "How many matches this good to expect from `size` routines that have
  nothing to do with the query. The best of many alignments follows an
  extreme-value distribution, which has a longer tail than a bell curve."
  [usual size point]
  (let [z (surprise usual point)]
    (* size (- (Math/expm1 (- (Math/exp (- (- (* z (/ Math/PI (Math/sqrt 6)))) 0.57721566))))))))

(defn shuffles
  "The query with its instructions in random order, `n` times. Always the
  same ones, so that searching again gives the same answer."
  [^ints codes n]
  (let [random (java.util.Random. (java.util.Arrays/hashCode codes))
        order (java.util.ArrayList. ^java.util.Collection (vec codes))]
    (vec (repeatedly n #(do (java.util.Collections/shuffle order random) (int-array order))))))

(defn e-value-shuffled
  "As `e-value`, but judged by what the shuffled queries scored against the
  same routine."
  [shuffled-scores size score]
  (let [{:keys [a spread]} (line (map #(vector 0 %) shuffled-scores))]
    (e-value {:a a :b 0 :spread spread} size [0 score])))
