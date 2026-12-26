(ns blast-processing.listings-test
  (:require [blast-processing.listings :as listings]
            [blast-processing.spelling :as spelling]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(def listing
  "vec_C000_RESET:
C - - - - - 0x000010 00:C000: 20 10 C0  JSR sub_C010_wait
C - - - - - 0x000013 00:C003: 4C 00 C0  JMP vec_C000_RESET


tbl_C006:
- D 2 - I - 0x000016 00:C006: 01        .byte $01   ; not code


sub_C010_wait:
; bzk optimize
bra_C010_loop:
C - - - - - 0x000020 00:C010: AD 02 20  LDA $2002
C - - - - - 0x000023 00:C013: 10 FB     BPL bra_C010_loop
- - - - - - 0x000025 00:C015: 0A        ASL
C - - - - - 0x000026 00:C016: 60        RTS
sub_6000_in_ram:
C - - - - - 0x000050 00:6000: 60        RTS
")

(deftest lines
  (is (= [["vec_C000_RESET" 0xC000 [0x20 0x10 0xC0]] [nil 0xC003 [0x4C 0x00 0xC0]]
          ["sub_C010_wait" 0xC010 [0xAD 0x02 0x20]] [nil 0xC013 [0x10 0xFB]] [nil 0xC015 [0x0A]] [nil 0xC016 [0x60]]
          ["sub_6000_in_ram" 0x6000 [0x60]]]
         (map (juxt :name :address :bytes) (listings/parse-lines (str/split-lines listing))))))

(deftest a-game
  (let [parent (.toFile (java.nio.file.Files/createTempDirectory
                         "listings-test" (make-array java.nio.file.attribute.FileAttribute 0)))
        folder (io/file parent "Tiny's Game")]
    (try
      (.mkdir folder)
      (is (thrown-with-msg? Exception #"isn't a disassembly" (listings/load-listing folder)))
      (with-open [out (io/output-stream (io/file folder "header.bin"))]
        (.write out (byte-array [0x4E 0x45 0x53 0x1A 1 1 0 0 0 0 0 0 0 0 0 0])))
      (spit (io/file folder "bank_FF.asm") listing)
      (let [{:keys [rom routines]} (listings/load-listing folder)]
        (is (= ["tiny-s-game" 0] ((juxt :id :mapper) rom)))
        (testing "only code in ROM counts"
          (is (= [["vec_C000_RESET" 0xC000 "YG"] ["sub_C010_wait" 0xC010 "WMTP"]]
                 (map (juxt :name :cpu-addr (comp spelling/protein :listing)) routines)))))
      (finally (doseq [f (reverse (file-seq parent))] (io/delete-file f true))))))
