(ns blast-processing.matrix-test
  (:require [blast-processing.align :as align]
            [blast-processing.annotate-test :as sample]
            [blast-processing.fast-align :as fast]
            [blast-processing.matrix :as matrix]
            [blast-processing.spelling :as spelling]
            [blast-processing.swaps :as swaps]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(defn- about= [a b] (< (abs (- a b)) 1e-6))

(deftest kinds
  (is (= [[:lda :abs :picture] [:bpl :rel nil] [:lda :abx :rom] [:jmp :abs nil] [:sta :zp :ram] [:rts :imp nil]]
         (map matrix/kind (:listing sample/wait-routine))))
  (testing "our spelling depends only on the kind"
    (is (= (spelling/protein (:listing sample/wait-routine))
           (str/join (map (comp matrix/our-letters matrix/kind) (:listing sample/wait-routine))))))
  (is (= [:same :another-place :another-mode :opposite-branch :same-job-and-mode :same-job :unrelated]
         (map (partial apply matrix/relation)
              [[[:lda :abs :ram] [:lda :abs :ram]] [[:lda :abs :ram] [:lda :abs :picture]]
               [[:lda :abs :ram] [:lda :zp :ram]] [[:beq :rel nil] [:bne :rel nil]]
               [[:lda :imm nil] [:ldx :imm nil]] [[:lda :imm nil] [:ldx :zp :ram]] [[:lda :imm nil] [:rts :imp nil]]]))))

(deftest fast-alignment
  (let [scores (int-array (for [x (range 4) y (range 4)] (if (= x y) 5 -4)))
        a (int-array [0 1 2 3 0 1]), row (int-array 10)]
    (is (= 30 (fast/score a a scores 4 5 row)))
    (is (= 0 (fast/score (int-array [0]) (int-array [1]) scores 4 5 row)))
    (testing "with one missing"
      (is (= 20 (fast/score a (int-array [0 1 3 0 1]) scores 4 5 row)))
      (is (= [[0 0] [1 1] [2 nil] [3 2] [4 3] [5 4]] (fast/alignment a (int-array [0 1 3 0 1]) scores 4 5))))
    (testing "the same as the slow one"
      (let [tokens (mapv align/token (:listing sample/wait-routine))
            same (int-array (for [x (range 6) y (range 6)] (if (= x y) 5 -4)))]
        (is (= (align/alignment tokens (subvec tokens 2 5))
               (fast/alignment (int-array (range 6)) (int-array [2 3 4]) same 6 5)))))))

;; Made-up routines of numbers, each a kind by itself
(defn- prepared [& codes]
  {:kinds (mapv #(vector % :imp nil) [:nop :tax :tay :txa :tya :inx :iny :dex :dey :pha :pla :sec :clc :sei])
   :routines (vec (map-indexed (fn [i [game codes]] {:game game :codes (int-array codes)
                                                     :order (vec (range (count codes))) :places (set (range (count codes)))})
                               codes))})

(deftest families-and-counting
  (let [a (vec (concat (range 12) (range 12) (range 12)))
        b (assoc a 30 13)                     ; one different: a near-copy
        c (assoc a 1 13 6 13 13 13 18 13)     ; four different, or five from b
        games (prepared ["one" a] ["two" a] ["three" b] ["four" c] ["five" (reverse a)])
        [family :as families] (swaps/families games)
        swaps (swaps/count-swaps games families (constantly true))
        [k1 k6 k13] (map (:kinds games) [1 6 13])]
    (is (= [[0 1 2 3]] (map :members families)) "backwards isn't a relative")
    (is (= 6 (count (:pairs family))))
    (testing "the three near-copies count as one"
      (is (about= 36 (reduce + (vals swaps))) "one comparison of 36 instructions")
      (is (about= 1 (swaps [k1 k13])) "two swaps, half each way round")
      (is (= (swaps [k6 k13]) (swaps [k13 k6]))))
    (testing "leaving games out"
      (is (= {} (swaps/count-swaps games families #(not= "four" (:game %))))))
    (testing "how common each is"
      (let [shares (swaps/background games (constantly true))]
        (is (about= 1 (reduce + (vals shares))))
        (is (> (shares k1) (shares k13)))))))

(deftest two-ways-in-are-not-relatives
  (let [games (update (prepared ["one" (range 12)] ["one" (range 12)]) :routines vec)]
    (is (swaps/overlap? (first (:routines games)) (second (:routines games))))
    (is (= [] (swaps/families games)))))

(def counts
  "Two kinds of load that swap now and then, and a return that never does."
  (let [[x y z] [[:lda :zp :ram] [:lda :abs :ram] [:rts :imp nil]]]
    {:background {x 0.5 y 0.25 z 0.25}
     :swaps {[x x] 400.0 [y y] 160.0 [z z] 200.0 [x y] 40.0 [y x] 40.0}}))

(deftest scores
  (let [[x y z] (keys (:background counts))
        scores (matrix/scores counts)
        shares (matrix/shares counts)]
    (is (< 0.95 (reduce + (vals shares)) 1.05))
    (is (= (scores [x y]) (scores [y x])))
    (is (> (scores [z z]) 0 (scores [x y]) (scores [x z])))
    (testing "never seeing a swap means less when there's less to go on"
      (let [little (matrix/scores (update counts :swaps update-vals #(/ % 100)))]
        (is (< (scores [x z]) (little [x z]) 0))))
    (testing "letters add up the kinds behind them"
      (let [one-each (matrix/letter-scores counts {x \A y \B z \C})
            together (matrix/letter-scores counts {x \A y \A z \C})]
        (is (= (scores [x y]) (one-each [\A \B])))
        (is (= (scores [z z]) (together [\C \C])))
        (is (= #{[\A \A] [\A \C] [\C \A] [\C \C]} (set (keys together))))))))

(deftest spellings
  (let [letter-of (matrix/spelling-from {:lda \K [:lda :imm] \R [:lda :abs :picture] \W})]
    (is (= [\K \R \W \X] (map letter-of [[:lda :zp :ram] [:lda :imm nil] [:lda :abs :picture] [:rts :imp nil]])))))

(deftest what-comes-with-the-project
  (let [{:keys [background swaps] :as learned} (matrix/learned)
        text (matrix/as-text (matrix/letter-scores learned matrix/our-letters))]
    (is (about= 1 (Math/rint (* 1e3 (/ (reduce + (vals background)) 1e3)))))
    (is (every? (fn [[[x y] n]] (= n (swaps [y x]))) swaps))
    (testing "every letter scores best with itself"
      (let [scores (matrix/letter-scores learned matrix/our-letters)
            letters (distinct (map first (keys scores)))]
        (is (every? (fn [x] (every? #(> (scores [x x]) (scores [x %])) (remove #{x} letters))) letters))))
    (is (str/includes? text "\nW "))))
