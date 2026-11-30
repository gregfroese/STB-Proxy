// Per-device viewer preferences, persisted in localStorage. Only the last
// browser/device matters — the server never sees these (spec follow-up).

import { writable } from "svelte/store";
import { ASPECTS, type AspectMode } from "./onDemandPlayerLogic";
import type { GroupMode } from "./pickerLogic";

const GROUP_MODE_KEY = "stbproxy.groupMode";

function readGroupMode(): GroupMode {
  try {
    return localStorage.getItem(GROUP_MODE_KEY) === "genres" ? "genres" : "blocks";
  } catch {
    return "blocks";
  }
}

/** Whether the picker groups channels by Blocks (default) or Genres. */
export const groupMode = writable<GroupMode>(readGroupMode());

const ASPECT_KEY = "stbproxy.onDemandAspect.";

/** The On Demand player's Aspect for an item (a Movie, or a whole Series); "auto" if unset. */
export function readAspect(item: string): AspectMode {
  try {
    const stored = localStorage.getItem(ASPECT_KEY + item);
    return ASPECTS.find((mode) => mode === stored) ?? "auto";
  } catch {
    return "auto";
  }
}

export function saveAspect(item: string, mode: AspectMode): void {
  try {
    if (mode === "auto") localStorage.removeItem(ASPECT_KEY + item);
    else localStorage.setItem(ASPECT_KEY + item, mode);
  } catch {
    /* private mode / storage disabled: it lasts this visit only */
  }
}

groupMode.subscribe((mode) => {
  try {
    localStorage.setItem(GROUP_MODE_KEY, mode);
  } catch {
    /* private mode / storage disabled: keep the in-memory value */
  }
});

const RECENT_KEY = "stbproxy.recentChannels";

function readRecent(): string[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(RECENT_KEY) ?? "[]");
    return Array.isArray(parsed)
      ? parsed.filter((key): key is string => typeof key === "string")
      : [];
  } catch {
    return [];
  }
}

/** The Channels watched on this device, newest first (`portal:channelId` keys). */
export const recentChannelKeys = writable<string[]>(readRecent());

recentChannelKeys.subscribe((keys) => {
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(keys));
  } catch {
    /* private mode / storage disabled: keep the in-memory value */
  }
});

const LIVE_PORTAL_KEY = "stbproxy.livePortal";
const ON_DEMAND_PORTAL_KEY = "stbproxy.onDemandPortal";

function readString(key: string): string | null {
  try {
    return localStorage.getItem(key) || null;
  } catch {
    return null;
  }
}

function persistString(key: string, value: string | null): void {
  try {
    if (value == null) localStorage.removeItem(key);
    else localStorage.setItem(key, value);
  } catch {
    /* private mode / storage disabled: keep the in-memory value */
  }
}

/** The portal Live TV keeps to (a portal id), or null for every portal. */
export const livePortal = writable<string | null>(readString(LIVE_PORTAL_KEY));
livePortal.subscribe((portal) => persistString(LIVE_PORTAL_KEY, portal));

/** The portal On Demand keeps to (a portal id), or null for every portal. */
export const onDemandPortal = writable<string | null>(readString(ON_DEMAND_PORTAL_KEY));
onDemandPortal.subscribe((portal) => persistString(ON_DEMAND_PORTAL_KEY, portal));
