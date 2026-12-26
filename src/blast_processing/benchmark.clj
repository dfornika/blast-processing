(ns blast-processing.benchmark
  "How well does BLAST find a routine we know is there?

  Games built with the same library have routines with the same names, and
  their builds say where each one is. So take each named routine, search the
  other games for it, and see if the best hit has the same name. (It's not
  a perfect answer key: two games can each have a `move-player` that does
  something of its own.)"
  (:require [blast-processing.align :as align]
            [blast-processing.blast :as blast]
            [blast-processing.formats :as formats]
            [blast-processing.search :as search]
            [blast-processing.spelling :as spelling]))

(def shortest
  "Routines with fewer instructions than this are too short to tell apart."
  8)

(defn- best-blast-hits
  "{[query-id game] hit}, the highest-scoring hit in each game."
  [hits game-of]
  (reduce (fn [best {:keys [query subject bits] :as hit}]
            (update best [query (game-of subject)]
                    #(if (and % (>= (:bits %) bits)) % hit)))
          {} hits))

(defn- shuffled-fasta
  "The same routines with their letters in random order: nothing here is
  related to anything, so any hit is chance."
  [routines]
  (let [random (java.util.Random. 1)]
    (apply str (for [{:keys [id listing]} routines]
                 (let [letters (java.util.ArrayList. ^java.util.Collection (vec (spelling/protein listing)))]
                   (java.util.Collections/shuffle letters random)
                   (formats/fasta-entry (str "shuffled|" id) "" letters))))))

(def settings
  [["as it comes" []]
   ["no composition adjustment" ["-comp_based_stats" "0"]]
   ["short-query settings" ["-task" "blastp-short" "-comp_based_stats" "0"]]])

(defn- our-search
  "How our own search does. It judges a match by the routines around it, so
  it searches all the games together, like BLAST here."
  [everything searches right?]
  (let [best (reduce (fn [best {:keys [query found evalue] :as hit}]
                       (update best [(:id query) (:game found)]
                               #(if (and % (<= (or (:evalue %) 1e9) (or evalue 1e9))) % hit)))
                     {} (search/search (distinct (map :q searches)) everything 10))
        hit (fn [{:keys [q game]}] (best [(:id q) game]))
        strong? #(and % (:evalue %) (<= (:evalue %) 1e-3))
        shuffled (for [r everything]
                   (let [l (java.util.ArrayList. ^java.util.Collection (:listing r))]
                     (java.util.Collections/shuffle l (java.util.Random. 1))
                     (assoc r :id (str "shuffled|" (:id r)) :listing (vec l))))
        chance (search/search shuffled everything 1e-3)
        with-answer (filter :answer searches)
        no-answer (remove :answer searches)]
    {:method "our search, with learned scores"
     :right (count (filter #(right? % (:found (hit %))) with-answer))
     :right-strong (count (filter #(and (strong? (hit %)) (right? % (:found (hit %)))) with-answer))
     :strong-without-answer (count (filter (comp strong? hit) no-answer))
     :no-answer (count no-answer)
     :shuffled-strong (count (distinct (map (comp :id :query) (filter :evalue chance))))
     :shuffled (count everything)}))

(defn run
  "`games` is a list of {:rom :routines}. Returns
  {:searches :with-answer :identical :methods [{:method :right ...}]}."
  [games bin]
  (let [games (vec (for [{:keys [rom routines]} games]
                     {:id (:id rom)
                      :routines (vec (for [r routines :when (>= (count (:listing r)) shortest)]
                                       (assoc r
                                              :game (:id rom)
                                              :tokens (mapv align/token (:listing r))
                                              :code (mapcat :bytes (:listing r)))))}))
        everything (mapcat :routines games)
        by-id (into {} (map (juxt :id identity)) everything)
        queries (filter :name everything)
        searches (for [q queries g games :when (not= (:game q) (:id g))]
                   {:q q :game (:id g) :routines (:routines g)
                    :answer (first (filter #(= (:name q) (:name %)) (:routines g)))})
        with-answer (filter :answer searches)
        no-answer (remove :answer searches)
        fasta (formats/protein-fasta everything)
        right? (fn [{:keys [q]} found] (= (:name q) (:name found)))]
    {:games (for [g games] [(:id g) (count (:routines g)) (count (filter :name (:routines g)))])
     :searches (count searches)
     :with-answer (count with-answer)
     :identical (count (filter #(= (:code (:q %)) (:code (:answer %))) with-answer))
     :methods
     (vec
      (list*
       (our-search everything searches right?)
       {:method "alignment made for 6502"
        :right (count (filter true?
                              (pmap (fn [{:keys [q routines] :as s}]
                                      (right? s (apply max-key #(align/similarity (:tokens q) (:tokens %)) routines)))
                                    with-answer)))}
       (for [[method options] settings]
         (let [best (best-blast-hits (apply blast/search bin fasta fasta "-evalue" "10" options)
                                     (comp :game by-id))
               hit (fn [{:keys [q game]}] (best [(:id q) game]))
               chance (apply blast/search bin (shuffled-fasta everything) fasta "-evalue" "10" options)
               strong? #(and % (<= (:evalue %) 1e-3))]
           {:method (str "blastp, " method)
            :right (count (filter #(right? % (by-id (:subject (hit %)))) with-answer))
            :right-strong (count (filter #(and (strong? (hit %)) (right? % (by-id (:subject (hit %))))) with-answer))
            :strong-without-answer (count (filter (comp strong? hit) no-answer))
            :no-answer (count no-answer)
            :shuffled-strong (count (distinct (map :query (filter strong? chance))))
            :shuffled (count everything)
            :misses (distinct (for [s with-answer
                                    :let [found (by-id (:subject (hit s)))]
                                    :when (not (right? s found))]
                                [(:name (:q s)) (:name found)]))}))))}))
