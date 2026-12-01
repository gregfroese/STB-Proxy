// One entry point for playing a channel, with a fallback ladder for streams the
// browser can't play directly:
//   1. mpegts.js over the proxied TS (cheap, no server work);
//   2. HLS (ffmpeg -c copy) via hls.js when the TS remux drops frames;
//   3. HLS (ffmpeg re-encode) when the stream's bitstream is malformed and the
//      hardware decoder still rejects it.
// hls.js loads only when a stream needs the fallback. A stream that freezes or drops
// after playing is restarted once, quietly, before the viewer sees an error.

import { attachPlayer, liveTsSupported, type PlayerHandle } from "./mpegts";
import type { HlsHandle } from "./hls";
import { shouldQuietRestart, type PlaybackError } from "./playerLogic";
import { playingLocally } from "./tuners";
import { NO_TRACKS, type TrackKind, type TrackPrefs, type TrackState } from "./tracks";

export type StreamMode = "ts" | "hls-copy" | "hls-transcode";

const ORDER: Record<StreamMode, number> = { ts: 0, "hls-copy": 1, "hls-transcode": 2 };

export interface StreamHandle {
  destroy(): void;
  /** Switch audio, subtitles or quality: only the HLS rungs can (mpegts.js plays the first
   * audio track and nothing else, so on the TS rung there's never a choice). */
  selectTrack(kind: TrackKind, id: number): void;
  stats(): { speedKBps: number };
  mode(): StreamMode;
}

export function hlsUrlFor(
  portal: string,
  channelId: string,
  variant: "copy" | "transcode" = "copy",
  session = "default",
): string {
  return `/hls/${encodeURIComponent(portal)}/${encodeURIComponent(channelId)}/${variant}/${encodeURIComponent(
    session,
  )}/index.m3u8`;
}

function newSession(): string {
  try {
    return crypto.randomUUID();
  } catch {
    return Math.random().toString(36).slice(2) + Date.now().toString(36);
  }
}

interface AttachOptions {
  tsUrl: string;
  portal: string;
  channelId: string;
  media: HTMLVideoElement;
  muted: boolean;
  onError: (error: PlaybackError) => void;
  onPlaying?: () => void;
  /** A frozen or dropped stream is being restarted quietly (show "Tuning…" again). */
  onReconnecting?: () => void;
  /** The browser refused to start it with sound, so it plays muted. */
  onMutedAutoplay?: () => void;
  /** The stream's audio, subtitle and quality choices (none on the TS rung). */
  onTracks?: (state: TrackState) => void;
  /** The remembered languages, for an HLS rung's tracks. */
  trackPrefs?: () => TrackPrefs;
}

/**
 * Why STB-Proxy refused this channel (e.g. "Backup is at its limit of 3 streams"), or
 * null. mpegts.js only sees the 503's status, so the BFF keeps the reason for us.
 */
async function withRefusalReason(portal: string, channelId: string): Promise<string | null> {
  try {
    const response = await fetch(
      `/api/refusal/${encodeURIComponent(portal)}/${encodeURIComponent(channelId)}`,
      { credentials: "same-origin" },
    );
    if (!response.ok) return null;
    const body = (await response.json()) as { message?: unknown };
    return typeof body.message === "string" && body.message ? body.message : null;
  } catch {
    return null;
  }
}

export function attachStream(options: AttachOptions): StreamHandle | null {
  const session = newSession();
  let stage: StreamMode = "ts";
  let ts: PlayerHandle | null = null;
  let hls: HlsHandle | null = null;
  let hlsVariant: "copy" | "transcode" | null = null;
  let destroyed = false;
  let played = false;
  let finished = false;
  let startedAt = Date.now();
  let lastFrames = 0;
  let lastDropped = 0;
  let lastProgressAt = Date.now();
  let lastRestartAt: number | null = null;
  /** Bumped on every (re)start, so a late hls.js import can't attach to an old one. */
  let attempt = 0;
  // While it plays, this tab's own stream isn't "Playing on another screen".
  const stopLocal = playingLocally(`${options.portal}:${options.channelId}`);

  const onPlaying = () => {
    played = true;
    lastProgressAt = Date.now();
    options.onPlaying?.();
  };

  const resetBaseline = () => {
    const quality = options.media.getVideoPlaybackQuality?.();
    startedAt = Date.now();
    lastFrames = quality?.totalVideoFrames ?? 0;
    lastDropped = quality?.droppedVideoFrames ?? 0;
    lastProgressAt = Date.now();
  };

  const resetMedia = () => {
    try {
      options.media.pause();
      options.media.removeAttribute("src");
      options.media.load();
    } catch {
      /* ignore */
    }
  };

  const teardown = () => {
    ts?.destroy();
    ts = null;
    hls?.destroy();
    hls = null;
    if (hlsVariant) {
      stopHlsSession(hlsVariant);
      hlsVariant = null;
    }
  };

  const startTs = (): boolean => {
    if (!liveTsSupported()) return false;
    stage = "ts";
    played = false;
    resetBaseline();
    options.onTracks?.(NO_TRACKS);
    ts = attachPlayer({
      url: options.tsUrl,
      media: options.media,
      muted: options.muted,
      onError: onTsError,
      onPlaying,
      onMutedAutoplay: options.onMutedAutoplay,
    });
    return ts != null;
  };

  const startHls = (variant: "copy" | "transcode") => {
    teardown();
    options.onTracks?.(NO_TRACKS);
    stage = variant === "copy" ? "hls-copy" : "hls-transcode";
    played = false;
    resetMedia();
    resetBaseline();
    const mine = ++attempt;
    void import("./hls")
      .then(({ attachHls, hlsSupported }) => {
        if (destroyed || mine !== attempt) return;
        if (!hlsSupported()) {
          options.onError({ kind: "unreachable" });
          return;
        }
        hlsVariant = variant;
        hls = attachHls({
          url: hlsUrlFor(options.portal, options.channelId, variant, session),
          media: options.media,
          muted: options.muted,
          onError: onHlsError,
          onPlaying,
          onMutedAutoplay: options.onMutedAutoplay,
          onTracks: options.onTracks,
          trackPrefs: options.trackPrefs,
        });
        if (hls == null) options.onError({ kind: "unreachable" });
      })
      .catch(() => {
        if (!destroyed && mine === attempt) options.onError({ kind: "unreachable" });
      });
  };

  // Tell the BFF to end this HLS session (kill its ffmpeg) so the tuner frees at once.
  const stopHlsSession = (variant: "copy" | "transcode") => {
    try {
      void fetch(
        `/hls/${encodeURIComponent(options.portal)}/${encodeURIComponent(
          options.channelId,
        )}/${variant}/${encodeURIComponent(session)}`,
        { method: "DELETE", keepalive: true },
      );
    } catch {
      /* best effort */
    }
  };

  const escalate = (target: "hls-copy" | "hls-transcode") => {
    if (destroyed || ORDER[target] <= ORDER[stage]) return;
    startHls(target === "hls-copy" ? "copy" : "transcode");
  };

  /**
   * A stream that had been playing froze or dropped (`error`, or a freeze when null):
   * restart it at the same rung once, quietly; otherwise the viewer gets the error.
   */
  const playingStreamFailed = (error: PlaybackError | null) => {
    if (destroyed) return;
    const now = Date.now();
    if (!shouldQuietRestart(error, lastRestartAt, now)) {
      finished = true;
      options.onError(error ?? { kind: "unreachable" });
      return;
    }
    lastRestartAt = now;
    finished = false;
    options.onReconnecting?.();
    if (stage === "ts") {
      attempt += 1;
      teardown();
      resetMedia();
      if (!startTs()) startHls("copy");
    } else {
      startHls(stage === "hls-copy" ? "copy" : "transcode");
    }
  };

  const onTsError = (error: PlaybackError) => {
    // A busy tuner is not a remux problem: surface it rather than fall back.
    if (error.kind === "all_tuners_busy" && !played) {
      void withRefusalReason(options.portal, options.channelId).then((message) => {
        if (!destroyed) options.onError(message ? { kind: "all_tuners_busy", message } : error);
      });
      return;
    }
    if (error.kind === "all_tuners_busy") {
      options.onError(error);
      return;
    }
    if (played) {
      playingStreamFailed(error);
      return;
    }
    escalate("hls-copy");
  };

  const onHlsError = (error: PlaybackError) => {
    if (error.kind === "all_tuners_busy") {
      options.onError(error);
      return;
    }
    if (played) {
      playingStreamFailed(error);
      return;
    }
    if (stage === "hls-copy") escalate("hls-transcode");
    else options.onError(error);
  };

  if (!startTs()) startHls("copy");

  const watchdog = window.setInterval(() => {
    if (destroyed || finished) return;
    const quality = options.media.getVideoPlaybackQuality?.();
    if (!quality) return;
    const frames = quality.totalVideoFrames;
    const deltaFrames = frames - lastFrames;
    const deltaDropped = quality.droppedVideoFrames - lastDropped;
    if (frames > lastFrames) lastProgressAt = Date.now();
    lastFrames = frames;
    lastDropped = quality.droppedVideoFrames;

    // It had been playing, isn't paused, and no frames have arrived for a while: the
    // stream froze or ended (e.g. the operator stopped it).
    if (played && !options.media.paused && Date.now() - lastProgressAt > 6000) {
      playingStreamFailed(null);
      return;
    }

    const stuttering =
      Date.now() - startedAt > 6000 &&
      quality.totalVideoFrames > 300 &&
      deltaFrames > 0 &&
      deltaDropped / deltaFrames > 0.2;
    if (stuttering && stage === "ts") escalate("hls-copy");
    else if (stuttering && stage === "hls-copy") escalate("hls-transcode");
  }, 2000);

  return {
    destroy() {
      destroyed = true;
      window.clearInterval(watchdog);
      teardown();
      stopLocal();
    },
    stats() {
      return ts ? ts.stats() : { speedKBps: 0 };
    },
    selectTrack(kind, id) {
      hls?.selectTrack(kind, id);
    },
    mode() {
      return stage;
    },
  };
}
