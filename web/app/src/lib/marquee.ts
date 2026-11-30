// How far and how long a scrolling title moves: none when it fits, otherwise far enough to
// bring the end into view, at a steady reading speed with a pause at each end.

/** Pixels of overflow below which a title is treated as fitting (rounding, sub-pixel text). */
const SLACK = 2;
/** Scrolling speed, in pixels per second. */
const SPEED = 35;
/** Seconds added for the pauses at the start and the end. */
const PAUSE = 2;
/** Padding past the last letter so it doesn't sit under the fade. */
const TAIL = 8;

export interface MarqueeTiming {
  distance: number;
  seconds: number;
}

export function marqueeTiming(overflow: number): MarqueeTiming | null {
  if (!(overflow > SLACK)) return null;
  const distance = Math.ceil(overflow) + TAIL;
  const seconds = Math.max(3, Math.round((distance / SPEED + PAUSE) * 10) / 10);
  return { distance, seconds };
}
