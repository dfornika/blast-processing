(ns blast-processing.search
  "Where else does this subroutine appear?

  It takes two steps. BLAST goes through the whole collection quickly and
  picks out the likely relatives. Then our own alignment, which is slower
  but sees whole instructions, lines each one up with the original.

  That misses two kinds of relative, so each gets a look of its own:

  - Short routines. With so few letters, a match could be chance. Copies
    with exactly the same instructions always count.
  - Repetitive routines, like one that writes to every sound register in
    turn. BLAST plays down matches between sequences made of the same few
    letters. Told not to, it finds these, and a lot of nonsense too, so our
    own alignment has to agree (see `alike-enough`). They have no E-value,
    as BLAST's can't be trusted there."
  (:require [blast-processing.align :as align]
            [blast-processing.blast :as blast]
            [blast-processing.formats :as formats]
            [clojure.string :as str]
            [zeropage.disasm :as disasm]))

(def shortest
  "BLAST isn't given routines with fewer instructions than this."
  8)

(def alike-enough
  "How alike (align/similarity) two routines have to be when only the less
  cautious search found them.

  Measured on 252 routines from 12 games, and 2,520 shuffled ones. At 0.6
  it adds 18 pairs, like the routines that switch the sound chip on in
  three games by one author. No shuffled routine matched any but the one it
  was made from. Just below, at 0.56, come routines that only share a
  style, like one game's title-enter and another's game-over-enter."
  0.6)

(defn- long-enough? [routine] (>= (count (:listing routine)) shortest))

(defn- code [routine] (mapcat :bytes (:listing routine)))
(defn- tokens [routine] (mapv align/token (:listing routine)))

(defn- shapes
  "A routine's instructions with only the addresses and constants taken
  out. Pickier than tokens: LDA $C020 and LDA $C020,X are different."
  [routine]
  (mapv (juxt align/token :mode) (:listing routine)))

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

(defn- blast-hits
  "{[query-id subject-id] evalue}, with the best where BLAST found several
  matching parts. `options` are more arguments for blastp."
  [bin queries subjects evalue & options]
  (if (and (seq queries) (seq subjects))
    (reduce (fn [best {:keys [query subject evalue]}]
              (update best [query subject] (fnil min ##Inf) evalue))
            {}
            (apply blast/search bin (formats/protein-fasta queries) (formats/protein-fasta subjects)
                   "-evalue" (str evalue) options))
    {}))

(defn- repetitive-hits
  "[query-id subject-id] pairs that BLAST finds only when it's told not to
  allow for repetitive sequences, and that our own alignment agrees with."
  [bin queries subjects evalue]
  (let [tokens-of (into {} (map (fn [r] [(:id r) (delay (tokens r))])) (concat queries subjects))]
    (->> (keys (blast-hits bin queries subjects evalue "-comp_based_stats" "0"))
         (pmap (fn [[q s :as pair]]
                 (when (align/alike? @(tokens-of q) @(tokens-of s) alike-enough) pair)))
         (remove nil?))))

(defn- compare-routines
  "A hit: how `found` compares with `query`."
  [query found evalue]
  (let [a (shapes query)
        b (shapes found)
        pairs (align/alignment (tokens query) (tokens found))]
    {:query query :found found :evalue evalue :pairs pairs
     :same (count (filter (fn [[i j]] (and i j (= (a i) (b j)))) pairs))
     :lined-up (count pairs)
     :lengths [(count a) (count b)]
     :kind (cond (= (code query) (code found)) :same-bytes
                 (= a b) :same-instructions
                 :else :related)}))

(defn- convincing?
  "A match without an E-value has nothing else to vouch for it, so enough of
  its instructions have to be the same, addressing modes and all. (The
  alignment's score overlooks those: INC $20 and INC $0320 look alike.)"
  [{:keys [kind evalue same lengths]}]
  (or evalue
      (not= :related kind)
      (>= same (* alike-enough (apply max lengths)))))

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
  [bin queries subjects evalue]
  (let [by-id (into {} (map (juxt :id identity)) subjects)
        by-shapes (group-by shapes subjects)
        long-queries (filter long-enough? queries)
        long-subjects (filter long-enough? subjects)
        repetitive (future (doall (repetitive-hits bin long-queries long-subjects evalue)))
        blast (blast-hits bin long-queries long-subjects evalue)
        related (reduce (fn [m [q s]] (update m q (fnil conj #{}) s)) {} (concat (keys blast) @repetitive))]
    (->> queries
         (pmap (fn [{:keys [id] :as query}]
                 (closest-first
                  (for [found (-> (get related id #{})
                                  (into (map :id) (by-shapes (shapes query)))
                                  (disj id))
                        :let [hit (compare-routines query (by-id found) (blast [id found]))]
                        :when (convincing? hit)]
                    hit))))
         (apply concat)
         vec)))

;; ---------------------------------------------------------------------------
;; Saying what was found

(defn label [{:keys [id name]}]
  (str (str/replace id "|" ":") (when name (str " " name))))

(defn describe
  "A hit in a few words. \"15 of 15 the same (of 16 and 74)\" is a stretch of
  15 instructions, all the same, in routines of 16 and 74: code that was
  pasted into something bigger. No E-value means BLAST couldn't vouch for it:
  the routine is short, or repetitive."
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
        a (shapes query)
        b (shapes found)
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
