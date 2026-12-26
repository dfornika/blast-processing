(ns blast-processing.scan
  "Looking for a few bytes in a whole folder of ROMs.

  It's cruder than searching the collection, but it needs no log or map, so
  it works on every ROM. Take a stretch of code that's unusual, keep its
  opcodes and constants, and put ?? for the addresses, which change from
  game to game."
  (:require [blast-processing.maps :as maps]
            [clojure.string :as str]
            [nes.bytes :as bytes]))

(defn parse-pattern
  "\"C9 FF F0 ??\" as [0xC9 0xFF 0xF0 nil]."
  [text]
  (let [parts (str/split (str/trim text) #"\s+")]
    (when-not (and (every? #(re-matches #"\?\?|[0-9A-Fa-f]{2}" %) parts) (not= "??" (first parts)))
      (throw (ex-info "A pattern is bytes in hex, with ?? for any byte, like \"C9 FF F0 ?? 29 C0\". It can't start with ??." {:usage true})))
    (mapv #(when (not= "??" %) (Integer/parseInt % 16)) parts)))

(defn find-in
  "Where `pattern` is in some bytes."
  [data pattern]
  (let [wanted (vec (keep-indexed (fn [i b] (when b [i b])) pattern))
        there? (fn [at] (every? (fn [[i b]] (= b (bytes/at data (+ at i)))) wanted))]
    (filterv there? (range (inc (- (bytes/size data) (count pattern)))))))

(defn scan
  "[{:name :places}] for the ROMs in `folder` with `pattern` in them, and
  how many ROMs there were. Places are counted from the end of the .nes
  file's header, like everywhere else here."
  [pattern folder]
  (let [found (maps/each-rom folder
                             (fn [path file]
                               {:name (.getName ^java.io.File path)
                                :places (find-in (bytes/slice file 16) pattern)}))]
    {:roms (count found)
     :hits (filterv (comp seq :places) found)}))
