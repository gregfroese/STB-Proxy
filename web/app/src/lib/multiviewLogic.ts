// Ported from the Android MultiviewLogic.kt (spec 2.5). D-pad moveFocusSlot and
// the proactive tuner budget are dropped: the web Multiview is reactive-503 only.

import type { Channel } from "./types";
import type { PlaybackError } from "./playerLogic";

/** Web grid slots (spec 2.5: up to 3×3). */
export const MULTIVIEW_SLOTS = 9;

export type MultiviewLayout = "big" | "2x1" | "1x2" | "2x2" | "3x3";

export const LAYOUTS: { key: MultiviewLayout; label: string }[] = [
  { key: "big", label: "Big + strip" },
  { key: "2x1", label: "2×1" },
  { key: "1x2", label: "1×2" },
  { key: "2x2", label: "2×2" },
  { key: "3x3", label: "3×3" },
];

export interface MultiviewTile {
  slot: number;
  channel: Channel | null;
}

/** A fresh grid of `count` empty tiles. */
export function emptyTiles(count = MULTIVIEW_SLOTS): MultiviewTile[] {
  return Array.from({ length: count }, (_, slot) => ({ slot, channel: null }));
}

/** How many tiles a layout shows. */
export function visibleCount(layout: MultiviewLayout): number {
  return { big: 4, "2x1": 2, "1x2": 2, "2x2": 4, "3x3": 9 }[layout];
}

/** The Tiles a layout shows, in slot order. */
export function visibleTiles(tiles: MultiviewTile[], layout: MultiviewLayout): MultiviewTile[] {
  return tiles.slice(0, visibleCount(layout));
}

/** Exchange the channels held by slots a and b. */
export function swapTiles(tiles: MultiviewTile[], a: number, b: number): MultiviewTile[] {
  if (a === b) return tiles;
  const tileA = tiles.find((tile) => tile.slot === a);
  const tileB = tiles.find((tile) => tile.slot === b);
  if (!tileA || !tileB) return tiles;
  return tiles.map((tile) => {
    if (tile.slot === a) return { ...tile, channel: tileB.channel };
    if (tile.slot === b) return { ...tile, channel: tileA.channel };
    return tile;
  });
}

/** Clear the channel held by `slot`; the cell stays in place. */
export function removeTile(tiles: MultiviewTile[], slot: number): MultiviewTile[] {
  return tiles.map((tile) => (tile.slot === slot ? { ...tile, channel: null } : tile));
}

/** Put `channel` into `slot`. */
export function assignChannel(
  tiles: MultiviewTile[],
  slot: number,
  channel: Channel,
): MultiviewTile[] {
  return tiles.map((tile) => (tile.slot === slot ? { ...tile, channel } : tile));
}

/**
 * The single audio-source slot. Exactly one Tile is unmuted: `requested` when it
 * still holds a channel, otherwise the lowest non-empty slot.
 */
export function effectiveAudioSlot(
  tiles: MultiviewTile[],
  requested: number | null,
): number | null {
  const nonEmpty = tiles
    .filter((tile) => tile.channel != null)
    .map((tile) => tile.slot)
    .sort((a, b) => a - b);
  if (nonEmpty.length === 0) return null;
  return requested != null && nonEmpty.includes(requested) ? requested : nonEmpty[0];
}

/** What's kept of a grid between visits: each slot's `portal:channelId` (or null). */
export interface MultiviewSnapshot {
  keys: (string | null)[];
  layout: MultiviewLayout;
  audio: number | null;
}

const LAYOUT_KEYS = new Set<string>(LAYOUTS.map((option) => option.key));

export function multiviewSnapshot(
  tiles: MultiviewTile[],
  layout: MultiviewLayout,
  audio: number | null,
): MultiviewSnapshot {
  return {
    keys: tiles.map((tile) =>
      tile.channel ? `${tile.channel.portal}:${tile.channel.channelId}` : null,
    ),
    layout,
    audio,
  };
}

/** A saved snapshot, or null when `raw` isn't one (old, hand-edited or corrupt). */
export function parseSnapshot(raw: unknown): MultiviewSnapshot | null {
  if (typeof raw !== "object" || raw == null) return null;
  const value = raw as { keys?: unknown; layout?: unknown; audio?: unknown };
  if (!Array.isArray(value.keys) || typeof value.layout !== "string") return null;
  if (!LAYOUT_KEYS.has(value.layout)) return null;
  const keys = value.keys
    .slice(0, MULTIVIEW_SLOTS)
    .map((key) => (typeof key === "string" && key ? key : null));
  const audio =
    typeof value.audio === "number" && Number.isInteger(value.audio) ? value.audio : null;
  return { keys, layout: value.layout as MultiviewLayout, audio };
}

/** The tiles a snapshot names, skipping channels no longer in the lineup. */
export function restoreTiles(snapshot: MultiviewSnapshot, channels: Channel[]): MultiviewTile[] {
  const byKey = new Map(
    channels.map((channel) => [`${channel.portal}:${channel.channelId}`, channel]),
  );
  return emptyTiles().map((tile) => {
    const key = snapshot.keys[tile.slot];
    return { ...tile, channel: key ? (byKey.get(key) ?? null) : null };
  });
}

/**
 * Brings `channel` (the one the player was showing) into the grid: the tile that already
 * has it, else tile 1 when it's empty, else the first empty tile on show, else tile 1.
 * Returns the new tiles and the slot it's in, for the sound to follow.
 */
export function seedTile(
  tiles: MultiviewTile[],
  layout: MultiviewLayout,
  channel: Channel,
): { tiles: MultiviewTile[]; slot: number } {
  const same = (other: Channel | null) =>
    other != null && other.portal === channel.portal && other.channelId === channel.channelId;
  const existing = tiles.find((tile) => same(tile.channel));
  if (existing) return { tiles, slot: existing.slot };
  const shown = visibleTiles(tiles, layout);
  const slot =
    shown[0]?.channel == null ? 0 : (shown.find((tile) => tile.channel == null)?.slot ?? 0);
  return { tiles: assignChannel(tiles, slot, channel), slot };
}

export type TileStatus =
  | { kind: "empty" }
  | { kind: "live" }
  | { kind: "tuner_busy"; message?: string }
  | { kind: "failed"; error: PlaybackError };

/** Derives a Tile's status from its own last error (reactive 503 folds into busy). */
export function tileStatus(tile: MultiviewTile, error: PlaybackError | null): TileStatus {
  if (tile.channel == null) return { kind: "empty" };
  if (error?.kind === "all_tuners_busy") {
    return error.message ? { kind: "tuner_busy", message: error.message } : { kind: "tuner_busy" };
  }
  if (error != null) return { kind: "failed", error };
  return { kind: "live" };
}
