# Is there a barcode?

*This has pictures: [read it on the website](https://dfornika.github.io/blast-processing/stories/is-there-a-barcode/).*

Biologists can tell what species something is from a scrap of DNA. For bacteria,
they read a gene called **16S**, which is part of the machinery for making
proteins. It works because every cell needs one, and because it changes slowly:
close relatives have nearly the same one, and distant relatives don't.

Games never evolved like that. Nobody's code *has* to descend from anybody else's.
But there are chores that nearly every NES game has to do. Could one of them work
as a barcode?

## A chore every game has

Reading the controllers is a good candidate. A game does it 60 times a second,
always through the same address, `$4016`, and once it works there's no reason to
touch it again.

We looked for that routine in 235 games, and found it in 223.

<!-- figure: barcodes -->

Each column is one game, read from top to bottom, with companies kept together.
Look for runs of columns that match: those are programmers using what they already
had.

## Putting it to the test

For each game, we found the one with the most similar routine, and asked: is it by
the same company? Then we dealt the companies out at random, 100 times, to see how
often you'd be right by luck.

<!-- figure: genes -->

So yes, there's something there. Reading the controllers gets it right about ten
times as often as luck. But it's no 16S. It's right less than half the time, partly
because it's so short: with about 20 instructions, there are only so many ways to
do it.

Music players do better. They're longer, there are many ways to write one, and
composers held on to theirs for years, like
[the one behind *Metroid*](the-player-behind-metroid.md).

Best of all is to give up on one gene and compare everything. Biologists did the
same, once reading whole genomes got cheap.

## When it's wrong, it might be right

Some of the "mistakes" looked odd. *Marble Madness* is credited to Milton Bradley,
and *Super Off Road* to Leland, but their closest relatives were games by Rare. So
we checked.

The credits we used come from a list made by fans, and for some games it names the
company behind the arcade original. The NES versions were often made by somebody
else:

| Game | Our list said | Its closest relative | Who really made it |
|---|---|---|---|
| *Super Off Road* | Leland | *A Nightmare on Elm Street*, by Rare | [Rare](https://en.wikipedia.org/wiki/Super_Off_Road) |
| *Indy Heat* | Leland | *A Nightmare on Elm Street*, by Rare | [Rare](https://en.wikipedia.org/wiki/List_of_Rare_games) |
| *Marble Madness* | Milton Bradley | *IronSword*, by Rare | [Rare](https://en.wikipedia.org/wiki/List_of_Rare_games) |
| *Jordan vs Bird* | Electronic Arts | *John Elway's Quarterback*, by Rare | [Rare](https://en.wikipedia.org/wiki/List_of_Rare_games) |
| *Ghosts 'n Goblins* | Capcom | *Ikari Warriors*, by Micronics | [Micronics](https://en.wikipedia.org/wiki/Ghosts_%27n_Goblins_(video_game)) |
| *SonSon* | Capcom | *Elevator Action*, by Micronics | [Micronics](https://en.wikipedia.org/wiki/SonSon) |
| *NES Open Tournament Golf* | Nintendo | *Adventures of Lolo 3*, by HAL | [Nintendo and HAL](https://en.wikipedia.org/wiki/NES_Open_Tournament_Golf) |

We'd counted every one of those as a failure. The code knew who wrote it.

Studios like Micronics made games for other companies, and often weren't named.
We've since gone looking for more of them, and
[found quite a few](ghost-writers.md). A likeness alone isn't proof, though.
Code could also be licensed, copied from a manual, or carried by someone changing
jobs.

## How it was done

- **The barcode test** uses [scores learned from 6502 code](scoring-instructions.md)
  to compare routines. If a game has several that could be the one, the best match
  counts.
- **"The whole game"** counts runs of 12 instructions that two games share, with
  addresses left out. Runs found in more than 60 games are ignored, as everybody
  used those.
- **The same company** means the same developer or publisher. Only games with
  another by the same company in the collection are counted.
- **These are the credits as we first had them.** With
  [28 corrected](ghost-writers.md), reading the controllers scores 46%, music players
  72% and the whole game 76%. But we used the matches to find those mistakes, so
  that's not a fair test.
- **It isn't a fair sample.** These are the games we happen to have ROMs and maps
  for. Better-known companies may be easier to match, as they have more games here.
