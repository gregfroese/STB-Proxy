// Keeps the lineup and the now/next guide data fresh while the app stays open (a TV
// left on Home, a tab left open). Only data a screen has already loaded is refreshed.

import { refreshEpgIfStale } from "./epg";
import { refreshLineupIfStale } from "./lineup";

/** now/next is reloaded this often; the BFF caches it for 5 minutes anyway. */
export const EPG_MAX_AGE_MS = 5 * 60_000;
/** The lineup (new channels, Blocks, favourites, the On Demand switch). */
export const LINEUP_MAX_AGE_MS = 10 * 60_000;
const CHECK_EVERY_MS = 60_000;

function check(): void {
  if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
  refreshEpgIfStale(EPG_MAX_AGE_MS);
  refreshLineupIfStale(LINEUP_MAX_AGE_MS);
}

/** Starts the refresher; returns a function that stops it. */
export function startFreshness(): () => void {
  const timer = window.setInterval(check, CHECK_EVERY_MS);
  const onVisibility = () => {
    if (document.visibilityState === "visible") check();
  };
  document.addEventListener("visibilitychange", onVisibility);
  return () => {
    window.clearInterval(timer);
    document.removeEventListener("visibilitychange", onVisibility);
  };
}
