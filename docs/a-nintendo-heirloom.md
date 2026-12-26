# A Nintendo heirloom

*Super Mario Bros. 2* isn't quite a Mario game. In Japan it was *Doki Doki
Panic*, with a different cast, and Nintendo swapped in Mario and friends for
the rest of the world. *Super Mario Bros. 3* was built as a Mario game from the
start. On the surface, they have little in common beyond the name.

So do they share any code? And if they do, whose is it?

## What the two Marios share

We recorded a log of each game being played, and compared every subroutine in
one with every subroutine in the other. Most of the matches are weak: a few
instructions here and there. But a handful are nearly identical:

| What it does | *SMB2* | *SMB3* | The same |
|---|---|---|---|
| play the music | `08361` | `3E34F` | 241 of 347 |
| play a note | `086CE` | `3E7BF` | 50 of 55 |
| play a recorded sound | `082FD` | `3E2C0` | 25 of 30 |
| pick where in an instrument to start a note | `08634` | `3E756` | all 8, byte for byte |
| draw a list of tiles | `1ED0C` | `35293` | 41 of 42 |
| jump to an address in a table | `1E125` | `3FE99` | all 13 |
| switch the graphics banks | `1FF73` | `3FFAD` | all 9 |

("The same" allows for different addresses and constants. The numbers are
instructions, of those that line up.)

None of it is the *game*. There's nothing here about jumping, enemies or
levels. It's the plumbing: sound, drawing, and getting around the cartridge.

You can see what was improved, too. *SMB2* has a table of 8 recorded sounds, and it
finds the one it wants by counting along the bits of a number, one bit for each
sound. *SMB3*'s table has 16, and it just uses the number:

```
  SMB2                                  SMB3
  831A  LDY #$00
  831C  INY
  831D  LSR A
  831E  BCC $831C                       E2E4  TAY
  8320  LDA $8351,Y                  ~  E2E5  LDA $E329,Y
```

## Whose code is it?

Two games can't tell us. The code could have come from *Doki Doki Panic*, or
been shared around Nintendo all along. We need more relatives.

There's a wonderful collection of
[NES disassemblies](https://github.com/cyneprepou4uk/NES-Games-Disassembly)
that covers 26 games, line by line, with the routines labelled. Five of them are
by Nintendo. We added all 26, and searched for the routine that draws a list of
tiles:

```
smb2:1ED0C, 41 instructions
  smb3:35293                               41 of 42 the same
  smb3:30859                               39 of 42 the same
  ice-climber:00B78                        30 of 35 the same
  excitebike:013C1                         30 of 35 the same
  tennis:003F4                             31 of 36 the same
  dr-mario:036C2                           26 of 33 the same
  the-legend-of-zelda:1A0F6                26 of 33 the same
```

It's in all five Nintendo games, and none of the other 21. The oldest is
*Tennis*, from 1984, four years before *SMB2* and three before *Doki Doki Panic*.
So this one, at least, didn't start there. It's a Nintendo heirloom.

(With more games to search, it turned out that the family is bigger, and not
all Nintendo. See [How it left home](#how-it-left-home).)

## The family tree

How closely related is each pair? This counts the instructions that are the
same, out of those that line up:

| | *Tennis* | *Excitebike* | *Ice Climber* | *Zelda* | *Dr. Mario* | *SMB2* | *SMB3* |
|---|---|---|---|---|---|---|---|
| *Tennis* (1984) | | 37/39 | 37/39 | 37/50 | 37/50 | 31/36 | 32/36 |
| *Excitebike* (1984) | | | 38/38 | 35/50 | 35/50 | 30/35 | 30/36 |
| *Ice Climber* (1985) | | | | 35/50 | 35/50 | 30/35 | 30/36 |
| *Zelda* (1986) | | | | | 53/53 | 26/33 | 27/33 |
| *Dr. Mario* (1990) | | | | | | 26/33 | 27/33 |
| *SMB2* (1988) | | | | | | | 41/42 |

Three branches stand out:

- **The early games.** *Excitebike* and *Ice Climber* have the same
  instructions. *Tennis* differs by two.
- ***Zelda* and *Dr. Mario*.** Both have the same extra steps in the middle, one
  of them to put the drawing position back after changing the colours. All 53
  instructions are the same, four years apart.
- **The two Marios.** Both end in their own way. The others add up the next
  address starting with `SEC`, `TYA`. The Marios do the same sum with `INY`,
  `TYA`, `CLC`.

So the Marios are closest to each other, and probably didn't get their copies
straight from any other game here. *Doki Doki Panic* could be on their branch too: *SMB2* was
made from it. We'd need its code to know.

The part that hardly changed is the clever bit. One byte says how many tiles to
draw, whether to go across or down, and whether to repeat a single tile, and
it's all unpacked with a few shifts. Here it is in 1984 and in 1988:

```
  Tennis                                Super Mario Bros. 3
  ASL A                              =  ASL A
  PHA                                =  PHA
  LDA $09                            ~  LDA $FF
  ORA #$04                           =  ORA #$04
```

## How it left home

Later we could search 235 games, thanks to the maps in
[ROMAtlas](https://github.com/weisserw/romatlas). Here is *Tennis*'s routine
again, with some of the games it found:

| Game | Published by | Like *Tennis* | Like *Dr. Mario* |
|---|---|---|---|
| *Donkey Kong Jr. Math* | Nintendo | **39/39** | 37/50 |
| *Millipede* | HAL | **39/39** | 37/50 |
| *Donkey Kong 3* | Nintendo | 36/39 | 35/52 |
| *Super Mario Bros.* | Nintendo | 36/45 | 34/56 |
| *1943* | Capcom | 37/50 | **76/76** |
| *Golgo 13* | Vic Tokai | 37/50 | 53/55 |
| *Clash at Demonhead* | Vic Tokai | 37/50 | 53/55 |
| *Gun.Smoke* | Capcom | 27/33 | 41/41 |

*Millipede* is the early version, unchanged. HAL Laboratory
[made that one](https://tcrf.net/Millipede_(NES,_HAL_Laboratory)), and worked
closely with Nintendo for years. But how did Capcom come to have the same 76
instructions as *Dr. Mario*, two years before *Dr. Mario*?

There's a clue in the code. This version understands two extra commands in a
list of tiles: `$4C` to go and draw another list, and `$60` to come back. That's
how the **Famicom Disk System** does it. Nintendo's disk drive came out in Japan
in 1986, with a chip of ready-made routines for games to use, and one of them
draws a list of tiles. Fans have
[documented it](https://www.nesdev.org/wiki/FDS_BIOS), and
[taken it apart](https://archive.nesdev.org/FDS%20technical%20reference.txt). We
lined that up with *Dr. Mario*, and the routine is the same, instruction for
instruction.

<!-- figure: tiles-tree -->

So Nintendo built its heirloom into a machine, and anyone who made disk games
had a copy to hand. *Zelda* was a disk game first, which fits. We can't say how
each company got its copy, only that it wasn't a secret.

## The other heirlooms

- **The music player** goes back to *Zelda*. 129 of its 249 instructions there
  match *SMB2*. *SMB3*'s has grown to 404, and less of it still lines up.
- **The recorded sounds** do too: 17 instructions in a row are the same.
- **The table jump** is in *Ice Climber* and *Zelda*, instruction for
  instruction. *Tecmo World Cup Soccer*, by another company, has one that's
  close: 11 of 12. That may not mean much. There are only so many ways to write
  13 instructions with one job.

## Checking the answer

Fans have taken both Mario games apart by hand, and named the parts:

| Here | [*SMB2* disassembly](https://github.com/Xkeeper0/smb2) | [*SMB3* disassembly](https://github.com/captainsouthbird/smb3) |
|---|---|---|
| play a note | `PlayNote` | `Sound_Sq1_NoteOn_NoPAPURAMP` |
| play a recorded sound | `ProcessDPCMQueue` | `Music_PlayDMC` |
| draw a list of tiles | `UpdatePPUFromBufferWithOptions` | `Video_Misc_Updates` |
| jump to an address in a table | `JumpToTableAfterJump` | `DynJump` |

Different people, different names, same jobs. The *SMB3* one also explains why
the drawing routine turned up there twice: its author notes that it's "cloned in
its entirety" in another bank.

## What we can't say

- **We only see what was played.** The Mario logs cover part of each game.
- **There are games we haven't searched.** ROMAtlas skips those with a
  disassembly elsewhere, which includes many of Nintendo's.
- **Code can travel without a family.** A match says two routines share a past.
  It doesn't say whether a programmer moved, a file was copied, or a manual
  printed an example.

## Try it

The 26 games need no ROMs:

```
git clone https://github.com/cyneprepou4uk/NES-Games-Disassembly
clojure -M:run add-listing NES-Games-Disassembly/[!_]*/
clojure -M:run search tennis:003F4
```

For the Marios you need your own ROM and a log. The addresses are the place in
the ROM, after its header.
