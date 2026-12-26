(ns blast-processing.search
  "Where else does this subroutine appear?

  Every routine in the collection is lined up with it, using the scores in
  blast-processing.matrix, and blast-processing.chance says which matches are
  too good to be luck. BLAST isn't needed: it saves time by skipping most of
  the work, and there's little enough here to do it all.

  Short routines are a problem, as there's too little to go on. So copies
  with exactly the same instructions are looked for separately, and always
  count."
  (:require [blast-processing.chance :as chance]
            [blast-processing.fast-align :as fast]
            [blast-processing.matrix :as matrix]
            [blast-processing.spelling :as spelling]
            [blast-processing.swaps :as swaps]
            [clojure.string :as str]
            [zeropage.disasm :as disasm]))

(def shortest
  "Routines with fewer instructions than this only match exact copies."
  8)

(def gap
  "What leaving out an instruction costs, in the same units as the scores."
  8)

(defn- long-enough? [routine] (>= (count (:listing routine)) shortest))

(defn- code [routine] (mapcat :bytes (:listing routine)))

(defn- shape
  "An instruction with only its address or constant taken out. Pickier than
  a kind: hardware registers stay as they are."
  [{:keys [operand] :as instruction}]
  [(matrix/kind instruction)
   (when (spelling/hardware instruction) (if (< operand 0x4000) (bit-and operand 7) operand))])

(defn shapes
  "A routine as the shapes of its instructions."
  [routine] (mapv shape (:listing routine)))

(defn pick
  "The routines `text` asks for: GAME for all of a game's, or GAME:ROUTINE
  for one, by its name or its place in the ROM (as in hopper:00010)."
  [games text]
  (let [[id wanted] (str/split text #"[:|]" 2)
        game (or (first (filter #(= id (:id %)) games))
                 (throw (ex-info (str "There's no game called " id " in the collection.") {})))
        routines (:routines game)]
    (if-not wanted
      routines
      (or (seq (filter #(= wanted (:name %)) routines))
          (seq (filter #(= (str id "|" (str/upper-case wanted)) (:id %)) routines))
          (throw (ex-info (str id " has no routine called " wanted ".") {}))))))

(def ^:private score-kinds (delay (matrix/scorer (matrix/learned))))

(defn- score-shapes
  "The learned scores don't tell one hardware register from another. Here,
  the same instruction on another register scores like the same instruction
  somewhere else altogether. Otherwise, a routine that sets up one register
  after another would match any that does, in any order."
  [[x register-x] [y register-y]]
  (if (and (= x y) (not= register-x register-y))
    (@score-kinds x (assoc x 2 :another-register))
    (@score-kinds x y)))

(defn prepare
  "Routines ready to search: {:shapes :scores :routines}. Each routine has
  :codes, the shapes of its instructions as numbers, :masked, the same with repeats blanked
  out, and :log-length, how long it is without them."
  [routines]
  (let [all (vec (distinct (mapcat shapes routines)))
        number (zipmap all (range))
        blank (count all)]
    {:shapes (conj all nil)
     :scores (swaps/table (conj all nil) (fn [x y] (if (and x y) (score-shapes x y) 0)))
     :routines (vec (pmap (fn [r]
                            (let [codes (int-array (map number (shapes r)))
                                  masked (chance/mask codes blank)]
                              (assoc r :codes codes :masked masked :shapes (shapes r)
                                     :log-length (Math/log (max 4 (count (remove #{blank} masked)))))))
                          routines))}))

(defn- compare-routines
  "A hit: how `found` compares with `query`."
  [{:keys [shapes scores]} query found evalue]
  (let [a (:shapes query)
        b (:shapes found)
        pairs (fast/alignment (:codes query) (:codes found) scores (count shapes) gap)]
    {:query query :found found :evalue evalue :pairs pairs
     :same (count (filter (fn [[i j]] (and i j (= (a i) (b j)))) pairs))
     :lined-up (count pairs)
     :lengths [(count a) (count b)]
     :kind (cond (= (code query) (code found)) :same-bytes
                 (= a b) :same-instructions
                 :else :related)}))

(defn- e-values
  "{subject-id evalue} for those at or under `limit`. A match has to be
  better than chance by both of the ways in blast-processing.chance, and
  gets the worse E-value of the two."
  [{:keys [shapes scores]} query subjects limit]
  (let [longest (reduce max 0 (map #(alength ^ints (:masked %)) subjects))
        row (int-array (inc longest))
        score (fn [codes subject] (fast/score codes (:masked subject) scores (count shapes) gap row))
        points (mapv (fn [s] [(:log-length s) (score (:masked query) s)]) subjects)
        usual (chance/usual (:log-length query) points)
        size (count subjects)
        shuffled (delay (chance/shuffles (:masked query) 50))]
    (into {} (keep (fn [[subject [_ s :as point]]]
                     (let [e (chance/e-value usual size point)]
                       (when (<= e limit)
                         (let [e (max e (chance/e-value-shuffled (map #(score % subject) @shuffled) size s))]
                           (when (<= e limit) [(:id subject) e]))))))
          (map vector subjects points))))

(defn- closest-first [hits]
  (sort-by (juxt #(.indexOf [:same-bytes :same-instructions :related] (:kind %))
                 #(or (:evalue %) ##Inf)
                 (comp - :same)
                 (comp :id :found))
           hits))

(defn search
  "Hits for each of `queries` among `subjects`, closest first. `evalue` is
  the most chance to allow: how many matches this good you'd expect from
  a collection this size if nothing in it was related."
  [queries subjects evalue]
  (let [prepared (prepare (vals (into {} (map (juxt :id identity)) (concat queries subjects))))
        by-id (into {} (map (juxt :id identity)) (:routines prepared))
        subjects (mapv (comp by-id :id) subjects)
        long-subjects (filterv long-enough? subjects)
        by-shapes (group-by :shapes subjects)]
    (->> queries
         (pmap (fn [{:keys [id]}]
                 (let [query (by-id id)
                       close (when (long-enough? query) (e-values prepared query long-subjects evalue))]
                   (closest-first
                    (for [found (-> (set (keys close))
                                    (into (map :id) (by-shapes (:shapes query)))
                                    (disj id))]
                      (compare-routines prepared query (by-id found) (get close found)))))))
         (apply concat)
         vec)))

;; ---------------------------------------------------------------------------
;; Saying what was found

(defn label [{:keys [id name]}]
  (str (str/replace id "|" ":") (when name (str " " name))))

(defn describe
  "A hit in a few words. \"15 of 15 the same (of 16 and 74)\" is a stretch of
  15 instructions, all the same, in routines of 16 and 74: code that was
  pasted into something bigger. No E-value means it's an exact copy too short
  or repetitive to be sure of."
  [{:keys [kind same lined-up lengths evalue]}]
  (str (case kind
         :same-bytes "same bytes"
         :same-instructions "same instructions"
         :related (format "%d of %d the same (of %d and %d)" same lined-up (first lengths) (second lengths)))
       (when evalue (format ", E = %.0e" evalue))))

(defn side-by-side
  "The two routines lined up. `names` is {game {cpu-address name}}, for the
  routines they call. In the middle, = is the same instruction exactly,
  and ~ the same but for an address or a constant."
  [{:keys [query found pairs]} names]
  (let [text (fn [routine i]
               (when i
                 (let [instruction (nth (:listing routine) i)
                       named (when (#{:jsr :jmp} (:mnemonic instruction)) (names (:game routine)))]
                   (format "%04X  %s" (:addr instruction)
                           (disasm/text instruction (fn [_ address] (get named address)))))))
        a (:shapes query)
        b (:shapes found)
        mark (fn [i j]
               (cond (not (and i j)) " "
                     (= (:bytes (nth (:listing query) i)) (:bytes (nth (:listing found) j))) "="
                     (= (a i) (b j)) "~"
                     :else " "))
        left-out (fn [n where] (when (pos? n) (str n " more " where)))
        ends (fn [side routine]
               (let [used (keep side pairs)]
                 [(left-out (or (first used) 0) "before")
                  (left-out (if (seq used) (- (count (:listing routine)) (last used) 1) 0) "after")]))
        [before-a after-a] (ends first query)
        [before-b after-b] (ends second found)
        line (fn [l m r] (str/trimr (format "  %-34s %s  %s" (or l "") m (or r ""))))]
    (concat
     [(line (label query) " " (label found))]
     (when (or before-a before-b) [(line before-a " " before-b)])
     (for [[i j] pairs] (line (text query i) (mark i j) (text found j)))
     (when (or after-a after-b) [(line after-a " " after-b)]))))
