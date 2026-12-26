(ns blast-processing.race
  "Are the learned scores any good? A race against other ways of scoring.

  The question: given a short stretch of a routine, can the scores find its
  distant relative among thousands of routines by other companies? Those are
  real code, full of the same idioms, so it's harder than telling a routine
  from shuffled instructions.

  To keep it fair, the scores in each heat are learned without any games
  from the company being tested. Relatives come from families, and a family
  is joined up by its close members, so many of these pairs were never
  matched directly. They were lined up with the made-up starting scores,
  though, which gives those a small advantage."
  (:require [blast-processing.fast-align :as fast]
            [blast-processing.matrix :as matrix]
            [blast-processing.swaps :as swaps]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def companies
  "Games that share code because the same people made them, or because of
  who published them. A game that isn't here is on its own."
  {"castlevania-3" :konami "super-c" :konami "contra-force" :konami "yie-ar-kung-fu" :konami
   ;; not all Namco's own, but their sound code is related
   "battle-city" :namco "mappy" :namco "pac-man" :namco "son-son" :namco "nuts-milk" :namco
   "double-dragon-ii" :technos "kunio-kun-no-nekketsu-soccer-league" :technos
   "tennis" :nintendo "excitebike" :nintendo "ice-climber" :nintendo
   "the-legend-of-zelda" :nintendo "dr-mario" :nintendo})

(defn- company [routine] (get companies (:game routine) (:game routine)))

(defn- shuffled [xs seed]
  (let [l (java.util.ArrayList. ^java.util.Collection (vec xs))]
    (java.util.Collections/shuffle l (java.util.Random. seed))
    (vec l)))

(defn relatives
  "Pairs to find: less than 80% the same, both by one company, and no more
  than 4 from a family."
  [{:keys [routines]} families]
  (vec (for [{:keys [pairs]} families
             pair (take 4 (shuffled (filter #(and (< (:likeness %) 0.8)
                                                  (= (company (routines (:i %))) (company (routines (:j %)))))
                                            pairs)
                                    1))]
         pair)))

(defn- stretch
  "`length` instructions from the part of routine i that lines up with j."
  ^ints [{:keys [routines]} {:keys [i lined-up]} length seed]
  (let [from (first (first lined-up))
        to (inc (first (peek lined-up)))
        length (min length (- to from))
        start (+ from (.nextInt (java.util.Random. seed) (int (inc (- to from length)))))]
    (java.util.Arrays/copyOfRange ^ints (:codes (routines i)) (int start) (int (+ start length)))))

(defn- growth
  "Longer routines score higher by chance. This is how much, for each unit of
  log length, measured on routines from different companies."
  [{:keys [routines kinds] :as prepared} scores gap]
  (let [random (java.util.Random. 7)
        pick #(.nextInt random (count routines))
        longest (reduce max (map #(alength ^ints (:codes %)) routines))
        points (->> (repeatedly 6000 #(vector (pick) (pick)))
                    (remove (fn [[i j]] (= (company (routines i)) (company (routines j)))))
                    (partition-all 500)
                    (pmap (fn [pairs]
                            (let [row (int-array (inc longest))]
                              (mapv (fn [[i j]]
                                      (let [a ^ints (:codes (routines i)), b ^ints (:codes (routines j))
                                            whole {:i i :lined-up [[0] [(dec (alength a))]]}]
                                        [(Math/log (alength b))
                                         (fast/score (stretch prepared whole 20 i) b scores (count kinds) gap row)]))
                                    pairs))))
                    (apply concat))
        mean #(/ (reduce + %) (double (count %)))
        mx (mean (map first points)), my (mean (map second points))]
    (/ (reduce + (map (fn [[x y]] (* (- x mx) (- y my))) points))
       (reduce + (map (fn [[x _]] (* (- x mx) (- x mx))) points)))))

(defn- found?
  "Does the relative outscore every routine by any other company?"
  [{:keys [routines kinds]} scores gap slope ^ints query {:keys [i j]}]
  (let [longest (reduce max (map #(alength ^ints (:codes %)) routines))
        row (int-array (inc longest))
        score (fn [r] (- (fast/score query (:codes r) scores (count kinds) gap row)
                         (* slope (Math/log (alength ^ints (:codes r))))))
        target (score (routines j))
        ours (company (routines i))]
    (not-any? #(and (not= ours (company %)) (>= (score %) target)) routines)))

(defn- heat
  "How many of `pairs` are found, trying three stretches of each."
  [prepared scores gap pairs length]
  (let [slope (growth prepared scores gap)]
    (count (filter true? (pmap (fn [[pair seed]]
                                 (found? prepared scores gap slope (stretch prepared pair length seed) pair))
                               (for [pair pairs, s [1 2 3]] [pair (+ s (* 10 (:i pair)) (:j pair))]))))))

(defn- read-matrix
  "A matrix file in BLAST's layout: {[letter letter] score}."
  [file]
  (let [[head & rows] (remove #(str/starts-with? % "#") (str/split-lines (slurp (io/file file))))
        cells #(str/split (str/trim %) #"\s+")]
    (into {} (for [row rows, :let [[x & values] (cells row)]
                   [y value] (map vector (cells head) values)]
               [[(first x) (first y)] (parse-long value)]))))

(defn run
  "`blosum` is a file with BLOSUM62 in it, or nil. Returns {:tries n
  :results [[length [[name found] ...]] ...]}."
  [prepared families blosum]
  (let [{:keys [kinds routines]} prepared
        by-company (group-by #(company (routines (:i %))) (relatives prepared families))
        always (fn [score] (constantly (swaps/table kinds score)))
        letters (fn [scores] (fn [x y] (scores [(matrix/our-letters x) (matrix/our-letters y)])))
        counts (memoize (fn [c] (swaps/learn prepared families #(not= c (company %)))))
        entrants (cond-> [["same or not" (always #(if (= %1 %2) 5 -4)) 5]
                          ["our made-up scores" (always swaps/starting-score) 4]
                          ["learned" (memoize #(swaps/table kinds (comp (matrix/scores (counts %)) vector))) 8]
                          ["learned, as letters" (memoize #(swaps/table kinds (letters (matrix/letter-scores (counts %) matrix/our-letters)))) 8]]
                   blosum (conj ["BLOSUM62, on our letters" (always (letters (read-matrix blosum))) 6]))]
    {:tries (* 3 (reduce + (map count (vals by-company))))
     :results (vec (for [length [10 15 25]]
                     [length (vec (for [[name scores-for gap] entrants]
                                    [name (reduce + (for [[c pairs] by-company]
                                                      (heat prepared (scores-for c) gap pairs length)))]))]))}))
