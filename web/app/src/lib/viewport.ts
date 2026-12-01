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
