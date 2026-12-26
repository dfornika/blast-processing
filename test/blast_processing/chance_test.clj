(ns blast-processing.chance-test
  (:require [blast-processing.chance :as chance]
            [clojure.test :refer [deftest is testing]]))

(deftest masking
  (let [mask #(vec (chance/mask (int-array %) 99))]
    (is (= [1 2 3 4 5 6 7 8 9] (mask [1 2 3 4 5 6 7 8 9])))
    (testing "two copies count, and no more"
      (is (= [1 2 3 4 5 1 2 3 4 5] (mask [1 2 3 4 5 1 2 3 4 5])))
      (is (= [1 2 3 4 5 1 2 3 4 5 99 99 99 99 99 7] (mask [1 2 3 4 5 1 2 3 4 5 1 2 3 4 5 7]))))
    (testing "a few the same in a row are left alone, like shifting by four"
      (is (= [6 6 6 6 7] (mask [6 6 6 6 7])))
      (is (= [6 6 6 6 99 99] (mask [6 6 6 6 6 6]))))))

(deftest what-is-usual
  (let [random (java.util.Random. 1)
        points (vec (repeatedly 1000 #(let [x (* 5 (.nextDouble random))] [x (+ 10 (* 3 x) (.nextGaussian random))])))
        usual (chance/usual 3 points)]
    (is (< 2.8 (:b usual) 3.2))
    (testing "relatives don't spoil it"
      (is (= usual (chance/usual 3 (into points (repeat 20 [3 500]))))))
    (testing "an ordinary score is no surprise, and a high one is"
      (is (> (chance/e-value usual 1000 [3 19]) 100))
      (is (< (chance/e-value usual 1000 [3 40]) 1e-6)))
    (testing "a bigger collection has more room for luck"
      (is (> (chance/e-value usual 2000 [3 25]) (chance/e-value usual 1000 [3 25]))))))

(deftest shuffling
  (let [codes (int-array (range 20))
        shuffled (chance/shuffles codes 5)]
    (is (= (map vec shuffled) (map vec (chance/shuffles codes 5))) "the same every time")
    (is (= 5 (count (distinct (map vec shuffled)))))
    (is (every? #(= (range 20) (sort %)) shuffled)))
  (is (> (chance/e-value-shuffled [10 12 11 9 13] 100 12) 10))
  (is (< (chance/e-value-shuffled [10 12 11 9 13] 100 40) 1e-6)))
