<script lang="ts">
  import { onMount } from "svelte";
  import AppShell from "../components/AppShell.svelte";
  import EpisodeLine from "../components/EpisodeLine.svelte";
  import GuideGrid from "../components/GuideGrid.svelte";
  import Icon from "../components/Icon.svelte";
  import Logo from "../components/Logo.svelte";
  import { ApiError } from "../lib/api";
  import { loadEpg } from "../lib/epg";
  import { formatTime } from "../lib/format";
  import { lineup, lineupLoading, loadLineup } from "../lib/lineup";
  import { loadChannelGuide, searchGuide, type GuideSearchParams } from "../lib/guide";
  import {
    DEFAULT_GUIDE_MODE,
    GUIDE_DEBOUNCE_MS,
    GUIDE_LIMIT_DEFAULT,
    GUIDE_LIMIT_MAX,
    GUIDE_MODES,
    filterChannels,
    hitChannels,
    isAiring,
    nextGuideLimit,
    resultCountLabel,
    type GuideMode,
  } from "../lib/guideLogic";
  import {
    channelKey,
    channelsInGroup,
    effectiveGroupMode,
    groupRail,
    launchGroupFor,
    sortChannels,
  } from "../lib/pickerLogic";
  import { epgRefreshAction } from "../lib/playerLogic";
  import {
    gridWindow,
    guideUpdatedText,
    laterWindow,
    tonightWindow,
    windowFrom,
    windowLabel,
    type GridWindow,
  } from "../lib/guideGridLogic";
  import { groupMode } from "../lib/prefs";
  import { navigate } from "../lib/router";
  import { scopeKeys, watchUrl } from "../lib/zapScope";
  import type { Channel, GuideHit, GuideProgramme, GuideSearchResult } from "../lib/types";

  let query = $state("");
  let mode = $state<GuideMode>(DEFAULT_GUIDE_MODE);
  let advanced = $state(false);
  let onNow = $state(false);
  let channelFilter = $state("");
  let limit = $state(GUIDE_LIMIT_DEFAULT);
  let openKey = $state<string | null>(null);
  let now = $state(Date.now());

  let result = $state<GuideSearchResult | null>(null);
  let loading = $state(false);
  let error = $state<string | null>(null);

  let timelines = $state<Record<string, GuideProgramme[]>>({});
  let timelineLoading = $state<Record<string, boolean>>({});

  let controller: AbortController | null = null;
  let lastComputed = Date.now();

  onMount(() => {
    void loadLineup();
    void loadEpg();
    const timer = window.setInterval(() => {
      const t = Date.now();
      now = t;
      if (query.trim() === "") return;
      const stop = result?.results[0]?.stop ? new Date(result.results[0].stop * 1000) : null;
      const action = epgRefreshAction(new Date(t), new Date(lastComputed), stop);
      if (action === "REFETCH") {
        lastComputed = t;
        void runSearch();
      } else if (action === "RECOMPUTE") {
        lastComputed = t;
      }
    }, 30000);
    const onVisibility = () => {
      if (document.visibilityState !== "visible") return;
      now = Date.now();
      lastComputed = now;
      if (query.trim() !== "") void runSearch();
    };
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisibility);
      controller?.abort();
    };
  });

  const channels = $derived($lineup?.channels ?? []);
  const effMode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  const searching = $derived(query.trim() !== "");
  const hits = $derived(result?.results ?? []);
  const resultChannels = $derived(hitChannels(hits, channels));
  const total = $derived(result?.total ?? 0);

  const notice = $derived.by(() => {
    const failed = result?.failed ?? [];
    const partial = result?.partial ?? $lineup?.failedPortals ?? [];
    const parts: string[] = [];
    if (failed.length) parts.push(`Guide unavailable for ${failed.join(", ")}`);
    if (partial.length) parts.push(`Partial guide for ${partial.join(", ")}`);
    return parts.length ? parts.join(" · ") : null;
  });

  $effect(() => {
    const q = query.trim();
    const m = mode;
    const n = onNow;
    const cf = channelFilter;
    const lim = limit;
    if (q === "") {
      controller?.abort();
      result = null;
      error = null;
      loading = false;
      return;
    }
    const timer = window.setTimeout(
      () => void runSearch({ q, mode: m, now: n, channel: cf, limit: lim }),
      GUIDE_DEBOUNCE_MS,
    );
    return () => window.clearTimeout(timer);
  });

  async function runSearch(overrides: Partial<GuideSearchParams> = {}): Promise<void> {
    controller?.abort();
    const current = new AbortController();
    controller = current;
    loading = true;
    error = null;
    try {
      result = await searchGuide(
        {
          q: query.trim(),
          mode,
          now: onNow,
          channel: channelFilter.trim(),
          limit,
          ...overrides,
        },
        current.signal,
      );
    } catch (caught) {
      if (caught instanceof DOMException && caught.name === "AbortError") return;
      error = caught instanceof ApiError ? caught.message : "Could not search the guide.";
      result = null;
    } finally {
      if (controller === current) loading = false;
    }
  }

  function loadMore(): void {
    limit = nextGuideLimit(limit);
  }

  // ---- the grid (browsing) ----
  const FAVOURITES = "★ Favourites";
  let gridGroup = $state<string | null>(null);
  let gridReload = $state(0);
  let grid = $state<ReturnType<typeof GuideGrid> | null>(null);
  /** Where a paged window starts (Later, Tonight); null: around now. */
  let gridStart = $state<number | null>(null);
  let gridLoadedAt = $state<number | null>(null);
  /** Now was pressed on a page further on: scroll to now once the window is back. */
  let scrollNowOnLoad = false;

  const tonight = $derived(tonightWindow(now / 1000));
  const shownWindow = $derived<GridWindow | null>(gridStart == null ? null : windowFrom(gridStart));
  const later = $derived(laterWindow(shownWindow ?? gridWindow(now / 1000), now / 1000));
  const updated = $derived(
    guideUpdatedText(searching ? (result?.loadedAt ?? null) : gridLoadedAt, now / 1000),
  );

  function pageTo(window: GridWindow | null) {
    if (window == null) {
      if (gridStart == null) grid?.scrollToNow();
      else {
        scrollNowOnLoad = true;
        gridStart = null;
      }
      return;
    }
    gridStart = window.from;
  }

  function gridLoaded(loaded: { window: GridWindow; loadedAt: number | null }) {
    gridLoadedAt = loaded.loadedAt;
    if (scrollNowOnLoad && gridStart == null) {
      scrollNowOnLoad = false;
      void Promise.resolve().then(() => grid?.scrollToNow());
    }
  }
  const gridGroups = $derived.by(() => {
    const groups = groupRail(effMode, $lineup?.blocks ?? [], channels).map((entry) => entry.name);
    return channels.some((channel) => channel.favourite) ? [FAVOURITES, ...groups] : groups;
  });
  $effect(() => {
    if (gridGroups.length === 0) gridGroup = null;
    else if (gridGroup == null || !gridGroups.includes(gridGroup)) gridGroup = gridGroups[0];
  });
  const gridChannels = $derived.by(() => {
    if (gridGroup == null) return [];
    const list =
      gridGroup === FAVOURITES
        ? channels.filter((channel) => channel.favourite)
        : channelsInGroup(effMode, channels, gridGroup);
    return sortChannels(filterChannels(list, channelFilter));
  });

  function playFromGrid(channel: Channel): void {
    if (gridGroup === FAVOURITES) {
      navigate(
        watchUrl(channel, { kind: "list", keys: scopeKeys(gridChannels), label: "Favourites" }),
      );
      return;
    }
    const block = gridGroup ?? launchGroupFor(effMode, channel, null);
    navigate(watchUrl(channel, { kind: "group", block, label: block }));
  }

  function reload(): void {
    gridReload += 1;
    timelines = {};
    openKey = null;
    if (searching) {
      void runSearch();
    } else {
      void loadEpg(true);
      now = Date.now();
    }
  }

  async function toggleTimeline(channel: Channel): Promise<void> {
    const key = channelKey(channel);
    if (openKey === key) {
      openKey = null;
      return;
    }
    openKey = key;
    if (timelines[key]) return;
    timelineLoading = { ...timelineLoading, [key]: true };
    try {
      const data = await loadChannelGuide(channel.portal, channel.channelId);
      timelines = { ...timelines, [key]: data.programmes };
    } catch {
      timelines = { ...timelines, [key]: [] };
    } finally {
      timelineLoading = { ...timelineLoading, [key]: false };
    }
  }

  function playHit(hit: GuideHit): void {
    const channel = channels.find(
      (item) => item.portal === hit.portal && item.channelId === hit.channelId,
    );
    if (!channel) return;
    const label = query.trim() ? `Search: “${query.trim()}”` : `Results (${resultChannels.length})`;
    navigate(watchUrl(channel, { kind: "list", keys: scopeKeys(resultChannels), label }));
  }

  function channelForHit(hit: GuideHit): Channel | null {
    return (
      channels.find((item) => item.portal === hit.portal && item.channelId === hit.channelId) ??
      null
    );
  }

  function hhmm(seconds: number): string {
    return formatTime(new Date(seconds * 1000));
  }

  function programmeAiring(programme: GuideProgramme): boolean {
    return isAiring(programme, now);
  }

  function progressOf(programme: GuideProgramme): number {
    const span = programme.stop - programme.start;
    if (span <= 0) return 0;
    return Math.min(1, Math.max(0, (now / 1000 - programme.start) / span));
  }
</script>

<AppShell active="guide" fill={!searching}>
  <div class="phead">
    <div>
      <h1>Guide</h1>
      <div class="sub">
        {searching
          ? "Search results"
          : `${windowLabel(shownWindow, now / 1000, hhmm)} · ${$groupMode === "genres" ? "Genres" : "Blocks"}`}
        {#if updated}<span class="gupdated"> · {updated}</span>{/if}
      </div>
    </div>
    <div class="tools">
      <label class="searchbox">
        <Icon name="search" size={18} />
        <input
          placeholder="Search programmes across your lineup"
          bind:value={query}
          onkeydown={(event) => {
            if (event.key === "Enter") void runSearch();
          }}
        />
        {#if query}
          <button class="clear" title="Clear" onclick={() => (query = "")}
            ><Icon name="x" size={16} /></button
          >
        {/if}
      </label>
      {#if !searching}
        <div class="seg gpage" role="group" aria-label="Show the Guide from">
          <button class:on={gridStart == null} onclick={() => pageTo(null)}>Now</button>
          {#if tonight}
            <button class:on={gridStart === tonight.from} onclick={() => pageTo(tonight)}
              >Tonight</button
            >
          {/if}
          {#if later}
            <button onclick={() => pageTo(later)} title="The next 12 hours">Later ›</button>
          {/if}
        </div>
      {/if}
      <button class="btn round" title="Reload" onclick={reload}
        ><Icon name="refresh" size={18} /></button
      >
      <button
        class="btn round"
        class:on={advanced}
        title="Search options"
        onclick={() => (advanced = !advanced)}
      >
        <Icon name="sliders" size={18} />
      </button>
    </div>
  </div>

  {#if advanced}
    <div class="gopts">
      <div class="seg" role="group" aria-label="Group channels by">
        <button class:on={$groupMode === "blocks"} onclick={() => groupMode.set("blocks")}
          >Blocks</button
        >
        <button class:on={$groupMode === "genres"} onclick={() => groupMode.set("genres")}
          >Genres</button
        >
      </div>
      <div class="seg" role="group" aria-label="Search when">
        <button class:on={!onNow} onclick={() => (onNow = false)}>Any time</button>
        <button class:on={onNow} onclick={() => (onNow = true)}>On now</button>
      </div>
      <label class="searchbox gchan">
        <Icon name="tv" size={16} />
        <input placeholder="Only channels named…" bind:value={channelFilter} />
      </label>
      <div class="seg" role="group" aria-label="How search terms match">
        {#each GUIDE_MODES as option (option)}
          <button class:on={mode === option} onclick={() => (mode = option)}>{option}</button>
        {/each}
      </div>
    </div>
  {/if}

  {#if notice || error}
    <div class="banners" style="padding-bottom:12px">
      {#if notice}<div class="notice">{notice}</div>{/if}
      {#if error}<div class="error-banner">{error}</div>{/if}
    </div>
  {/if}

  {#if $lineupLoading && !$lineup}
    <div class="empty">Loading channels…</div>
  {:else if searching}
    <div class="gresults">
      {#if loading && hits.length === 0}
        <div class="empty">Searching…</div>
      {:else if !error && hits.length === 0}
        <div class="empty">No programmes match “{query.trim()}”.</div>
      {:else}
        <div class="gcount">{resultCountLabel(hits.length, total)}</div>
        {#each hits as hit (`${hit.portal}:${hit.channelId}:${hit.start}:${hit.title}`)}
          {@const channel = channelForHit(hit)}
          <div class="rrow" class:airing={programmeAiring(hit)}>
            <button class="rmain" onclick={() => playHit(hit)} title="Play">
              <span class="when">
                <b>{hhmm(hit.start)}</b>
                <span>{hhmm(hit.stop)}</span>
              </span>
              <Logo name={hit.channelName} logo={hit.logo} size={44} />
              <span class="mid">
                <span class="tt">{hit.title}</span>
                <EpisodeLine programme={hit} />
                <span class="cc">
                  {hit.channelNumber ? `CH ${hit.channelNumber} · ` : ""}{hit.channelName}
                </span>
              </span>
              {#if programmeAiring(hit)}<span class="badge-live">LIVE</span>{/if}
            </button>
            {#if channel}
              <button
                class="iconbtn"
                title={openKey === channelKey(channel) ? "Hide schedule" : "Show schedule"}
                onclick={() => toggleTimeline(channel)}
              >
                <Icon name={openKey === channelKey(channel) ? "chevU" : "chevD"} />
              </button>
            {/if}
          </div>
          {#if channel && openKey === channelKey(channel)}
            <div class="tl">
              {#if timelineLoading[channelKey(channel)]}
                <div class="empty">Loading schedule…</div>
              {:else}
                {#each timelines[channelKey(channel)] ?? [] as programme (`${programme.start}`)}
                  <div class="tlrow" class:airing={programmeAiring(programme)}>
                    <span class="t">{hhmm(programme.start)}</span>
                    <span class="n"
                      >{programme.title}
                      <EpisodeLine {programme} /></span
                    >
                    {#if programmeAiring(programme)}
                      <span class="prog live"
                        ><i style="width:{Math.round(progressOf(programme) * 100)}%"></i></span
                      >
                      <span class="badge-live">LIVE</span>
                    {/if}
                  </div>
                {/each}
              {/if}
            </div>
          {/if}
        {/each}
        {#if total > hits.length && limit < GUIDE_LIMIT_MAX}
          <button class="btn" onclick={loadMore}>Load more</button>
        {:else if total > hits.length}
          <div class="gcount">Refine your search to see fewer results.</div>
        {/if}
      {/if}
    </div>
  {:else}
    <div class="chipbar gchips">
      {#each gridGroups as group (group)}
        <button class="chip" class:on={gridGroup === group} onclick={() => (gridGroup = group)}>
          {#if group === FAVOURITES}<Icon name="star" size={14} />Favourites{:else}{group}{/if}
        </button>
      {/each}
    </div>
    {#if gridChannels.length === 0}
      <div class="empty">No channels here.</div>
    {:else}
      <GuideGrid
        bind:this={grid}
        channels={gridChannels}
        nowSec={now / 1000}
        reloadKey={gridReload}
        start={gridStart}
        onplay={playFromGrid}
        onloaded={gridLoaded}
      />
    {/if}
  {/if}
</AppShell>
