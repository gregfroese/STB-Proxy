// Pure helpers behind the phone's channel list (ChannelList.svelte): one channel per row,
// with what's on now on a second line, and the "All" view's shelves cut down to sections.

import { minutesLeftLabel, type LiveInfo } from "./homeLogic";
import type { Channel } from "./types";

/** How many rows a section of the phone's "All" view shows before "See all". */
export const SECTION_ROWS = 4;

/** A favourite of the Account or of one of its Blocks: the star on a card or row. */
export function isStarred(channel: Pick<Channel, "favourite" | "blockFavourites">): boolean {
  return channel.favourite || channel.blockFavourites.length > 0;
}

/** A row's second line: what's on now and the time left, or that there's no guide data. */
export interface RowLine {
  /** The programme is new (the NEW mark goes before the text). */
  isNew: boolean;
  text: string;
}

export function rowLine(info: LiveInfo): RowLine {
  if (!info.now) return { isNew: false, text: "No guide data" };
  return {
    isNew: info.now.isNew === true,
    text: [info.now.title, minutesLeftLabel(info.minutesLeft)].filter(Boolean).join(" · "),
  };
}

/** A shelf cut to its first rows, with how many it holds when "See all" has more to show. */
export interface Section<T> {
  rows: T[];
  /** The whole count for "See all N", or null when every row is already shown. */
  seeAll: number | null;
}

export function section<T>(items: T[], size = SECTION_ROWS): Section<T> {
  return {
    rows: items.slice(0, size),
    seeAll: items.length > size ? items.length : null,
  };
}
