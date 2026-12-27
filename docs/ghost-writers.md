# The ghost writers

*This has pictures: [read it on the website](https://dfornika.github.io/blast-processing/stories/ghost-writers/).*

*Bases Loaded* says Jaleco on the box. *Dusty Diamond's All-Star Softball* says
Brøderbund, and *Frankenstein: The Monster Returns* says Bandai. None of them
mentions **Tose**, the company that made all three. Tose has worked on
[more than 2,000 games](https://gdri.smspower.org/wiki/index.php/Tose), and is known
for not talking about it.

You can see it in the code, though.

## 98 odd couples

We compared 235 NES games, and found 266 pairs that share a lot of code. Most were by
the same company, but 98 weren't, according to our list of credits.

So we looked those up. The best source was the
[Game Developer Research Institute](https://gdri.smspower.org/), whose members have
spent years working out who really made what. We found an explanation for 96 of the
98. Most often, one uncredited studio made both games:

<!-- figure: studios -->

That's 28 credits corrected, out of 235. With those fixed, only 27 of the 98 pairs are
still by different companies. It isn't that anybody lied. Lists like ours
tend to name whoever made the arcade original, or whoever's name was on the box.

## Two ways to share

Two games can have a lot in common for quite different reasons, and you can see which
by looking at *where* the shared code is:

<!-- figure: shared -->

The first pair was made by one studio, **Micronics**. It shares little pieces from all
over: moving things, drawing things, the dull jobs every game has.

The second pair shares one solid block, and hardly anything else. It's a music player.

## The man who took his music with him

*The Blue Marlin* is a fishing game by Hot-B. *Crash 'n the Boys* is a sports brawler
by Technos, the makers of *Double Dragon*. Why would they have the same music player?

[Michiya Hirasawa](https://gdri.smspower.org/wiki/index.php/Michiya_Hirasawa) did the
sound programming at Technos, for games like *Double Dragon II* and *Nintendo World
Cup*. In 1991 he started his own company, [Mint](https://gdri.smspower.org/wiki/index.php/Mint).
And Mint programmed *The Blue Marlin*.

There are more like that:

- ***Last Action Hero*** has the same player as *Nightshade*, by Beam Software in
  Australia. It was made by Teeny Weeny Games in Britain, which was
  [started by the person who set up Beam's office there](https://gdri.smspower.org/wiki/index.php/Teeny_Weeny_Games).
- ***Ferrari Grand Prix Challenge*** has the same one as *James Bond Jr.*, because
  [Eurocom did the sound for both](https://gdri.smspower.org/wiki/index.php/Eurocom).
- ***Friday the 13th*, *The Krion Conquest* and *Little Samson*** all use the one
  [Tsukasa Masuko](https://www.vgmpf.com/Wiki/index.php/Tsukasa_Masuko) wrote at
  Atlus.

In 43 of the 98 pairs, at least three quarters of the shared code fits in a stretch of
4 KB. All but one of those stretches have sound code in them.

## Marking our own homework

It's easy to be impressed by matches you've gone looking for. A fair test needs an
answer key made by somebody else.

There is one. The Video Game Music Preservation Foundation keeps
[a list of NES games by which music player they use](https://www.vgmpf.com/Wiki/index.php/Famicom/NES_Sound_Driver_List).
It has 222 of our games. So for each game, we took the one with the most similar sound
routine, and checked if the list has them together:

| | Agrees with the list |
|---|---|
| Strong matches | 104 of 107 (97%) |
| All matches | 137 of 157 (87%) |
| By luck | 3% |

That's a much better barcode than [reading the controllers](is-there-a-barcode.md).
But it tells you whose *music player* a game has, which isn't always who made the game.

The list even splits Capcom's games into the same
[two families](two-capcoms.md) that we found.

## The three it got wrong

The three strong matches that don't agree are all the same disagreement. They pair up
games by **Atlus**, in Tokyo, with games by **Sculptured Software**, in Utah.

What they share is only the routine that silences the sound chip. But it's 27
instructions, all the same, in the same order. It starts like this:

```
LDA #$1F
STA $4015
LDA #$C0
STA $4017
LDA #$F0
STA $4000
STA $4004
STA $400C
LDA #$80
STA $4008
LDA #$78
STA $4001
STA $4005
STA $4009
STA $400D
```

The last two lines do nothing at all. There's nothing at `$4009` or `$400D`. That's
like two students with the same wrong answer.

So we looked for it in all 706 of our ROMs. A piece of it turned up in 18:

| | Games |
|---|---|
| Atlus, from the late 1980s | *Arkanoid*, *Gotcha!*, *The Karate Kid*, *Major League Baseball*, *T&C Surf Designs*, *Xexyz* |
| Sculptured, from 1990 on | *MetalMech*, *Monopoly*, *Spot*, *Robin Hood*, *Eliminator Boat Duel*, *Day Dreamin' Davey*, *The Empire Strikes Back*, *Roger Clemens' MVP Baseball*, *Stanley*, *T&C II*, *Tecmo NBA Basketball*, *WWF Steel Cage Challenge* |

Two companies, and nobody else.

## So who copied whom?

We lined up all 18 versions, and compared the rest of the music players too.

**It's only this one routine.** Inside each company, most players share hundreds of runs
of code. Between the two, there's next to nothing. That fits what Sculptured's composer,
Paul Webb, [has said](https://www.vgmpf.com/Wiki/index.php/Paul_Webb): he mostly worked
with "audio drivers and tools developed in-house under my supervision".

**The match stops at a telling place.** The 27 instructions only talk to the sound chip.
The next ones set up the player's own memory, and from there each company goes its own
way. It's the one part of a music player that you could lift out and use in another.

**It isn't just the obvious way to do it.** A few other games set these addresses in the
same order. But they don't use the same numbers. These 18 are the only ones we have
that load `$78` and send it to `$4001`.

**Atlus had it first, and moved on.** By *Friday the 13th*, in 1989, Atlus had tidied it
up and dropped the lines that do nothing. Sculptured started using the old version in
1990, and kept it until at least 1992.

So our best guess is that somebody at Sculptured learned how to quieten the chip by
looking inside an Atlus game, then wrote the rest themselves. We can't tell which game,
as that part is the same in all six.

It could also have been handed over. One American publisher, LJN, put out games by both:
Atlus made the first *T&C Surf Designs* for it, and Sculptured made the sequel. But
Sculptured was already using the routine in *MetalMech* and *Spot*, which weren't for
LJN. Or both companies might have copied an example that we haven't seen.

If you know, [please tell us](https://github.com/dfornika/blast-processing/issues).

## What we can't say

- **Two pairs are still a mystery.** *Bad Dudes* and *Low G Man* share bits and
  pieces, and so do *Friday the 13th* and *Bonk's Adventure*.
- **Our sources compare code too.** The research institute lists it among its
  methods, for Tose and Micronics as well. So when we agree, it isn't always from
  separate evidence.
- **We don't have every game.** Our 706 ROMs are mostly from North America. Another
  company's game with the same routine would change the story.
- **"Made by" can mean many things.** A studio might have done everything, or only
  the programming. For some of these, the institute isn't sure.
- **"Strong" means a likeness of at least 0.7.** We'd picked that number before we saw
  the list. Games with no sound routine that we could find, or nobody to be grouped
  with, are left out.
