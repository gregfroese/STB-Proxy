// Ported from the Android PlayerLogic.kt (spec 2.6). PlaybackError, EPG refresh
// decisions, now/next resolution, progress and zap.

import type { Channel, NowNext, Programme } from "./types";
import { channelKey, channelsInGroup, type GroupMode } from "./pickerLogic";
import type { ZapScope } from "./zapScope";
import { isTvBrowser } from "./device";

export type PlaybackError =
  // `message` is STB-Proxy's own reason, e.g. "Backup is at its limit of 3 streams".
  | { kind: "all_tuners_busy"; message?: string }
  | { kind: "unreachable" }
  | { kind: "redirect"; target: string | null };

export interface SourceErrorInfo {
  isHttpResponse: boolean;
  responseCode: number | null;
  location: string | null;
}

/** Maps a surfaced source error to one of the three states. */
export function classifySourceError(info: SourceErrorInfo): PlaybackError {
  if (info.isHttpResponse && info.responseCode != null) {
    if (info.responseCode === 503) return { kind: "all_tuners_busy" };
    if ([301, 302, 303, 307, 308].includes(info.responseCode)) {
      return { kind: "redirect", target: info.location };
    }
  }
  return { kind: "unreachable" };
}

/** A stream that froze or dropped after playing is restarted quietly at most this often. */
export const QUIET_RESTART_WINDOW_MS = 60_000;

/**
 * Whether a playing stream that froze or dropped (`error`, or a freeze when null) gets
 * one quiet restart instead of an error: only for an "unreachable" kind of failure, and
 * not again within a minute of the last one, so a dead channel can't loop.
 */
export function shouldQuietRestart(
  error: PlaybackError | null,
  lastRestartAt: number | null,
  now: number,
): boolean {
  if (error != null && error.kind !== "unreachable") return false;
  return lastRestartAt == null || now - lastRestartAt >= QUIET_RESTART_WINDOW_MS;
}

export type EpgRefreshAction = "NONE" | "RECOMPUTE" | "REFETCH";

/** True once `now` has entered a different wall-clock minute than `lastComputedAt`. */
export function minuteBoundaryPassed(now: Date, lastComputedAt: Date): boolean {
  return Math.floor(now.getTime() / 60000) !== Math.floor(lastComputedAt.getTime() / 60000);
}

/** True once the currently-airing programme's stop has been reached. */
export function programmeBoundaryPassed(now: Date, currentStop: Date | null): boolean {
  return currentStop != null && now.getTime() >= currentStop.getTime();
}

/** The refresh decision: refetch on a programme boundary, else recompute each minute. */
export function epgRefreshAction(
  now: Date,
  lastComputedAt: Date,
  currentStop: Date | null,
): EpgRefreshAction {
  if (programmeBoundaryPassed(now, currentStop)) return "REFETCH";
  if (minuteBoundaryPassed(now, lastComputedAt)) return "RECOMPUTE";
  return "NONE";
}

/** `text` as a sentence (ending in a full stop), or null when there's none. */
export function sentence(text: string | null | undefined): string | null {
  const trimmed = text?.trim();
  if (!trimmed) return null;
  return /[.!?…]$/.test(trimmed) ? trimmed : `${trimmed}.`;
}

/** How often "Wait for a free tuner" tries again, and when it gives up. */
export const TUNER_WAIT_RETRY_MS = 10_000;
export const TUNER_WAIT_GIVE_UP_MS = 3 * 60_000;

/** The delay before the next try while waiting for a tuner, or null once it's time to stop. */
export function tunerWaitDelay(waitingSince: number, now: number): number | null {
  return now - waitingSince + TUNER_WAIT_RETRY_MS > TUNER_WAIT_GIVE_UP_MS
    ? null
    : TUNER_WAIT_RETRY_MS;
}

/** A channel joins Recent channels only after it has played this long, so zapping past
 * channels doesn't push the ones actually watched off the list. */
export const RECENT_AFTER_MS = 5_000;

/** Re-derives the now/next to display at `now` from a stored snapshot. */
export function resolveNowNext(stored: NowNext | null, now: Date): NowNext | null {
  if (stored == null) return null;
  const current = stored.now;
  const stillAiring =
    current != null &&
    current.start.getTime() <= now.getTime() &&
    (current.stop == null || now.getTime() < current.stop.getTime());
  if (stillAiring) return stored;

  const promoted =
    stored.next != null && stored.next.start.getTime() <= now.getTime() ? stored.next : null;
  if (promoted != null) return { now: promoted, next: null };
  return { now: null, next: stored.next };
}

/** Fraction of the programme elapsed at `now`, clamped to 0..1; 0 when unbounded. */
export function programmeProgress(programme: Programme | null, now: Date): number {
  const stop = programme?.stop;
  if (programme == null || stop == null) return 0;
  const total = stop.getTime() - programme.start.getTime();
  if (total <= 0) return 0;
  const elapsed = now.getTime() - programme.start.getTime();
  return Math.min(1, Math.max(0, elapsed / total));
}

/** The channel up/down list for a player launched from `launchGroup`. */
export function zapList(
  channels: Channel[],
  launchGroup: string,
  mode: GroupMode = "blocks",
): Channel[] {
  return channelsInGroup(mode, channels, launchGroup);
}

/**
 * The ordered up/down list for a player launched under [scope] (ticket 07): a `group`
 * re-derives from the lineup as today; a `list` maps its keys to the lineup, preserving
 * the given order, and keeps [launched] even if the set no longer holds it.
 */
export function scopeZapList(
  channels: Channel[],
  scope: ZapScope,
  mode: GroupMode,
  launched: Channel | null,
): Channel[] {
  if (scope.kind === "group") return channelsInGroup(mode, channels, scope.block);

  const byKey = new Map(channels.map((channel) => [channelKey(channel), channel]));
  const seen = new Set<string>();
  const list: Channel[] = [];
  for (const key of scope.keys) {
    const channel = byKey.get(key);
    if (channel && !seen.has(key)) {
      seen.add(key);
      list.push(channel);
    }
  }
  if (launched) {
    const key = channelKey(launched);
    if (!seen.has(key)) list.unshift(launched);
  }
  return list;
}

/** Steps [current] by [delta] through every [channels] entry, wrapping (Multiview, ticket 10). */
export function zapWithin(channels: Channel[], current: Channel, delta: number): Channel | null {
  if (channels.length === 0) return null;
  const index = channels.findIndex(
    (channel) => channel.portal === current.portal && channel.channelId === current.channelId,
  );
  const next = zapIndex(channels.length, index < 0 ? 0 : index, delta);
  return next < 0 ? null : channels[next];
}

/** Steps `current` by `delta` within a list of `size`, wrapping; -1 when empty. */
export function zapIndex(size: number, current: number, delta: number): number {
  if (size <= 0) return -1;
  return (((current + delta) % size) + size) % size;
}

/** The channel `delta` steps away from `current` in `launchGroup`, wrapping. */
export function zapTarget(
  channels: Channel[],
  launchGroup: string,
  current: Channel,
  delta: number,
  mode: GroupMode = "blocks",
): Channel | null {
  const list = zapList(channels, launchGroup, mode);
  if (list.length === 0) return null;
  const index = list.findIndex(
    (channel) => channel.portal === current.portal && channel.channelId === current.channelId,
  );
  const next = zapIndex(list.length, index < 0 ? 0 : index, delta);
  return next < 0 ? null : list[next];
}

export type FullscreenStrategy = "video" | "page" | "window";

/**
 * How full screen is done.
 * - "video": phones fullscreen the video element itself, because fullscreening a
 *   container with an MSE video stalls on some Android Chrome versions.
 * - "window": TV apps' built-in browsers (a WebView, e.g. Downloader on Fire TV)
 *   only grow the player to fill the browser. A WebView hands a fullscreened page
 *   to a separate view, but Fire TV keeps placing the hardware video layer by the
 *   original browser view, so the picture stays at its old size.
 * - "page": other TV browsers (Silk) and desktop grow the player to fill the page
 *   and fullscreen the page; a fullscreened <video> keeps its old size on TV.
 */
export function fullscreenStrategy(userAgent: string, coarsePointer: boolean): FullscreenStrategy {
  const tv = isTvBrowser(userAgent);
  if (coarsePointer && !tv) return "video";
  return tv && /\bwv\b/.test(userAgent) ? "window" : "page";
}

/** Typing a channel number on the live player: digits build it, then it tunes. */
export const CHANNEL_ENTRY_MS = 1500;
export const CHANNEL_ENTRY_MAX_DIGITS = 5;

/** A number typed so far plus one more digit (capped, so a held key can't run on). */
export function typeDigit(entry: string, digit: string): string {
  return (entry + digit).slice(0, CHANNEL_ENTRY_MAX_DIGITS);
}

/** The channel with `number`, ignoring leading zeros ("007" is 7); the scope's first. */
export function channelByNumber(
  number: string,
  preferred: Channel[],
  everyChannel: Channel[],
): Channel | null {
  const wanted = number.replace(/^0+(?=\d)/, "");
  if (!wanted) return null;
  const matches = (channel: Channel) =>
    (channel.number ?? "").trim().replace(/^0+(?=\d)/, "") === wanted;
  return preferred.find(matches) ?? everyChannel.find(matches) ?? null;
}

/** What a key does on the live player (keyboard), or null to leave it to the page. */
export type LiveKeyAction =
  | { type: "zap"; by: 1 | -1 }
  | { type: "mute" }
  | { type: "fullscreen" }
  | { type: "channels" }
  | { type: "guide" }
  | { type: "previous" }
  | { type: "help" }
  | { type: "info" }
  | { type: "volume"; by: number }
  | { type: "digit"; digit: string }
  | { type: "erase" }
  | { type: "enter" };

/** `entering`: a channel number is being typed (Enter tunes it, Backspace takes a digit off). */
export function liveKey(key: string, entering: boolean): LiveKeyAction | null {
  if (/^[0-9]$/.test(key)) return { type: "digit", digit: key };
  if (key === "Enter" && entering) return { type: "enter" };
  if (key === "Backspace" && entering) return { type: "erase" };
  switch (key) {
    case "ArrowUp":
    case "PageUp":
    case "ChannelUp":
      return { type: "zap", by: 1 };
    case "ArrowDown":
    case "PageDown":
    case "ChannelDown":
      return { type: "zap", by: -1 };
    case "Backspace":
      return { type: "previous" };
    case "+":
    case "=":
    case "AudioVolumeUp":
      return { type: "volume", by: 0.1 };
    case "-":
    case "_":
    case "AudioVolumeDown":
      return { type: "volume", by: -0.1 };
    case "?":
      return { type: "help" };
  }
  switch (key.toLowerCase()) {
    case "m":
      return { type: "mute" };
    case "f":
      return { type: "fullscreen" };
    case "c":
      return { type: "channels" };
    case "g":
      return { type: "guide" };
    case "l":
      return { type: "previous" };
    case "i":
    case "info":
      return { type: "info" };
  }
  return null;
}

/** The live player's shortcuts, for its "?" sheet. */
export const LIVE_SHORTCUTS: { keys: string; does: string }[] = [
  { keys: "↑ ↓ · PgUp PgDn", does: "Channel up / down" },
  { keys: "0–9", does: "Type a channel number" },
  { keys: "L · Backspace", does: "Previous channel (Backspace also fixes a typed number)" },
  { keys: "M", does: "Mute" },
  { keys: "+ −", does: "Volume" },
  { keys: "F", does: "Full screen" },
  { keys: "C", does: "Channels" },
  { keys: "G", does: "Guide" },
  { keys: "I", does: "What's on now and next, in full" },
  { keys: "?", does: "This list" },
];

/**
 * A phone held upright (or any window that narrow and tall): the players put the video
 * at the top and what's on, and the channels, underneath. Tablets and wider are unchanged.
 * (The On Demand player's portrait layout in app.css uses the same query.)
 */
export const PHONE_PORTRAIT = "(max-width: 720px) and (orientation: portrait)";

export type PlayerLayout = "stacked" | "overlay";

/**
 * How the live player is laid out: "stacked" (video on top, what's on and the channel
 * list below) on a phone in portrait, else "overlay" (the video fills the screen, the
 * controls over it). Full screen is always the overlay player.
 */
export function playerLayout(phonePortrait: boolean, fullWindow: boolean): PlayerLayout {
  return phonePortrait && !fullWindow ? "stacked" : "overlay";
}
