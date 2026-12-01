// Pure helpers behind the Home screen and the live channel cards: what's on a channel
// right now, which programme the hero features, and the recently watched channels.

import { channelKey } from "./pickerLogic";
import type { Channel, Epg, Programme } from "./types";

/** What a live card shows about a channel at `now`. */
export interface LiveInfo {
  now: Programme | null;
  next: Programme | null;
  /** 0..1 through the programme on now. */
  progress: number;
  /** Whole minutes until it ends, or null without a stop time. */
  minutesLeft: number | null;
}

export function liveInfo(channel: Channel, epg: Epg, now: Date): LiveInfo {
  const stored = channel.epgId ? (epg[channel.epgId] ?? null) : null;
  let current = stored?.now ?? null;
  let next = stored?.next ?? null;
  // The stored now/next can be stale: once "now" is over, "next" is the one airing.
  if (current?.stop && current.stop <= now && next && next.start <= now) {
    current = next;
    next = null;
  } else if (current?.stop && current.stop <= now) {
    current = null;
  }
  if (!current || current.start > now) {
    return { now: null, next: current ?? next, progress: 0, minutesLeft: null };
  }
  const stop = current.stop;
  const progress = stop
    ? Math.min(
        1,
        Math.max(
          0,
          (now.getTime() - current.start.getTime()) / (stop.getTime() - current.start.getTime()),
        ),
      )
    : 0;
  const minutesLeft = stop
    ? Math.max(0, Math.ceil((stop.getTime() - now.getTime()) / 60000))
    : null;
  return { now: current, next, progress, minutesLeft };
}

/** "45 min left", "1 h 20 min left", or "" when unknown. */
export function minutesLeftLabel(minutes: number | null): string {
  if (minutes == null) return "";
  if (minutes < 60) return `${minutes} min left`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return rest === 0 ? `${hours} h left` : `${hours} h ${rest} min left`;
}

/**
 * The channel the Home hero features: a favourite (else a recent, else any channel) with
 * something on now, preferring one with at least 15 minutes still to go, then the most
 * minutes left. Null when nothing has guide data.
 */
export function featuredChannel(
  channels: Channel[],
  recentKeys: string[],
  epg: Epg,
  now: Date,
): Channel | null {
  const pools = [
    channels.filter((channel) => channel.favourite),
    recentKeys
      .map((key) => channels.find((channel) => channelKey(channel) === key))
      .filter((channel): channel is Channel => channel != null),
    channels,
  ];
  for (const pool of pools) {
    const airing = pool
      .map((channel) => ({ channel, info: liveInfo(channel, epg, now) }))
      .filter((entry) => entry.info.now != null);
    if (airing.length === 0) continue;
    const roomy = airing.filter((entry) => (entry.info.minutesLeft ?? 0) >= 15);
    const candidates = roomy.length > 0 ? roomy : airing;
    candidates.sort((a, b) => (b.info.minutesLeft ?? 0) - (a.info.minutesLeft ?? 0));
    return candidates[0].channel;
  }
  return null;
}

/**
 * The banner for portals whose channel list didn't load (so their channels are missing
 * from the lineup), or null when every portal answered.
 */
export function failedPortalsNotice(names: string[] | null | undefined): string | null {
  const failed = [...new Set((names ?? []).filter((name) => name.trim() !== ""))];
  if (failed.length === 0) return null;
  if (failed.length === 1) {
    return `${failed[0]} isn't answering, so its channels are missing for now.`;
  }
  const list = `${failed.slice(0, -1).join(", ")} and ${failed[failed.length - 1]}`;
  return `${list} aren't answering, so their channels are missing for now.`;
}

/** The portals-down banner to show: null once the viewer has closed this very one. */
export function shownPortalNotice(text: string | null, dismissed: string | null): string | null {
  return text != null && text !== dismissed ? text : null;
}

/** The newest-first recent list with `key` moved (or added) to the front, capped at `max`. */
export function pushRecent(keys: string[], key: string, max = 12): string[] {
  return [key, ...keys.filter((existing) => existing !== key)].slice(0, max);
}

/** The recent list without `key` (removed by the viewer). */
export function withoutRecent(keys: string[], key: string): string[] {
  return keys.filter((existing) => existing !== key);
}

/** The channels named by `keys`, in that order, skipping any no longer in the lineup. */
export function recentChannels(channels: Channel[], keys: string[]): Channel[] {
  const byKey = new Map(channels.map((channel) => [channelKey(channel), channel]));
  return keys.map((key) => byKey.get(key)).filter((channel): channel is Channel => channel != null);
}
