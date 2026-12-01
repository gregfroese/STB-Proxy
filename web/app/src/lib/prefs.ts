// Per-device viewer preferences, persisted in localStorage. Only the last
// browser/device matters — the server never sees these (spec follow-up).

import { writable } from "svelte/store";
import { ASPECTS, type AspectMode } from "./onDemandPlayerLogic";
import type { GroupMode } from "./pickerLogic";
import { DEFAULT_SOUND, parseSound, type Sound } from "./soundLogic";
import { DEFAULT_TRACK_PREFS, parseTrackPrefs, type TrackPrefs } from "./tracks";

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

/** Before 1.33.1 one list served every Account signed in on this browser. */
const LEGACY_RECENT_KEY = "stbproxy.recentChannels";

/** Where an Account's Recent channels live on this device (null: the operator login). */
export function recentStorageKey(account: string | null): string {
  return `${LEGACY_RECENT_KEY}:${account ?? "(operator)"}`;
}

function readRecent(storageKey: string): string[] | null {
  try {
    const raw = localStorage.getItem(storageKey);
    if (raw == null) return null;
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.filter((key): key is string => typeof key === "string")
      : [];
  } catch {
    return null;
  }
}

/** The storage key in use, or null while nobody is signed in (nothing is saved then). */
let recentKey: string | null = null;

/** The signed-in Account's Channels watched on this device, newest first
 * (`portal:channelId` keys). Empty until `useRecentFor` names the Account. */
export const recentChannelKeys = writable<string[]>([]);

/** Switches Recent channels to `account`'s list on this device. The first Account to sign
 * in after the update inherits the old shared list. */
export function useRecentFor(account: string | null): void {
  const storageKey = recentStorageKey(account);
  if (storageKey === recentKey) return;
  recentKey = null; // don't write the old list under the new key while swapping
  let keys = readRecent(storageKey);
  if (keys == null) {
    keys = readRecent(LEGACY_RECENT_KEY);
    try {
      localStorage.removeItem(LEGACY_RECENT_KEY);
    } catch {
      /* storage disabled */
    }
  }
  recentChannelKeys.set(keys ?? []);
  recentKey = storageKey;
  persistRecent(keys ?? []);
}

/** Signed out: show no one's Recent channels. */
export function forgetRecentAccount(): void {
  recentKey = null;
  recentChannelKeys.set([]);
}

function persistRecent(keys: string[]): void {
  if (recentKey == null) return;
  try {
    localStorage.setItem(recentKey, JSON.stringify(keys));
  } catch {
    /* private mode / storage disabled: keep the in-memory value */
  }
}

recentChannelKeys.subscribe(persistRecent);

const SOUND_KEY = "stbproxy.sound";

function readSound(): Sound {
  try {
    const raw = localStorage.getItem(SOUND_KEY);
    return raw ? parseSound(JSON.parse(raw)) : DEFAULT_SOUND;
  } catch {
    return DEFAULT_SOUND;
  }
}

/** The players' mute and volume on this device (both players share it). */
export const sound = writable<Sound>(readSound());

sound.subscribe((value) => {
  try {
    localStorage.setItem(SOUND_KEY, JSON.stringify(value));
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

const TRACKS_KEY = "stbproxy.tracks";

function readTrackPrefs(): TrackPrefs {
  try {
    const raw = localStorage.getItem(TRACKS_KEY);
    return raw ? parseTrackPrefs(JSON.parse(raw)) : DEFAULT_TRACK_PREFS;
  } catch {
    return DEFAULT_TRACK_PREFS;
  }
}

/** The audio and subtitle languages chosen last on this device (both players share it). */
export const trackPrefs = writable<TrackPrefs>(readTrackPrefs());

trackPrefs.subscribe((value) => {
  try {
    localStorage.setItem(TRACKS_KEY, JSON.stringify(value));
  } catch {
    /* private mode / storage disabled: keep the in-memory value */
  }
});
