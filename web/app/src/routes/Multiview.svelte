<script lang="ts">
  import Icon from "../components/Icon.svelte";
  import { onMount, untrack } from "svelte";
  import ChannelList from "../components/ChannelList.svelte";
  import LogoCard from "../components/LogoCard.svelte";
  import MultiviewTile from "../components/MultiviewTile.svelte";
  import PortalFilter from "../components/PortalFilter.svelte";
  import { loadEpg } from "../lib/epg";
  import { lineup, loadLineup } from "../lib/lineup";
  import {
    LAYOUTS,
    assignChannel,
    effectiveAudioSlot,
    removeTile,
    seedTile,
    swapTiles,
    visibleTiles,
  } from "../lib/multiviewLogic";
  import { audioSlot, layout, restoreMultiview, tileErrors, tiles } from "../lib/multiview";
  import { recentChannels } from "../lib/homeLogic";
  import {
    CHANNEL_FILTERS,
    applyChannelFilter,
    channelKey,
    channelsInGroup,
    effectiveGroupMode,
    portalGroupRail,
    searchChannels,
    type ChannelFilter,
  } from "../lib/pickerLogic";
  import { chosenPortal, onlyPortal, portalOptions } from "../lib/portals";
  import { groupMode, livePortal, recentChannelKeys } from "../lib/prefs";
  import { zapWithin, type PlaybackError } from "../lib/playerLogic";
  import { navigate, route } from "../lib/router";
  import type { Channel } from "../lib/types";
  import { allBusyNotice, tunersFreeLabel } from "../lib/tunerLogic";
  import { tuners, watchTuners } from "../lib/tuners";
  import { phoneWidth } from "../lib/viewport";

  let pickSlot = $state<number | null>(null);
  let pickQuery = $state("");
  let pickFilter = $state<ChannelFilter>("ALL");
  let pickBlock = $state<string | null>(null);
  let armed = $state<number | null>(null);
  let retryKeys = $state<Record<number, number>>({});
  let unmuted = $state(false);
  const phone = $derived($phoneWidth);
  let portrait = $state(false);
  let rootEl: HTMLDivElement | undefined = $state();

  $effect(() => {
    const el = rootEl;
    if (!el) return;
    const isPhone = phone;
    let startY = 0;
    let startX = 0;
    const onDown = (event: PointerEvent) => {
      unmuted = true;
      startY = event.clientY;
      startX = event.clientX;
    };
    const onUp = (event: PointerEvent) => {
      if (!isPhone || pickSlot != null) return;
      const dy = event.clientY - startY;
      const dx = event.clientX - startX;
      if (Math.abs(dy) >= 64 && Math.abs(dy) > Math.abs(dx)) zapTile(dy < 0 ? 1 : -1);
    };
    el.addEventListener("pointerdown", onDown);
    el.addEventListener("pointerup", onUp);
    return () => {
      el.removeEventListener("pointerdown", onDown);
      el.removeEventListener("pointerup", onUp);
    };
  });

  onMount(() => {
    void loadLineup();
    void loadEpg();
    const portraitQuery = window.matchMedia("(orientation: portrait)");
    const sync = () => {
      portrait = portraitQuery.matches;
    };
    sync();
    portraitQuery.addEventListener("change", sync);
    window.addEventListener("keydown", onKey);
    const stopTuners = watchTuners();
    return () => {
      stopTuners();
      portraitQuery.removeEventListener("change", sync);
      window.removeEventListener("keydown", onKey);
    };
  });

  const channels = $derived($lineup?.channels ?? []);
  const tunerLabel = $derived(tunersFreeLabel($tuners));
  const busyNotice = $derived(allBusyNotice($tuners));

  // Once the lineup is in: the Account's last grid comes back, then the channel the
  // player was showing (?add=portal:channelId) joins it and gets the sound.
  $effect(() => {
    if (channels.length === 0) return;
    restoreMultiview(channels);
    const add = $route.query.get("add");
    if (!add) return;
    const channel = channels.find((item) => channelKey(item) === add);
    untrack(() => {
      if (channel) {
        const seeded = seedTile($tiles, $layout, channel);
        tiles.set(seeded.tiles);
        tileErrors.update((map) => ({ ...map, [seeded.slot]: null }));
        audioSlot.set(seeded.slot);
      }
      navigate("/multiview", true); // a reload mustn't add it again
    });
  });

  // Phone: two tiles, laid out by orientation (landscape 2×1, portrait 1×2).
  // Desktop uses the layout chooser.
  const shown = $derived.by(() => {
    if (phone) return $tiles.slice(0, 2);
    return visibleTiles($tiles, $layout);
  });

  const LAYOUT_CLASS: Record<string, string> = {
    big: "big",
    "2x1": "two-by-one",
    "1x2": "one-by-two",
    "2x2": "two",
    "3x3": "three",
  };

  const layoutClass = $derived.by(() => {
    if (phone) return portrait ? "one-by-two" : "two-by-one";
    return LAYOUT_CLASS[$layout];
  });

  const audio = $derived(effectiveAudioSlot($tiles, $audioSlot));

  const pickSearching = $derived(pickQuery.trim() !== "");
  const pickMode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  // The picker keeps to the portal chosen on Live TV (the same filter, shared).
  const pickPortals = $derived(portalOptions(channels));
  const pickPortal = $derived(chosenPortal($livePortal, pickPortals));
  const pickChannels = $derived(onlyPortal(channels, pickPortal));
  const pickRail = $derived(
    portalGroupRail(pickMode, $lineup?.blocks ?? [], pickChannels, pickPortal),
  );
  /** The picker's "Recent" chip (not a group name: no Block can start with a NUL). */
  const RECENT_PICK = "\u0000recent";
  const pickRecent = $derived(recentChannels(pickChannels, $recentChannelKeys));
  const pickVisible = $derived.by(() => {
    const base = pickSearching
      ? searchChannels(pickChannels, pickQuery)
      : pickBlock === RECENT_PICK
        ? pickRecent
        : channelsInGroup(pickMode, pickChannels, pickBlock ?? "");
    return applyChannelFilter(base, pickFilter);
  });

  /** The channel the tile being picked for already shows (highlighted in the phone's list). */
  const pickCurrent = $derived.by(() => {
    const held = $tiles.find((tile) => tile.slot === pickSlot)?.channel;
    return held ? channelKey(held) : null;
  });

  $effect(() => {
    if (pickSlot == null) return;
    const known =
      pickBlock === RECENT_PICK
        ? pickRecent.length > 0
        : pickBlock != null && pickRail.some((entry) => entry.name === pickBlock);
    if (!known) pickBlock = pickRail[0]?.name ?? null;
  });

  function setError(slot: number, error: PlaybackError | null) {
    tileErrors.update((map) => ({ ...map, [slot]: error }));
  }

  function openPick(slot: number) {
    pickSlot = slot;
    pickQuery = "";
    pickFilter = "ALL";
    pickBlock = pickRecent.length > 0 ? RECENT_PICK : (pickRail[0]?.name ?? null);
  }

  function choose(channel: Channel) {
    if (pickSlot == null) return;
    const slot = pickSlot;
    tiles.update((list) => assignChannel(list, slot, channel));
    tileErrors.update((map) => ({ ...map, [slot]: null }));
    pickSlot = null;
  }

  function remove(slot: number) {
    tiles.update((list) => removeTile(list, slot));
    tileErrors.update((map) => ({ ...map, [slot]: null }));
  }

  function swap(slot: number) {
    if (armed == null) {
      armed = slot;
      return;
    }
    if (armed !== slot) tiles.update((list) => swapTiles(list, armed as number, slot));
    armed = null;
  }

  function tileClick(slot: number) {
    if (armed != null && armed !== slot) {
      tiles.update((list) => swapTiles(list, armed as number, slot));
    }
    armed = null;
  }

  function retry(slot: number) {
    retryKeys = { ...retryKeys, [slot]: (retryKeys[slot] ?? 0) + 1 };
  }

  function chooseAudio(slot: number) {
    audioSlot.set(slot);
    unmuted = true;
  }

  // Ticket 10: up/down controls change the audio tile's Channel (web/phone), walking the
  // whole lineup with wrap, through the same assignChannel path as the picker overlay.
  function zapTile(delta: number) {
    const slot = audio;
    if (slot == null) return;
    const tile = $tiles.find((item) => item.slot === slot) ?? null;
    if (!tile?.channel) return;
    const target = zapWithin(channels, tile.channel, delta);
    if (!target) return;
    tiles.update((list) => assignChannel(list, slot, target));
    tileErrors.update((map) => ({ ...map, [slot]: null }));
  }

  function onKey(event: KeyboardEvent) {
    if (event.target instanceof HTMLElement && event.target.matches("input,textarea")) return;
    if (event.key === "PageUp") {
      event.preventDefault();
      zapTile(1);
    } else if (event.key === "PageDown") {
      event.preventDefault();
      zapTile(-1);
    }
  }
</script>

<div class="multiview" bind:this={rootEl}>
  <div class="mvbar">
    <button
      class="iconbtn"
      title="Back"
      onclick={() => (window.history.length > 1 ? window.history.back() : navigate("/"))}
    >
      <Icon name="back" />
    </button>
    <div class="brand">Multiview</div>
    {#if tunerLabel}
      <span
        class="tunerpill"
        class:none={busyNotice != null}
        role="status"
        title={busyNotice ?? undefined}>{tunerLabel}</span
      >
    {/if}
    <div class="spacer"></div>
    {#if !phone}
      <div class="seg">
        {#each LAYOUTS as option (option.key)}
          <button class={$layout === option.key ? "on" : ""} onclick={() => layout.set(option.key)}>
            {option.label}
          </button>
        {/each}
      </div>
    {/if}
  </div>

  <div class="mvgrid {layoutClass}">
    {#each shown as tile (tile.slot)}
      <MultiviewTile
        {tile}
        audio={unmuted && audio === tile.slot}
        error={$tileErrors[tile.slot] ?? null}
        armed={armed === tile.slot}
        retryKey={retryKeys[tile.slot] ?? 0}
        onError={setError}
        onPick={openPick}
        onSwap={swap}
        onAudio={chooseAudio}
        onRemove={remove}
        onTileClick={tileClick}
        onRetry={retry}
      />
    {/each}
  </div>
</div>

{#if pickSlot != null}
  <div
    class="ovl"
    role="presentation"
    onclick={(event) => {
      if (event.target === event.currentTarget) pickSlot = null;
    }}
  >
    <div class="box mvpick" role="dialog" aria-label="Pick a channel for tile {pickSlot + 1}">
      <div class="mvpickhead">
        <div class="bh">Pick a channel for tile {pickSlot + 1}</div>
        <button class="iconbtn" title="Cancel" onclick={() => (pickSlot = null)}
          ><Icon name="x" /></button
        >
      </div>
      <div class="mvpicktools">
        <label class="searchbox">
          <Icon name="search" size={18} />
          <input placeholder="Search channels" bind:value={pickQuery} />
          {#if pickQuery}
            <button class="clear" title="Clear" onclick={() => (pickQuery = "")}
              ><Icon name="x" size={16} /></button
            >
          {/if}
        </label>
        <PortalFilter
          options={pickPortals}
          chosen={pickPortal}
          onchoose={(next) => livePortal.set(next)}
        />
        <div class="seg" role="group" aria-label="Show">
          {#each CHANNEL_FILTERS as chip (chip.key)}
            <button class:on={pickFilter === chip.key} onclick={() => (pickFilter = chip.key)}>
              {chip.key === "ALL"
                ? "All"
                : chip.key === "FAVOURITES"
                  ? "Favourites"
                  : "Block faves"}
            </button>
          {/each}
        </div>
      </div>
      {#if busyNotice}<div class="notice mvnote" role="status">{busyNotice}</div>{/if}
      {#if !pickSearching}
        <div class="chipbar mvchips">
          {#if pickRecent.length > 0}
            <button
              class="chip"
              class:on={pickBlock === RECENT_PICK}
              onclick={() => (pickBlock = RECENT_PICK)}
            >
              <Icon name="history" size={13} /> Recent<span class="n">{pickRecent.length}</span>
            </button>
          {/if}
          {#each pickRail as entry (entry.name)}
            <button
              class="chip"
              class:on={pickBlock === entry.name}
              onclick={() => (pickBlock = entry.name)}
            >
              {entry.name}<span class="n">{entry.count}</span>
            </button>
          {/each}
        </div>
      {/if}
      {#if phone && pickVisible.length > 0}
        <div class="mvpicklist">
          <ChannelList channels={pickVisible} current={pickCurrent} onpick={choose} />
        </div>
      {:else}
        <div class="postergrid mvpickgrid">
          {#each pickVisible as channel, index (channelKey(channel))}
            <LogoCard {channel} {index} onpick={choose} />
          {:else}
            <div class="empty">
              {pickSearching ? `No channels match “${pickQuery.trim()}”` : "No channels here."}
            </div>
          {/each}
        </div>
      {/if}
    </div>
  </div>
{/if}
