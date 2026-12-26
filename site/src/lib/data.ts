import gamesJson from '../data/games.json';
import barcodesJson from '../data/barcodes.json';
import sharingJson from '../data/sharing.json';
import treesJson from '../data/trees.json';
import syntenyJson from '../data/synteny.json';
import mapsJson from '../data/maps.json';

export interface Game { id: string; title: string; dev: string | null; pub: string | null; year: string | null; art: string | null; /** Who the credits list says, if we've corrected it. */ listed?: string | null }
export interface Relative { game: string; runs: number; overlap: number }
export interface Barcode { routine: string; jobs: string; start: number; closest: string; likeness: number }
export interface Gene { id: string; name: string; found: number; right: number; tries: number; luck: number }
export interface TreeNode { name?: string; length: number; children?: TreeNode[] }
export interface Track { game: string; start: number; routines: { id: string; from: number; to: number }[] }

// Games that are in a tree, but not in the collection, since there's no map of them
const extras: Game[] = [
  { id: 'balloon-fight', title: 'Balloon Fight', dev: 'Nintendo', pub: 'Nintendo', year: '1985', art: 'Balloon Fight (USA)' },
  { id: 'wrecking-crew', title: 'Wrecking Crew', dev: 'Nintendo', pub: 'Nintendo', year: '1985', art: 'Wrecking Crew (World)' },
  { id: 'gyromite', title: 'Gyromite', dev: 'Nintendo', pub: 'Nintendo', year: '1985', art: 'Gyromite (World)' },
  { id: 'stack-up', title: 'Stack-Up', dev: 'Nintendo', pub: 'Nintendo', year: '1985', art: 'Stack-Up (World)' },
  { id: 'gumshoe', title: 'Gumshoe', dev: 'Nintendo', pub: 'Nintendo', year: '1986', art: 'Gumshoe (USA, Europe)' },
  { id: 'kid-icarus', title: 'Kid Icarus', dev: 'Nintendo', pub: 'Nintendo', year: '1986', art: 'Kid Icarus (USA, Europe)' },
  { id: 'tetris', title: 'Tetris', dev: 'Nintendo', pub: 'Nintendo', year: '1989', art: 'Tetris (USA)' },
  { id: 'barker-bill', title: "Barker Bill's Trick Shooting", dev: 'Nintendo', pub: 'Nintendo', year: '1990', art: "Barker Bill's Trick Shooting (USA)" },
  { id: 'duck-hunt', title: 'Duck Hunt', dev: 'Nintendo', pub: 'Nintendo', year: '1984', art: 'Duck Hunt (World)' },
];

const sorted = (list: Game[]) =>
  list.slice().sort((a, b) => sortable(a.title).localeCompare(sortable(b.title), 'en', { numeric: true }));
const sortable = (title: string) => title.replace(/^(The|A) /, '');

export const games: Game[] = sorted(gamesJson as Game[]);
const byId = new Map([...games, ...extras].map((g) => [g.id, g]));
export const inCollection = new Set(games.map((g) => g.id));
export function game(id: string): Game {
  const found = byId.get(id);
  if (!found) throw new Error(`No game called ${id}`);
  return found;
}

export const genes = barcodesJson.genes as Gene[];
export const barcodes = barcodesJson.barcodes as Record<string, Barcode>;
export const subroutines = sharingJson.subroutines as Record<string, number>;
export const relatives = sharingJson.relatives as Record<string, Relative[]>;
export const trees = treesJson as Record<'tiles' | 'players' | 'capcom', TreeNode>;
export const synteny = syntenyJson as { size: number; tracks: Track[]; links: { from: string; to: string; likeness: number; copy: boolean }[] };
export const maps = mapsJson as Record<string, string[]>;

export const totalSubroutines = Object.values(subroutines).reduce((a, b) => a + b, 0);

const houses: [RegExp, string][] = [
  [/^Nintendo/, 'Nintendo'], [/^HAL /, 'HAL'], [/^Hudson/, 'Hudson'], [/^Ocean/, 'Ocean'],
  [/^Technos/, 'Technos'], [/^(Konami|Ultra Games)/, 'Konami'], [/^(KID|Kid|Kindle Imagine Develop)$/, 'KID'],
];
export const house = (name: string | null) => (name ? houses.find(([p]) => p.test(name))?.[1] ?? name : null);
/** The company a game is filed under: its developer, or its publisher if we don't know. */
export const company = (g: Game) => house(g.dev) ?? house(g.pub) ?? 'Unknown';
export const makers = (g: Game) => new Set([house(g.dev), house(g.pub)].filter((x): x is string => !!x && x !== 'Unlicensed'));
export const sameMaker = (a: Game, b: Game) => [...makers(a)].some((m) => makers(b).has(m));

/** Games grouped by company, the companies with the most games first. */
export function byCompany(list: Game[]): [string, Game[]][] {
  const groups = new Map<string, Game[]>();
  for (const g of list) groups.set(company(g), [...(groups.get(company(g)) ?? []), g]);
  return [...groups].sort((a, b) => b[1].length - a[1].length || a[0].localeCompare(b[0]));
}

export const href = (path: string) => `${import.meta.env.BASE_URL.replace(/\/$/, '')}${path}`;
export const gameHref = (id: string) => (inCollection.has(id) ? href(`/games/${id}/`) : undefined);

// Box art stays in the libretro project's collection. wsrv.nl shrinks each
// picture from about half a megabyte to a few kilobytes, and keeps the copy.
const artHome = 'https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_Entertainment_System/master/Named_Boxarts/';
const original = (art: string) => `${artHome}${encodeURIComponent(art)}.png`;
export const artFull = (art: string) => original(art);
export const artSmall = (art: string, width: number) =>
  `https://wsrv.nl/?url=${encodeURIComponent(original(art))}&w=${width}&output=webp`;
