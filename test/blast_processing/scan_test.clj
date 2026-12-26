(ns blast-processing.scan-test
  (:require [blast-processing.scan :as scan]
            [clojure.test :refer [deftest is testing]]
            [nes.bytes :as bytes]))

(deftest patterns
  (is (= [0xC9 0xFF 0xF0 nil 0x29] (scan/parse-pattern " C9 ff F0 ??  29")))
  (doseq [wrong ["" "C9F" "?? C9" "C9 ?"]]
    (is (thrown? clojure.lang.ExceptionInfo (scan/parse-pattern wrong)))))

(deftest finding
  (let [data (bytes/from [1 2 3 1 9 3 1 2])]
    (is (= [0 3] (scan/find-in data [1 nil 3])))
    (testing "not past the end"
      (is (= [] (scan/find-in data [1 2 nil 9]))))
    (is (= [] (scan/find-in (bytes/from [1]) [1 2])))))
