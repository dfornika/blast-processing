# blast-processing

What if we studied NES games the way we study genomes?

A game's ROM is a long string of bytes, and somewhere in it are the
subroutines: read the controller, move the player, play the next note.
Programmers copied them, tweaked them and carried them from one game to the
next, a bit like genes. This project turns ROMs into the files
bioinformatics tools read, so that BLAST can look for the family
resemblances.

## What it does

An emulator can record a **code/data log** while you play:
which bytes of the ROM ran as code, and which were read as data. Give this a
ROM, and a log if you have one, and it writes:

| File | What's in it |
|---|---|
| `GAME.gff3` | where each subroutine is, what hardware it touches, and how much of it ran |
| `GAME.faa` | each subroutine as a protein, one letter per instruction |
| `GAME.bedgraph` | which parts of the ROM ran or were read (needs a log) |
| `GAME.bed` | the log itself, instruction by instruction (needs a full log from nes-cljs) |

None of them contains the ROM. ROMs and logs are kept out of git too.

```
clojure -M:run annotate game.nes --log game.code-log.tsv
```

Logs can be `.cdl` files from FCEUX or Mesen 2, or the full log from
[nes-cljs](https://dfornika.github.io/nes-cljs/) (the Code tab's "Download
log"). The full log is the best one: it's the only one with both where
subroutines start and where each bank was, and it counts calls.

## A subroutine as a protein

Proteins have 20 letters, so each stands for a kind of instruction. Addresses
are left out, since the same routine lands at a different address in every
game. Here is one that reads the controller, 16 instructions long:

```
RDKCDTCCTTVRAADP
```

The hardware gets the letters BLAST scores highest: `W` for the picture chip,
`C` for the controllers, `H` for sound. The whole table, and why, is in
[spelling.clj](src/blast_processing/spelling.clj).

## Does BLAST work on this?

Five sample games from
[nes-gamedev-toolkit-clj](https://github.com/dfornika/nes-gamedev-toolkit-clj)
share a library, and we know where every routine is. So: take each named
routine, search the other four games, and see if the best hit has the same
name. There are 294 searches with something to find. Only 76 of the answers
are the same byte for byte. (Routines of fewer than 8 instructions are left
out.)

| Method | Best hit is right | Shuffled routines with a "significant" hit |
|---|---|---|
| `blastp`, as it comes | 243 (83%) | 0 of 89 |
| `blastp`, no composition adjustment | 269 (91%) | 57 of 89 |
| `blastp`, short-query settings | 272 (93%) | 50 of 89 |
| our own alignment, made for 6502 code | 269 (91%) | not measured |

"Significant" means an E-value of 0.001 or less. The shuffled routines are
the real ones with their letters in random order, so they should find
nothing. BLAST allows for sequences that use some letters far more than
others, as code does. Turning that off finds more, but its E-values stop
meaning anything.

This is an easy test: the games share a library and an author. Most of the
misses are routines that share a name but not a job. And of the 62 searches
for a routine the other game doesn't have, plain `blastp` still gave 10 a
"significant" hit: related code, perhaps, but not the same routine.

A first look at games by other people: *Concentration Room* and *Thwaite*
have 15 significant hits between them. The strongest pairs a routine of 143
instructions with one of 161, 92% the same, with an E-value of 10⁻⁹¹.

To run it, with BLAST+ from `conda env create -f environment.yml`:

```
clojure -M:run benchmark ../nes-cljs/resources/public/roms/cartridj/{hopper,tower,star-run,alienscape,catch}.nes
```

## Limits

- **Logs only know what was played.** The rest is found by following the
  code, which can't see through jump tables.
- **Big games are harder.** They swap banks of ROM in and out of the same
  addresses. nes-cljs's and FCEUX's logs help with that. Mesen's don't say where a bank
  was, so there it's a guess.
- **Mesen's format** is read as its source code describes it. It hasn't been
  tried on a file from Mesen itself yet.
- **Mesen 1 and BizHawk** logs aren't supported.

## Tests

```
clojure -M:test
```
