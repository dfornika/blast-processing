(ns blast-processing.maps-test
  (:require [blast-processing.annotate-test :as sample]
            [blast-processing.maps :as maps]
            [blast-processing.rom :as rom]
            [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [nes.bytes :as bytes])
  (:import [java.io File]
           [java.util.zip ZipEntry ZipOutputStream]))

(defn- code
  "{offset instruction} from [offset mnemonic mode operand size], at $8000."
  [& instructions]
  (into {} (for [[at mnemonic mode operand size] instructions]
             [at {:at at :address (+ 0x8000 at) :mnemonic mnemonic :mode mode :operand operand :size size}])))

(deftest reached-from-afar
  (is (= #{0 12}
         (maps/reached-from-afar
          (code [0 :lda :imm 1 2]           ; nothing before it
                [2 :beq :rel 4 2]           ; to 8
                [4 :jmp :abs 0x8009 3]
                [7 :rts :imp nil 1]         ; the odd one: see below
                [8 :tax :imp nil 1]
                [9 :bne :rel 0xFC 2]        ; back to 7
                [11 :rts :imp nil 1]
                [12 :rts :imp nil 1])       ; after an RTS, and nothing goes there
          16384)))
  (testing "a loop back to the start doesn't hide it"
    (is (= #{0 5} (maps/reached-from-afar (code [0 :inx :imp nil 1] [1 :bne :rel 0xFD 2] [3 :rts :imp nil 1]
                                                [5 :dex :imp nil 1] [6 :bne :rel 0xFD 2] [8 :rts :imp nil 1])
                                          16384))))
  (testing "a jump from another bank doesn't count as nearby"
    (is (= #{0 16384}
           (maps/reached-from-afar {0 {:at 0 :address 0xC000 :mnemonic :jmp :mode :abs :operand 0x8000 :size 3}
                                    16384 {:at 16384 :address 0x8000 :mnemonic :rts :mode :imp :size 1}}
                                   16384)))))

(defn- temp-folder []
  (doto (File/createTempFile "maps" "") .delete .mkdirs))

(defn- delete-all [^File file]
  (run! delete-all (.listFiles file))
  (.delete file))

(defn- sha256 [data] (#'maps/sha256 data))

(deftest atlas
  (let [folder (temp-folder)
        game (io/file folder "atlas" "nes" "tiny")
        dirty (aclone ^bytes sample/nes-file)
        ;; everything from $C010 to the RTS at $C032, but for the gap
        region (fn [address length label]
                 {:kind "Code" :offset (+ 16 (- address 0xC000)) :length length :label label
                  :views [{:cpu "main" :cpu_address address}]})]
    (try
      (.mkdirs (io/file game "maps"))
      (spit (io/file game "archive.json") (json/write-str {:rom_sha256 (sha256 sample/nes-file)}))
      (spit (io/file game "maps" "current.json")
            (json/write-str {:regions [(region 0xC010 11 "Wait") (region 0xC030 3 nil)
                                       {:kind "Data" :offset 0 :length 16 :label "Header"}]}))
      (.mkdirs (io/file folder "roms"))
      (testing "without the ROM"
        (is (= [["tiny" nil]] (map (juxt :id :load) (maps/atlas folder (io/file folder "roms"))))))
      (testing "with it in a zip, and rubbish in its header"
        (doseq [[i c] (map-indexed vector "DiskDude")] (when (< (+ 8 i) 16) (bytes/put! dirty (+ 8 i) (int c))))
        (with-open [zip (ZipOutputStream. (io/output-stream (io/file folder "roms" "Tiny.zip")))]
          (.putNextEntry zip (ZipEntry. "Tiny.nes"))
          (.write zip ^bytes dirty))
        (let [[{:keys [load]}] (maps/atlas folder (io/file folder "roms"))
              {:keys [routines]} (load)
              wait (first (filter #(= "Wait" (:name %)) routines))]
          (is (= 0xC010 (:cpu-addr wait)))
          (is (= [:lda :bpl :lda :jmp :sta :rts] (map :mnemonic (:listing wait))))))
      (testing "a zip works like the .nes inside it"
        (is (= (seq dirty) (seq (rom/read-file (io/file folder "roms" "Tiny.zip")))))
        (is (= "Tiny" (:id (rom/load-rom (io/file folder "roms" "Tiny.zip"))))))
      (finally (delete-all folder)))))

(deftest metroid-lines
  (is (= [{:address 0xC2CA :mnemonic :lda :name "CheckPPUWrite"}
          {:address 0xC2E3 :mnemonic :rts}
          {:address 0xC4D9 :mnemonic :ldy :name "Second"}]
         (maps/parse-lines [";Comment: here" "CheckPPUWrite:" "LC2CA:  LDA PPUDataPending      ;" ""
                            "LC2E3:* RTS                     ;"
                            "Table:" "LC19F:  .byte $20               ;Name table 0."
                            "Second:" "        ;a remark" "LC4D9:  ldy #$00"]))))
