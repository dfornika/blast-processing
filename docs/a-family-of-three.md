# A family of three

Take three NES games with nothing obvious in common: *LJ65*, a falling-block
puzzle, *Concentration Room*, a memory card game, and *Thwaite*, where you
defend a town from missiles. Compare their machine code, and one routine
stands out. It's about 150 instructions long, it's in all three, and nearly
all of it is the same.

What is it? And can we tell how it changed from one game to the next?

## The search

```
$ clojure -M:run search lj65:01155
lj65:01155, 141 instructions
  croom:0145C              141 of 143 the same (of 141 and 143), E = 9e-66
  thwaite:00609            137 of 154 the same (of 141 and 161), E = 2e-60
```

The E-value estimates how many matches this good would turn up by
chance in a collection this size (12 games, here). For the first, that's a
decimal point with 65 zeros after it. These routines are related.

None of them is a byte-for-byte copy, though. Each game keeps its variables at
different places in memory, so nearly every address differs. That's why we
compare the instructions with their addresses left out.

## What it does

The names of routines don't survive into a ROM, but there are clues:

- **Its neighbours.** Its caller also runs a routine that writes to the sound
  chip, once for each of four channels.
- **Its data.** It reads through a list a byte at a time, and picks what to do
  by the value: play a pattern, wait, go back to a marked place.
- **A number.** *LJ65*'s version subtracts 3606. An NES in North America draws
  about 60.1 frames a second, which is 3606 a minute.

So it's the music player. Every frame it adds the song's tempo to a counter.
When the counter passes a minute's worth of frames, it's time for the next row
of the song.

To check, we ran the games in an emulator and counted the rows:

| Game | Tempo (rows a minute) | Frames | Rows expected | Rows counted |
|---|---|---|---|---|
| *Thwaite* | 300 | 2268 | 188.7 | 189 |
| *Concentration Room* | 220 | 252 | 15.4 | 15 |

(*LJ65* didn't start its music for the simple button presses we gave it.)

## How it changed

**From *LJ65* to *Concentration Room*, two instructions were added.** All 141 of
the originals are still there, in the same order:

```
  LJ65                                  Concentration Room
  D1EC  ASL A                        =  D4F3  ASL A
  D1ED  TAX                          =  D4F4  TAX
                                        D4F5  LDA #$00
                                        D4F7  STA $0396,X
  D1EE  LDA ($F0),Y                  ~  D4FA  LDA ($25),Y
  D1F0  STA $0310,X                  ~  D4FC  STA $03A4,X
```

`=` is exactly the same, and `~` is the same but for an address. The new pair
clears a channel's count of how long is left on its note, just as a new
pattern starts. Without it, the old note would hold up the new pattern.

**By *Thwaite*, it had learned three things:**

1. *To keep time in Europe.* European consoles draw 50 frames a second, not 60.
   The fixed 3606 became a look-up in a table of two:

   ```
     LJ65                                  Thwaite
                                           C624  LDY $3E
                                           C626  BEQ $C62A
                                           C628  LDY #$01
     D170  LDA $0330                    ~  C62A  LDA $056C
     D173  SBC #$16                        C62D  SBC $C7D1,Y
   ```

2. *To change instrument in the middle of a pattern.*
3. *To play two sounds for one drum hit.*

The two added instructions from *Concentration Room* are still there too, which
fits the order we've put the games in.

It wasn't just one routine, either. A set of them travelled together, which is
what you'd expect if a whole library was being reused:

| Job | *LJ65* | *Concentration Room* | *Thwaite* |
|---|---|---|---|
| play the next row (this one) | 141 | 143 | 161 |
| start a sound effect | 41 | same | same |
| work out a note's volume and pitch | 41 | same | same |
| send a channel to the sound chip | 49 | same | 56 |
| find a pattern | 14 | same | same |
| run all of these, once a frame | 10 | same | same |
| switch the sound chip on | 21 | 24 | 26 |

(Lengths are in instructions. "Same" means the same instructions as in *LJ65*.)

## Checking the answer

With real genes there's no answer key. Here there is, because all three games
are by the same person, Damian Yerrick, and the source code of the two later
ones is on GitHub. The oldest version of
[*Concentration Room*'s source](https://github.com/pinobatch/croom-nes/blob/8cad6d65/src/music.s)
there calls the routine `update_music`, and the file begins:

> part of sound engine for LJ65

In [*Thwaite*'s source](https://github.com/pinobatch/thwaite-nes/blob/v0.04/src/pentlymusic.s)
the same file has a new name, "Pently 0.03 sound engine". Both the two-instruction
change and *Thwaite*'s three are there to read. The engine is still around, as
[Pently](https://github.com/pinobatch/pently).

The order comes from the dates in the games' manuals and source: 2009 for
*LJ65*, 2010 for *Concentration Room*, 2011-2012 for *Thwaite*. The code by
itself doesn't prove it. A pair of instructions missing from one version could
have been added to the other, or taken out of the first. Biologists have the
same trouble, and settle it by looking at a more distant relative.

## What BLAST got wrong

**It found a relative that isn't one.** *Catch*, a game from another library,
has a `move-player` that matched with an E-value of 0.00005. Line the two up,
and only 6 of 20 instructions agree. An E-value says a match is surprising, not
that it's family.

**It missed one that is.** The routine that switches the sound chip on is
plainly the same in all three games: 21 of *LJ65*'s 21 instructions are in
*Concentration Room*'s 24. When we first searched, BLAST listed nothing. The
routine is mostly writes to the sound chip, so its spelling is nearly all `H`s,
`K`s and `D`s:

```
LJ65                KHKHHHKHHKHHHDDDDDKHP
Concentration Room  KHKHHHDDDKHHKHHHDDDDDKHP
Thwaite             KHKHHHDDDKHKHHKHHHDDDDDKHP
```

BLAST distrusts sequences like that, because in proteins they often match by
accident. With that caution turned off it finds both relatives easily, along
with a lot of nonsense (see the [benchmark](../README.md#does-blast-work-on-this)).

So the search doesn't use BLAST any more. It has
[scores learned from 6502 code](scoring-instructions.md), and it knows one sound
register from another, which the letters don't. Writing to the same registers in
the same order is no accident:

```
$ clojure -M:run search croom:01302
croom:01302, 24 instructions
  thwaite:0049C            24 of 26 the same (of 24 and 26), E = 4e-08
  lj65:01001               21 of 24 the same (of 24 and 21), E = 5e-07
```

*Catch*'s `move-player` isn't listed for these games any more, either.

**And we never showed it one.** *LJ65* must have a routine to start a song. Its
bytes are in the ROM, and they look like the one the other two games share. But
we find routines by following the code, and that trail never led there. A log
from someone playing the game might fill the gap.

## Try it

The two later games are free to download from their release pages:
[*Concentration Room*](https://github.com/pinobatch/croom-nes/releases) and
[*Thwaite*](https://github.com/pinobatch/thwaite-nes/releases).

```
clojure -M:run add croom.nes thwaite.nes
clojure -M:run search thwaite:00609
```

That address is for *Thwaite* v0.04. The *Concentration Room* there, v0.02a, is
a little newer than the copy we used, so its addresses are different from the
ones on this page.
