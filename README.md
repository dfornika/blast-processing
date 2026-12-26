# blast-processing

What if we studied NES games the way we study genomes?

A game's ROM is a long string of bytes, and somewhere in it are the
subroutines: read the controller, move the player, play the next note.
Programmers copied them, tweaked them and carried them from one game to the
next, a bit like genes. This project turns ROMs into the files
bioinformatics tools read, and searches a collection of games for the family
resemblances, the way BLAST searches for related proteins.

**[See what we found on the website](https://dfornika.github.io/blast-processing/).**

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

## Where else does this subroutine appear?

Add games to a **collection**, then search it:

```
clojure -M:run add roms/*.nes
clojure -M:run search hopper:read-pad
```

```
hopper:00889 read-pad, 16 instructions
  alienscape:008C5 read-pad                same bytes, E = 3e-05
  catch:00804 read-pad                     same bytes, E = 3e-05
  star-run:012C5 read-pad                  same bytes, E = 3e-05
  tower:009F6 read-pad                     same bytes, E = 3e-05
  ladder-sprite:00000 reset                15 of 15 the same (of 16 and 74), E = 9e-05
```

The last one is a surprise: that game has no `read-pad`, but its start-up code
has the same 15 instructions pasted into the middle.

The search then lines up the closest match beside the original. Here's part
of one, from *Thwaite* and *Concentration Room*. `=` is the same instruction
exactly, and `~` is the same but for an address or a constant:

```
  C60C  BEQ $C623                    =  D45F  BEQ $D476
  C60E  LDA $056E                    ~  D461  LDA $03C6
  C611  CLC                          =  D464  CLC
```

The search lines the routine up with every other one in the collection, using
[scores learned from 6502 code](docs/scoring-instructions.md). Then it asks if the
match is any better than luck. The **E-value** is how many matches this good
you'd expect by chance in a collection this size, so smaller is better. "Chance"
is measured in two ways, and a match has to pass both:

- **Against ordinary code.** How does this routine score with everything else in
  the collection? Programmers everywhere used the same idioms, so some likeness
  is normal.
- **Against itself, shuffled.** If the same instructions in any old order match
  just as well, the two routines only do the same sort of job.

A small E-value means a match is hard to put down to luck. Look at how many
instructions are the same, too. Routines of fewer than 8 instructions have too
little to go on, so only exact copies are listed, with no E-value.

- `search GAME` compares a whole game with each of the others.
- A routine with no name goes by its place in the ROM, as in `thwaite:00609`.
- `list` and `remove GAME` do what they say.
- A log or names file beside the game (`GAME.code-log.tsv`, `GAME.cdl`,
  `GAME.debug.edn`) is picked up by `add`. Add a game again to use a longer log.
- `add-listing` adds games from
  [disassembly listings](https://github.com/cyneprepou4uk/NES-Games-Disassembly),
  with no ROM needed, and with names for the routines.
- `add-atlas ROMATLAS ROMS` adds hundreds at once. A copy of
  [ROMAtlas](https://github.com/weisserw/romatlas) has the maps, which say what's
  code in each game, and you supply a folder of ROMs. We had ROMs for 204 of its
  356 games. It takes a minute or two.
- `add-metroid METROID.nes DISASSEMBLY` adds *Metroid*, with names, using a copy of
  [this disassembly](https://github.com/nmikstas/metroid-disassembly).
- Games can be in `.zip` files.
- `scan 'C9 FF F0 ?? 29 C0' ROMS` looks for some bytes in every ROM in a folder. `??`
  is any byte. It's cruder than `search`, but it needs no log or map.
- The collection is a folder with one text file for each game. **It has the
  games' machine code in it, so don't share it.** Git ignores the usual
  folder, `collection/`, but not one you choose with `--collection`.

## What we've found

- [Is there a barcode?](docs/is-there-a-barcode.md): whether one small routine can
  tell you who made a game
- [The ghost writers](docs/ghost-writers.md): studios that made games for others, and
  a fair test against somebody else's answer key
- [Two Capcoms](docs/two-capcoms.md): how Capcom seems to have started again in 1990
- [A family of three](docs/a-family-of-three.md): one music player, followed
  through three homebrew games.
- [A Nintendo heirloom](docs/a-nintendo-heirloom.md): what *Super Mario Bros. 2*
  and *3* share, and how far back it goes.
- [The player behind *Metroid*](docs/the-player-behind-metroid.md): one music player
  in 14 Nintendo games, from *Duck Hunt* to *Dr. Mario*.
- [Scoring instructions](docs/scoring-instructions.md): a table like BLOSUM62, but
  learned from 6502 code.

### Can the maps be trusted?

ROMAtlas's maps are largely made by AI agents, and they don't mark where
subroutines start. We work that out: if nothing nearby leads to some code, then
something further off must call it. *Felix the Cat* has a map there and a
disassembly made by hand, so we compared them. Of the subroutines with 8 or more
instructions, we found 305 from the map and 301 from the disassembly. 254 start
in the same place, and 235 of those are the same all through. Most of what we
missed is in jump tables, where other code also leads.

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
| our search | 261 (89%) | 0 of 89 |
| `blastp`, as it comes | 243 (83%) | 0 of 89 |
| `blastp`, no composition adjustment | 269 (91%) | 57 of 89 |
| `blastp`, short-query settings | 272 (93%) | 50 of 89 |
| our own alignment, made for 6502 code | 269 (91%) | not measured |

"Significant" means an E-value of 0.001 or less. The shuffled routines are
the real ones with their letters in random order, so they should find
nothing. BLAST allows for sequences that use some letters far more than
others, as code does. Turning that off finds more, but its E-values stop
meaning anything. That's why `search` stopped using BLAST. It gives up a few
right answers here, and in return its E-values can be believed.

The bigger test is 26 games by many companies. We searched them for 400 routines,
picked at random, first with BLAST and our own alignment together, as `search`
used to, and then the new way:

| | With BLAST | Now |
|---|---|---|
| matches between companies with nothing to do with each other | 227 | 17 |
| known distant relatives found, of 148 | 67 | 86 |

The relatives come from the families in
[Scoring instructions](docs/scoring-instructions.md), which the scores were
learned from, so the second row flatters the new search a little.

This is an easy test: the games share a library and an author. Most of the
misses are routines that share a name but not a job. And of the 62 searches
for a routine the other game doesn't have, plain `blastp` still gave 10 a
"significant" hit: related code, perhaps, but not the same routine.

A first look at games by other people: *Concentration Room* and *Thwaite*
had 15 significant hits between them with BLAST. The strongest pairs a routine of 143
instructions with one of 161, with an E-value of 10⁻⁹¹. *LJ65* has a version
of it too. It turned out to be a music player, and
[A family of three](docs/a-family-of-three.md) tells its story. A small
E-value isn't proof of a shared ancestor, though: some hits line up only a few
instructions, so look at how many are the same.

To run it, with BLAST+ from `conda env create -f environment.yml`:

```
clojure -M:run benchmark ../nes-cljs/resources/public/roms/cartridj/{hopper,tower,star-run,alienscape,catch}.nes
```

## How much does the kind of log matter?

We recorded 75 seconds of *Super Mario Bros. 3* on nes-cljs's console, and saved
it in all three formats. It's a big game, with 32 banks of ROM. The full log
gives 173 subroutines. From the other two:

| Log | Found | Exactly the same as with the full log |
|---|---|---|
| Mesen format | 185 | 165 |
| FCEUX format | 156 | 156 |

Mesen's marks where each subroutine starts, so little is missed, but some of the
extra ones may be data mistaken for code. FCEUX's doesn't, so it misses some,
but gets the rest right. With no log at all, only 5 are found.

## Limits

- **Logs only know what was played.** The rest is found by following the
  code, which can't see through jump tables.
- **Big games are harder.** They swap banks of ROM in and out of the same
  addresses, and without a log most of the code can't be found. nes-cljs's and
  FCEUX's logs say where each bank was. Mesen's don't, so it's worked out from
  the calls in the code, and jump tables from the jumps.
- **Few real logs have been tried**: two from Mesen 2 and one from FCEUX. The big
  games among them both have the same kind of cartridge (MMC3).
- **Mesen 1 and BizHawk** logs aren't supported.

## The website

It's in `site/`, made with [Astro](https://astro.build/) and TypeScript. The stories
come from `docs/`, and the charts from the files in `site/src/data`. Those have
summaries of the games, but none of their code. To work on it:

```
cd site
npm install
npm run dev
```

To make the data again from your own collection and ROMs:

```
clojure -J-Xmx16g -M:run site-data data/roms
```

`games.json` is the one file there that's kept by hand: titles, companies (with what
the list first said, if we've corrected it), years, and which picture to show from the
[libretro thumbnails](https://github.com/libretro-thumbnails/libretro-thumbnails).
Most of it is from the [libretro database](https://github.com/libretro/libretro-database),
so that file is shared under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

## Tests

```
clojure -M:test
```
