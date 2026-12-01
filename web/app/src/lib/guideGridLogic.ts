// The grid Guide's arithmetic: its time window, the half-hour slots along the top, and
// where each programme's cell sits in a channel's row. Times are epoch seconds.

import type { GuideProgramme } from "./types";

export const SLOT_SECONDS = 1800;
/** The grid shows this much schedule (the server's /api/guide/grid caps a window at 12 h). */
export const GRID_HOURS = 12;
/** Channels per /api/guide/grid request, so a big Block never makes a huge URL. */
export const GRID_BATCH = 80;

export interface GridWindow {
  from: number;
  to: number;
}

/** From half an hour before now (on a half-hour boundary) for `hours` hours. */
export function gridWindow(nowSec: number, hours = GRID_HOURS): GridWindow {
  const from = Math.floor((nowSec - SLOT_SECONDS) / SLOT_SECONDS) * SLOT_SECONDS;
  return { from, to: from + hours * 3600 };
}

/** The start of every half-hour column in the window. */
export function timeSlots(window: GridWindow): number[] {
  const slots: number[] = [];
  for (let t = window.from; t < window.to; t += SLOT_SECONDS) slots.push(t);
  return slots;
}

export interface Cell {
  programme: GuideProgramme;
  /** Minutes from the window's start to the visible start of the cell. */
  offset: number;
  /** Visible minutes (clipped to the window). */
  span: number;
}

/** A row's cells, in time order, clipped to the window; overlaps keep the earlier one. */
export function rowCells(programmes: GuideProgramme[], window: GridWindow): Cell[] {
  const cells: Cell[] = [];
  let cursor = window.from;
  for (const programme of [...programmes].sort((a, b) => a.start - b.start)) {
    const start = Math.max(programme.start, window.from, cursor);
    const stop = Math.min(programme.stop, window.to);
    if (stop <= start) continue;
    cells.push({ programme, offset: (start - window.from) / 60, span: (stop - start) / 60 });
    cursor = stop;
  }
  return cells;
}

/** The `channels=` values for a set of Channels, in batches of `size`. */
export function channelBatches(
  channels: { portal: string; channelId: string }[],
  size = GRID_BATCH,
): string[] {
  const keys = channels.map((channel) => `${channel.portal}:${channel.channelId}`);
  const batches: string[] = [];
  for (let i = 0; i < keys.length; i += size) batches.push(keys.slice(i, i + size).join(","));
  return batches;
}

/** Where along the row "now" is, in minutes from the window's start (null outside it). */
export function nowOffset(nowSec: number, window: GridWindow): number | null {
  if (nowSec < window.from || nowSec >= window.to) return null;
  return (nowSec - window.from) / 60;
}

/** Paging stops this far ahead (no portal sends a longer guide). */
export const MAX_AHEAD_SECONDS = 7 * 24 * 3600;

/** A window of `hours` starting at `from`. */
export function windowFrom(from: number, hours = GRID_HOURS): GridWindow {
  return { from, to: from + hours * 3600 };
}

/** The next page: it starts half an hour before this one ends, so a programme that spans
 * the edge shows on both. null once it would be too far ahead. */
export function laterWindow(current: GridWindow, nowSec: number): GridWindow | null {
  const from = current.to - SLOT_SECONDS;
  return from - nowSec > MAX_AHEAD_SECONDS
    ? null
    : windowFrom(from, (current.to - current.from) / 3600);
}

/** Tonight's page: from 6 PM today (local time), while that's still ahead; else null. */
export function tonightWindow(nowSec: number, hours = GRID_HOURS): GridWindow | null {
  const evening = new Date(nowSec * 1000);
  evening.setHours(18, 0, 0, 0);
  const from = evening.getTime() / 1000;
  return nowSec < from ? windowFrom(from, hours) : null;
}

function startOfDay(sec: number): number {
  const day = new Date(sec * 1000);
  day.setHours(0, 0, 0, 0);
  return day.getTime() / 1000;
}

const WEEKDAY = new Intl.DateTimeFormat(undefined, { weekday: "long" });

/** What the page shows, for the Guide's sub line: "Today" for the Now page, else
 * "Tonight from 6:00 PM", "Tomorrow from 5:30 AM" or "Friday from 5:30 AM". */
export function windowLabel(
  window: GridWindow | null,
  nowSec: number,
  clockTime: (sec: number) => string,
): string {
  if (window == null) return "Today";
  const days = Math.round((startOfDay(window.from) - startOfDay(nowSec)) / 86400);
  const hour = new Date(window.from * 1000).getHours();
  const day =
    days === 0
      ? hour >= 17
        ? "Tonight"
        : "Today"
      : days === 1
        ? "Tomorrow"
        : WEEKDAY.format(new Date(window.from * 1000));
  return `${day} from ${clockTime(window.from)}`;
}

/** "Guide updated 12 min ago" from the server's `loadedAt` (epoch seconds), or null. */
export function guideUpdatedText(
  loadedAt: number | null | undefined,
  nowSec: number,
): string | null {
  if (loadedAt == null || !Number.isFinite(loadedAt) || loadedAt <= 0) return null;
  const minutes = Math.max(0, Math.floor((nowSec - loadedAt) / 60));
  if (minutes < 1) return "Guide updated just now";
  if (minutes < 60) return `Guide updated ${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 48) return `Guide updated ${hours} h ago`;
  return `Guide updated ${Math.floor(hours / 24)} days ago`;
}
