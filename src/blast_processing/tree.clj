(ns blast-processing.tree
  "Family trees from distances, by neighbour joining (Saitou and Nei, 1987).

  It repeatedly joins the two that are closest, allowing for how far each is
  from everyone else, so a branch that changed quickly isn't mistaken for a
  distant relative. That gives a tree with no root. We put the root halfway
  between the two that are furthest apart.")

(defn- join-all
  "The unrooted tree, as edges: {node {node length}}."
  [names distance]
  (loop [nodes (vec names)
         d (into {} (for [a names b names :when (not= a b)] [[a b] (double (distance a b))]))
         edges {}
         n 0]
    (let [link (fn [edges a b length]
                 (-> edges (assoc-in [a b] (max 0.0 length)) (assoc-in [b a] (max 0.0 length))))]
      (if (<= (count nodes) 2)
        (let [[a b] nodes] (if b (link edges a b (d [a b])) edges))
        (let [r (into {} (for [a nodes] [a (reduce + (for [b nodes :when (not= a b)] (d [a b])))]))
              k (- (count nodes) 2)
              [a b] (apply min-key (fn [[a b]] (- (* k (d [a b])) (r a) (r b)))
                           (for [i (range (count nodes)) j (range i)] [(nodes j) (nodes i)]))
              u [:join n]
              to-a (+ (/ (d [a b]) 2) (/ (- (r a) (r b)) (* 2 k)))
              others (remove #{a b} nodes)]
          (recur (conj (vec others) u)
                 (into d (mapcat (fn [c] (let [x (/ (- (+ (d [a c]) (d [b c])) (d [a b])) 2)] [[[u c] x] [[c u] x]]))) others)
                 (-> edges (link a u to-a) (link b u (- (d [a b]) to-a)))
                 (inc n)))))))

(defn- path
  "The nodes from `a` to `b`."
  [edges a b]
  (loop [todo [[a]]]
    (let [p (peek todo) at (peek p)]
      (if (= at b)
        p
        (recur (into (pop todo) (for [next-node (keys (edges at)) :when (not= next-node (peek (pop p)))] (conj p next-node))))))))

(defn- hang
  "The part of the tree beyond `node`, seen from `from`."
  [edges from node length]
  (let [children (for [[next-node l] (sort-by (comp str key) (edges node)) :when (not= next-node from)]
                   (hang edges node next-node l))]
    (cond-> {:length length}
      (string? node) (assoc :name node)
      (seq children) (assoc :children (vec children)))))

(defn neighbour-joining
  "A rooted tree of `names`, given a function for the distance between two:
  {:name :length :children}."
  [names distance]
  (let [edges (join-all names distance)
        paths (for [a names b names :when (neg? (compare a b))] (path edges a b))
        length (fn [p] (reduce + (map (fn [a b] (get-in edges [a b])) p (rest p))))
        longest (apply max-key length paths)
        half (/ (length longest) 2)]
    (loop [[a b & more] longest, gone 0.0]
      (let [l (get-in edges [a b])]
        (if (or (>= (+ gone l) half) (empty? more))
          (let [to-a (- half gone)]
            {:length 0 :children [(hang edges b a to-a) (hang edges a b (- l to-a))]})
          (recur (cons b more) (+ gone l)))))))
