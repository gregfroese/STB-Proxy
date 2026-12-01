import { describe, expect, it } from "vitest";
import {
  DEFAULT_SOUND,
  clampVolume,
  parseSound,
  soundIcon,
  stepVolume,
  toggleMute,
} from "./soundLogic";

describe("sound", () => {
  it("clamps the volume to 0-1", () => {
    expect(clampVolume(-0.2)).toBe(0);
    expect(clampVolume(1.4)).toBe(1);
    expect(clampVolume(0.333)).toBe(0.33);
    expect(clampVolume(Number.NaN)).toBe(1);
  });

  it("turning it up unmutes; turning it down keeps the mute as it was", () => {
    expect(stepVolume({ muted: true, volume: 0.5 }, 0.1)).toEqual({ muted: false, volume: 0.6 });
    expect(stepVolume({ muted: true, volume: 0.5 }, -0.1)).toEqual({ muted: true, volume: 0.4 });
    expect(stepVolume({ muted: false, volume: 0.05 }, -0.1)).toEqual({ muted: false, volume: 0 });
    expect(stepVolume({ muted: false, volume: 0.95 }, 0.1)).toEqual({ muted: false, volume: 1 });
  });

  it("reads back what was saved, else the default", () => {
    expect(parseSound({ muted: true, volume: 0.3 })).toEqual({ muted: true, volume: 0.3 });
    expect(parseSound(null)).toEqual(DEFAULT_SOUND);
    expect(parseSound("loud")).toEqual(DEFAULT_SOUND);
    expect(parseSound({ volume: 7 })).toEqual({ muted: false, volume: 1 });
    expect(parseSound({ muted: "yes", volume: "half" })).toEqual({ muted: false, volume: 1 });
  });

  it("mutes and unmutes, bringing a silent slider back to half", () => {
    expect(toggleMute({ muted: false, volume: 0.7 })).toEqual({ muted: true, volume: 0.7 });
    expect(toggleMute({ muted: true, volume: 0.7 })).toEqual({ muted: false, volume: 0.7 });
    expect(toggleMute({ muted: true, volume: 0 })).toEqual({ muted: false, volume: 0.5 });
    expect(toggleMute({ muted: false, volume: 0 })).toEqual({ muted: false, volume: 0.5 });
  });

  it("shows the muted speaker when muted or silent", () => {
    expect(soundIcon({ muted: true, volume: 1 })).toBe("mute");
    expect(soundIcon({ muted: false, volume: 0 })).toBe("mute");
    expect(soundIcon({ muted: false, volume: 0.5 })).toBe("volume");
  });
});
