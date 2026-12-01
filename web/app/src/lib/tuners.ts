// The Tuner counts the live screens show (Live TV, Home, the player's Channels strip,
// Multiview), polled while one of them is up and the tab is visible. Each screen calls
// `watchTuners()` and stops with what it returns; the poll runs while any one does.

import { get, writable } from "svelte/store";
import { read } from "./api";
import {
  LOCAL_LINGER_MS,
  TUNER_POLL_MS,
  parseTuners,
  pruneLocal,
  type LocalPlays,
} from "./tunerLogic";
import type { Tuners } from "./types";

/** The last answer, or null (not loaded, signed out, or an STB-Proxy that doesn't say). */
export const tuners = writable<Tuners | null>(null);

/** The live streams this tab plays itself, so its own channels aren't "on another screen". */
export const localPlays = writable<LocalPlays>({});
/** How many players in this tab are on each channel. */
const players = new Map<string, number>();

let watchers = 0;
let timer: number | undefined;
let inflight: Promise<void> | null = null;
/** An STB-Proxy without /api/tuners: stop asking until the next sign-in. */
let unsupported = false;
/** Bumped on reset, so an answer for the last login is dropped. */
let generation = 0;

async function refresh(): Promise<void> {
  if (unsupported || inflight) return inflight ?? undefined;
  if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
  const mine = generation;
  inflight = (async () => {
    try {
      const answer = parseTuners(await read<unknown>("/api/tuners"));
      if (mine === generation) tuners.set(answer);
    } catch (error) {
      const status = (error as { status?: number } | null)?.status;
      if (mine === generation && status === 404) {
        unsupported = true;
        tuners.set(null);
      }
      // Otherwise keep what's shown; the next poll tries again.
    } finally {
      if (mine === generation) inflight = null;
    }
  })();
  return inflight;
}

function onVisibility() {
  if (document.visibilityState === "visible") void refresh();
}

/** Starts (or joins) the poll; returns the function that leaves it. */
export function watchTuners(): () => void {
  watchers += 1;
  if (watchers === 1) {
    void refresh();
    timer = window.setInterval(() => void refresh(), TUNER_POLL_MS);
    document.addEventListener("visibilitychange", onVisibility);
  }
  let left = false;
  return () => {
    if (left) return;
    left = true;
    watchers -= 1;
    if (watchers === 0) {
      window.clearInterval(timer);
      timer = undefined;
      document.removeEventListener("visibilitychange", onVisibility);
    }
  };
}

/** Look again now (a stream just started or stopped here). */
export function refreshTuners(): void {
  if (watchers > 0) void refresh();
}

/** This tab started playing a channel; the returned function says it stopped. */
export function playingLocally(key: string): () => void {
  players.set(key, (players.get(key) ?? 0) + 1);
  localPlays.update((plays) => ({ ...pruneLocal(plays, Date.now()), [key]: Infinity }));
  let stopped = false;
  return () => {
    if (stopped) return;
    stopped = true;
    const left = (players.get(key) ?? 1) - 1;
    if (left > 0) {
      players.set(key, left); // another player in this tab (a second Tile) is still on it
      return;
    }
    players.delete(key);
    const now = Date.now();
    localPlays.update((plays) => ({ ...pruneLocal(plays, now), [key]: now + LOCAL_LINGER_MS }));
  };
}

/** Signed out or another login: forget everything. */
export function resetTuners(): void {
  generation += 1;
  unsupported = false;
  tuners.set(null);
  // The players stop with their screens; what they remember goes now.
  if (players.size === 0 && Object.keys(get(localPlays)).length > 0) localPlays.set({});
  inflight = null;
  // A screen that polls is still up (another login took over in place): ask for this one.
  if (watchers > 0) void refresh();
}
