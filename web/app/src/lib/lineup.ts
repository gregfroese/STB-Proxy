import { get, writable } from "svelte/store";
import { ApiError, read } from "./api";
import type { Lineup } from "./types";

export const lineup = writable<Lineup | null>(null);
export const lineupLoading = writable(false);
export const lineupError = writable<string | null>(null);
/** The portals-down banner the viewer closed (it comes back if the list of portals changes). */
export const dismissedPortalNotice = writable<string | null>(null);
/** Set once an On Demand call answers `on_demand_off`; the cached lineup can lag behind. */
export const onDemandRevoked = writable(false);

let inflight: Promise<void> | null = null;
let loadedAt: number | null = null;

export async function loadLineup(force = false): Promise<void> {
  if (inflight) return inflight;
  if (!force && get(lineup)) return;
  // A refresh of a lineup already on screen happens quietly: no "Loading…", and a
  // failed refresh keeps what's shown rather than replacing it with an error.
  const quiet = get(lineup) != null;
  if (!quiet) {
    lineupLoading.set(true);
    lineupError.set(null);
  }
  inflight = (async () => {
    try {
      lineup.set(await read<Lineup>("/api/lineup"));
      lineupError.set(null);
      loadedAt = Date.now();
    } catch (error) {
      if (!quiet) {
        lineupError.set(error instanceof ApiError ? error.message : "Could not load channels.");
      }
    } finally {
      if (!quiet) lineupLoading.set(false);
      inflight = null;
    }
  })();
  return inflight;
}

/** Reloads the lineup once it's older than `maxAgeMs` (new channels, Blocks, favourites). */
export function refreshLineupIfStale(maxAgeMs: number, now = Date.now()): void {
  if (get(lineup) != null && loadedAt != null && now - loadedAt >= maxAgeMs) {
    void loadLineup(true);
  }
}

export function clearLineup(): void {
  loadedAt = null;
  lineup.set(null);
  lineupError.set(null);
  onDemandRevoked.set(false);
}
