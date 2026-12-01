import { describe, expect, it } from "vitest";
import {
  channelHue,
  channelInitials,
  logoStats,
  plateForPixels,
  plateForStats,
  sampleSize,
} from "./logoPlate";

type Pixel = [number, number, number, number];

/** RGBA data with `count` copies of each pixel. */
function pixels(...runs: [Pixel, number][]): Uint8ClampedArray {
  const out: number[] = [];
  for (const [pixel, count] of runs) for (let i = 0; i < count; i += 1) out.push(...pixel);
  return new Uint8ClampedArray(out);
}

const CLEAR: Pixel = [0, 0, 0, 0];
const BLACK: Pixel = [20, 20, 20, 255];
const WHITE: Pixel = [255, 255, 255, 255];
const RED: Pixel = [220, 30, 30, 255];
const NAVY: Pixel = [10, 20, 60, 255];

describe("logoStats", () => {
  it("counts see-through pixels and averages the ink's brightness", () => {
    const stats = logoStats(pixels([CLEAR, 3], [WHITE, 1]));
    expect(stats.transparentShare).toBeCloseTo(0.75);
    expect(stats.inkLuminance).toBeCloseTo(1);
  });

  it("leaves half-transparent edges out of the ink", () => {
    const stats = logoStats(pixels([[255, 255, 255, 100], 5], [BLACK, 1]));
    expect(stats.transparentShare).toBe(0);
    expect(stats.inkLuminance).toBeCloseTo(20 / 255);
  });

  it("has no ink for an empty or fully see-through image", () => {
    expect(logoStats(new Uint8ClampedArray()).inkLuminance).toBeNull();
    expect(logoStats(pixels([CLEAR, 10])).inkLuminance).toBeNull();
  });
});

describe("plateForPixels", () => {
  it("puts a dark wordmark on transparency on the light plate", () => {
    expect(plateForPixels(pixels([CLEAR, 70], [BLACK, 30]))).toBe("light");
  });

  it("keeps a white wordmark on transparency on the dark plate", () => {
    expect(plateForPixels(pixels([CLEAR, 70], [WHITE, 30]))).toBe("dark");
  });

  it("keeps an opaque square logo on the dark plate, even a dark one", () => {
    expect(plateForPixels(pixels([NAVY, 100]))).toBe("dark");
    expect(plateForPixels(pixels([CLEAR, 5], [NAVY, 95]))).toBe("dark");
  });

  it("puts darker coloured ink on transparency on the light plate", () => {
    expect(plateForPixels(pixels([CLEAR, 60], [RED, 40]))).toBe("light");
  });

  it("falls back to the dark plate with nothing to go on", () => {
    expect(plateForPixels(new Uint8ClampedArray())).toBe("dark");
    expect(plateForPixels(pixels([CLEAR, 50]))).toBe("dark");
  });
});

describe("plateForStats", () => {
  it("needs both enough transparency and dark ink", () => {
    expect(plateForStats({ transparentShare: 0.5, inkLuminance: 0.1 })).toBe("light");
    expect(plateForStats({ transparentShare: 0.1, inkLuminance: 0.1 })).toBe("dark");
    expect(plateForStats({ transparentShare: 0.5, inkLuminance: 0.6 })).toBe("dark");
  });
});

describe("sampleSize", () => {
  it("keeps the logo's shape within the sample size", () => {
    expect(sampleSize(300, 100)).toEqual([64, 21]);
    expect(sampleSize(100, 200, 32)).toEqual([16, 32]);
  });

  it("uses a square when the image has no size of its own", () => {
    expect(sampleSize(0, 0)).toEqual([64, 64]);
  });
});

describe("channelInitials / channelHue", () => {
  it("takes up to two initials, ignoring symbols", () => {
    expect(channelInitials("Weather Now")).toBe("WN");
    expect(channelInitials("News 1 Extra")).toBe("N1");
    expect(channelInitials("+++")).toBe("?");
  });

  it("gives a name the same hue every time", () => {
    expect(channelHue("News 1")).toBe(channelHue("News 1"));
    expect(channelHue("News 1")).toBeGreaterThanOrEqual(0);
    expect(channelHue("News 1")).toBeLessThan(360);
  });
});
