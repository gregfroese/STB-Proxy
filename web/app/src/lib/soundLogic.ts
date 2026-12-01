// The players' sound: muted or not, and the volume, remembered on this device. A
// browser that won't start a video with sound makes it play muted without changing
// what's remembered; the viewer's own mute does change it.

export interface Sound {
  muted: boolean;
  /** 0..1 */
  volume: number;
}

export const DEFAULT_SOUND: Sound = { muted: false, volume: 1 };

/** One press of + / − or a wheel notch. */
export const VOLUME_STEP = 0.1;

export function clampVolume(volume: number): number {
  if (!Number.isFinite(volume)) return 1;
  return Math.round(Math.min(1, Math.max(0, volume)) * 100) / 100;
}

/** The sound after a volume step; turning it up unmutes. */
export function stepVolume(sound: Sound, by: number): Sound {
  const volume = clampVolume(sound.volume + by);
  return { muted: by > 0 ? false : sound.muted, volume };
}

/** Mute or unmute; unmuting a slider left at nothing brings it back to half. */
export function toggleMute(sound: Sound): Sound {
  if (sound.muted || sound.volume === 0) {
    return { muted: false, volume: sound.volume === 0 ? 0.5 : sound.volume };
  }
  return { ...sound, muted: true };
}

/** Saved sound, or the default when `raw` isn't one. */
export function parseSound(raw: unknown): Sound {
  if (typeof raw !== "object" || raw == null) return DEFAULT_SOUND;
  const value = raw as { muted?: unknown; volume?: unknown };
  return {
    muted: value.muted === true,
    volume: typeof value.volume === "number" ? clampVolume(value.volume) : 1,
  };
}

/** The speaker icon for a sound. */
export function soundIcon(sound: Sound): "mute" | "volume" {
  return sound.muted || sound.volume === 0 ? "mute" : "volume";
}
