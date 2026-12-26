# Two Capcoms

*This has pictures: [read it on the website](https://dfornika.github.io/blast-processing/stories/two-capcoms/).*

*DuckTales* came out in 1989, and *Chip 'n Dale: Rescue Rangers* the year after.
Both are Capcom games with Disney characters, big friendly graphics and tunes you
can still hum. You'd think they were built from the same parts.

Mostly, they weren't.

## The split

We compared 13 of Capcom's games, by how much of their code they share:

<!-- figure: capcom-tree -->

There are two families. One has *DuckTales*, *Mega Man 2*, *Bionic Commando*,
*1943*, *Gun.Smoke*, *Destiny of an Emperor* and *Code Name: Viper*. The other has
*Chip 'n Dale*, *Mega Man 3*, *Little Nemo*, *The Little Mermaid*, *Darkwing Duck*
and *Gargoyle's Quest II*.

Inside a family, games share hundreds of runs of code, sometimes thousands. Between
the families, there's a lot less. *Mega Man 3* shares 1,024 runs with *Darkwing
Duck*, and 50 with *Mega Man 2*.

The first family is from 1988 to 1990, and the second from 1990 to 1992. It looks as
if Capcom started again around 1990, and hardly looked back. *DuckTales* is the
closest thing to a bridge: it shares 345 runs with *Darkwing Duck*.

## The same genes, in the same order

When two species are related, they don't only have the same genes. They often have
them in the same order along the chromosome. Biologists call that **synteny**.

Here's the sound code from the six later games. Each block is a routine, and the
bands join each one to its relative in the next game:

<!-- figure: synteny -->

There are about 40 routines, and almost no crossed lines. Capcom wasn't rewriting
these, or even picking out the parts it needed. It dropped in the whole block, as it
was, for years.

It did change a little, and the changes mostly go by date. *Gargoyle's Quest II* and
*Darkwing Duck*, both from 1992, have exactly the same version. *Chip 'n Dale* and
*Little Nemo*, both from 1990, differ in only two routines.

## What we can't say

- **We don't know why.** New people, new tools or a new office would all fit. The
  code only shows that something changed.
- ***Mega Man 2* and *3* are incomplete.** We only see the parts that ran in a
  minute or two of play. The other games have
  [maps](https://github.com/weisserw/romatlas) of nearly all their code.
- **The tree has no real root.** We put it halfway between the two games that are
  furthest apart, so don't read it as "this one came first".
- **Capcom didn't make every Capcom game.** *SonSon* and *Ghosts 'n Goblins* are
  missing from the tree, because they belong to
  [somebody else's family](is-there-a-barcode.md#when-its-wrong-it-might-be-right).
