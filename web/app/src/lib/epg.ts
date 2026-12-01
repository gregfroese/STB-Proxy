import { get, writable } from "svelte/store";
import { read } from "./api";
import type { Channel, Epg, NowNext, Programme, RawEpg, RawNowNext, RawProgramme } from "./types";

export const epg = writable<Epg>({});

let loaded = false;
/** When the store last loaded (ms), or null before the first load. */
let loadedAt: number | null = null;
let inflight: Promise<void> | null = null;

function mapProgramme(raw: RawProgramme | null): Programme | null {
  if (!raw) return null;
  return {
    title: raw.title,
    start: new Date(raw.start),
    stop: raw.stop ? new Date(raw.stop) : null,
    description: raw.description,
    season: raw.season ?? null,
    number: raw.number ?? null,
    episodeTitle: raw.episodeTitle ?? null,
    isNew: raw.isNew ?? null,
    showImage: raw.showImage ?? null,
  };
}

function mapNowNext(raw: RawNowNext): NowNext {
  return { now: mapProgramme(raw.now), next: mapProgramme(raw.next) };
}

export async function loadEpg(force = false): Promise<void> {
  if (inflight) return inflight;
  if (loaded && !force) return;
  inflight = (async () => {
    try {
      const raw = await read<RawEpg>("/api/epg");
      const mapped: Epg = {};
      for (const [key, value] of Object.entries(raw)) mapped[key] = mapNowNext(value);
      epg.set(mapped);
      loaded = true;
      loadedAt = Date.now();
    } catch {
      // The guide is best-effort; the player/picker still work without it.
    } finally {
      inflight = null;
    }
  })();
  return inflight;
}

/** now/next for a channel by its opaque epgId. */
export function nowNextFor(channel: Channel): NowNext | null {
  if (!channel.epgId) return null;
  return get(epg)[channel.epgId] ?? null;
}

/**
 * Reloads now/next once it's older than `maxAgeMs`, if some screen has loaded it. The
 * store only holds each channel's current and next programme, so without this a page
 * left open runs out of guide data after a programme or two.
 */
export function refreshEpgIfStale(maxAgeMs: number, now = Date.now()): void {
  if (loaded && loadedAt != null && now - loadedAt >= maxAgeMs) void loadEpg(true);
}

export function resetEpg(): void {
  epg.set({});
  loaded = false;
  loadedAt = null;
}
