// Tuner availability (GET /api/tuners): how many Tuners are free, which portals have no room
// for a new channel, and which channels this login already plays elsewhere (they join free).
// Counts only: nothing here says what anyone else watches.

import type { Tuners } from "./types";

/** How often the screens that pick live channels look again. */
export const TUNER_POLL_MS = 20_000;
/** A channel this tab stopped playing still counts as its own for this long: STB-Proxy
 * keeps a stream open a few seconds after the last viewer goes. */
export const LOCAL_LINGER_MS = 15_000;

export const ALL_BUSY_NOTICE =
  "All tuners are in use. A channel that's already playing may still work.";

/** A well-formed answer, or null (an older STB-Proxy, or a reply that isn't one). */
export function parseTuners(raw: unknown): Tuners | null {
  if (!raw || typeof raw !== "object") return null;
  const body = raw as Record<string, unknown>;
  const count = (value: unknown) =>
    typeof value === "number" && Number.isFinite(value) ? Math.max(0, Math.floor(value)) : null;
  const total = count(body.total);
  const used = count(body.used);
  if (total == null || used == null) return null;
  const free = count(body.free) ?? Math.max(0, total - used);
  const portals = Array.isArray(body.portals)
    ? body.portals.flatMap((entry) => {
        const e = entry as Record<string, unknown> | null;
        const slots = count(e?.free);
        return e && typeof e.portal === "string" && slots != null
          ? [
              {
                portal: e.portal,
                name: typeof e.name === "string" ? e.name : e.portal,
                free: slots,
              },
            ]
          : [];
      })
    : [];
  const mine = Array.isArray(body.mine)
    ? body.mine.flatMap((entry) => {
        const e = entry as Record<string, unknown> | null;
        return e && typeof e.portal === "string" && typeof e.channelId === "string"
          ? [{ portal: e.portal, channelId: e.channelId }]
          : [];
      })
    : [];
  return { total, used, free, portals, mine };
}

/** "2 of 4 tuners free", or null when there's nothing to count. */
export function tunersFreeLabel(tuners: Tuners | null): string | null {
  if (!tuners || tuners.total <= 0) return null;
  const free = Math.min(tuners.free, tuners.total);
  return `${free} of ${tuners.total} tuner${tuners.total === 1 ? "" : "s"} free`;
}

/** The notice for when every Tuner is taken, else null. */
export function allBusyNotice(tuners: Tuners | null): string | null {
  return tuners && tuners.total > 0 && tuners.free <= 0 ? ALL_BUSY_NOTICE : null;
}

/** This tab's own live streams: `portal:channelId` → when it stopped (Infinity while it plays). */
export type LocalPlays = Record<string, number>;

/** Whether this tab is (or was just now) playing the channel itself. */
export function playingHere(local: LocalPlays, key: string, now: number): boolean {
  const until = local[key];
  return until != null && now < until;
}

/** Drops the streams that stopped long enough ago. */
export function pruneLocal(local: LocalPlays, now: number): LocalPlays {
  const kept: LocalPlays = {};
  for (const [key, until] of Object.entries(local)) if (now < until) kept[key] = until;
  return kept;
}

export type ChannelMark = { kind: "elsewhere"; text: string } | { kind: "full"; text: string };

/**
 * What a channel card says about tuners: this login plays it on another screen (so it joins
 * free), or its portal has no room for a new channel while Tuners are free elsewhere. When
 * every Tuner is taken only the first applies; the notice says the rest.
 */
export function channelMark(
  tuners: Tuners | null,
  channel: { portal: string; channelId: string },
  local: LocalPlays,
  now: number,
): ChannelMark | null {
  if (!tuners) return null;
  const key = `${channel.portal}:${channel.channelId}`;
  const mine = tuners.mine.some(
    (entry) => entry.portal === channel.portal && entry.channelId === channel.channelId,
  );
  if (mine) {
    return playingHere(local, key, now)
      ? null
      : { kind: "elsewhere", text: "Playing on another screen" };
  }
  if (tuners.free <= 0) return null;
  const portal = tuners.portals.find((entry) => entry.portal === channel.portal);
  return portal && portal.free <= 0 ? { kind: "full", text: `${portal.name} is full` } : null;
}
