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
