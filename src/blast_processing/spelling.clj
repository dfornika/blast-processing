(ns blast-processing.spelling
  "Spelling a subroutine as a protein: one amino-acid letter for each
  instruction.

  Protein tools know 20 letters, so the 6502's 151 instructions have to
  share. Addresses are left out, because the same routine sits at different
  addresses in different games. What's kept is the kind of instruction and,
  for the hardware, which chip it talks to.

  The letters weren't picked at random. BLAST scores a match with a table
  called BLOSUM62, made from how often each amino acid replaces another in
  real proteins. Two things about it are useful here:

  - Some letters are worth more when they match. W is worth 11, C 9, H 8,
    and A only 4. So W, C and H are the hardware: two routines that both
    talk to the picture chip have more in common than two that both add.
  - Some letters are close relatives. Swapping I for L or V costs nothing,
    so those are the branches.")

(def alphabet
  "Each letter and what it stands for."
  (array-map
   \W "touches the picture chip ($2000-$3FFF, $4014)"
   \C "touches the controllers ($4016, or reads $4017)"
   \H "touches the sound chip ($4000-$4013, $4015, writes $4017)"
   \P "returns (RTS, RTI, BRK)"
   \G "jumps (JMP)"
   \Y "calls a subroutine (JSR)"
   \F "stack, and copies between registers (PHA, PLA, TAX, TYA, ...)"
   \I "branches if equal (BEQ)"
   \L "branches if not equal (BNE)"
   \V "branches on carry or overflow (BCC, BCS, BVC, BVS)"
   \M "branches on sign (BPL, BMI)"
   \K "loads a constant (LDA #n, ...)"
   \R "loads from RAM"
   \Q "loads from ROM, usually a table"
   \D "stores (STA, STX, STY)"
   \E "compares (CMP, CPX, CPY, BIT)"
   \N "counts up or down (INC, DEX, ...)"
   \S "adds, subtracts, or sets a flag (ADC, SBC, CLC, SEC, ...)"
   \A "bit logic (AND, ORA, EOR)"
   \T "shifts bits (ASL, LSR, ROL, ROR)"
   \X "anything else (NOP and unofficial instructions)"))

(def ^:private by-mnemonic
  (into {}
        (for [[letter mnemonics]
              {\P [:rts :rti :brk]
               \G [:jmp]
               \Y [:jsr]
               \F [:pha :pla :php :plp :tax :tay :txa :tya :tsx :txs]
               \I [:beq]
               \L [:bne]
               \V [:bcc :bcs :bvc :bvs]
               \M [:bpl :bmi]
               \D [:sta :stx :sty]
               \E [:cmp :cpx :cpy :bit]
               \N [:inc :dec :inx :iny :dex :dey]
               \S [:adc :sbc :clc :sec :cli :sei :cld :sed :clv]
               \A [:and :ora :eor]
               \T [:asl :lsr :rol :ror]}
              m mnemonics]
          [m letter])))

(def ^:private loads #{:lda :ldx :ldy})
(def ^:private stores #{:sta :stx :sty})
(def ^:private direct-modes #{:abs :abx :aby})

(defn hardware
  "Which chip an instruction talks to: :picture, :controller, :sound or nil."
  [{:keys [mnemonic mode operand]}]
  (when (and (direct-modes mode) operand (not (#{:jmp :jsr} mnemonic)))
    (cond
      (or (<= 0x2000 operand 0x3FFF) (= operand 0x4014)) :picture
      (= operand 0x4016) :controller
      (= operand 0x4017) (if (stores mnemonic) :sound :controller)
      (<= 0x4000 operand 0x4015) :sound)))

(defn letter
  "The letter for one decoded instruction."
  [{:keys [mnemonic mode operand unofficial?] :as instruction}]
  (cond
    unofficial? \X
    (hardware instruction) ({:picture \W :controller \C :sound \H} (hardware instruction))
    (loads mnemonic) (cond (= mode :imm) \K
                           (and (direct-modes mode) operand (>= operand 0x8000)) \Q
                           :else \R)
    :else (get by-mnemonic mnemonic \X)))

(defn protein
  "A routine's instructions as a string of letters."
  [listing]
  (apply str (map letter listing)))
