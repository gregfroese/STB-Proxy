<script lang="ts">
  import { onMount, tick, untrack } from "svelte";
  import { get } from "svelte/store";
  import EpisodeLine from "../components/EpisodeLine.svelte";
  import Icon from "../components/Icon.svelte";
  import LiveCard from "../components/LiveCard.svelte";
  import Logo from "../components/Logo.svelte";
  import PortalTag from "../components/PortalTag.svelte";
  import VolumeControl from "../components/VolumeControl.svelte";
  import TrackMenu from "../components/TrackMenu.svelte";
  import { NO_TRACKS, afterChoice, type TrackKind, type TrackState } from "../lib/tracks";
  import { clampVolume, stepVolume, toggleMute as toggledSound } from "../lib/soundLogic";
  import { epg, loadEpg } from "../lib/epg";
  import { formatTime, timeRange } from "../lib/format";
  import { lineup, loadLineup } from "../lib/lineup";
  import { attachStream, type StreamHandle } from "../lib/stream";
  import { channelKey, effectiveGroupMode, launchGroupFor } from "../lib/pickerLogic";
  import { groupMode, recentChannelKeys, sound, trackPrefs } from "../lib/prefs";
  import { minutesLeftLabel, pushRecent } from "../lib/homeLogic";
  import { createFullscreen, type FullscreenController } from "../lib/fullscreen";
  import {
    CHANNEL_ENTRY_MS,
    LIVE_SHORTCUTS,
    PHONE_PORTRAIT,
    playerLayout,
    channelByNumber,
    epgRefreshAction,
    liveKey,
    programmeProgress,
    RECENT_AFTER_MS,
    sentence,
    tunerWaitDelay,
    typeDigit,
    resolveNowNext,
    scopeZapList,
    zapIndex,
    type PlaybackError,
  } from "../lib/playerLogic";
  import { navigate, route } from "../lib/router";
  import { parseScope, watchUrl } from "../lib/zapScope";
  import type { Channel } from "../lib/types";
  import { allBusyNotice, tunersFreeLabel } from "../lib/tunerLogic";
  import { tuners, watchTuners } from "../lib/tuners";
  import { mediaQuery } from "../lib/viewport";

  let videoEl: HTMLVideoElement | undefined = $state();
  let stageEl: HTMLDivElement | undefined = $state();
  let handle: StreamHandle | null = null;
  let error = $state<PlaybackError | null>(null);
  // The browser wouldn't start it with sound: muted until the viewer taps or unmutes.
  // (The remembered sound, $sound, stays as the viewer left it.)
  let autoMuted = $state(false);
  const muted = $derived($sound.muted || autoMuted);
  // Between attaching a stream (or quietly restarting one) and its first frames.
  let tuning = $state(false);
  // The channel watched before this one (L / Backspace, the ↺ button).
  let previousKey = $state<string | null>(null);
  let lastKey: string | null = null;
  // Typing a channel number: the digits so far, and a note when none matches.
  let entry = $state("");
  let entryTimer: number | undefined;
  let entryNote = $state<string | null>(null);
  let entryNoteTimer: number | undefined;
  let helpOpen = $state(false);
  // What's on now and next, in full (the INFO panel).
  let infoOpen = $state(false);
  // The stream's audio / subtitle / quality choices (none while mpegts.js plays it).
  let tracks = $state<TrackState>(NO_TRACKS);
  let tracksOpen = $state(false);
  let retryKey = $state(0);
  // "Wait for a free tuner": the channel being waited for and since when.
  let waiting = $state<{ key: string; since: number } | null>(null);
  let waitTimer: number | undefined;
  // The channel that's actually playing (set on its first frames).
  let playingKey = $state<string | null>(null);
  let now = $state(new Date());
  let lastComputed = $state(new Date());
  let isFullscreen = $state(false);
  // "page" full screen: the player fills the window (and the page is fullscreened
  // when the browser allows it), rather than the video element going full screen.
  let fullWindow = $state(false);
  // A phone in portrait: the video on top, what's on and the channel list under it
  // (the list is the Channels strip, always open). Rotating it gives the full player.
  const phonePortrait = mediaQuery(PHONE_PORTRAIT);
  const stacked = $derived(playerLayout($phonePortrait, fullWindow) === "stacked");
  let listEl: HTMLDivElement | undefined = $state();

  const params = $derived({
    portal: $route.query.get("portal") ?? "",
    id: $route.query.get("id") ?? "",
  });

  const channels = $derived($lineup?.channels ?? []);
  const channel = $derived(
    channels.find((item) => item.portal === params.portal && item.channelId === params.id) ?? null,
  );
  const mode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  const scope = $derived.by(() => {
    const parsed = parseScope($route.query);
    if (parsed.kind === "group" && !parsed.block && channel) {
      const block = launchGroupFor(mode, channel, null);
      return { kind: "group" as const, block, label: block };
    }
    return parsed;
  });
  const scopeLabel = $derived(scope.kind === "group" ? scope.label || scope.block : scope.label);
  const zapChannels = $derived(channel ? scopeZapList(channels, scope, mode, channel) : []);
  const stored = $derived(channel?.epgId ? ($epg[channel.epgId] ?? null) : null);
  const resolved = $derived(resolveNowNext(stored, now));
  const progress = $derived(programmeProgress(resolved?.now ?? null, now));

  $effect(() => {
    const current = channel;
    const retry = retryKey;
    void retry;
    if (!current || !videoEl) return;
    const key = channelKey(current);
    playingKey = null;
    // While waiting for a tuner the busy message stays up between tries (no flicker).
    untrack(() => {
      if (waiting?.key !== key) stopWaiting();
      if (waiting == null) error = null;
    });
    handle?.destroy();
    handle = null;
    const media = videoEl;
    const startMuted = untrack(() => muted);
    media.muted = startMuted;
    media.volume = untrack(() => $sound.volume);
    tuning = true;
    handle = attachStream({
      tsUrl: current.url,
      portal: current.portal,
      channelId: current.channelId,
      media,
      muted: startMuted,
      onError: (playbackError) => {
        error = playbackError;
        tuning = false;
        if (playbackError.kind === "all_tuners_busy") untrack(() => scheduleWaitRetry());
        else untrack(stopWaiting);
      },
      onPlaying: () => {
        error = null;
        tuning = false;
        playingKey = key;
        untrack(stopWaiting);
      },
      onReconnecting: () => (tuning = true),
      onMutedAutoplay: () => (autoMuted = true),
      onTracks: (state) => (tracks = state),
      trackPrefs: () => get(trackPrefs),
    });
    return () => {
      handle?.destroy();
      handle = null;
    };
  });

  $effect(() => {
    if (!videoEl) return;
    videoEl.muted = muted;
    videoEl.volume = $sound.volume;
  });

  // Remember the channel before this one, for "previous channel".
  $effect(() => {
    const key = channel ? channelKey(channel) : null;
    if (!key || key === lastKey) return;
    if (lastKey) previousKey = lastKey;
    lastKey = key;
  });

  function selectTrack(kind: TrackKind, id: number) {
    trackPrefs.update((prefs) => afterChoice(prefs, kind, id, tracks));
    handle?.selectTrack(kind, id);
  }

  function toggleMute() {
    if (autoMuted) {
      autoMuted = false;
      sound.update((value) => toggledSound({ ...value, muted: true }));
      return;
    }
    sound.update(toggledSound);
  }

  function unmute() {
    autoMuted = false;
    sound.update((value) => toggledSound({ ...value, muted: true }));
  }

  function setVolume(volume: number, by?: number) {
    // Turning it up, or dragging the slider above nothing, is asking for sound.
    if (by != null ? by > 0 : volume > 0) autoMuted = false;
    sound.update((value) =>
      by != null ? stepVolume(value, by) : { muted: volume === 0, volume: clampVolume(volume) },
    );
  }

  // The channel joins this device's Recent channels (Home) once it has played for a few
  // seconds; channels zapped past on the way don't count.
  $effect(() => {
    const key = playingKey;
    if (!key) return;
    const timer = window.setTimeout(
      () => recentChannelKeys.update((keys) => pushRecent(keys, key)),
      RECENT_AFTER_MS,
    );
    return () => window.clearTimeout(timer);
  });

  // The overlay (top bar, programme, controls) shows on any pointer move, tap or key
  // and hides after a few quiet seconds, unless there's an error or the strip is open.
  const IDLE_MS = 3500;
  let uiVisible = $state(true);
  let stripOpen = $state(false);
  let idleTimer: number | undefined;

  // The Channels strip shows the free Tuners, polled only while it's open (or, on a
  // phone in portrait, while its list shows under the video).
  $effect(() => {
    if (stripOpen || stacked) return watchTuners();
  });

  // The list under the video replaces the strip; a strip left open closes on rotating.
  $effect(() => {
    if (stacked) untrack(() => (stripOpen = false));
  });

  // The list under the video keeps the playing channel in view as it changes, and once
  // its programme arrives (the details above grow, so the list gets shorter). Only these
  // changes count: the minute ticking over mustn't pull a viewer back while they browse.
  const playingKeyShown = $derived(channel ? channelKey(channel) : null);
  const detailsShape = $derived(
    `${resolved?.now != null}:${resolved?.next != null}:${zapChannels.length}`,
  );
  $effect(() => {
    const key = playingKeyShown;
    void detailsShape;
    if (!stacked || !listEl || !key) return;
    void tick().then(() => revealCurrent());
  });

  /** Scrolls the list under the video just enough to show the playing channel. */
  function revealCurrent(): HTMLElement | null {
    const list = listEl;
    const card = list?.querySelector<HTMLElement>(".livecard.current") ?? null;
    if (!list || !card) return card;
    const top = card.offsetTop;
    const bottom = top + card.offsetHeight;
    if (top < list.scrollTop) list.scrollTop = Math.max(0, top - 8);
    else if (bottom > list.scrollTop + list.clientHeight) {
      list.scrollTop = bottom - list.clientHeight + 8;
    }
    return card;
  }
  const tunerLabel = $derived(tunersFreeLabel($tuners));
  const busyNotice = $derived(allBusyNotice($tuners));

  function poke() {
    uiVisible = true;
    window.clearTimeout(idleTimer);
    idleTimer = window.setTimeout(() => {
      // (Under the video, the opened description doesn't hold the controls up.)
      const infoOverVideo = infoOpen && !stacked;
      if (!error && !stripOpen && !infoOverVideo && !tracksOpen) uiVisible = false;
    }, IDLE_MS);
  }

  function back() {
    if (fullWindow) toggleFullscreen();
    if (window.history.length > 1) window.history.back();
    else navigate("/");
  }

  const minutesLeft = $derived(
    resolved?.now?.stop
      ? Math.max(0, Math.ceil((resolved.now.stop.getTime() - now.getTime()) / 60000))
      : null,
  );

  $effect(() => {
    const el = stageEl;
    if (!el) return;
    // A vertical swipe on the stage moves channel (up = next); a tap with no
    // movement unmutes. A control's own pointer (the mute button, chevrons, …) is
    // ignored here so the two never fight.
    const SWIPE_MIN = 44;
    let startY = 0;
    let startX = 0;
    let fromButton = false;
    let moved = false;
    const onDown = (event: PointerEvent) => {
      fromButton = !!(event.target as HTMLElement | null)?.closest("button");
      if (fromButton) return;
      startY = event.clientY;
      startX = event.clientX;
      moved = false;
    };
    const onMove = (event: PointerEvent) => {
      if (fromButton) return;
      const dy = event.clientY - startY;
      const dx = event.clientX - startX;
      if (Math.abs(dy) > 8 && Math.abs(dy) > Math.abs(dx)) moved = true;
    };
    const onUp = (event: PointerEvent) => {
      if (fromButton) {
        fromButton = false;
        return;
      }
      const dy = event.clientY - startY;
      const dx = event.clientX - startX;
      if (Math.abs(dy) >= SWIPE_MIN && Math.abs(dy) > Math.abs(dx)) {
        zap(dy < 0 ? 1 : -1);
      } else if (!moved && autoMuted) {
        unmute();
      }
      moved = false;
    };
    const onCancel = () => {
      fromButton = false;
      moved = false;
    };
    el.addEventListener("pointerdown", onDown);
    el.addEventListener("pointermove", onMove);
    el.addEventListener("pointerup", onUp);
    el.addEventListener("pointercancel", onCancel);
    return () => {
      el.removeEventListener("pointerdown", onDown);
      el.removeEventListener("pointermove", onMove);
      el.removeEventListener("pointerup", onUp);
      el.removeEventListener("pointercancel", onCancel);
    };
  });

  function goto(target: Channel) {
    // In "window" full screen the current history entry is the full-screen one
    // (Back leaves full screen), so a zap replaces it rather than stacking.
    const url = watchUrl(target, scope);
    const windowEntry = fullscreen?.inWindowEntry() ?? false;
    if (windowEntry) fullscreen?.setWindowUrl(url);
    navigate(url, windowEntry);
  }

  function zap(delta: number) {
    if (!channel || zapChannels.length === 0) return;
    const index = zapChannels.findIndex(
      (item) => item.portal === channel.portal && item.channelId === channel.channelId,
    );
    const next = zapIndex(zapChannels.length, index < 0 ? 0 : index, delta);
    if (next >= 0) goto(zapChannels[next]);
  }

  function retry() {
    stopWaiting();
    retryKey += 1;
    error = null;
  }

  function waitForTuner() {
    if (!channel) return;
    waiting = { key: channelKey(channel), since: Date.now() };
    retryKey += 1;
  }

  function scheduleWaitRetry() {
    window.clearTimeout(waitTimer);
    if (!waiting) return;
    const delay = tunerWaitDelay(waiting.since, Date.now());
    if (delay == null) {
      waiting = null; // gave up: the busy message comes back with its buttons
      return;
    }
    waitTimer = window.setTimeout(() => {
      if (waiting) retryKey += 1;
    }, delay);
  }

  function stopWaiting() {
    window.clearTimeout(waitTimer);
    waiting = null;
  }

  // Full screen and Fire TV's video-layer redraw, shared with the On Demand player.
  // Created on mount (it listens to the document); every call below runs after that.
  let fullscreen: FullscreenController | null = null;

  function toggleFullscreen() {
    fullscreen?.toggle();
  }

  function gotoPrevious() {
    const target = previousKey ? channels.find((item) => channelKey(item) === previousKey) : null;
    if (target) goto(target);
  }

  /** Tunes to a channel by number: within this list if it's there, else its own group. */
  function tuneNumber(number: string) {
    entry = "";
    window.clearTimeout(entryTimer);
    const target = channelByNumber(number, zapChannels, channels);
    if (!target) {
      entryNote = `No channel ${number}`;
      window.clearTimeout(entryNoteTimer);
      entryNoteTimer = window.setTimeout(() => (entryNote = null), 2000);
      return;
    }
    if (zapChannels.some((item) => channelKey(item) === channelKey(target))) {
      goto(target);
      return;
    }
    const block = launchGroupFor(mode, target, null);
    navigate(watchUrl(target, { kind: "group", block, label: block }));
  }

  function typeNumber(digit: string) {
    entry = typeDigit(entry, digit);
    entryNote = null;
    window.clearTimeout(entryTimer);
    const typed = entry;
    entryTimer = window.setTimeout(() => tuneNumber(typed), CHANNEL_ENTRY_MS);
  }

  async function openStrip() {
    if (stacked) {
      // The list is already under the video: go to the playing channel in it.
      revealCurrent()?.focus({ preventScroll: true });
      return;
    }
    stripOpen = true;
    await tick();
    // Start at the playing channel, not the top of a long list.
    const current = stageEl?.querySelector<HTMLElement>(".zapstrip .livecard.current");
    current?.scrollIntoView({ block: "nearest", inline: "center" });
    current?.focus({ preventScroll: true });
  }

  function onKey(event: KeyboardEvent) {
    if (event.target instanceof HTMLElement && event.target.matches("input,textarea")) return;
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    poke();
    if (event.key === "Escape" && (helpOpen || entry || infoOpen)) {
      event.preventDefault();
      helpOpen = false;
      infoOpen = false;
      entry = "";
      window.clearTimeout(entryTimer);
      return;
    }
    if (event.key === "Escape" && stripOpen) {
      event.preventDefault();
      stripOpen = false;
      return;
    }
    if (event.key === "Escape" && fullWindow) {
      event.preventDefault();
      toggleFullscreen();
      return;
    }
    // In the open strip, the arrows and Enter move between and pick its cards.
    if (stripOpen && ["ArrowUp", "ArrowDown", "Enter", " "].includes(event.key)) return;
    // Enter on a focused button presses it, unless a number is being typed.
    const onButton = event.target instanceof HTMLElement && event.target.closest("button") != null;
    if (event.key === "Enter" && onButton && !entry) return;
    const action = liveKey(event.key, entry !== "");
    if (!action) return;
    event.preventDefault();
    switch (action.type) {
      case "zap":
        zap(action.by);
        break;
      case "digit":
        typeNumber(action.digit);
        break;
      case "enter":
        tuneNumber(entry);
        break;
      case "erase":
        entry = entry.slice(0, -1);
        window.clearTimeout(entryTimer);
        if (entry) {
          const typed = entry;
          entryTimer = window.setTimeout(() => tuneNumber(typed), CHANNEL_ENTRY_MS);
        }
        break;
      case "previous":
        gotoPrevious();
        break;
      case "mute":
        toggleMute();
        break;
      case "volume":
        setVolume($sound.volume + action.by, action.by);
        break;
      case "fullscreen":
        toggleFullscreen();
        break;
      case "channels":
        if (stripOpen) stripOpen = false;
        else void openStrip();
        break;
      case "guide":
        navigate("/guide");
        break;
      case "help":
        helpOpen = !helpOpen;
        break;
      case "info":
        infoOpen = !infoOpen;
        break;
    }
  }

  function onVisibility() {
    if (document.visibilityState === "visible") {
      void loadEpg(true);
      now = new Date();
      lastComputed = new Date();
    }
  }

  onMount(() => {
    void loadLineup();
    void loadEpg();
    const timer = window.setInterval(() => {
      const current = channel;
      const stop = current?.epgId ? ($epg[current.epgId]?.now?.stop ?? null) : null;
      const action = epgRefreshAction(new Date(), lastComputed, stop);
      if (action === "REFETCH") void loadEpg(true);
      if (action !== "NONE") {
        lastComputed = new Date();
        now = new Date();
      }
    }, 30000);
    window.addEventListener("keydown", onKey);
    document.addEventListener("visibilitychange", onVisibility);
    const controller = createFullscreen({
      video: () => videoEl,
      onChange: (state) => {
        isFullscreen = state.isFullscreen;
        fullWindow = state.fullWindow;
      },
      resumeAfterChange: () => true,
    });
    fullscreen = controller;
    poke();
    return () => {
      window.clearTimeout(idleTimer);
      window.clearTimeout(waitTimer);
      window.clearTimeout(entryTimer);
      window.clearTimeout(entryNoteTimer);
      controller.destroy();
      fullscreen = null;
      window.clearInterval(timer);
      window.removeEventListener("keydown", onKey);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  });

  const errorTitle = $derived(
    error?.kind === "all_tuners_busy" && waiting
      ? "Waiting for a free tuner…"
      : error?.kind === "all_tuners_busy" && error.message
        ? "No room for this channel"
        : error?.kind === "all_tuners_busy"
          ? "All tuners are busy"
          : error?.kind === "redirect"
            ? "Redirecting to portal"
            : "Stream unreachable",
  );
  const errorBody = $derived(
    error?.kind === "all_tuners_busy" && waiting
      ? `${sentence(error.message) ?? "Every tuner is in use."} Trying again every 10 seconds; it starts as soon as there's room.`
      : error?.kind === "all_tuners_busy"
        ? (sentence(error.message) ??
          "STB-Proxy has no free tuner right now — every tuner is in use.")
        : error?.kind === "redirect"
          ? "The portal answered 302; the BFF follows it server-side, so the portal URL never reaches the browser. Shown for diagnostics."
          : "Couldn't reach STB-Proxy right now. Check it's running and on the same network.",
  );

  // Playback telemetry, shown when the URL carries ?debug=1.
  const debug = $derived($route.query.get("debug") === "1");
  let debugText = $state("");
  let prevFrames = 0;
  let prevDropped = 0;

  $effect(() => {
    if (!debug) return;
    const timer = window.setInterval(() => {
      const video = videoEl;
      if (!video) return;
      const buffered = video.buffered;
      const ahead = buffered.length ? buffered.end(buffered.length - 1) - video.currentTime : 0;
      const quality = video.getVideoPlaybackQuality?.();
      const speed = handle?.stats().speedKBps ?? 0;
      const deltaFrames = (quality?.totalVideoFrames ?? 0) - prevFrames;
      const deltaDropped = (quality?.droppedVideoFrames ?? 0) - prevDropped;
      prevFrames = quality?.totalVideoFrames ?? prevFrames;
      prevDropped = quality?.droppedVideoFrames ?? prevDropped;
      const rate = deltaFrames > 0 ? Math.round((deltaDropped / deltaFrames) * 100) : 0;
      debugText = `${handle?.mode() ?? "?"} · ${video.videoWidth}×${video.videoHeight} · speed ${speed.toFixed(
        0,
      )} KB/s · buffer ${ahead.toFixed(1)}s · dropped ${quality?.droppedVideoFrames ?? "?"}/${
        quality?.totalVideoFrames ?? "?"
      } (now ${rate}%) · rate ${video.playbackRate} · rs ${video.readyState} · window ${innerWidth}×${
        innerHeight
      } · box ${video.clientWidth}×${video.clientHeight} · fs ${
        document.fullscreenElement?.tagName.toLowerCase() ?? "off"
      }${fullWindow ? (fullscreen?.inWindowEntry() ? " +window" : " +page") : ""}${document.documentElement.classList.contains("tv") ? " · tv" : ""}`;
    }, 1000);
    return () => window.clearInterval(timer);
  });
</script>

<div
  class="player"
  class:full={fullWindow}
  class:idle={!uiVisible}
  class:strip={stripOpen}
  class:info={infoOpen}
  class:stacked
>
  <div
    class="stage"
    bind:this={stageEl}
    onpointermove={poke}
    onpointerdown={poke}
    role="presentation"
  >
    <video bind:this={videoEl} playsinline></video>

    {#if tuning && !error && channel}
      <div class="tuning" role="status">
        <span class="spinner" aria-hidden="true"></span>
        <span>Tuning {channel.name}…</span>
      </div>
    {/if}

    {#if entry || entryNote}
      <div class="chanentry" role="status" aria-live="polite">
        {#if entry}CH {entry}<span class="caret">_</span>{:else}{entryNote}{/if}
      </div>
    {/if}

    {#if helpOpen}
      <div class="keyhelp" role="dialog" aria-label="Keyboard shortcuts">
        <div class="h">
          <b>Keyboard shortcuts</b>
          <button class="iconbtn" title="Close" onclick={() => (helpOpen = false)}
            ><Icon name="x" /></button
          >
        </div>
        <dl>
          {#each LIVE_SHORTCUTS as shortcut (shortcut.keys)}
            <dt>{shortcut.keys}</dt>
            <dd>{shortcut.does}</dd>
          {/each}
        </dl>
      </div>
    {/if}

    {#if infoOpen && resolved?.now && !stacked}
      <div class="infopanel" role="dialog" aria-label="What's on">
        <div class="h">
          <b>{channel?.name ?? ""}</b>
          <button class="iconbtn" title="Close" onclick={() => (infoOpen = false)}
            ><Icon name="x" /></button
          >
        </div>
        <div class="ipbody">
          <section>
            <span class="lbl"><span class="badge-live">LIVE</span> {timeRange(resolved.now)}</span>
            <h3>{resolved.now.title}</h3>
            <EpisodeLine programme={resolved.now} />
            {#if resolved.now.description}<p>{resolved.now.description}</p>{:else}<p class="none">
                No description.
              </p>{/if}
          </section>
          {#if resolved.next}
            <section>
              <span class="lbl">Up next · {timeRange(resolved.next)}</span>
              <h3>{resolved.next.title}</h3>
              <EpisodeLine programme={resolved.next} />
              {#if resolved.next.description}<p>{resolved.next.description}</p>{/if}
            </section>
          {/if}
        </div>
      </div>
    {/if}

    {#if error}
      <div class="errbox">
        <div class="inner">
          <div class="erricon">
            <Icon
              name={error.kind === "all_tuners_busy"
                ? "history"
                : error.kind === "redirect"
                  ? "chevR"
                  : "info"}
              size={26}
            />
          </div>
          <h2>{errorTitle}</h2>
          <p>{errorBody}</p>
          {#if error.kind === "redirect" && error.target}
            <div class="url">{error.target}</div>
          {/if}
          <div class="btns">
            {#if error.kind !== "redirect"}
              <button class="btn primary" onclick={retry}>Retry</button>
            {/if}
            {#if error.kind === "all_tuners_busy" && waiting}
              <button class="btn" onclick={stopWaiting}>Stop waiting</button>
            {:else if error.kind === "all_tuners_busy"}
              <button class="btn" onclick={waitForTuner}>Wait for a free tuner</button>
            {/if}
            {#if error.kind === "unreachable"}
              <button class="btn" onclick={() => navigate("/settings")}>Open Settings</button>
            {/if}
            <button class="btn" onclick={() => zap(1)}
              >Next channel <Icon name="chevR" size={16} /></button
            >
          </div>
        </div>
      </div>
    {/if}

    <div class="pui">
      <div class="ptop">
        <button class="iconbtn" title="Back" onclick={back}><Icon name="back" /></button>
        {#if channel}
          <Logo name={channel.name} logo={channel.logo} size={40} />
          <div class="who">
            <b>{channel.name}</b>
            <span
              >{channel.number ? `CH ${channel.number} · ` : ""}{scopeLabel}
              <PortalTag portal={channel.portal} name={channel.portalName} /></span
            >
          </div>
        {:else}
          <div class="who"><b>{$lineup ? "Channel not found" : "Loading…"}</b></div>
        {/if}
      </div>

      <div class="pbottom">
        <div class="pmeta">
          <span class="badge-live">LIVE</span>
          {#if resolved?.now}<span>{timeRange(resolved.now)}</span>{/if}
        </div>
        <h2>{resolved?.now?.title ?? channel?.name ?? ""}</h2>
        <EpisodeLine programme={resolved?.now} class="playerep" />
        {#if resolved?.now}
          <div class="scrub">
            <div class="prog live"><i style="width:{Math.round(progress * 100)}%"></i></div>
            <span>{minutesLeftLabel(minutesLeft)}</span>
          </div>
        {/if}
        <div class="ctrls">
          <!-- Upright on a phone, the channel list under the video does what these do. -->
          {#if !stacked}
            <button class="iconbtn" title="Channel down" onclick={() => zap(-1)}
              ><Icon name="chevD" size={24} /></button
            >
            <button class="iconbtn" title="Channel up" onclick={() => zap(1)}
              ><Icon name="chevU" size={24} /></button
            >
          {/if}
          {#if previousKey}
            <button class="iconbtn" title="Previous channel (L)" onclick={gotoPrevious}
              ><Icon name="history" size={22} /></button
            >
          {/if}
          <VolumeControl
            {muted}
            volume={$sound.volume}
            ontoggle={toggleMute}
            onvolume={setVolume}
          />
          {#if autoMuted}<span class="tapnote">Tap to unmute</span>{/if}
          <div class="spacer"></div>
          <TrackMenu
            {tracks}
            prefs={$trackPrefs}
            onselect={selectTrack}
            onopen={(open) => (tracksOpen = open)}
          />
          {#if resolved?.now && !stacked}
            <button
              class="labelbtn"
              class:on={infoOpen}
              aria-pressed={infoOpen}
              title="What's on now and next (I)"
              onclick={() => (infoOpen = !infoOpen)}
            >
              <Icon name="info" /><span>Info</span>
            </button>
          {/if}
          {#if !stacked}
            <button class="labelbtn" onclick={() => void openStrip()}>
              <Icon name="list" /><span>Channels</span>
            </button>
          {/if}
          <button class="labelbtn" onclick={() => navigate("/guide")}>
            <Icon name="guide" /><span>Guide</span>
          </button>
          <button
            class="labelbtn"
            onclick={() =>
              navigate(
                channel
                  ? `/multiview?add=${encodeURIComponent(channelKey(channel))}`
                  : "/multiview",
              )}
          >
            <Icon name="grid" /><span>Multiview</span>
          </button>
          <button
            class="iconbtn kbdhelp"
            title="Keyboard shortcuts (?)"
            onclick={() => (helpOpen = !helpOpen)}><Icon name="info" size={20} /></button
          >
          <button
            class="iconbtn"
            title={isFullscreen ? "Exit full screen" : "Full screen"}
            onclick={toggleFullscreen}
          >
            <Icon name={isFullscreen ? "exitFullscreen" : "fullscreen"} size={24} />
          </button>
        </div>
      </div>

      {#if resolved?.next}
        <div class="pupnext">
          <span class="lbl">Up next · {formatTime(resolved.next.start)}</span>
          <b>{resolved.next.title}</b>
          {#if resolved.next.description}<span class="d">{resolved.next.description}</span>{/if}
        </div>
      {/if}
    </div>

    <div class="zapstrip" aria-hidden={!stripOpen} hidden={stacked}>
      <div class="h">
        <b>{scopeLabel}</b>
        <span>Channel up and down stay in this list</span>
        {#if tunerLabel}<span class="tunerpill" class:none={busyNotice != null}>{tunerLabel}</span
          >{/if}
        <button class="iconbtn" title="Close" onclick={() => (stripOpen = false)}
          ><Icon name="x" /></button
        >
      </div>
      {#if stripOpen && busyNotice}<div class="stripnote" role="status">{busyNotice}</div>{/if}
      <div class="track">
        {#if stripOpen}
          {#each zapChannels as item (channelKey(item))}
            <LiveCard
              channel={item}
              current={channel != null && channelKey(item) === channelKey(channel)}
              onpick={(picked) => {
                stripOpen = false;
                goto(picked);
              }}
            />
          {/each}
        {/if}
      </div>
    </div>

    {#if debug}
      <div class="debug">{debugText}</div>
    {/if}
  </div>

  {#if stacked}
    <!-- Upright on a phone: what's on, then this list's channels to switch to. -->
    <div class="pdetail">
      <section class="pnow" aria-label="What's on">
        {#if channel}
          <div class="pchan">
            <Logo name={channel.name} logo={channel.logo} size={36} />
            <div class="who">
              <b>{channel.name}</b>
              <span
                >{channel.number ? `CH ${channel.number} · ` : ""}{scopeLabel}
                <PortalTag portal={channel.portal} name={channel.portalName} /></span
              >
            </div>
            {#if autoMuted}
              <button class="btn sm" onclick={unmute}><Icon name="mute" size={18} /> Unmute</button>
            {/if}
          </div>
        {/if}
        {#if resolved?.now}
          <div class="pmeta">
            <span class="badge-live">LIVE</span>
            <span>{timeRange(resolved.now)}</span>
            <span class="left">{minutesLeftLabel(minutesLeft)}</span>
          </div>
          <h1>{resolved.now.title}</h1>
          <div class="prog live"><i style="width:{Math.round(progress * 100)}%"></i></div>
          {#if resolved.now.description}
            <button
              class="pdesc"
              class:open={infoOpen}
              aria-expanded={infoOpen}
              title={infoOpen ? "Show less" : "Show more"}
              onclick={() => (infoOpen = !infoOpen)}>{resolved.now.description}</button
            >
          {/if}
          {#if resolved.next}
            <div class="pnext">
              <span class="lbl">Up next · {formatTime(resolved.next.start)}</span>
              <b>{resolved.next.title}</b>
              {#if infoOpen && resolved.next.description}<p>{resolved.next.description}</p>{/if}
            </div>
          {/if}
        {:else if channel}
          <p class="none">No guide data for this channel.</p>
        {/if}
      </section>

      <section class="pzap" aria-label="Channels">
        <div class="h">
          <b>{scopeLabel || "Channels"}</b>
          {#if tunerLabel}<span class="tunerpill" class:none={busyNotice != null}>{tunerLabel}</span
            >{/if}
        </div>
        {#if busyNotice}<div class="stripnote" role="status">{busyNotice}</div>{/if}
        <div class="plist" bind:this={listEl}>
          {#each zapChannels as item (channelKey(item))}
            <LiveCard
              channel={item}
              current={channel != null && channelKey(item) === channelKey(channel)}
              onpick={goto}
            />
          {/each}
        </div>
      </section>
    </div>
  {/if}
</div>
