// Audio, subtitle and quality choices for the players. A menu is offered only when the
// stream really has a choice (two audio tracks, a subtitle track, two qualities). The chosen
// audio and subtitle language is remembered on this device and preferred the next time a
// stream has a matching track. Quality is chosen per stream and not remembered.

export interface AudioTrackInfo {
  id: number;
  name: string;
  lang: string | null;
  /** The stream marks it its default. */
  default: boolean;
}

export interface SubtitleTrackInfo {
  id: number;
  name: string;
  lang: string | null;
  forced: boolean;
}

export interface LevelInfo {
  id: number;
  height: number | null;
  bitrate: number | null;
}

/** What a stream offers, and what plays now. */
export interface TrackState {
  audio: AudioTrackInfo[];
  audioId: number;
  subtitles: SubtitleTrackInfo[];
  /** -1: off. */
  subtitleId: number;
  levels: LevelInfo[];
  /** -1: Auto. */
  levelId: number;
  /** The level playing now while on Auto, if known. */
  playingLevelId: number | null;
}

export const NO_TRACKS: TrackState = {
  audio: [],
  audioId: -1,
  subtitles: [],
  subtitleId: -1,
  levels: [],
  levelId: -1,
  playingLevelId: null,
};

export type TrackKind = "audio" | "subtitles" | "quality";

/** The remembered languages. `audio` null: the stream's default. `subtitles` null: never
 * chosen (the stream decides), "off", or a language. */
export interface TrackPrefs {
  audio: string | null;
  subtitles: string | null;
}

export const DEFAULT_TRACK_PREFS: TrackPrefs = { audio: null, subtitles: null };

export function parseTrackPrefs(raw: unknown): TrackPrefs {
  const value = raw as Partial<TrackPrefs> | null;
  const text = (v: unknown) => (typeof v === "string" && v.trim() ? v.trim() : null);
  return { audio: text(value?.audio), subtitles: text(value?.subtitles) };
}

// ISO 639-2 (what streams usually carry) to 639-1, for the languages streams most often have,
// so "eng", "en" and "en-GB" all match.
const TWO_LETTER: Record<string, string> = {
  eng: "en",
  fre: "fr",
  fra: "fr",
  ger: "de",
  deu: "de",
  spa: "es",
  ita: "it",
  por: "pt",
  rus: "ru",
  ukr: "uk",
  pol: "pl",
  dut: "nl",
  nld: "nl",
  swe: "sv",
  nor: "no",
  nob: "no",
  dan: "da",
  fin: "fi",
  gre: "el",
  ell: "el",
  tur: "tr",
  ara: "ar",
  heb: "he",
  hin: "hi",
  chi: "zh",
  zho: "zh",
  jpn: "ja",
  kor: "ko",
  cze: "cs",
  ces: "cs",
  hun: "hu",
  rum: "ro",
  ron: "ro",
  bul: "bg",
  srp: "sr",
  hrv: "hr",
  per: "fa",
  fas: "fa",
  vie: "vi",
  tha: "th",
};

/** A language tag reduced for matching ("en-GB", "eng" → "en"), or null for none. */
export function langKey(lang: string | null | undefined): string | null {
  const primary = (lang ?? "").trim().toLowerCase().split(/[-_]/)[0];
  if (!primary || primary === "und" || primary === "mis" || primary === "zxx") return null;
  return TWO_LETTER[primary] ?? primary;
}

let displayNames: Intl.DisplayNames | null | undefined;

/** "English" for "en"/"eng", or null when the browser can't say. */
export function languageName(lang: string | null | undefined): string | null {
  const key = langKey(lang);
  if (!key) return null;
  if (displayNames === undefined) {
    try {
      displayNames = new Intl.DisplayNames(undefined, { type: "language" });
    } catch {
      displayNames = null;
    }
  }
  try {
    const name = displayNames?.of(key);
    return name && name.toLowerCase() !== key ? name : key.toUpperCase();
  } catch {
    return key.toUpperCase();
  }
}

function named<T extends { name: string; lang: string | null }>(tracks: T[]): string[] {
  const labels = tracks.map(
    (track, index) => track.name.trim() || languageName(track.lang) || `Track ${index + 1}`,
  );
  // Two tracks with one label (two English tracks) get numbered.
  const seen = new Map<string, number>();
  return labels.map((label) => {
    const count = labels.filter((other) => other === label).length;
    if (count < 2) return label;
    const n = (seen.get(label) ?? 0) + 1;
    seen.set(label, n);
    return `${label} (${n})`;
  });
}

function levelText(level: LevelInfo, index: number, all: LevelInfo[]): string {
  const rate = level.bitrate ? `${(level.bitrate / 1_000_000).toFixed(1)} Mbps` : null;
  if (level.height) {
    const twin = all.some((other) => other !== level && other.height === level.height);
    return twin && rate ? `${level.height}p · ${rate}` : `${level.height}p`;
  }
  return rate ?? `Quality ${index + 1}`;
}

export interface MenuOption {
  id: number;
  label: string;
}

export interface MenuSection {
  kind: TrackKind;
  title: string;
  options: MenuOption[];
  selected: number;
}

/** The menu's sections, leaving out any with nothing to choose. */
export function trackMenu(state: TrackState, prefs: TrackPrefs): MenuSection[] {
  const sections: MenuSection[] = [];
  if (state.audio.length > 1) {
    const labels = named(state.audio);
    sections.push({
      kind: "audio",
      title: "Audio",
      options: [
        { id: -1, label: "Default" },
        ...state.audio.map((track, index) => ({ id: track.id, label: labels[index] })),
      ],
      // "Default" while the default track plays and no language here was asked for.
      selected:
        state.audioId === defaultAudio(state.audio) &&
        preferredAudio(state.audio, prefs.audio) == null
          ? -1
          : state.audioId,
    });
  }
  if (state.subtitles.length > 0) {
    const labels = named(state.subtitles);
    sections.push({
      kind: "subtitles",
      title: "Subtitles",
      options: [
        { id: -1, label: "Off" },
        ...state.subtitles.map((track, index) => ({
          id: track.id,
          label: track.forced ? `${labels[index]} (forced)` : labels[index],
        })),
      ],
      selected: state.subtitleId,
    });
  }
  if (state.levels.length > 1) {
    const order = [...state.levels].sort(
      (a, b) => (b.height ?? 0) - (a.height ?? 0) || (b.bitrate ?? 0) - (a.bitrate ?? 0),
    );
    const playing = state.levels.find((level) => level.id === state.playingLevelId);
    const autoLabel =
      state.levelId === -1 && playing
        ? `Auto (${levelText(playing, state.levels.indexOf(playing), state.levels)})`
        : "Auto";
    sections.push({
      kind: "quality",
      title: "Quality",
      options: [
        { id: -1, label: autoLabel },
        ...order.map((level) => ({
          id: level.id,
          label: levelText(level, state.levels.indexOf(level), state.levels),
        })),
      ],
      selected: state.levelId,
    });
  }
  return sections;
}

/** The audio track to play for a remembered language, or null (no language, or no match). */
export function preferredAudio(tracks: AudioTrackInfo[], lang: string | null): number | null {
  const want = langKey(lang);
  if (!want) return null;
  const matches = tracks.filter((track) => langKey(track.lang) === want);
  return (matches.find((track) => track.default) ?? matches[0])?.id ?? null;
}

/** The track "Default" means: the stream's default, else the first. */
export function defaultAudio(tracks: AudioTrackInfo[]): number | null {
  return (tracks.find((track) => track.default) ?? tracks[0])?.id ?? null;
}

/** The subtitle track for the remembered choice: -1 for off, a track for a matching
 * language, or null to leave it to the stream (never chosen, or no match). */
export function preferredSubtitle(tracks: SubtitleTrackInfo[], pref: string | null): number | null {
  if (pref === "off") return -1;
  const want = langKey(pref);
  if (!want) return null;
  const matches = tracks.filter((track) => langKey(track.lang) === want);
  return (matches.find((track) => !track.forced) ?? matches[0])?.id ?? null;
}

/** What to remember after the viewer picks `id` from a section. */
export function afterChoice(
  prefs: TrackPrefs,
  kind: TrackKind,
  id: number,
  state: TrackState,
): TrackPrefs {
  if (kind === "audio") {
    if (id === -1) return { ...prefs, audio: null };
    const track = state.audio.find((item) => item.id === id);
    return { ...prefs, audio: langKey(track?.lang) ?? prefs.audio };
  }
  if (kind === "subtitles") {
    if (id === -1) return { ...prefs, subtitles: "off" };
    const track = state.subtitles.find((item) => item.id === id);
    return { ...prefs, subtitles: langKey(track?.lang) ?? prefs.subtitles };
  }
  return prefs;
}

/** The menu button's words: what it holds. */
export function menuButtonLabel(sections: MenuSection[]): string | null {
  if (sections.length === 0) return null;
  const kinds = new Set(sections.map((section) => section.kind));
  if (kinds.has("audio") && kinds.has("subtitles")) return "Audio & subtitles";
  if (kinds.has("audio")) return kinds.has("quality") ? "Audio & quality" : "Audio";
  if (kinds.has("subtitles")) return kinds.has("quality") ? "Subtitles & quality" : "Subtitles";
  return "Quality";
}
