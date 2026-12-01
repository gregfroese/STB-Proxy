import { describe, expect, it } from "vitest";
import {
  NO_TRACKS,
  afterChoice,
  defaultAudio,
  langKey,
  menuButtonLabel,
  parseTrackPrefs,
  preferredAudio,
  preferredSubtitle,
  trackMenu,
  type TrackState,
} from "./tracks";

const audio = [
  { id: 0, name: "English", lang: "eng", default: true },
  { id: 1, name: "Français", lang: "fr-CA", default: false },
];
const subtitles = [
  { id: 0, name: "English", lang: "en", forced: false },
  { id: 1, name: "", lang: "es", forced: false },
];
const levels = [
  { id: 0, height: 720, bitrate: 2_500_000 },
  { id: 1, height: 1080, bitrate: 5_000_000 },
  { id: 2, height: 480, bitrate: 1_000_000 },
];
const state = (over: Partial<TrackState> = {}): TrackState => ({
  ...NO_TRACKS,
  audio,
  audioId: 0,
  subtitles,
  subtitleId: -1,
  levels,
  levelId: -1,
  playingLevelId: 1,
  ...over,
});
const noPrefs = { audio: null, subtitles: null };

describe("langKey", () => {
  it("matches two- and three-letter codes and regions", () => {
    expect(langKey("eng")).toBe("en");
    expect(langKey("en-GB")).toBe("en");
    expect(langKey("FRA")).toBe("fr");
    expect(langKey("pt_BR")).toBe("pt");
    expect(langKey("und")).toBeNull();
    expect(langKey("")).toBeNull();
    expect(langKey(null)).toBeNull();
  });
});

describe("trackMenu", () => {
  it("offers nothing for a stream with no choice", () => {
    expect(trackMenu(NO_TRACKS, noPrefs)).toEqual([]);
    expect(
      trackMenu(
        { ...NO_TRACKS, audio: [audio[0]], audioId: 0, levels: [levels[0]], levelId: -1 },
        noPrefs,
      ),
    ).toEqual([]);
    expect(menuButtonLabel([])).toBeNull();
  });

  it("lists Default and each audio track, Off and each subtitle, Auto and each quality", () => {
    const sections = trackMenu(state(), noPrefs);
    expect(sections.map((s) => s.kind)).toEqual(["audio", "subtitles", "quality"]);
    expect(sections[0].options.map((o) => o.label)).toEqual(["Default", "English", "Français"]);
    expect(sections[0].selected).toBe(-1);
    expect(sections[1].options.map((o) => o.label)[0]).toBe("Off");
    expect(sections[1].options).toHaveLength(3);
    expect(sections[1].selected).toBe(-1);
    expect(sections[2].options.map((o) => o.label)).toEqual([
      "Auto (1080p)",
      "1080p",
      "720p",
      "480p",
    ]);
    expect(menuButtonLabel(sections)).toBe("Audio & subtitles");
  });

  it("shows a chosen audio track as chosen, and one subtitle track is a choice", () => {
    const sections = trackMenu(
      state({ audioId: 1, subtitles: [subtitles[0]], subtitleId: 0, levels: [levels[0]] }),
      { audio: "fr", subtitles: "en" },
    );
    expect(sections.map((s) => [s.kind, s.selected])).toEqual([
      ["audio", 1],
      ["subtitles", 0],
    ]);
  });

  it("numbers tracks that would read the same", () => {
    const twin = [
      { id: 0, name: "", lang: "en", default: true },
      { id: 1, name: "", lang: "eng", default: false },
    ];
    const labels = trackMenu({ ...NO_TRACKS, audio: twin, audioId: 0 }, noPrefs)[0].options.map(
      (o) => o.label,
    );
    expect(labels[1]).toMatch(/\(1\)$/);
    expect(labels[2]).toMatch(/\(2\)$/);
  });

  it("tells same-height qualities apart by bitrate", () => {
    const twins = [
      { id: 0, height: 720, bitrate: 1_500_000 },
      { id: 1, height: 720, bitrate: 3_000_000 },
    ];
    const labels = trackMenu({ ...NO_TRACKS, levels: twins, levelId: 0 }, noPrefs)[0].options.map(
      (o) => o.label,
    );
    expect(labels).toEqual(["Auto", "720p · 3.0 Mbps", "720p · 1.5 Mbps"]);
    expect(menuButtonLabel(trackMenu({ ...NO_TRACKS, levels: twins }, noPrefs))).toBe("Quality");
  });
});

describe("remembered languages", () => {
  it("prefers the remembered audio language when the stream has it", () => {
    expect(preferredAudio(audio, "fr")).toBe(1);
    expect(preferredAudio(audio, "en")).toBe(0);
    expect(preferredAudio(audio, "de")).toBeNull();
    expect(preferredAudio(audio, null)).toBeNull();
    expect(defaultAudio(audio)).toBe(0);
    expect(defaultAudio([])).toBeNull();
  });

  it("turns subtitles off, picks a matching one (not a forced one), or leaves it", () => {
    const withForced = [
      { id: 0, name: "", lang: "en", forced: true },
      ...subtitles.slice(0, 1).map((t) => ({ ...t, id: 1 })),
    ];
    expect(preferredSubtitle(subtitles, "off")).toBe(-1);
    expect(preferredSubtitle(subtitles, "es")).toBe(1);
    expect(preferredSubtitle(withForced, "en")).toBe(1);
    expect(preferredSubtitle(subtitles, "de")).toBeNull();
    expect(preferredSubtitle(subtitles, null)).toBeNull();
  });

  it("remembers what was picked", () => {
    const s = state();
    expect(afterChoice(noPrefs, "audio", 1, s)).toEqual({ audio: "fr", subtitles: null });
    expect(afterChoice({ audio: "fr", subtitles: null }, "audio", -1, s).audio).toBeNull();
    expect(afterChoice(noPrefs, "subtitles", 1, s).subtitles).toBe("es");
    expect(afterChoice(noPrefs, "subtitles", -1, s).subtitles).toBe("off");
    expect(afterChoice(noPrefs, "quality", 0, s)).toEqual(noPrefs);
  });

  it("reads stored prefs defensively", () => {
    expect(parseTrackPrefs({ audio: "fr", subtitles: "off" })).toEqual({
      audio: "fr",
      subtitles: "off",
    });
    expect(parseTrackPrefs({ audio: 3 })).toEqual({ audio: null, subtitles: null });
    expect(parseTrackPrefs(null)).toEqual({ audio: null, subtitles: null });
  });
});
