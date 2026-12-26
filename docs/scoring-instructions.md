# Scoring instructions

When BLAST compares two proteins, it needs to know how alike two amino acids
are. Swapping one oily one for another hardly matters. Swapping it for a big
awkward one might break everything. Those judgements come from a table called
**BLOSUM62**, and nobody made them up: they were counted. Its authors lined up
hundreds of families of related proteins, and saw what stood in for what.

We can do the same for 6502 code. This is how, and whether it was worth it.

## Counting

The raw material is [26 disassembled games](https://github.com/cyneprepou4uk/NES-Games-Disassembly):
7,775 routines of 12 instructions or more.

1. **Compare everything with everything.** That's 30 million pairs.
2. **Find the families.** Routines go in the same family when nearly all of the
   shorter one lines up, and at least 70% is the same. There are 317.
3. **Compare everyone in a family with everyone else in it.** This brings in more
   distant relatives, the way you'd recognise a second cousin by who they're
   related to.
4. **Count copies once.** If ten games have the same routine, that's one piece of
   evidence, not ten. BLOSUM does this too.
5. **Count what lines up with what**, and compare it with chance.

Step 2 has to be strict. Programmers everywhere used the same idioms, so
routines from companies with nothing to do with each other often look a little
alike. Biologists call that convergent evolution.

## What it learned

Here's how often related code swaps one instruction for another, by how the
two are related:

| Swap | Compared with chance |
|---|---|
| a branch and its opposite, like `BEQ` and `BNE` | 2 times as often |
| the same instruction with another kind of address | 0.8 times |
| two instructions with the same job, like `LDA #` and `LDX #` | 0.8 times |
| the same instruction, but on different hardware or memory | 0.1 times |
| two with nothing in common | 0.04 times |

Opposite branches make sense. Turn a test around, and the code still works if
you rearrange what follows. `ADC` and `SBC` swap about twice as often as chance,
too.

Rare instructions count for more. Two routines that both use `LDA #` have
nothing special in common. Two that both use `ROL` on a byte of memory might.

## Does it work?

Here's the test. Take a short stretch of a routine, and look for its distant
relative among thousands of routines by *other* companies. It only counts if the
relative comes out on top.

To keep it fair, the scores are learned again for each company, without any of
its games. There are 456 tries at each length:

| How it's scored | 10 instructions | 15 | 25 |
|---|---|---|---|
| **learned** | **67%** | **83%** | **91%** |
| just "same or not" | 58% | 78% | 86% |
| the scores we'd made up by hand | 56% | 77% | 88% |
| learned, then squeezed into 20 letters | 55% | 76% | 89% |
| BLOSUM62, on the same letters | 47% | 67% | 86% |

So the learned scores win, by most when there's least to go on. Our made-up ones
did no better than asking "same or not", which was humbling.

Letters lose something, since 197 kinds of instruction have to share 21 of them.
But scores learned for *these* letters beat BLOSUM62, which was made for
proteins.

## Any letters you like

The counts are for instructions, not letters. So for any choice of letters, you
add up the counts behind each one, and out comes a table. Nothing has to be
learned again:

```
clojure -M:run matrix --letters my-letters.edn
```

where `my-letters.edn` might start:

```clojure
{:lda \K                       ; LDA, however it's used...
 [:lda :imm] \R                ; ...except with a constant...
 [:lda :abs :picture] \W}      ; ...or from the picture chip
```

Leave out `--letters` for [our own spelling](../src/blast_processing/spelling.clj).
The table is in the layout BLOSUM62 comes in.

## Limits

- **It can't tell hardware registers apart.** There's too little evidence to learn
  that, so `search` adds a rule of its own: another register scores like another
  place.
- **There isn't much evidence.** After counting copies once, it comes to about
  4,600 lined-up instructions, and 309 different swaps. BLOSUM had far
  more. When a swap hasn't been seen, it gets the average score for its row in
  the table above. Which row that is, we decided ourselves.
- **Some companies count for more.** Konami has four games here.
- **The test isn't perfect.** The families were found with the made-up scores,
  which should favour those. On the other hand, a few settings, like the cost of
  a gap, were picked after seeing how some of them did.
- **`blastp` can't use it.** As far as we know, it only takes the tables it comes
  with.

## Do it again

```
git clone https://github.com/cyneprepou4uk/NES-Games-Disassembly
clojure -M:run add-listing NES-Games-Disassembly/[!_]*/ --collection listings
clojure -M:run learn --collection listings --out swaps.edn
clojure -M:run race --collection listings
```

The counts that come with the project are in
[swaps.edn](../src/blast_processing/swaps.edn). They're only counts: there's no
code from any game in there.
