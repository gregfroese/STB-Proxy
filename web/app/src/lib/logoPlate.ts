// What a channel logo sits on. Portal logos are drawn for either a dark or a light
// background, so each one is sampled once: a logo with lots of transparency and dark ink
// (a black wordmark) gets a light plate, everything else the dark one. Portals usually don't
// send CORS headers, so the pixels often can't be read: then the logo goes on the dark plate
// with a faint light outline, so a dark wordmark still reads.
import { writable } from "svelte/store";

export type Plate = "dark" | "light";

/** How a logo URL is drawn, once known. */
export interface LogoLook {
  plate: Plate;
  /** The faint light outline, for a logo whose pixels couldn't be read. */
  outline: boolean;
  /** Whether it loads with crossorigin="anonymous" (false once that failed). */
  cors: boolean;
  /** It didn't load at all: the channel's initials are drawn instead. */
  broken: boolean;
}

export interface LogoStats {
  /** Share (0..1) of pixels that are (nearly) see-through. */
  transparentShare: number;
  /** Mean luminance (0..1) of the mostly opaque pixels; null when there are none. */
  inkLuminance: number | null;
}

/** Alpha below which a pixel counts as see-through. */
const TRANSPARENT_ALPHA = 40;
/** Alpha from which a pixel counts as ink. */
const OPAQUE_ALPHA = 160;
/** At least this much see-through area before a light plate is considered. */
const MIN_TRANSPARENT = 0.2;
/** Ink darker than this gets a light plate. */
const DARK_INK = 0.38;

/** Transparency and ink brightness of RGBA pixels (as from a canvas's getImageData). */
export function logoStats(rgba: ArrayLike<number>): LogoStats {
  const pixels = Math.floor(rgba.length / 4);
  if (pixels === 0) return { transparentShare: 0, inkLuminance: null };
  let transparent = 0;
  let ink = 0;
  let luminance = 0;
  for (let i = 0; i < pixels * 4; i += 4) {
    const alpha = rgba[i + 3];
    if (alpha < TRANSPARENT_ALPHA) {
      transparent += 1;
    } else if (alpha >= OPAQUE_ALPHA) {
      ink += 1;
      luminance += (0.2126 * rgba[i] + 0.7152 * rgba[i + 1] + 0.0722 * rgba[i + 2]) / 255;
    }
  }
  return {
    transparentShare: transparent / pixels,
    inkLuminance: ink > 0 ? luminance / ink : null,
  };
}

/** The plate for a logo's stats: light only for dark ink with plenty of transparency. */
export function plateForStats(stats: LogoStats): Plate {
  if (stats.inkLuminance == null) return "dark";
  return stats.transparentShare >= MIN_TRANSPARENT && stats.inkLuminance < DARK_INK
    ? "light"
    : "dark";
}

export function plateForPixels(rgba: ArrayLike<number>): Plate {
  return plateForStats(logoStats(rgba));
}

/** What a logo gets when its pixels can't be read (no CORS, a tainted canvas). */
export const UNREADABLE: LogoLook = { plate: "dark", outline: true, cors: false, broken: false };

/** Each logo URL's look, once sampled (in memory, for this tab). */
export const logoLooks = writable<ReadonlyMap<string, LogoLook>>(new Map());

export function rememberLook(url: string, look: LogoLook): void {
  logoLooks.update((map) => new Map(map).set(url, look));
}

/** The size a logo is drawn at for sampling: its own shape, at most `max` on the long side. */
export function sampleSize(width: number, height: number, max = 64): [number, number] {
  if (!(width > 0) || !(height > 0)) return [max, max];
  const scale = max / Math.max(width, height);
  return [Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale))];
}

/**
 * Reads a loaded (crossorigin) logo's pixels and picks its plate. Null when the canvas is
 * tainted or can't be made: the caller falls back to UNREADABLE.
 */
export function sampleLogo(image: HTMLImageElement): LogoLook | null {
  try {
    const [width, height] = sampleSize(image.naturalWidth, image.naturalHeight);
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d", { willReadFrequently: true });
    if (!context) return null;
    context.drawImage(image, 0, 0, width, height);
    const plate = plateForPixels(context.getImageData(0, 0, width, height).data);
    return { plate, outline: false, cors: true, broken: false };
  } catch {
    return null; // a tainted canvas throws on getImageData
  }
}

/** A channel's initials, for when it has no logo (up to two letters). */
export function channelInitials(name: string): string {
  return (
    name
      .replace(/[^A-Za-z0-9 ]/g, "")
      .split(/\s+/)
      .filter(Boolean)
      .map((word) => word[0])
      .join("")
      .slice(0, 2)
      .toUpperCase() || "?"
  );
}

/** A steady hue (0..359) per channel name, for its tint. */
export function channelHue(name: string): number {
  return [...name].reduce((sum, char) => sum + char.charCodeAt(0), 0) % 360;
}
