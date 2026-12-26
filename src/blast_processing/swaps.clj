(ns blast-processing.swaps
  "Counting which instructions stand in for which, in related routines. The
  counts are what blast-processing.matrix makes scores from.

  It follows the way BLOSUM was made, with changes to suit code:

  1. Compare every routine with every other.
  2. Keep the pairs that are clearly related, and join them into families.
     Clearly means long, nearly the whole of the shorter one, varied, and at
     least 70% the same. It has to be strict: programmers everywhere used the
     same idioms, so routines with nothing to do with each other often look a
     little alike.
  3. Compare everyone in a family with everyone else. That brings in more
     distant relatives, which we'd never have trusted by themselves.
  4. Put near-copies (90% the same or more) in a group, and count a group as
     one. Otherwise a routine copied into ten places would count for far more
     than one that wasn't.
  5. Count what lines up with what, between groups."
  (:require [blast-processing.fast-align :as fast]
            [blast-processing.matrix :as matrix]))

(def shortest 12)
(def family-likeness 0.7)
(def copy-likeness 0.9)

(defn starting-score
  "Scores to begin with, before there are any learned ones. They're made up,
  but only have to be good enough to line up close relatives."
  [[m1 a1 p1 :as x] [m2 a2 p2 :as y]]
  (let [chip? #{:picture :controller :sound}]
    (cond (and (or (chip? p1) (chip? p2)) (not= p1 p2)) -5
          (= m1 m2) (cond (or (= x y) (and (= p1 p2) (not-any? #{:imm} [a1 a2]))) (if (chip? p1) 9 5)
                          :else 2)
          (and (matrix/group m1) (= (matrix/group m1) (matrix/group m2))) 0
          :else -4)))

(def starting-gap 5)

(defn table
  "Scores as fast-align wants them, for a list of kinds."
  ^ints [kinds score]
  (int-array (for [x kinds y kinds] (score x y))))

(defn prepare
  "Routines ready to compare: {:kinds :routines}, each routine with :codes,
  its instructions as numbers (places in :kinds), and where they are in the
  ROM: :order in order, and :places as a set."
  [games least]
  (let [routines (for [g games r (:routines g) :when (>= (count (:listing r)) least)]
                   (assoc r :kinds (mapv matrix/kind (:listing r))))
        kinds (vec (sort-by str (distinct (mapcat :kinds routines))))
        number (zipmap kinds (range))]
    {:kinds kinds
     :routines (mapv (fn [r] (-> r
                                 (assoc :codes (int-array (map number (:kinds r)))
                                        :order (mapv :prg-offset (:listing r))
                                        :places (set (map :prg-offset (:listing r))))
                                 (dissoc :listing :kinds)))
                     routines)}))

(defn overlap?
  "Do two routines have code in common, being partly the same place in the
  same ROM? A routine with two ways in is two routines, but not relatives."
  [a b]
  (and (= (:game a) (:game b)) (some (:places a) (:places b))))

(defn- variety
  "How varied some numbers are, in bits. Eight different ones is 3 bits."
  [xs]
  (let [n (double (count xs))]
    (- (reduce + (map #(let [p (/ % n)] (* p (/ (Math/log p) (Math/log 2)))) (vals (frequencies xs)))))))

(defn compare-pair
  "Line up routines `i` and `j`: {:i :j :lined-up :likeness :cover :variety}."
  [{:keys [routines kinds]} scores i j]
  (let [^ints a (:codes (routines i))
        ^ints b (:codes (routines j))
        pairs (fast/alignment a b scores (count kinds) starting-gap)
        lined-up (filterv (fn [[x y]] (and x y)) pairs)]
    {:i i :j j :lined-up lined-up
     :likeness (/ (count (filter (fn [[x y]] (= (aget a x) (aget b y))) lined-up)) (double (max 1 (count pairs))))
     :cover (/ (count lined-up) (double (min (alength a) (alength b))))
     :variety (variety (map #(aget a (first %)) lined-up))}))

(defn- close? [{:keys [lined-up likeness cover variety]}]
  (and (>= (count lined-up) shortest) (>= likeness family-likeness) (>= cover 0.8) (>= variety 3)))

(defn- candidates
  "Pairs worth lining up: ones that score well for their lengths."
  [{:keys [routines kinds]} scores]
  (let [n (count routines)
        longest (reduce max (map #(alength ^ints (:codes %)) routines))]
    (->> (range n)
         (pmap (fn [i]
                 (let [a (:codes (routines i)), row (int-array (inc longest))
                       size #(Math/log (alength ^ints %))]
                   (filterv (fn [[_ j]]
                              (let [b (:codes (routines j))]
                                (and (>= (fast/score a b scores (count kinds) starting-gap row)
                                         (+ 28 (* 4 (+ (size a) (size b)))))
                                     (not (overlap? (routines i) (routines j))))))
                            (map #(vector i %) (range (inc i) n))))))
         (apply concat))))

(defn join
  "Join up `items` by `links` ([a b] pairs): {item its-group}."
  [items links]
  (let [parent (java.util.HashMap.)
        root (fn [x] (loop [x x] (let [p (.getOrDefault parent x x)] (if (= p x) x (recur p)))))]
    (doseq [[a b] links] (.put parent (root a) (root b)))
    (into {} (map (juxt identity root)) items)))

(defn families
  "The families in `prepared` routines: [{:members [i ...] :pairs [...]}],
  with a compare-pair for every two members."
  [{:keys [routines kinds] :as prepared}]
  (let [scores (table kinds starting-score)
        close (->> (candidates prepared scores)
                   (partition-all 200)
                   (pmap (fn [chunk] (filterv close? (map (fn [[i j]] (compare-pair prepared scores i j)) chunk))))
                   (apply concat))
        family (join (distinct (mapcat (juxt :i :j) close)) (map (juxt :i :j) close))]
    (vec (pmap (fn [members]
                 (let [members (vec (sort members))]
                   {:members members
                    :pairs (vec (for [i members j members
                                      :when (and (< i j) (not (overlap? (routines i) (routines j))))
                                      :let [pair (compare-pair prepared scores i j)]
                                      :when (>= (:cover pair) 0.6)]
                                  pair))}))
               (sort-by first (map sort (vals (group-by family (keys family)))))))))

(defn count-swaps
  "{[kind kind] count} from the families, using the routines `keep?` allows.
  Each pair of groups counts once, however many near-copies are in them, and
  a family with many groups counts in proportion to its size."
  [{:keys [routines kinds]} families keep?]
  (let [n (count kinds)
        counts (double-array (* n n))]
    (doseq [{:keys [members pairs]} families
            :let [members (filterv #(keep? (routines %)) members)
                  mine? (set members)
                  pairs (filter #(and (mine? (:i %)) (mine? (:j %))) pairs)
                  group (join members
                              (concat (for [p pairs :when (>= (:likeness p) copy-likeness)] [(:i p) (:j p)])
                                      (for [i members j members
                                            :when (and (< i j) (overlap? (routines i) (routines j)))] [i j])))
                  size (frequencies (vals group))]
            {:keys [i j lined-up]} pairs
            :when (not= (group i) (group j))
            :let [weight (/ 0.5 (* (size (group i)) (size (group j)) (dec (count size))))
                  ^ints a (:codes (routines i))
                  ^ints b (:codes (routines j))]
            [x y] lined-up
            :let [x (aget a x) y (aget b y)]
            at [(+ (* n x) y) (+ (* n y) x)]]
      (aset counts at (+ weight (aget counts at))))
    (into {} (for [x (range n) y (range n) :let [c (aget counts (+ (* n x) y))] :when (pos? c)]
               [[(kinds x) (kinds y)] c]))))

(defn background
  "{kind share}: how common each is, with every game counting the same."
  [{:keys [routines kinds]} keep?]
  (let [per-game (for [[_ rs] (group-by :game (filter keep? routines))
                       :let [;; an instruction in two routines counts once
                             codes (vals (into {} (for [r rs, pair (map vector (:order r) (:codes r))] pair)))
                             n (double (count codes))]]
                   (update-vals (frequencies codes) #(/ % n)))
        sums (apply merge-with + per-game)
        ;; a little for each, so that nothing is impossible
        shares (map #(+ 1e-4 (get sums % 0.0)) (range (count kinds)))
        total (reduce + shares)]
    (zipmap kinds (map #(/ % total) shares))))

(defn learn
  "Everything blast-processing.matrix needs, from the games in a collection."
  ([prepared families] (learn prepared families (constantly true)))
  ([prepared families keep?]
   {:background (background prepared keep?)
    :swaps (count-swaps prepared families keep?)}))
