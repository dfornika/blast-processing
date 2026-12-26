(ns blast-processing.collection-test
  (:require [blast-processing.annotate-test :as sample]
            [blast-processing.blast :as blast]
            [blast-processing.collection :as collection]
            [blast-processing.rom :as rom]
            [blast-processing.search :as search]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]))

(def ^:dynamic *dir* nil)

(use-fixtures :each
  (fn [run]
    (let [dir (.toFile (java.nio.file.Files/createTempDirectory
                        "collection-test" (make-array java.nio.file.attribute.FileAttribute 0)))]
      (try (binding [*dir* (str (io/file dir "collection"))] (run))
           (finally (doseq [f (reverse (file-seq dir))] (io/delete-file f true)))))))

(defn- edited
  "The sample game with some bytes changed: {offset byte}."
  [id changes]
  (let [file (aclone ^bytes sample/nes-file)]
    (doseq [[at b] changes] (aset-byte file (+ 16 at) (unchecked-byte b)))
    (rom/parse id file)))

(defn- add! [game names]
  (collection/add! *dir* game nil (rom/find-routines game nil names)))

(deftest code-survives-packing
  (let [listing (:listing sample/wait-routine)
        packed (collection/pack listing)]
    (is (= [[0x10 0xC010 "AD0220 10FB BD20C0 4C30C0"] [0x30 0xC030 "8510 60"]] packed))
    (is (= (map #(dissoc % :region :target-offset) listing) (collection/unpack packed))))
  (testing "instructions that overlap"
    (let [listing [{:prg-offset 0 :addr 0xC000 :size 3 :bytes [0x2C 0xA9 0x01]}
                   {:prg-offset 1 :addr 0xC001 :size 2 :bytes [0xA9 0x01]}]]
      (is (= [[0 0xC000 "2CA901"] [1 0xC001 "A901"]] (collection/pack listing)))
      (is (= [:bit :lda] (map :mnemonic (collection/unpack (collection/pack listing))))))))

(deftest adding-and-removing
  (is (= [] (collection/games *dir*)))
  (is (= :added (add! sample/game nil)))
  (is (= :replaced (add! sample/game {0xC010 "wait"})))
  (let [[game :as games] (collection/games *dir*)]
    (is (= 1 (count games)))
    (is (= ["tiny" (:sha1 sample/game) 0] ((juxt :id :sha1 :mapper) game)))
    (is (= [nil "wait" nil] (map :name (:routines game)))))
  (testing "one name for each game, and one game for each name"
    (is (thrown-with-msg? Exception #"different game called tiny" (add! (edited "tiny" {0x21 9}) nil)))
    (is (thrown-with-msg? Exception #"already in the collection, as tiny" (add! (edited "other" {}) nil))))
  (is (thrown-with-msg? Exception #"no game called ../tiny" (collection/remove! *dir* "../tiny")))
  (collection/remove! *dir* "tiny")
  (is (= [] (collection/games *dir*))))

(deftest picking
  (add! sample/game {0xC010 "wait"})
  (let [games (collection/games *dir*)
        ids #(map :id (search/pick games %))]
    (is (= ["tiny|00000" "tiny|00010" "tiny|00040"] (ids "tiny")))
    (is (= ["tiny|00010"] (ids "tiny:wait") (ids "tiny:00010") (ids "tiny|00010")))
    (is (thrown-with-msg? Exception #"no game called big" (ids "big")))
    (is (thrown-with-msg? Exception #"no routine called jump" (ids "tiny:jump")))))

(deftest copies
  (add! sample/game {0xC010 "wait"})
  (add! (edited "twin" {0x21 9}) nil)       ; another table, the same code
  (add! (edited "cousin" {0x31 0x44}) nil)  ; another address in the code
  (add! (edited "stranger" {0x15 0xAD}) nil) ; LDA without the ,X
  (let [games (collection/games *dir*)
        ;; these are too short for BLAST, so it mustn't be needed
        hits (search/search "/no/blast/here" (search/pick games "tiny:wait") (mapcat :routines games) 0.001)
        [_ cousin] hits]
    (is (= [["twin|00010" :same-bytes] ["cousin|00010" :same-instructions]]
           (map (juxt (comp :id :found) :kind) hits)))
    (is (= ["  tiny:00010 wait                       cousin:00010"
            "  C010  LDA $2002                    =  C010  LDA $2002"
            "  C013  BPL $C010                    =  C013  BPL $C010"
            "  C015  LDA $C020,X                  =  C015  LDA $C020,X"
            "  C018  JMP $C030                    =  C018  JMP $C030"
            "  C030  STA $10                      ~  C030  STA $44"
            "  C032  RTS                          =  C032  RTS"]
           (search/side-by-side cousin {"tiny" {0xC010 "wait"}})))))

(deftest relatives
  (testing "BLAST finds them, and the alignment says how they compare"
    (let [routine (fn [id listing] {:id id :game "g" :listing (vec listing)})
          lda {:mnemonic :lda :mode :imm :operand 1 :bytes [0xA9 1] :addr 0}
          kinds (map #(assoc lda :mnemonic %) [:lda :sta :inc :lsr :and :cmp :jsr :tax :adc :rts])
          query (routine "g|1" kinds)
          bigger (routine "g|2" (concat (repeat 3 (assoc lda :mnemonic :nop)) kinds))
          asked (atom nil)
          hits (with-redefs [blast/search (fn [_ queries _ & options]
                                            (when-not (some #{"-comp_based_stats"} options)
                                              (reset! asked [queries options])
                                              [{:query "g|1" :subject "g|1" :evalue 1e-9}
                                               {:query "g|1" :subject "g|2" :evalue 1e-3}
                                               {:query "g|1" :subject "g|2" :evalue 1e-5}]))]
                 (search/search nil [query] [query bigger] 0.01))]
      (is (str/starts-with? (first @asked) ">g|1"))
      (is (= ["-evalue" "0.01"] (second @asked)))
      (is (= ["g|2"] (map (comp :id :found) hits)) "not itself, and once")
      (is (= "10 of 10 the same (of 10 and 13), E = 1e-05" (search/describe (first hits))))
      (is (= "                                        3 more before"
             (second (search/side-by-side (first hits) {})))))))

(deftest repetitive-relatives
  (testing "what only the less cautious search finds has to line up well"
    (let [sta (fn [register] {:mnemonic :sta :mode :abs :operand register :bytes [0x8D (bit-and register 255) 0x40] :addr 0})
          routine (fn [id listing] {:id id :game "g" :listing (vec listing)})
          registers (map sta (range 0x4000 0x400A))
          query (routine "g|1" registers)
          longer (routine "g|2" (concat registers [(sta 0x4011) (sta 0x4015)]))
          backwards (routine "g|3" (reverse registers))
          indexed (routine "g|4" (map #(-> % (assoc :mode :abx) (assoc-in [:bytes 0] 0x9D)) registers))
          hits (with-redefs [blast/search (fn [_ _ _ & options]
                                            (when (some #{"-comp_based_stats"} options)
                                              (for [s ["g|1" "g|2" "g|3" "g|4"]] {:query "g|1" :subject s :evalue 1e-9})))]
                 (search/search nil [query] [query longer backwards indexed] 0.01))]
      (is (= ["g|2"] (map (comp :id :found) hits)))
      (is (= "10 of 10 the same (of 10 and 12)" (search/describe (first hits))) "with no E-value"))))
