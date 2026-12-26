# The player behind *Metroid*

*Metroid* is lonely and strange, and its music hardly seems to want to be music.
*Dr. Mario* is a bright puzzle game with a tune called *Fever*. They came out four
years apart. When we compared *Metroid*'s code with 234 other games, *Dr. Mario*
was its closest relative by far.

What they share is the music player. It turned out to be a much older story than
either game.

## The match

```
$ clojure -M:run search metroid:03C4B
metroid:03C4B ContinueMusic, 164 instructions
  dr-mario:05AFB sub_DAFB       130 of 192 the same (of 164 and 280), E = 2e-75
  dr-mario:05D15 sub_DD15       126 of 187 the same (of 164 and 301), E = 6e-73
```

That's all of it: in a collection of 235 games, nothing else has a relative of this
routine. (The second is another way into the same code.)

A music player is a small program that runs 60 times a second. It reads a tune
from the cartridge, a byte or two at a time, and tells the sound chip what to do.
The names here come from a
[disassembly of *Metroid*](https://github.com/nmikstas/metroid-disassembly), so
we can see what each part is for.

## They read the same sheet music

For each of the four channels, the tune is a list of bytes. This is how both
games read them:

| Byte | Meaning |
|---|---|
| `00` | the end |
| `B0` to `BF` | how long the next notes last |
| `C0` to `FE` | start of a phrase to repeat, and how many times |
| `FF` | end of the phrase: go back, if there are repeats left |
| anything else | a note |

Here's the part that deals with repeats. `~` marks lines where only an address
differs:

```
  Metroid                               Dr. Mario
  BAE6  TAY                          =  DE41  TAY
  BAE7  CMP #$FF                     =  DE42  CMP #$FF
  BAE9  BEQ $BAF4                    =  DE44  BEQ $DE4F
  BAEB  AND #$C0                     =  DE46  AND #$C0
  BAED  CMP #$C0                     =  DE48  CMP #$C0
  BAEF  BEQ $BB04                    =  DE4A  BEQ $DE5F
  BAF1  JMP $BB1C                    ~  DE4C  JMP $DEAA
  BAF4  LDA $0624,X                  ~  DE4F  LDA $06BC,X
  BAF7  BEQ $BB13                    =  DE52  BEQ $DE6E
  BAF9  DEC $0624,X                  ~  DE54  DEC $06BC,X
```

## What *Dr. Mario* added

The new code is mostly slotted in between old lines. It gives composers more to
work with:

- **Phrases.** In *Metroid*, each channel is one long list. In *Dr. Mario*, it's a
  list of phrases, so a tune can use the same one in several places.
- **Changes in the middle of a tune.** Three new bytes: `9F` for a different
  instrument, `9E` for a different speed, and `9C` to move everything up or down.
- **Notes that move.** A held note can wobble (vibrato), or slide.

## Who else has it?

Our collection only has games with a map, a listing or a log. But those ten lines
are unusual, so we can look for them in any ROM. Keep the instructions, put `??`
for the addresses, and try all 706 ROMs we have, most of them games sold in North
America:

```
$ clojure -M:run scan 'C9 FF F0 ?? 29 C0 C9 C0 F0' roms
```

It takes 5 seconds, and finds **14 games**. (Two more are cartridges that have
*Duck Hunt* on them as well.)

| Year | Games |
|---|---|
| 1984 | *Wild Gunman*, *Duck Hunt*, *Hogan's Alley*, *Urban Champion* |
| 1985 | *Balloon Fight*, *Wrecking Crew*, *Gyromite*, *Stack-Up* |
| 1986 | *Metroid*, *Kid Icarus*, *Gumshoe* |
| 1989 | *Tetris* |
| 1990 | *Dr. Mario*, *Barker Bill's Trick Shooting* |

They're all by Nintendo. And they have something else in common:
[**Hirokazu Tanaka**](https://en.wikipedia.org/wiki/Hirokazu_Tanaka), who made
music and sound for Nintendo from 1980 to 1999. Wikipedia credits him with the
music for the first 13. The last is on
[another list](https://www.vgmpf.com/Wiki/index.php/Hirokazu%20Tanaka) of his
work.

We searched for nine bytes of code, and got back a composer's career.

## Watching it grow

This compares the main part of the player in each game: instructions that are the
same, out of those that line up.

| | 1985 | 1986 | 1989-90 |
|---|---|---|---|
| ***Wrecking Crew*, *Gyromite*, *Stack-Up*** | 136/136 | 91 to 93, of about 168 | 85/197 |
| ***Metroid*** | 93/166 | 153/159 with *Kid Icarus* | 129/191 |
| ***Dr. Mario*** | 85/197 | 129 to 131, of about 190 | 248/248 with *Tetris* |

<!-- figure: players-tree -->

- **1984.** Only a scrap is there: the 19 instructions that handle repeats. They're
  the same in all four games. The rest of the player has separate code for each
  channel.
- **1985.** One loop now does all four channels. *Wrecking Crew*, *Gyromite* and
  *Stack-Up* have the same instructions, and *Balloon Fight* is nearly there.
- **1986.** Each note can have a shape, getting louder or fading as it plays.
  *Metroid* and *Gumshoe* match in 159 places out of 163.
- **1989.** Phrases, wobbles and changes of speed arrive by *Tetris*. *Dr. Mario*, a
  year later, has the same instructions, all 248.

You can see how *Metroid* carries it around, too. Here's the whole cartridge. The
music player is at the right of the first six rows:

<!-- figure: metroid-map -->

So *Dr. Mario* didn't get its player from *Metroid*. It got *Tetris*'s, and
*Metroid*'s is an earlier version of the same thing.

## Did Tanaka write it?

The code can't tell us who typed it. But the
[Video Game Music Preservation Foundation](https://www.vgmpf.com/Wiki/index.php/Hirokazu%20Tanaka)
says that on the NES he first used a sound driver by his colleague Yukio Kaneoka,
and later reprogrammed it for his own use. A player that starts as a scrap in
1984 and keeps being rebuilt is what you'd expect to see.

It wasn't Nintendo's only player. *Zelda* and two *Super Mario Bros.* games share
[a different one](a-nintendo-heirloom.md#the-other-heirlooms).

## What we can't say

- **We don't have every game.** Several of Tanaka's only came out in Japan.
- **Not everything of his has it.** The same list credits him with the sound
  driver of *NES Open Tournament Golf* (1991), and these bytes aren't there. Maybe
  he'd moved on by then.
- **A few bytes can miss things.** A rewritten version of the same idea wouldn't
  match.
- **Credits from that time are patchy.** Games often had none, and both lists are
  put together by fans.

## Try it

You need your own *Metroid* ROM. *Dr. Mario* comes from its listing:

```
git clone https://github.com/cyneprepou4uk/NES-Games-Disassembly
git clone https://github.com/nmikstas/metroid-disassembly
clojure -M:run add-listing "NES-Games-Disassembly/Dr. Mario"
clojure -M:run add-metroid metroid.nes metroid-disassembly
clojure -M:run search metroid:03C4B
```

With fewer games to compare, the E-values will be different.
