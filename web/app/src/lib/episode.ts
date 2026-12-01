// How a Programme's TVmaze episode data reads (S2 E5 · Lucky Shot, a NEW mark) and the show
// art the live cards and banners draw behind it. Every field is optional: without them a
// Programme reads exactly as before.

import { writable } from "svelte/store";
import type { EpisodeFields } from "./types";

/** "S2 E5", or "" without both numbers. */
export function episodeLabel(p: EpisodeFields | null | undefined): string {
  if (!p || p.season == null || p.number == null) return "";
  return `S${p.season} E${p.number}`;
}

/** "S2 E5 · Lucky Shot", or whichever of the two is known; "" for neither. */
export function episodeLine(p: EpisodeFields | null | undefined): string {
  if (!p) return "";
  return [episodeLabel(p), p.episodeTitle?.trim() ?? ""].filter(Boolean).join(" · ");
}

/** Whether there's anything to show: a NEW mark or an episode line. */
export function hasEpisodeInfo(p: EpisodeFields | null | undefined): boolean {
  return Boolean(p?.isNew) || episodeLine(p) !== "";
}

/** Show art that failed to load in this tab, so it falls back to the tint instead. */
export const brokenArt = writable<ReadonlySet<string>>(new Set());

export function markArtBroken(url: string): void {
  brokenArt.update((set) => new Set([...set, url]));
}

/** The show's poster to draw behind a Programme, or null (none, or it failed to load). */
export function showArt(
  p: EpisodeFields | null | undefined,
  broken: ReadonlySet<string>,
): string | null {
  const url = p?.showImage?.trim();
  return url && !broken.has(url) ? url : null;
}
