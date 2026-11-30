<script lang="ts">
  // Live TV: every channel as a live card (what's on, progress, what's next), grouped by
  // Block or Genre through chips that stay at the top, with a favourites filter and a
  // search across the whole lineup (channel name, number or what's on now). With two or more
  // portals, a portal filter keeps all of it to one portal; every card names its portal.
  import { onMount, tick } from "svelte";
  import AppShell from "../components/AppShell.svelte";
  import Icon from "../components/Icon.svelte";
  import LiveCard from "../components/LiveCard.svelte";
  import PortalFilter from "../components/PortalFilter.svelte";
  import { epg, loadEpg } from "../lib/epg";
  import { lineup, lineupError, lineupLoading, loadLineup } from "../lib/lineup";
  import { channelsNotice } from "../lib/onDemand";
  import {
    CHANNEL_FILTERS,
    applyChannelFilter,
    channelKey,
    channelsInGroup,
    effectiveGroupMode,
    groupMatchCounts,
    launchGroupFor,
    portalGroupRail,
    searchChannels,
    type ChannelFilter,
  } from "../lib/pickerLogic";
  import { chosenPortal, onlyPortal, portalName, portalOptions } from "../lib/portals";
  import { groupMode, livePortal } from "../lib/prefs";
  import { navigate, route } from "../lib/router";
  import type { Channel } from "../lib/types";
  import { scopeKeys, watchUrl } from "../lib/zapScope";

  const initial = $route.query;
  let query = $state("");
  let filter = $state<ChannelFilter>(initial.get("filter") === "favourites" ? "FAVOURITES" : "ALL");
  let activeBlock = $state<string | null>(initial.get("group"));
  let searchEl = $state<HTMLInputElement | null>(null);

  onMount(() => {
    void loadLineup();
    void loadEpg();
    if (initial.get("search") === "1") void tick().then(() => searchEl?.focus());
  });

  const everyChannel = $derived($lineup?.channels ?? []);
  const portals = $derived(portalOptions(everyChannel));
  const portal = $derived(chosenPortal($livePortal, portals));
  const channels = $derived(onlyPortal(everyChannel, portal));
  const mode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  const rail = $derived(portalGroupRail(mode, $lineup?.blocks ?? [], channels, portal));
  const searching = $derived(query.trim() !== "");

  $effect(() => {
    if (rail.length === 0) {
      activeBlock = null;
      return;
    }
    if (activeBlock == null || !rail.some((entry) => entry.name === activeBlock)) {
      activeBlock = rail[0].name;
    }
  });

  /** Channels matching the search by name/number, plus those airing a matching programme. */
  function searchWithProgrammes(list: Channel[], text: string): Channel[] {
    const byName = searchChannels(list, text);
    const needle = text.trim().toLowerCase();
    const seen = new Set(byName.map(channelKey));
    const byShow = list.filter((channel) => {
      if (seen.has(channelKey(channel)) || !channel.epgId) return false;
      const title = $epg[channel.epgId]?.now?.title ?? "";
      return title.toLowerCase().includes(needle);
    });
    return [...byName, ...byShow];
  }

  const visible = $derived.by(() => {
    const base = searching
      ? searchWithProgrammes(channels, query)
      : activeBlock != null
        ? channelsInGroup(mode, channels, activeBlock)
        : [];
    return applyChannelFilter(base, filter);
  });

  const counts = $derived.by(() => {
    if (searching)
      return groupMatchCounts(
        mode,
        channels,
        rail.map((entry) => entry.name),
        query,
      );
    return new Map(rail.map((entry) => [entry.name, entry.count]));
  });

  function pick(channel: Channel) {
    if (searching) {
      navigate(watchUrl(channel, { kind: "list", keys: scopeKeys(visible), label: "Search" }));
      return;
    }
    const block = launchGroupFor(mode, channel, activeBlock);
    if (portal != null) {
      // Up and down stay in this portal's part of the group.
      const keys = scopeKeys(channelsInGroup(mode, channels, block));
      const label = `${block} · ${portalName(portals, portal)}`;
      navigate(watchUrl(channel, { kind: "list", keys, label }));
      return;
    }
    navigate(watchUrl(channel, { kind: "group", block, label: block }));
  }

  const favouriteCount = $derived(channels.filter((channel) => channel.favourite).length);
</script>

<AppShell active="live">
  <div class="phead">
    <div>
      <h1>Live TV</h1>
      <div class="sub">
        {channels.length} channels{favouriteCount > 0
          ? ` · ${favouriteCount} favourites`
          : ""}{portal
          ? ` on ${portalName(portals, portal)}`
          : portals.length > 1
            ? ` from ${portals.length} portals`
            : ""}
      </div>
    </div>
    <div class="tools">
      <PortalFilter options={portals} chosen={portal} onchoose={(next) => livePortal.set(next)} />
      <label class="searchbox">
        <Icon name="search" size={18} />
        <input
          bind:this={searchEl}
          placeholder="Search channels and what’s on"
          bind:value={query}
        />
        {#if query}
          <button class="clear" title="Clear" onclick={() => (query = "")}
            ><Icon name="x" size={16} /></button
          >
        {/if}
      </label>
      <div class="seg" role="group" aria-label="Show">
        {#each CHANNEL_FILTERS as chip (chip.key)}
          <button class:on={filter === chip.key} onclick={() => (filter = chip.key)}>
            {chip.key === "ALL" ? "All" : chip.key === "FAVOURITES" ? "Favourites" : "Block faves"}
          </button>
        {/each}
      </div>
      {#if ($lineup?.blocks ?? []).length > 0}
        <div class="seg" role="group" aria-label="Group channels by">
          <button class:on={$groupMode === "blocks"} onclick={() => groupMode.set("blocks")}
            >Blocks</button
          >
          <button class:on={$groupMode === "genres"} onclick={() => groupMode.set("genres")}
            >Genres</button
          >
        </div>
      {/if}
    </div>
  </div>

  <div class="stickybar">
    <div class="chipbar">
      {#each rail as entry (entry.name)}
        <button
          class="chip"
          class:on={!searching && activeBlock === entry.name}
          onclick={() => {
            activeBlock = entry.name;
            query = "";
          }}
        >
          {entry.name}<span class="n">{counts.get(entry.name) ?? 0}</span>
        </button>
      {/each}
    </div>
  </div>

  {#if $channelsNotice || $lineupError}
    <div class="banners" style="padding-top:16px">
      {#if $channelsNotice}
        <div class="notice noticerow">
          <span>{$channelsNotice}</span>
          <button class="btn sm" onclick={() => channelsNotice.set(null)}>OK</button>
        </div>
      {/if}
      {#if $lineupError}<div class="error-banner">{$lineupError}</div>{/if}
    </div>
  {/if}

  <div class="cardgrid">
    {#if $lineupLoading && !$lineup}
      {#each [0, 1, 2, 3, 4, 5, 6, 7] as index (index)}<div class="livecard">
          <div class="art skeleton"></div>
        </div>{/each}
    {:else if channels.length === 0 && !$lineupError}
      <div class="empty">
        {portal
          ? `No channels on ${portalName(portals, portal)}.`
          : "This account has no channels."}
      </div>
    {:else if visible.length === 0}
      <div class="empty">
        {searching ? `No channels match “${query.trim()}”` : "No channels here."}
      </div>
    {:else}
      {#each visible as channel (channelKey(channel))}
        <LiveCard {channel} onpick={pick} />
      {/each}
    {/if}
  </div>
</AppShell>
