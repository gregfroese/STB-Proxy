import { describe, expect, it } from "vitest";
import { marqueeTiming } from "./marquee";

describe("marqueeTiming", () => {
  it("leaves titles that fit alone", () => {
    expect(marqueeTiming(0)).toBeNull();
    expect(marqueeTiming(-40)).toBeNull();
    expect(marqueeTiming(2)).toBeNull();
    expect(marqueeTiming(Number.NaN)).toBeNull();
  });

  it("scrolls just past the end of a title that overflows", () => {
    expect(marqueeTiming(100)?.distance).toBe(108);
    expect(marqueeTiming(10.2)?.distance).toBe(19);
  });

  it("takes longer for longer titles, never less than 3 seconds", () => {
    expect(marqueeTiming(5)?.seconds).toBe(3);
    const short = marqueeTiming(100)!.seconds;
    const long = marqueeTiming(400)!.seconds;
    expect(long).toBeGreaterThan(short);
    expect(long).toBeCloseTo(408 / 35 + 2, 1);
  });
});
