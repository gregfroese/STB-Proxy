// What the app bar needs to know about this login's Downloads: whether it may download and
// how many it has. Loaded once per sign-in (On Demand on); the Downloads screen and the
// title page keep it up to date.

import { writable } from "svelte/store";
import { loadDownloads } from "./onDemand";

export interface DownloadsInfo {
  canDownload: boolean;
  count: number;
}

export const downloadsInfo = writable<DownloadsInfo | null>(null);

let inflight: Promise<void> | null = null;
let loaded = false;
/** Bumped on reset, so an answer for the last login is dropped. */
let generation = 0;

export function loadDownloadsInfo(): Promise<void> {
  if (loaded) return Promise.resolve();
  if (inflight) return inflight;
  const mine = generation;
  inflight = (async () => {
    try {
      const answer = await loadDownloads();
      if (mine !== generation) return;
      downloadsInfo.set({ canDownload: answer.canDownload, count: answer.items.length });
      loaded = true;
    } catch {
      // No Downloads entry until a later screen asks again.
    } finally {
      if (mine === generation) inflight = null;
    }
  })();
  return inflight;
}

/** A fresh list from the server (the Downloads screen, or a title page asking for one). */
export function noteDownloads(answer: { canDownload?: boolean; count: number }): void {
  downloadsInfo.update((info) => ({
    canDownload: answer.canDownload ?? info?.canDownload ?? false,
    count: answer.count,
  }));
  loaded = true;
}

/** Signed out or another login: forget it. */
export function resetDownloads(): void {
  generation += 1;
  inflight = null;
  loaded = false;
  downloadsInfo.set(null);
}
