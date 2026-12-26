(ns blast-processing.site
  "The numbers behind the website: which games share what, family trees, and
  maps. Everything is written as JSON for the site to draw. There's no game
  code in it, only counts, places and names."
  (:require [blast-processing.cdl :as cdl]
            [blast-processing.fast-align :as fast]
            [blast-processing.rom :as rom]
            [blast-processing.search :as search]
            [blast-processing.tree :as tree]
            [clojure.data.json :as json]
            [clojure.java.io :as io]))

(defn- rounded [x places] (let [k (Math/pow 10 places)] (/ (Math/round (* k (double x))) k)))

;; ---------------------------------------------------------------------------
;; Who made what

(defn- company
  "One name for a company's several names and studios."
  [name]
  (when name
    (or (some (fn [[pattern short]] (when (re-find pattern name) short))
              [[#"^Nintendo" "Nintendo"] [#"^HAL " "HAL"] [#"^Hudson" "Hudson"] [#"^Ocean" "Ocean"]
               [#"^Technos" "Technos"] [#"(?i)^(KID|Kindle Imagine Develop)$" "KID"] [#"^Konami" "Konami"] [#"^Ultra Games" "Konami"]])
        name)))

(defn- makers
  "{game-id #{company}}: who developed it, and who published it."
  [games]
  (into {} (for [{:keys [id dev pub]} games]
             [id (disj (set (map company [dev pub])) nil "Unlicensed")])))

;; ---------------------------------------------------------------------------
;; Is there a barcode?

(defn- touches? [pred listing]
  (some (fn [{:keys [operand mode mnemonic]}]
          (and operand (#{:abs :abx :aby} mode) (pred operand mnemonic)))
        listing))

(def genes
  "Jobs that most games need doing, and how to spot a routine that does it."
  [{:id "controllers" :name "Reading the controllers"
    :finds (fn [l] (and (<= 8 (count l) 90)
                        (touches? #(and (= 0x4016 %1) (#{:lda :ldx :ldy :and :lsr :eor :ora :adc} %2)) l)))}
   {:id "reset" :name "Starting up"
    :finds (fn [l] (and (>= (count l) 8) (= :sei (:mnemonic (first l)))))}
   {:id "sprites" :name "Hiding the sprites"
    :finds (fn [l] (and (<= 5 (count l) 40)
                        (some #(and (= [:lda :imm] ((juxt :mnemonic :mode) %)) (<= 0xEF (:operand %))) l)
                        (some #(and (= :sta (:mnemonic %)) (#{:abx :aby} (:mode %)) (<= 0x200 (:operand %) 0x2FF)) l)))}
   {:id "sound" :name "Playing notes"
    :finds (fn [l] (and (<= 20 (count l) 400)
                        (<= 3 (count (filter #(touches? (fn [a m] (and (<= 0x4000 a 0x400F) (#{:sta :stx :sty} m))) [%]) l)))))}])

(defn- closest-by-gene
  "{game {:game :likeness :routine}}: for each game with the gene, the game
  with the most similar one. 1 means the same."
  [games finds]
  (let [routines (for [{:keys [routines]} games, r (take 12 (filter (comp finds :listing) routines))] r)
        {:keys [shapes scores routines]} (search/prepare (vec routines))
        n (count shapes)
        by-game (group-by :game routines)
        longest (inc (reduce max (map #(alength ^ints (:masked %)) routines)))
        score (fn [row a b] (double (fast/score (:masked a) (:masked b) scores n search/gap row)))
        itself (into {} (for [r routines] [(:id r) (score (int-array longest) r r)]))]
    (into {}
          (pmap (fn [game]
                  (let [row (int-array longest)
                        all (for [a (by-game game), [other bs] by-game :when (not= game other), b bs]
                              ;; short ones can't be very alike: there's too little of them
                              [(/ (score row a b) (max 60 (itself (:id a)) (itself (:id b)))) other a])
                        [likeness other a] (reduce #(if (> (first %2) (first %1)) %2 %1) all)]
                    [game {:game other :likeness likeness :routine a}]))
                (keys by-game)))))

(defn- accuracy
  "[right tries]: how often a game's closest is by the same company, for
  games where there's one to find."
  [closest makers]
  (let [companies (frequencies (mapcat val makers))
        tries (for [[game {other :game}] closest
                    :when (some #(> (companies %) 1) (makers game))]
                (boolean (some (makers game) (makers other))))]
    [(count (filter true? tries)) (count tries)]))

(defn- luck
  "What `accuracy` would be if companies were dealt out at random."
  [closest makers]
  (let [random (java.util.Random. 1)
        share (fn [] (let [dealt (java.util.ArrayList. ^java.util.Collection (vals makers))
                           _ (java.util.Collections/shuffle dealt random)
                           [right tries] (accuracy closest (zipmap (keys makers) dealt))]
                       (/ right tries)))]
    (/ (reduce + (repeatedly 100 share)) 100)))

(defn- summary
  "How well a gene does, with companies as they were first listed, and again
  now that we've corrected some."
  [closest makers corrected]
  (let [[right-now tries-now] (accuracy closest corrected)
        [right tries] (accuracy closest makers)
        [sure-right sure-tries] (accuracy (into {} (filter #(>= (:likeness (val %)) 0.7)) closest) makers)]
    {:found (count closest) :right right :tries tries :luck (rounded (luck closest makers) 3)
     :sureRight sure-right :sureTries sure-tries :rightNow right-now :triesNow tries-now}))

(defn- job
  "What sort of instruction this is, as one letter."
  [{:keys [mnemonic operand mode]}]
  (cond (and operand (#{:abs :abx :aby} mode) (<= 0x2000 operand 0x401F)) "H" ; hardware
        (#{:lda :ldx :ldy :sta :stx :sty :tax :tay :txa :tya :tsx :txs :pha :pla :php :plp} mnemonic) "M" ; moving
        (#{:bcc :bcs :beq :bne :bmi :bpl :bvc :bvs :jmp :jsr :rts :rti :brk} mnemonic) "J" ; jumping
        (#{:and :ora :eor :asl :lsr :rol :ror :bit} mnemonic) "B" ; bits
        :else "A")) ; arithmetic, counting and flags

(defn- barcode [{:keys [listing id]}]
  {:routine id
   :jobs (apply str (map job listing))
   :start (count (take-while #(not= 0x4016 (:operand %)) listing))})

;; ---------------------------------------------------------------------------
;; Whole games

(def run-length "How many instructions in a row count as something shared." 12)
(def too-common "Runs in more games than this are idioms, and say nothing." 60)

(defn- runs [{:keys [routines]}]
  (into #{} (mapcat #(map hash (partition run-length 1 (search/shapes %)))) routines))

(defn- sharing
  "{:sizes {game n} :shared {[game game] n}}, in runs of instructions."
  [games]
  (let [of-game (into {} (pmap (juxt :id runs) games))
        in-games (reduce (fn [m [game rs]] (reduce #(update %1 %2 conj game) m rs)) {} of-game)
        useful (filter #(<= 2 (count (val %)) too-common) in-games)]
    {:sizes (update-vals of-game count)
     :shared (reduce (fn [m [_ gs]] (reduce #(update %1 %2 (fnil inc 0)) m (for [a gs b gs :when (not= a b)] [a b])))
                     {} useful)}))

(defn- overlap
  "How much of the smaller game's code is in the other, from 0 to 1."
  [{:keys [sizes shared]} a b]
  (/ (get shared [a b] 0) (double (max 1 (min (sizes a) (sizes b))))))

(defn- relatives [{:keys [shared] :as sharing} ids]
  (let [by-game (group-by ffirst shared)]
    (into {} (for [id ids]
               [id (->> (by-game id)
                        (map (fn [[[_ other] n]] {:game other :runs n :overlap (rounded (overlap sharing id other) 3)}))
                        (sort-by (juxt (comp - :runs) :game))
                        (take 8)
                        vec)]))))

(def shared-pairs
  "Pairs of games to show side by side: a studio's two games, and two that
  only have a music player in common."
  [["ghosts-n-goblins" "ikari-warriors"] ["blue-marlin-the" "crash-n-the-boys-street-challenge"]])

(declare cells->banks cell)

(defn- shared-map
  "`game` as `game-map` draws it, with an x where it has code in runs that
  `other` has too, and c for the rest of its code."
  [game other]
  (let [theirs (runs other)
        shared (into #{} (for [r (:routines game)
                               [shapes instructions] (map vector (partition run-length 1 (search/shapes r)) (partition run-length 1 (:listing r)))
                               :when (theirs (hash shapes))
                               i instructions]
                           (quot (:prg-offset i) cell)))
        code (into #{} (for [r (:routines game), i (:listing r)] (quot (:prg-offset i) cell)))]
    (cells->banks (merge (zipmap code (repeat \c)) (zipmap shared (repeat \x))))))

;; ---------------------------------------------------------------------------
;; Trees

(defn- likeness-table
  "{[id id] [same lined-up]} for some routines."
  [routines]
  (into {} (for [q routines, hit (search/search [q] routines ##Inf)]
             [[(:id q) (:id (:found hit))] [(:same hit) (:lined-up hit)]])))

(defn- routine-tree
  "A tree of [routine game-id] pairs, by the share of instructions that differ."
  [pairs]
  (let [table (likeness-table (map first pairs))
        by-game (into {} (map (fn [[r game]] [game (:id r)])) pairs)
        distance (fn [a b]
                   (let [[same lined-up] (or (table [(by-game a) (by-game b)]) (table [(by-game b) (by-game a)]) [0 1])]
                     (- 1 (/ same lined-up))))]
    (tree/neighbour-joining (vec (sort (keys by-game))) distance)))

(def tile-routines
  "The routine that draws a list of tiles, in games where we've looked closely."
  ["tennis|003F4" "donkey-kong-jr-math|03218" "millipede|03143" "donkey-kong-3|003DC" "ice-climber|00B78"
   "excitebike|013C1" "smb1|00EDD" "the-legend-of-zelda|1A0F6" "dr-mario|036C2" "1943-the-battle-of-midway|1B3BB"
   "golgo-13-top-secret-episode|1C100" "clash-at-demonhead|1E06C" "smb2|1ED0C" "smb3|35293" "gun-smoke|1C0DF"
   "destiny-of-an-emperor|3C217"])

(def players
  "Hirokazu Tanaka's music player: [game ROM place]. Most of these games have
  no map, so the places come from `scan`."
  [["balloon-fight" "Balloon Fight" 0x3504] ["wrecking-crew" "Wrecking Crew" 0x7116] ["gyromite" "Gyromite" 0x7123]
   ["stack-up" "Stack-Up" 0x7416] ["gumshoe" "Gumshoe" 0x6945] ["metroid" "Metroid" 0x3AA8]
   ["kid-icarus" "Kid Icarus" 0x129B2] ["tetris" "Tetris (Nintendo)" 0x6843] ["dr-mario" "Dr. Mario" 0x5DF5]
   ["barker-bill" "Barker Bill's Trick Shooting" 0xED33]])

(defn- code-from
  "Every instruction reached from a place in a ROM, in its own 16 KB bank and
  without following calls."
  [prg start]
  (let [bank (- start (mod start 16384))]
    (loop [todo [start] seen {}]
      (if-let [at (peek todo)]
        (if (or (seen at) (not (<= bank at (+ bank 16383))))
          (recur (pop todo) seen)
          (let [{:keys [mnemonic mode operand size] :as instruction} (cdl/instruction-at prg at)]
            (recur (cond-> (pop todo)
                     (not (#{:rts :rti :jmp :brk} mnemonic)) (conj (+ at size))
                     (= mode :rel) (conj (+ at size (if (< operand 128) operand (- operand 256))))
                     (and (= [:jmp :abs] [mnemonic mode]) (>= operand 0x8000)) (conj (+ bank (mod operand 16384))))
                   (assoc seen at (assoc instruction :prg-offset at :addr (+ 0x8000 (mod at 16384)))))))
        (mapv val (sort-by key seen))))))

(defn- player-tree [roms]
  (routine-tree (for [[id file place] players
                      :let [prg (:prg (rom/load-rom (io/file roms (str file ".zip"))))]]
                  [{:id (str id "|player") :game id :listing (code-from prg place)} id])))

;; ---------------------------------------------------------------------------
;; Maps

(defn- does
  "What hardware a routine is for: s(ound), p(icture), j(oypads), or c for
  any other code."
  [listing]
  (cond (touches? (fn [a _] (= 0x4016 a)) listing) \j
        (touches? (fn [a _] (or (<= 0x4000 a 0x4013) (= 0x4015 a))) listing) \s
        (touches? (fn [a _] (or (<= 0x2000 a 0x3FFF) (= 0x4014 a))) listing) \p
        :else \c))

(def ^:private cell "Bytes in each cell of a game's map." 64)

(defn- cells->banks
  "{cell letter} as a string for each 16 KB bank, with dots in the gaps."
  [cells]
  (let [per-bank (quot 16384 cell)]
    (for [bank (range (inc (quot (reduce max 0 (keys cells)) per-bank)))]
      (apply str (for [i (range per-bank)] (get cells (+ i (* bank per-bank)) \.))))))

(defn- game-map
  "A string for each 16 KB bank, with a letter for every 64 bytes. A dot is
  data, or code we didn't find."
  [{:keys [routines]}]
  (let [cells (reduce (fn [m {:keys [listing]}]
                        (let [kind (does listing)]
                          (reduce (fn [m {:keys [prg-offset]}] (update-in m [(quot prg-offset cell) kind] (fnil inc 0))) m listing)))
                      {} routines)]
    (cells->banks (update-vals cells #(key (apply max-key val %))))))

(def neighbourhoods
  "Where Capcom's sound code starts, in games that have the later kind."
  [["chip-n-dale-rescue-rangers" 0x0C000] ["little-nemo-the-dream-master" 0x18000] ["the-little-mermaid" 0x14000]
   ["megaman3" 0x2C000] ["gargoyle-s-quest-ii-the-demon-darkness" 0x10000] ["darkwing-duck" 0x0C000]])

(def ^:private neighbourhood-size 0x0A00)

(defn- synteny
  "The routines in the same part of several games, in order, and which are
  relatives of which in the next game along."
  [by-id]
  (let [part (fn [[id start]]
               (->> (:routines (by-id id))
                    (filter #(<= start (:prg-offset %) (+ start neighbourhood-size -1)))
                    (filter #(>= (count (:listing %)) 5))))
        extent (fn [start {:keys [listing prg-offset]}]
                 [(- prg-offset start)
                  (- (reduce max (map #(+ (:prg-offset %) (:size %)) (filter #(>= (:prg-offset %) prg-offset) listing))) start)])
        tracks (for [[id start :as n] neighbourhoods]
                 {:game id :start start
                  :routines (for [r (part n) :let [[from to] (extent start r)]] {:id (:id r) :from from :to (min to neighbourhood-size)})})
        links (for [[a b] (partition 2 1 neighbourhoods)
                    :let [bs (part b)]
                    q (part a)
                    :let [hit (first (search/search [q] bs 1e-3))]
                    :when hit]
                {:from (:id q) :to (:id (:found hit)) :likeness (rounded (/ (:same hit) (:lined-up hit)) 2)
                 :copy (not= :related (:kind hit))})]
    {:size neighbourhood-size :tracks tracks :links links}))

;; ---------------------------------------------------------------------------

(defn build
  "{file-name data} for the site. `credits` is a list of {:id :dev :pub ...},
  and `roms` a folder with the ROMs that `players` needs."
  [games credits roms]
  (let [by-id (into {} (map (juxt :id identity)) games)
        corrected (select-keys (makers credits) (keys by-id))
        makers (select-keys (makers (map #(update % :dev (fn [dev] (get % :listed dev))) credits)) (keys by-id))
        by-routine (into {} (map (juxt :id identity)) (mapcat :routines games))
        sharing (sharing games)
        relatives (relatives sharing (keys by-id))
        closest (into {} (for [{:keys [id finds]} genes] [id (closest-by-gene games finds)]))
        whole (into {} (for [[id [best]] relatives :when best] [id {:game (:game best) :likeness 1}]))
        capcom (sort (for [[id cs] corrected :when (and (cs "Capcom") (<= 2 (count (filter #((get corrected (:game %) #{}) "Capcom") (relatives id)))))] id))]
    {"barcodes.json"
     {:genes (concat (for [{:keys [id name]} genes] (merge {:id id :name name} (summary (closest id) makers corrected)))
                     [(assoc (dissoc (summary whole makers corrected) :sureRight :sureTries) :id "whole" :name "The whole game")])
      :barcodes (into (sorted-map) (for [[game {other :game :keys [likeness routine]}] (closest "controllers")]
                                     [game (assoc (barcode routine) :closest other :likeness (rounded likeness 2))]))}
     "sharing.json"
     {:subroutines (into (sorted-map) (for [g games] [(:id g) (count (:routines g))]))
      :sizes (into (sorted-map) (:sizes sharing))
      :relatives (into (sorted-map) relatives)}
     "trees.json"
     {:tiles (routine-tree (for [id tile-routines :let [r (or (by-routine id) (throw (ex-info (str "Not in the collection: " id) {})))]]
                             [r (:game r)]))
      :players (player-tree roms)
      :capcom (tree/neighbour-joining (vec capcom) #(- 1 (overlap sharing %1 %2)))}
     "shared.json" (for [[a b] shared-pairs :let [a (by-id a) b (by-id b)]]
                     [{:game (:id a) :banks (shared-map a b)} {:game (:id b) :banks (shared-map b a)}])
     "synteny.json" (synteny by-id)
     "maps.json" (into (sorted-map) (for [g games] [(:id g) (game-map g)]))}))

(defn write! [data folder]
  (doseq [[file content] data]
    (io/make-parents (io/file folder file))
    (spit (io/file folder file) (str (json/write-str content :escape-slash false :escape-unicode false) "\n"))))
