<script lang="ts">
  // The timeline Guide: channels down the side, half-hour columns along the top, a cell per
  // programme and a red line at now. Fetches its window (from now, or from `start` when the
  // viewer pages ahead) from /api/guide/grid in batches whenever the channel list or the
  // window changes. A cell opens its details, in full; a channel plays. TVmaze's episode data,
  // when the server has it, adds a NEW mark and S/E to a cell and the episode to its details.
  import { onDestroy } from "svelte";
  import { ApiError } from "../lib/api";
  import { episodeLabel } from "../lib/episode";
  import { formatTime } from "../lib/format";
  import { loadGuideGrid } from "../lib/guide";
  import {
    channelBatches,
    gridWindow,
    nowOffset,
    rowCells,
    timeSlots,
    windowFrom,
    type GridWindow,
  } from "../lib/guideGridLogic";
  import { channelKey } from "../lib/pickerLogic";
  import type { Channel, GuideProgramme } from "../lib/types";
  import EpisodeLine from "./EpisodeLine.svelte";
  import Icon from "./Icon.svelte";
  import Logo from "./Logo.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channels,
    nowSec,
    reloadKey = 0,
    start = null,
    onplay,
    onloaded,
  }: {
    channels: Channel[];
    nowSec: number;
    /** Bump to fetch again. */
    reloadKey?: number;
    /** Where a paged window starts (epoch seconds); null: around now. */
    start?: number | null;
    onplay: (channel: Channel) => void;
    /** A window arrived: what it covers and when the server last loaded the guide. */
    onloaded?: (loaded: { window: GridWindow; loadedAt: number | null }) => void;
  } = $props();

  let win = $state<GridWindow>(gridWindow(Date.now() / 1000));
  let rows = $state.raw<Map<string, GuideProgramme[]>>(new Map());
  let loading = $state(false);
  let failed = $state<string | null>(null);
  let scroller = $state<HTMLElement | null>(null);
  let controller: AbortController | null = null;

  const batchKey = $derived(channelBatches(channels).join("|"));

  $effect(() => {
    const key = batchKey;
    const from = start;
    void reloadKey;
    void load(key, from);
  });

  async function load(key: string, from: number | null = start) {
    controller?.abort();
    const current = new AbortController();
    controller = current;
    const shown = from == null ? gridWindow(Date.now() / 1000) : windowFrom(from);
    loading = true;
    failed = null;
    try {
      const pages = await Promise.all(
        (key ? key.split("|") : []).map((batch) =>
          loadGuideGrid(shown.from, shown.to, batch, current.signal),
        ),
      );
      if (current.signal.aborted) return;
      const next = new Map<string, GuideProgramme[]>();
      for (const page of pages) {
        for (const row of page.channels) next.set(`${row.portal}:${row.channelId}`, row.programmes);
      }
      win = shown;
      rows = next;
      const stamps = pages.map((page) => page.loadedAt).filter((at): at is number => at != null);
      onloaded?.({ window: shown, loadedAt: stamps.length ? Math.min(...stamps) : null });
      // A page further on starts at its left edge.
      if (from != null) scroller?.scrollTo({ left: 0 });
    } catch (error) {
      if (current.signal.aborted) return;
      failed = error instanceof ApiError ? error.message : "Couldn't load the guide.";
    } finally {
      if (controller === current) loading = false;
    }
  }

  onDestroy(() => controller?.abort());

  const slots = $derived(timeSlots(win));
  const nowX = $derived(nowOffset(nowSec, win));
  const totalMinutes = $derived((win.to - win.from) / 60);

  /** Scroll so now sits a little in from the channel column. */
  export function scrollToNow() {
    if (!scroller || nowX == null) return;
    const ppm = parseFloat(getComputedStyle(scroller).getPropertyValue("--ppm")) || 7;
    scroller.scrollTo({ left: Math.max(0, nowX * ppm - 120), behavior: "smooth" });
  }

  // ---- details popover ----
  let open = $state<{ channel: Channel; programme: GuideProgramme; x: number; y: number } | null>(
    null,
  );

  function details(event: MouseEvent, channel: Channel, programme: GuideProgramme) {
    const rect = (event.currentTarget as HTMLElement).getBoundingClientRect();
    open = { channel, programme, x: rect.left, y: rect.bottom };
  }

  function airing(programme: GuideProgramme) {
    return programme.start <= nowSec && programme.stop > nowSec;
  }

  function hhmm(seconds: number) {
    return formatTime(new Date(seconds * 1000));
  }

  function closeOnOutside(event: MouseEvent) {
    if (!open) return;
    if (!(event.target as HTMLElement | null)?.closest(".gpop, .gcell")) open = null;
  }

  function closeOnEscape(event: KeyboardEvent) {
    if (event.key === "Escape") open = null;
  }
</script>

<svelte:window onclick={closeOnOutside} onkeydown={closeOnEscape} />

<div class="ggrid" bind:this={scroller}>
  <div class="gtable" style="--minutes:{totalMinutes}">
    <div class="gtimes">
      <div class="gcorner">{loading ? "Loading…" : ""}</div>
      {#each slots as slot (slot)}
        <div class="gslot">{hhmm(slot)}</div>
      {/each}
    </div>

    {#if failed}
      <div class="gnote bad">
        {failed}
        <button class="btn sm" onclick={() => void load(batchKey, start)}>Try again</button>
      </div>
    {/if}

    {#each channels as channel (channelKey(channel))}
      {@const cells = rowCells(rows.get(channelKey(channel)) ?? [], win)}
      <div class="grow">
        <button class="gch" title="Watch {channel.name}" onclick={() => onplay(channel)}>
          <Logo name={channel.name} logo={channel.logo} size={44} />
          <span class="gchtext">
            {#if channel.number}<span class="n">{channel.number}</span>{/if}
            <span class="nm">{channel.name}</span>
            <PortalTag portal={channel.portal} name={channel.portalName} />
          </span>
          <span class="gplay"><Icon name="play" size={14} /></span>
        </button>
        <div class="gcells">
          {#each cells as cell (cell.programme.start)}
            {@const live = airing(cell.programme)}
            {@const label = episodeLabel(cell.programme)}
            <button
              class="gcell"
              class:air={live}
              class:past={cell.programme.stop <= nowSec}
              style="left:calc({cell.offset} * var(--ppm));width:calc({cell.span} * var(--ppm) - 4px);--pct:{live
                ? ((nowSec - cell.programme.start) / (cell.programme.stop - cell.programme.start)) *
                  100
                : 0}%"
              onclick={(event) => details(event, channel, cell.programme)}
            >
              <span class="pt"
                >{cell.programme.title}{#if cell.programme.episodeTitle}<span class="ept"
                    >{` · ${cell.programme.episodeTitle}`}</span
                  >{/if}</span
              >
              <span class="pm"
                >{#if cell.programme.isNew}<span class="newmark">NEW</span>{/if}{label
                  ? `${label} · `
                  : ""}{hhmm(cell.programme.start)} – {hhmm(cell.programme.stop)}</span
              >
            </button>
          {:else}
            {#if !loading}<span class="gnone">No guide data</span>{/if}
          {/each}
        </div>
      </div>
    {/each}

    {#if nowX != null}
      <div class="gnow" style="left:calc(var(--chw) + {nowX} * var(--ppm))"></div>
    {/if}
  </div>
</div>

{#if open}
  {@const p = open.programme}
  {@const live = airing(p)}
  <div
    class="gpop"
    role="dialog"
    aria-label={p.title}
    style="left:{Math.min(open.x, innerWidth - 380)}px;top:{Math.min(
      open.y + 8,
      innerHeight - 300,
    )}px"
  >
    <div class="gpophead">
      <Logo name={open.channel.name} logo={open.channel.logo} size={30} />
      <span>{open.channel.name}{open.channel.number ? ` · CH ${open.channel.number}` : ""}</span>
      <PortalTag portal={open.channel.portal} name={open.channel.portalName} />
      {#if live}<span class="badge-live">LIVE</span>{/if}
    </div>
    <h3>{p.title}</h3>
    <EpisodeLine programme={p} />
    <div class="meta">
      <span>{hhmm(p.start)} – {hhmm(p.stop)}</span><span class="dot"></span><span
        >{Math.round((p.stop - p.start) / 60)} min</span
      >
    </div>
    {#if live}
      <div class="prog live">
        <i style="width:{((nowSec - p.start) / (p.stop - p.start)) * 100}%"></i>
      </div>
    {/if}
    {#if p.desc}<p>{p.desc}</p>{/if}
    {#if p.tvmazeId != null}
      <a class="credit" href="https://www.tvmaze.com" target="_blank" rel="noopener noreferrer"
        >Episode data from TVmaze</a
      >
    {/if}
    <div class="actions">
      {#if live}
        <button class="btn primary sm" onclick={() => onplay(open!.channel)}>
          <Icon name="play" size={16} /> Watch now
        </button>
      {:else}
        <button class="btn sm" onclick={() => onplay(open!.channel)}>
          <Icon name="tv" size={16} /> Watch channel
        </button>
      {/if}
      <button class="btn sm" onclick={() => (open = null)}>Close</button>
    </div>
  </div>
{/if}
