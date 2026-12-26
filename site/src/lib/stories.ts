export interface Story { slug: string; title: string; deck: string; games: string[] }

/** In the order to read them. The text is in docs/, one file for each. */
export const stories: Story[] = [
  { slug: 'the-player-behind-metroid', title: 'The player behind Metroid',
    deck: 'We searched 706 cartridges for nine bytes of music code, and got back one composer’s career.',
    games: ['metroid', 'dr-mario', 'tetris', 'duck-hunt'] },
  { slug: 'is-there-a-barcode', title: 'Is there a barcode?',
    deck: 'Can one small routine tell you who made a game? Sometimes it knows better than the credits do.',
    games: ['ghosts-n-goblins', 'marble-madness', 'ivan-ironman-stewart-s-super-off-road', 'son-son'] },
  { slug: 'ghost-writers', title: 'The ghost writers',
    deck: 'Studios that made games for others, and rarely got the credit. One sound programmer even took his music player with him.',
    games: ['blue-marlin-the', 'crash-n-the-boys-street-challenge', 'bases-loaded-4', 'narc'] },
  { slug: 'two-capcoms', title: 'Two Capcoms',
    deck: 'Around 1990, Capcom seems to have started again. DuckTales is on one side, and Chip ’n Dale on the other.',
    games: ['duck-tales', 'chip-n-dale-rescue-rangers', 'megaman3', 'darkwing-duck'] },
  { slug: 'a-nintendo-heirloom', title: 'A Nintendo heirloom',
    deck: 'One drawing routine goes from Tennis in 1984 to a chip inside the Famicom Disk System, and out into the world.',
    games: ['tennis', 'smb3', 'millipede', '1943-the-battle-of-midway'] },
  { slug: 'a-family-of-three', title: 'A family of three',
    deck: 'Three homebrew games, one music player, and working out which came first.',
    games: [] },
  { slug: 'scoring-instructions', title: 'Scoring instructions',
    deck: 'How we learned which 6502 instructions stand in for each other, the way BLOSUM62 was made for proteins.',
    games: [] },
];
