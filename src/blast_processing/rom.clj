(ns blast-processing.rom
  "Loading a game, and finding its subroutines."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nes.bytes :as bytes]
            [nes.inspect.routines :as routines]
            [nes.rom :as ines]))

(defn read-file ^bytes [path]
  (with-open [in (io/input-stream (io/file path))] (.readAllBytes in)))

(defn- sha1 [^bytes array]
  (->> (.digest (java.security.MessageDigest/getInstance "SHA-1") array)
       (map #(format "%02x" %))
       (apply str)))

(defn parse
  "A game from the bytes of its .nes file. `id` is a short name for it."
  [id file]
  (let [{:keys [prg-size chr-size mapper]}
        (or (ines/parse-header file)
            (throw (ex-info (str id " isn't an iNES (.nes) file") {:id id})))
        trainer (if (bit-test (bytes/at file 6) 2) 512 0)
        start (+ 16 trainer)]
    (when (< (bytes/size file) (+ start prg-size))
      (throw (ex-info (str id " is shorter than its header says") {:id id})))
    {:id id
     ;; of everything after the header, so a fixed header doesn't change it
     :sha1 (sha1 (bytes/slice file 16))
     :mapper mapper
     :header-size start
     :bank-size (routines/region-size mapper)
     :chr-size chr-size
     :prg (bytes/slice file start (+ start prg-size))}))

(defn load-rom
  "The game at `path`, called after its file name."
  [path]
  (parse (-> (.getName (io/file path)) (str/replace #"(?i)\.nes$" "") (str/replace #"[^A-Za-z0-9._-]+" "_"))
         (read-file path)))

(defn load-names
  "Names for addresses, from a .debug.edn file the toolkit's builds write:
  {cpu-address name}. Names with a double underscore are loops and skips
  inside a routine, made up by the assembler."
  [path]
  (into {}
        (for [[label address] (:labels (edn/read-string (slurp path)))
              :let [label (name label)]
              :when (not (str/includes? label "__"))]
          [address label])))

(defn find-routines
  "The subroutines of `rom`, in ROM order. `log` (from blast-processing.cdl)
  and `names` can be nil. Each is a map from nes.inspect.routines, with
  :name (if known), :id, and :listing, its decoded instructions."
  [{:keys [id prg mapper header-size]} log names]
  (let [found (routines/find-routines prg mapper log header-size)]
    (vec (for [{:keys [prg-offset cpu-addr] :as r} (:routines found)
               :let [listing (routines/listing found r)]
               :when (seq listing)]
           (assoc r
                  :name (get names cpu-addr)
                  :id (format "%s|%05X" id prg-offset)
                  :listing listing)))))
