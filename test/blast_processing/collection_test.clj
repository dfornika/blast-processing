(ns blast-processing.collection-test
  (:require [blast-processing.annotate-test :as sample]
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
        ;; these are too short for anything but exact copies
        hits (search/search (search/pick games "tiny:wait") (mapcat :routines games) 0.001)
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

(defn- made-up
  "`n` routines of 20 to 60 instructions in random order, as unrelated as can
  be. The first two have 20."
  [n]
  (let [random (java.util.Random. 1)
        choices [[:lda :imm 1] [:lda :zp 0x10] [:sta :zp 0x11] [:sta :abx 0x300] [:lda :aby 0x9000] [:clc :imp nil]
                 [:adc :imm 4] [:tax :imp nil] [:inx :imp nil] [:bne :rel 5] [:beq :rel 7] [:cmp :imm 9]
                 [:jsr :abs 0xC000] [:dey :imp nil] [:lsr :acc nil] [:and :imm 15]]]
    (for [i (range n)]
      {:id (str "g|" i) :game "g"
       :listing (vec (for [_ (range (+ 20 (if (< i 2) 0 (mod i 41))))
                           :let [[mnemonic mode operand] (choices (.nextInt random (count choices)))]]
                       {:mnemonic mnemonic :mode mode :operand operand :addr 0
                        ;; not the real bytes, but different ones for each
                        :bytes [(bit-and 255 (hash [mnemonic mode])) (or operand 0)]}))})))

(deftest relatives
  (let [[query stranger & others :as routines] (made-up 300)
        change (fn [listing at] (assoc-in listing [at :mnemonic] :eor))
        ;; pasted into something bigger, with two instructions changed
        relative {:id "h|1" :game "h"
                  :listing (vec (concat (:listing (first others)) (-> (:listing query) (change 6) (change 13)) [(nth (:listing query) 3)]))}
        hits (search/search [query] (conj routines relative) 0.001)]
    (is (= ["h|1"] (map (comp :id :found) hits)) "the relative, and nothing else, not even itself")
    (is (str/starts-with? (search/describe (first hits)) "18 of 20 the same (of 20 and 43), E = "))
    (is (= "                                        22 more before"
           (second (search/side-by-side (first hits) {}))))
    (testing "a stranger has no relatives"
      (is (= [] (search/search [stranger] (conj routines relative) 0.001))))
    (testing "in a small collection, too"
      (is (= ["h|1"] (map (comp :id :found) (search/search [query] (conj (take 20 routines) relative) 0.001)))))))
