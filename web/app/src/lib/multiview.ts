import { get, writable } from "svelte/store";
import {
  emptyTiles,
  multiviewSnapshot,
  parseSnapshot,
  restoreTiles,
  type MultiviewLayout,
  type MultiviewSnapshot,
  type MultiviewTile,
} from "./multiviewLogic";
import type { PlaybackError } from "./playerLogic";
import type { Channel } from "./types";

export const tiles = writable<MultiviewTile[]>(emptyTiles());
export const layout = writable<MultiviewLayout>("big");
export const audioSlot = writable<number | null>(null);
export const tileErrors = writable<Record<number, PlaybackError | null>>({});

const STORAGE_PREFIX = "stbproxy.multiview:";

/** Where the signed-in Account's grid is kept on this device; null while signed out. */
let storageKey: string | null = null;
/** The saved grid not yet matched to the lineup (the tiles need Channel objects). */
let pending: MultiviewSnapshot | null = null;

function read(key: string): MultiviewSnapshot | null {
  try {
    const raw = localStorage.getItem(key);
    return raw ? parseSnapshot(JSON.parse(raw)) : null;
  } catch {
    return null;
  }
}

function save(): void {
  if (storageKey == null || pending != null) return; // don't overwrite a grid not yet restored
  try {
    const snapshot = multiviewSnapshot(get(tiles), get(layout), get(audioSlot));
    if (snapshot.keys.every((key) => key == null)) localStorage.removeItem(storageKey);
    else localStorage.setItem(storageKey, JSON.stringify(snapshot));
  } catch {
    /* private mode / storage disabled: the grid lasts this visit only */
  }
}

/**
 * The Account whose grid this device remembers (undefined: signed out; null: the
 * operator login). Switching Accounts starts from that Account's saved grid.
 */
export function setMultiviewAccount(account: string | null | undefined): void {
  const key = account === undefined ? null : `${STORAGE_PREFIX}${account ?? "(operator)"}`;
  if (key === storageKey) return;
  storageKey = null;
  tiles.set(emptyTiles());
  layout.set("big");
  audioSlot.set(null);
  tileErrors.set({});
  pending = key ? read(key) : null;
  if (pending) layout.set(pending.layout);
  storageKey = key;
}

/** Fills the grid from the saved one once the lineup is known (Multiview calls it). */
export function restoreMultiview(channels: Channel[]): void {
  if (!pending || channels.length === 0) return;
  const snapshot = pending;
  pending = null;
  tiles.set(restoreTiles(snapshot, channels));
  layout.set(snapshot.layout);
  audioSlot.set(snapshot.audio);
  save();
}

tiles.subscribe(save);
layout.subscribe(save);
audioSlot.subscribe(save);

/** Signed out (an expired or revoked login): clear the grid on screen, keep the saved one. */
export function resetMultiview(): void {
  storageKey = null;
  pending = null;
  tiles.set(emptyTiles());
  layout.set("big");
  audioSlot.set(null);
  tileErrors.set({});
}
