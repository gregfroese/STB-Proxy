<script lang="ts">
  // Live TV, laid out like On Demand. "All" opens on a hero for something on now (a
  // favourite if one is airing), then a shelf per Block or Genre with Favourites first; a
  // chip opens that group's grid, with the favourites filter. Search (channel name, number
  // or what's on now) and, with two or more portals, a portal filter stay in the sticky
  // bar, and every card names its portal. On a phone the channels are a list, one per row
  // (ChannelList): a section of four per shelf, with "See all" for the rest.
  import { onMount, tick, untrack } from "svelte";
  import PortalDownNotice from "../components/PortalDownNotice.svelte";
  import AppShell from "../components/AppShell.svelte";
  import ChannelList from "../components/ChannelList.svelte";
  import EpisodeLine from "../components/EpisodeLine.svelte";
  import Icon from "../components/Icon.svelte";
  import Logo from "../components/Logo.svelte";
  import LogoCard from "../components/LogoCard.svelte";
  import PortalFilter from "../components/PortalFilter.svelte";
  import PortalTag from "../components/PortalTag.svelte";
  import Shelf from "../components/Shelf.svelte";
  import { section } from "../lib/channelListLogic";
  import { clock } from "../lib/clock";
  import { epg, loadEpg } from "../lib/epg";
  import { brokenArt, markArtBroken, showArt } from "../lib/episode";
  import { formatTime } from "../lib/format";
  import { featuredChannel, liveInfo } from "../lib/homeLogic";
  import {
    dismissedPortalNotice,
    lineup,
    lineupError,
    lineupLoading,
    loadLineup,
  } from "../lib/lineup";
  import { failedPortalsNotice, shownPortalNotice } from "../lib/homeLogic";
  import { channelsNotice } from "../lib/onDemand";
  import {
    CHANNEL_FILTERS,
    FAVOURITES_GROUP,
    applyChannelFilter,
    channelKey,
    channelsInGroup,
    effectiveGroupMode,
    groupMatchCounts,
    launchGroupFor,
    livePath,
    liveShelves,
    liveViewFromQuery,
    portalGroupRail,
    searchChannels,
    type ChannelFilter,
  } from "../lib/pickerLogic";
  import { chosenPortal, onlyPortal, portalName, portalOptions } from "../lib/portals";
  import { groupMode, livePortal, recentChannelKeys } from "../lib/prefs";
  import { navigate, route } from "../lib/router";
  import type { Channel } from "../lib/types";
  import { scopeKeys, watchUrl } from "../lib/zapScope";
  import { allBusyNotice, tunersFreeLabel } from "../lib/tunerLogic";
  import { tuners, watchTuners } from "../lib/tuners";
  import { phoneWidth } from "../lib/viewport";

  /** How many cards a shelf on the "All" view shows; "See all" opens the rest. */
  const SHELF_CARDS = 24;

  const initial = $route.query;
  const initialView = liveViewFromQuery(initial);
  let query = $state(initialView.query);
  let filter = $state<ChannelFilter>(initialView.filter);
  /** null = the "All" view (hero and shelves); otherwise a group name or FAVOURITES_GROUP. */
  let activeGroup = $state<string | null>(initialView.group);
  let searchEl = $state<HTMLInputElement | null>(null);

  // Where Live TV is lives in the address (replaced, not stacked), so Back from the
  // player comes back to the same group, search and filter, and to the same scroll.
  const SCROLL_KEY = "stbproxy.liveScroll:";
  $effect(() => {
    const path = livePath({ group: activeGroup, query, filter });
    untrack(() => {
      if ($route.name !== "picker") return;
      if (`${$route.path}?${$route.query.toString()}`.replace(/\?$/, "") !== path) {
        navigate(path, true);
      }
    });
  });

  let scrollTimer: number | undefined;
  function rememberScroll() {
    window.clearTimeout(scrollTimer);
    scrollTimer = window.setTimeout(() => {
      try {
        sessionStorage.setItem(SCROLL_KEY + window.location.search, String(window.scrollY));
      } catch {
        /* storage disabled */
      }
    }, 150);
  }

  let restored = false;
  $effect(() => {
    if (restored || !$lineup) return;
    restored = true;
    let saved: number | null = null;
    try {
      const raw = sessionStorage.getItem(SCROLL_KEY + window.location.search);
      saved = raw != null ? Number(raw) : null;
    } catch {
      saved = null;
    }
    if (saved != null && Number.isFinite(saved) && saved > 0) {
      void tick().then(() => window.scrollTo({ top: saved as number }));
    }
  });

  onMount(() => {
    void loadLineup();
    void loadEpg();
    if (initial.get("search") === "1") void tick().then(() => searchEl?.focus());
    window.addEventListener("scroll", rememberScroll, { passive: true });
    const stopTuners = watchTuners();
    return () => {
      stopTuners();
      window.removeEventListener("scroll", rememberScroll);
      window.clearTimeout(scrollTimer);
    };
  });

  const everyChannel = $derived($lineup?.channels ?? []);
  const portals = $derived(portalOptions(everyChannel));
  const portal = $derived(chosenPortal($livePortal, portals));
  const onPortal = $derived(portal ? portalName(portals, portal) : null);
  const channels = $derived(onlyPortal(everyChannel, portal));
  const mode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  const rail = $derived(portalGroupRail(mode, $lineup?.blocks ?? [], channels, portal));
  const favourites = $derived(channels.filter((channel) => channel.favourite));
  const shelves = $derived(liveShelves(mode, rail, channels));
  const searching = $derived(query.trim() !== "");
  const tunerLabel = $derived(tunersFreeLabel($tuners));
  const busyNotice = $derived(allBusyNotice($tuners));
  const portalNotice = $derived(
    shownPortalNotice(failedPortalsNotice($lineup?.failedPortals), $dismissedPortalNotice),
  );

  // A group that's gone (another portal chosen, Blocks ↔ Genres) falls back to "All".
  $effect(() => {
    if (activeGroup == null || !$lineup) return;
    const known =
      activeGroup === FAVOURITES_GROUP
        ? favourites.length > 0
        : rail.some((entry) => entry.name === activeGroup);
    if (!known) activeGroup = null;
  });

  const featured = $derived(
    activeGroup == null && !searching
      ? featuredChannel(channels, $recentChannelKeys, $epg, $clock)
      : null,
  );
  const featuredInfo = $derived(featured ? liveInfo(featured, $epg, $clock) : null);
  // The show's poster (TVmaze) behind the banner and in place of the logo, when known.
  const featuredArt = $derived(showArt(featuredInfo?.now, $brokenArt));
  const featuredHue = $derived(
    featured ? [...featured.name].reduce((sum, char) => sum + char.charCodeAt(0), 0) % 360 : 205,
  );
  const showHero = $derived(featured != null && featuredInfo?.now != null);
  const gridView = $derived(searching || activeGroup != null);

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
    if (searching) return applyChannelFilter(searchWithProgrammes(channels, query), filter);
    if (activeGroup === FAVOURITES_GROUP) return favourites;
    if (activeGroup != null)
      return applyChannelFilter(channelsInGroup(mode, channels, activeGroup), filter);
    return [];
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

  const withPortal = (label: string) => (onPortal ? `${label} · ${onPortal}` : label);

  /** What tapping a channel on one of the "All" view's shelves (or phone sections) does. */
  function pickOnShelf(channel: Channel, shelfKey: string) {
    if (shelfKey === FAVOURITES_GROUP) playInList(channel, favourites, withPortal("Favourites"));
    else playInGroup(channel, shelfKey);
  }

  /** Up and down in the player stay in this list. */
  function playInList(channel: Channel, list: Channel[], label: string) {
    navigate(watchUrl(channel, { kind: "list", keys: scopeKeys(list), label }));
  }

  /** Up and down stay in the channel's group (this portal's part of it, with a filter). */
  function playInGroup(channel: Channel, preferred: string | null) {
    const group = launchGroupFor(mode, channel, preferred);
    if (portal != null) {
      playInList(channel, channelsInGroup(mode, channels, group), withPortal(group));
      return;
    }
    navigate(watchUrl(channel, { kind: "group", block: group, label: group }));
  }

  function pick(channel: Channel) {
    if (searching) playInList(channel, visible, "Search");
    else if (activeGroup === FAVOURITES_GROUP)
      playInList(channel, favourites, withPortal("Favourites"));
    else playInGroup(channel, activeGroup);
  }

  function open(group: string | null) {
    activeGroup = group;
    query = "";
    window.scrollTo({ top: 0 });
  }

  const title = $derived(
    searching
      ? "Search"
      : activeGroup === FAVOURITES_GROUP
        ? "Favourites"
        : (activeGroup ?? "Live TV"),
  );
  const subline = $derived.by(() => {
    const favs = visible.filter((channel) => channel.favourite).length;
    const list = gridView ? visible : channels;
    const base = `${list.length} channel${list.length === 1 ? "" : "s"}`;
    const favPart = activeGroup !== FAVOURITES_GROUP && favs > 0 ? ` · ${favs} favourites` : "";
    const from = onPortal
      ? ` on ${onPortal}`
      : !gridView && portals.length > 1
        ? ` from ${portals.length} portals`
        : "";
    return base + (gridView ? favPart : "") + from;
  });
</script>

<AppShell active="live" overlay={showHero}>
  {#if showHero && featured && featuredInfo?.now}
    <section class="hero" style="--h:{featuredHue}">
      <div class="bd">
        {#if featuredArt}<img
            src={featuredArt}
            alt=""
            onerror={() => markArtBroken(featuredArt)}
          />{/if}
      </div>
      <div class="art">
        {#if featuredArt}<img class="poster" src={featuredArt} alt="" />{:else}<Logo
            name={featured.name}
            logo={featured.logo}
            size={220}
          />{/if}
      </div>
      <div class="copy">
        <div class="eyebrow">
          <span class="badge-live">LIVE</span>
          <span>On {featured.name}{featured.number ? ` · CH ${featured.number}` : ""}</span>
          <PortalTag portal={featured.portal} name={featured.portalName} onart />
        </div>
        <h1>{featuredInfo.now.title}</h1>
        <EpisodeLine programme={featuredInfo.now} class="heroep" />
        <div class="liveprog">
          <span>{formatTime(featuredInfo.now.start)}</span>
          <div class="prog live"><i style="width:{featuredInfo.progress * 100}%"></i></div>
          <span>{formatTime(featuredInfo.now.stop)}</span>
        </div>
        {#if featuredInfo.now.description}<p>{featuredInfo.now.description}</p>{/if}
        <div class="actions">
          <button
            class="btn primary"
            onclick={() =>
              featured.favourite
                ? playInList(featured, favourites, withPortal("Favourites"))
                : playInGroup(featured, null)}
          >
            <Icon name="play" /> Watch live
          </button>
          <button class="btn" onclick={() => navigate("/guide")}><Icon name="guide" /> Guide</button
          >
        </div>
      </div>
    </section>
  {:else}
    <div class="phead">
      <div>
        <h1>{title}</h1>
        <div class="sub">{subline}</div>
      </div>
      {#if gridView && activeGroup !== FAVOURITES_GROUP}
        <div class="tools">
          <div class="seg" role="group" aria-label="Show">
            {#each CHANNEL_FILTERS as chip (chip.key)}
              <button class:on={filter === chip.key} onclick={() => (filter = chip.key)}>
                {chip.key === "ALL"
                  ? "All"
                  : chip.key === "FAVOURITES"
                    ? "Favourites"
                    : "Block faves"}
              </button>
            {/each}
          </div>
        </div>
      {/if}
    </div>
  {/if}

  <div class="stickybar odbar livebar">
    <div class="odbarsearch">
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
      <div class="baropts">
        {#if tunerLabel}
          <span class="tunerpill" class:none={busyNotice != null} role="status">{tunerLabel}</span>
        {/if}
        <PortalFilter options={portals} chosen={portal} onchoose={(next) => livePortal.set(next)} />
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
    <div class="chipbar">
      <button class="chip" class:on={!searching && activeGroup == null} onclick={() => open(null)}>
        All<span class="n">{channels.length}</span>
      </button>
      {#if favourites.length > 0}
        <button
          class="chip fav"
          class:on={!searching && activeGroup === FAVOURITES_GROUP}
          onclick={() => open(FAVOURITES_GROUP)}
        >
          <Icon name="star" size={13} /> Favourites<span class="n">{favourites.length}</span>
        </button>
      {/if}
      {#each rail as entry (entry.name)}
        <button
          class="chip"
          class:on={!searching && activeGroup === entry.name}
          onclick={() => open(entry.name)}
        >
          {entry.name}<span class="n">{counts.get(entry.name) ?? 0}</span>
        </button>
      {/each}
    </div>
  </div>

  {#if $channelsNotice || $lineupError || portalNotice || busyNotice}
    <div class="banners" style="padding-top:16px">
      <PortalDownNotice />
      {#if busyNotice}<div class="notice" role="status">{busyNotice}</div>{/if}
      {#if $channelsNotice}
        <div class="notice noticerow">
          <span>{$channelsNotice}</span>
          <button class="btn sm" onclick={() => channelsNotice.set(null)}>OK</button>
        </div>
      {/if}
      {#if $lineupError}<div class="error-banner">{$lineupError}</div>{/if}
    </div>
  {/if}

  {#if $lineupLoading && !$lineup && $phoneWidth}
    <div class="chlistview">
      <div class="chlist">
        {#each [0, 1, 2, 3, 4, 5, 6, 7] as index (index)}<div class="chrow">
            <span class="logo skeleton"></span>
          </div>{/each}
      </div>
    </div>
  {:else if $lineupLoading && !$lineup}
    <div class="postergrid">
      {#each [0, 1, 2, 3, 4, 5, 6, 7] as index (index)}<div class="logocard">
          <div class="art skeleton"></div>
        </div>{/each}
    </div>
  {:else if channels.length === 0 && !$lineupError}
    <div class="postergrid">
      <div class="empty">
        {onPortal ? `No channels on ${onPortal}.` : "This account has no channels."}
      </div>
    </div>
  {:else if gridView && $phoneWidth && visible.length > 0}
    <div class="chlistview">
      <ChannelList channels={visible} onpick={pick} />
    </div>
  {:else if gridView}
    <div class="postergrid">
      {#if visible.length === 0}
        <div class="empty">
          {searching ? `No channels match “${query.trim()}”` : "No channels here."}
        </div>
      {:else}
        {#each visible as channel, index (channelKey(channel))}
          <LogoCard {channel} {index} onpick={pick} />
        {/each}
      {/if}
    </div>
  {:else if $phoneWidth}
    <div class="rows chsections" style="padding-top:28px">
      {#each shelves as shelf (shelf.key)}
        {@const part = section(shelf.channels)}
        <section class="chsection">
          <h2><span>{shelf.title}</span><span class="count">{shelf.channels.length}</span></h2>
          <ChannelList channels={part.rows} onpick={(channel) => pickOnShelf(channel, shelf.key)} />
          {#if part.seeAll != null}
            <button class="seeall" onclick={() => open(shelf.key)}
              >See all {part.seeAll} <Icon name="chevR" size={15} /></button
            >
          {/if}
        </section>
      {/each}
    </div>
  {:else}
    <div class="rows" style="padding-top:28px">
      {#each shelves as shelf (shelf.key)}
        <Shelf title={shelf.title} count={shelf.channels.length} onseeall={() => open(shelf.key)}>
          {#each shelf.channels.slice(0, SHELF_CARDS) as channel, index (channelKey(channel))}
            <LogoCard {channel} {index} onpick={() => pickOnShelf(channel, shelf.key)} />
          {/each}
        </Shelf>
      {/each}
    </div>
  {/if}
</AppShell>
