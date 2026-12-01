// hls.js over the BFF's ffmpeg-remuxed HLS (spec 2.7 fallback). ffmpeg produces
// fMP4 with correct composition times, which the browser's hardware decoder
// accepts — unlike mpegts.js for B-frame-heavy streams. `attachOnDemand` plays an On Demand
// session's HLS (ticket 12).

import Hls from "hls.js";
import type { PlaybackError } from "./playerLogic";
import {
  NO_TRACKS,
  defaultAudio,
  preferredAudio,
  preferredSubtitle,
  type TrackKind,
  type TrackPrefs,
  type TrackState,
} from "./tracks";

export interface HlsHandle {
  destroy(): void;
  /** Switch audio track, subtitles (-1: off) or quality (-1: Auto). */
  selectTrack(kind: TrackKind, id: number): void;
}

/** What a player wants to hear about the stream's tracks. */
export interface TrackOptions {
  /** The stream's choices changed (or what plays now did). */
  onTracks?: (state: TrackState) => void;
  /** The remembered languages, applied when the stream's tracks arrive. */
  trackPrefs?: () => TrackPrefs;
}

/**
 * Reports hls.js's audio tracks, subtitle tracks and levels as they arrive and change, picks
 * the remembered languages when the stream has them, and returns the switch.
 */
function watchTracks(hls: Hls, options: TrackOptions): (kind: TrackKind, id: number) => void {
  const snapshot = (): TrackState => ({
    audio: hls.audioTracks.map((track, index) => ({
      id: index,
      name: track.name ?? "",
      lang: track.lang ?? null,
      default: track.default === true,
    })),
    audioId: hls.audioTrack,
    subtitles: hls.subtitleTracks.map((track, index) => ({
      id: index,
      name: track.name ?? "",
      lang: track.lang ?? null,
      forced: track.forced === true,
    })),
    subtitleId: hls.subtitleTrack,
    levels: hls.levels.map((level, index) => ({
      id: index,
      height: level.height || null,
      bitrate: level.bitrate || null,
    })),
    levelId: hls.autoLevelEnabled ? -1 : hls.manualLevel,
    playingLevelId: hls.currentLevel >= 0 ? hls.currentLevel : null,
  });
  const report = () => options.onTracks?.(snapshot());

  let audioApplied = false;
  let subtitlesApplied = false;
  hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => {
    if (!audioApplied && hls.audioTracks.length > 1) {
      audioApplied = true;
      const want = preferredAudio(snapshot().audio, options.trackPrefs?.().audio ?? null);
      if (want != null && want !== hls.audioTrack) hls.audioTrack = want;
    }
    report();
  });
  hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, () => {
    if (!subtitlesApplied && hls.subtitleTracks.length > 0) {
      subtitlesApplied = true;
      const want = preferredSubtitle(
        snapshot().subtitles,
        options.trackPrefs?.().subtitles ?? null,
      );
      if (want != null && want !== hls.subtitleTrack) {
        hls.subtitleDisplay = want >= 0;
        hls.subtitleTrack = want;
      }
    }
    report();
  });
  hls.on(Hls.Events.MANIFEST_PARSED, report);
  hls.on(Hls.Events.LEVELS_UPDATED, report);
  hls.on(Hls.Events.LEVEL_SWITCHED, report);
  hls.on(Hls.Events.AUDIO_TRACK_SWITCHED, report);
  hls.on(Hls.Events.SUBTITLE_TRACK_SWITCH, report);
  options.onTracks?.(NO_TRACKS);

  return (kind, id) => {
    try {
      if (kind === "audio") {
        const target = id >= 0 ? id : defaultAudio(snapshot().audio);
        if (target != null && target !== hls.audioTrack) hls.audioTrack = target;
      } else if (kind === "subtitles") {
        hls.subtitleDisplay = id >= 0;
        hls.subtitleTrack = id;
      } else {
        hls.currentLevel = id; // -1 goes back to Auto
      }
    } catch {
      /* the stream went away */
    }
    report();
  };
}

const noTracks = () => undefined;

export function hlsSupported(): boolean {
  try {
    return Hls.isSupported();
  } catch {
    return false;
  }
}

interface AttachOptions extends TrackOptions {
  url: string;
  media: HTMLVideoElement;
  muted: boolean;
  onError: (error: PlaybackError) => void;
  onPlaying?: () => void;
  /** The browser refused to start it with sound, so it plays muted. */
  onMutedAutoplay?: () => void;
}

function loadPolicy(retries: number) {
  const retry = { maxNumRetry: retries, retryDelayMs: 500, maxRetryDelayMs: 2000 };
  return {
    default: {
      maxTimeToFirstByteMs: 10000,
      maxLoadTimeMs: 20000,
      timeoutRetry: retry,
      errorRetry: retry,
    },
  };
}

interface OnDemandOptions extends TrackOptions {
  url: string;
  media: HTMLVideoElement;
  /** Where to start once loaded (a Resume point), in seconds. */
  startSec: number;
  /** The stream can't carry on; `status` is the failing request's HTTP status, if any. */
  onFatal: (status: number | null) => void;
  /** The browser refused to autoplay with sound, so playback started muted. */
  onMutedAutoplay?: () => void;
}

function playWithFallback(media: HTMLVideoElement, onMuted?: () => void) {
  const play = media.play() as unknown as Promise<void> | undefined;
  if (!play || typeof play.catch !== "function") return;
  play.catch((error: unknown) => {
    if (!(error instanceof DOMException) || error.name !== "NotAllowedError" || media.muted) return;
    media.muted = true;
    onMuted?.();
    const retry = media.play() as unknown as Promise<void> | undefined;
    if (retry && typeof retry.catch === "function") retry.catch(() => undefined);
  });
}

/**
 * An On Demand session's HLS (ticket 12): VOD, seekable, starting at `startSec`. hls.js
 * where MSE exists, else the browser's own HLS (Safari). The session's segments are never
 * shared, so a 4xx (410 when the session ended) is fatal straight away.
 */
export function attachOnDemand(options: OnDemandOptions): HlsHandle {
  const media = options.media;
  let failed = false;
  const fail = (status: number | null) => {
    if (failed) return;
    failed = true;
    options.onFatal(status);
  };

  if (!Hls.isSupported() && media.canPlayType("application/vnd.apple.mpegurl")) {
    const onMeta = () => {
      if (options.startSec > 0) media.currentTime = options.startSec;
      playWithFallback(media, options.onMutedAutoplay);
    };
    const onError = () => fail(null);
    media.addEventListener("loadedmetadata", onMeta, { once: true });
    media.addEventListener("error", onError);
    media.src = options.url;
    // The browser's own HLS (Safari) picks tracks itself; no menus.
    options.onTracks?.(NO_TRACKS);
    return {
      selectTrack: noTracks,
      destroy() {
        media.removeEventListener("loadedmetadata", onMeta);
        media.removeEventListener("error", onError);
        media.removeAttribute("src");
        media.load();
      },
    };
  }

  const hls = new Hls({
    // No blob worker (strict CSP), as for live.
    enableWorker: false,
    startPosition: options.startSec > 0 ? options.startSec : -1,
    maxBufferLength: 30,
    backBufferLength: 30,
    manifestLoadPolicy: loadPolicy(1),
    playlistLoadPolicy: loadPolicy(2),
    fragLoadPolicy: loadPolicy(3),
  });
  hls.on(Hls.Events.ERROR, (_event, data) => {
    const status = data.response?.code ?? null;
    // A 410 is the session ending: don't let hls.js stall on it as a non-fatal error.
    if (data.fatal || status === 410) fail(status || null);
  });
  hls.on(Hls.Events.MANIFEST_PARSED, () => playWithFallback(media, options.onMutedAutoplay));
  const selectTrack = watchTracks(hls, options);
  hls.loadSource(options.url);
  hls.attachMedia(media);

  return {
    selectTrack,
    destroy() {
      try {
        hls.destroy();
      } catch {
        /* already torn down */
      }
    },
  };
}

export function attachHls(options: AttachOptions): HlsHandle | null {
  if (!Hls.isSupported()) return null;

  const hls = new Hls({
    // No blob worker (strict CSPs / mobile quirks); fMP4 segments need no remux.
    enableWorker: false,
    lowLatencyMode: false,
    backBufferLength: 30,
    maxBufferLength: 30,
    liveSyncDurationCount: 3,
    // Give up quickly if the stream ends (e.g. the operator stopped it) rather
    // than retrying a dead playlist for a long time.
    manifestLoadPolicy: loadPolicy(1),
    playlistLoadPolicy: loadPolicy(2),
    fragLoadPolicy: loadPolicy(2),
  });

  const playMedia = () => playWithFallback(options.media, options.onMutedAutoplay);

  hls.on(Hls.Events.ERROR, (_event, data) => {
    if (!data.fatal) return;
    const code = data.response?.code;
    if (code === 503) options.onError({ kind: "all_tuners_busy" });
    else if (code === 404) options.onError({ kind: "unreachable" });
    else options.onError({ kind: "unreachable" });
  });
  hls.on(Hls.Events.MANIFEST_PARSED, () => {
    options.onPlaying?.();
    playMedia();
  });

  const selectTrack = watchTracks(hls, options);
  options.media.muted = options.muted;
  hls.loadSource(options.url);
  hls.attachMedia(options.media);
  playMedia();

  return {
    selectTrack,
    destroy() {
      try {
        hls.destroy();
      } catch {
        /* already torn down */
      }
    },
  };
}
