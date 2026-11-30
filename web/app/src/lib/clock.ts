// A shared "now" for live progress bars and minutes-left labels: ticks every 30 s.

import { readable } from "svelte/store";

export const clock = readable(new Date(), (set) => {
  const timer = setInterval(() => set(new Date()), 30_000);
  return () => clearInterval(timer);
});
