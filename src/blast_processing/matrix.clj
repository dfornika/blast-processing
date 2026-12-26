(ns blast-processing.matrix
  "Scores for one instruction turning into another, learned from real games.

  BLOSUM62, the table BLAST uses, was made by lining up related proteins and
  counting how often each amino acid stood in for another. This does the
  same with 6502 instructions. The counting is in blast-processing.swaps;
  here the counts become scores.

  A score says how much more often two instructions line up in related code
  than they would by chance: log2(seen / chance), times 3 and rounded. So 0
  is just chance, and 3 is twice as often.

  The counts are for instructions as they are, not for letters, so scores for
  any spelling come from adding up the counts behind each letter
  (`letter-scores`).

  What's counted is a `kind` of instruction: [mnemonic mode place], where the
  place is what its address points at (:ram, :rom, or a chip: :picture,
  :controller, :sound), or nil if it has none. [:lda :abs :picture] and
  [:lda :abs :ram] have the same opcode, but do very different jobs."
  (:require [blast-processing.spelling :as spelling]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn kind [{:keys [mnemonic mode operand] :as instruction}]
  [mnemonic mode
   (cond (or (nil? operand) (#{:rel :imm} mode) (#{:jmp :jsr} mnemonic)) nil
         (spelling/hardware instruction) (spelling/hardware instruction)
         (>= operand 0x8000) :rom
         :else :ram)])

(def group
  "Instructions that do the same sort of job."
  (into {} (for [[g ms] {:load [:lda :ldx :ldy] :store [:sta :stx :sty]
                         :compare [:cmp :cpx :cpy :bit]
                         :branch [:bne :beq :bcc :bcs :bpl :bmi :bvc :bvs]
                         :count [:inx :iny :dex :dey :inc :dec]
                         :shift [:asl :lsr :rol :ror] :logic [:and :ora :eor]
                         :math [:adc :sbc] :copy [:tax :tay :txa :tya :tsx :txs]
                         :stack [:pha :pla :php :plp]}
                 m ms]
             [m g])))

(def ^:private opposites #{#{:beq :bne} #{:bcc :bcs} #{:bpl :bmi} #{:bvc :bvs}})

(defn relation
  "How two kinds of instruction are related, on paper."
  [[m1 a1 :as x] [m2 a2 :as y]]
  (cond (= x y) :same
        (= [m1 a1] [m2 a2]) :another-place
        (= m1 m2) :another-mode
        (opposites #{m1 m2}) :opposite-branch
        (and (group m1) (= (group m1) (group m2))) (if (= a1 a2) :same-job-and-mode :same-job)
        :else :unrelated))

;; ---------------------------------------------------------------------------
;; What was learned

(defn learned
  "The counts that come with the project: {:background {kind share}, :swaps
  {[kind kind] count}}, with each swap both ways round. See
  blast-processing.swaps for how they were made."
  []
  (edn/read-string (slurp (io/resource "blast_processing/swaps.edn"))))

(defn relation-odds
  "For each relation, how many times more often than chance it's seen. For
  :same it's how often an instruction stayed the same."
  [{:keys [background swaps]}]
  (let [total (reduce + (vals swaps))
        add (fn [m k v] (update m k (fnil + 0.0) v))
        seen (reduce (fn [m [[x y] n]] (add m (relation x y) (/ n total))) {} swaps)
        chance (reduce (fn [m [x y]] (add m (relation x y) (* (background x) (background y))))
                       {} (for [x (keys background) y (keys background)] [x y]))]
    (into {} (for [[r c] chance]
               ;; the small number is for a relation that's never seen
               [r (if (= r :same) (seen r 0.0) (/ (+ (seen r 0.0) 1e-5) (+ c 1e-5)))]))))

(def caution
  "How much evidence it takes to believe a swap's own count over what
  `relation-odds` expects of swaps like it. It's measured in how many times
  chance would have lined the two up. Most swaps are never seen; that means
  something for two common instructions, and very little for two rare ones."
  5)

(defn shares
  "{[kind kind] share}: how much of all lined-up code each pair makes up,
  allowing for how little we've seen of most of them."
  [{:keys [background swaps] :as counts}]
  (let [total (reduce + (vals swaps))
        odds (relation-odds counts)
        of-kind (reduce (fn [m [[x] n]] (update m x (fnil + 0.0) n)) {} swaps)]
    (into {} (for [[x px] background, [y py] background
                   :let [seen (get swaps [x y] 0.0)
                         chance (* px py total)]]
               [[x y]
                (if (= x y)
                  ;; how often this one stays the same, counting ten more
                  ;; that did what the average one does
                  (* px (/ (+ seen (* 10 (odds :same))) (+ (of-kind x 0.0) 10)))
                  (* px py (/ (+ seen (* caution (odds (relation x y)))) (+ chance caution))))]))))

(defn- log-odds [share chance]
  (Math/round (* 3 (/ (Math/log (/ share chance)) (Math/log 2)))))

(defn scores
  "{[kind kind] score}."
  [{:keys [background] :as counts}]
  (into {} (for [[[x y] share] (shares counts)]
             [[x y] (log-odds share (* (background x) (background y)))])))

(defn scorer
  "A function giving the score of any two kinds, even ones that weren't in
  the games the counts came from."
  [counts]
  (let [known (scores counts)
        odds (relation-odds counts)
        ;; a kind that never came up is at least as rare as the rarest that did
        rarest (reduce min (vals (:background counts)))
        guess (memoize (fn [r] (if (= r :same) (log-odds (odds :same) rarest) (log-odds (odds r) 1))))]
    (fn [x y] (or (known [x y]) (guess (relation x y))))))

;; ---------------------------------------------------------------------------
;; Scores for letters

(defn example
  "An instruction of this kind."
  [[mnemonic mode place]]
  {:mnemonic mnemonic :mode mode
   :operand (case place :ram 0x0010 :rom 0x9000 :picture 0x2000 :controller 0x4016 :sound 0x4000
                  nil (when-not (#{:imp :acc} mode) 0))})

(def our-letters
  "The spelling in blast-processing.spelling, as a function of the kind."
  (comp spelling/letter example))

(defn spelling-from
  "A spelling from a map of letters. Keys can be a mnemonic, a [mnemonic
  mode], or a whole kind, and the most exact one wins. The rest are X."
  [letters]
  (fn [[mnemonic mode :as k]]
    (or (letters k) (letters [mnemonic mode]) (letters mnemonic) \X)))

(defn letter-scores
  "{[letter letter] score} for a spelling, a function from kind to letter.
  Nothing is guessed: the letters' shares are the sums of their kinds'."
  [{:keys [background] :as counts} letter-of]
  (let [add (fn [m k v] (update m k (fnil + 0.0) v))
        alone (reduce (fn [m [k p]] (add m (letter-of k) p)) {} background)
        together (reduce (fn [m [[x y] share]] (add m [(letter-of x) (letter-of y)] share)) {} (shares counts))]
    (into {} (for [[[x y] share] together] [[x y] (log-odds share (* (alone x) (alone y)))]))))

(defn as-text
  "Letter scores in the layout BLOSUM62 is given out in."
  [letter-scores]
  (let [letters (sort (distinct (map first (keys letter-scores))))
        cell #(format "%4s" %)]
    (str "# 6502 instructions, spelled as letters. Learned by blast-processing.\n"
         "# Scale: a third of a bit.\n"
         " " (str/join (map cell letters)) "\n"
         (str/join (for [x letters]
                     (str x (str/join (map #(cell (letter-scores [x %])) letters)) "\n"))))))
