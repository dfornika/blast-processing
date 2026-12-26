(ns blast-processing.tree-test
  (:require [blast-processing.tree :as tree]
            [clojure.test :refer [deftest is testing]]))

(defn- leaves [{:keys [name children]}] (if name #{name} (into #{} (mapcat leaves) children)))
(defn- clades [t] (into #{(leaves t)} (mapcat clades) (:children t)))
(defn- depths
  "{name distance-from-root}"
  [{:keys [name length children]}]
  (if name {name length} (update-vals (into {} (map depths) children) #(+ length %))))

(deftest a-known-tree
  ;; ((a:1, b:4):1, (c:2, d:2):1), where b changed quickly
  (let [d {#{"a" "b"} 5 #{"a" "c"} 5 #{"a" "d"} 5 #{"b" "c"} 8 #{"b" "d"} 8 #{"c" "d"} 4}
        t (tree/neighbour-joining ["a" "b" "c" "d"] (fn [x y] (d #{x y})))]
    (testing "fast-changing b is still a's relative"
      (is (contains? (clades t) #{"c" "d"})))
    (testing "the root is halfway between the furthest two"
      (is (= [4.0 4.0] (map #(double (/ (Math/round (* 1000 %)) 1000)) (map (depths t) ["b" "c"])))))))

(deftest twins
  (is (= #{"a" "b" "c"} (leaves (tree/neighbour-joining ["a" "b" "c"] (fn [x y] (if (= #{x y} #{"a" "b"}) 0 1)))))))
