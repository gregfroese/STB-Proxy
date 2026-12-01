// Media queries as stores, for layouts CSS alone can't switch (different markup).

import { readable, type Readable } from "svelte/store";

function matches(query: string): boolean {
  return typeof window !== "undefined" && (window.matchMedia?.(query).matches ?? false);
}

/** True while `query` matches; follows rotation and window resizes. */
export function mediaQuery(query: string): Readable<boolean> {
  return readable(matches(query), (set) => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const list = window.matchMedia(query);
    set(list.matches);
    const onChange = (event: MediaQueryListEvent) => set(event.matches);
    list.addEventListener("change", onChange);
    return () => list.removeEventListener("change", onChange);
  });
}

/** The phone layout's width: the same breakpoint as app.css's `@media (max-width: 720px)`. */
export const PHONE_WIDTH = "(max-width: 720px)";

/** True on a phone-width screen (bottom tab bar; channel lists instead of logo cards). */
export const phoneWidth = mediaQuery(PHONE_WIDTH);
