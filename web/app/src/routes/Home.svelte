<script lang="ts">
  // Home, the landing screen: a hero featuring a live programme, then rows — Continue
  // watching, favourites on now, recent channels, new On Demand titles and what's on in
  // each Block (or Genre).
  import { onDestroy, onMount } from "svelte";
  import AppShell from "../components/AppShell.svelte";
  import ChannelCircle from "../components/ChannelCircle.svelte";
  import ContinueCard from "../components/ContinueCard.svelte";
  import EpisodeLine from "../components/EpisodeLine.svelte";
  import Icon from "../components/Icon.svelte";
  import LiveCard from "../components/LiveCard.svelte";
  import Logo from "../components/Logo.svelte";
  import PortalTag from "../components/PortalTag.svelte";
  import OnDemandShelf from "../components/OnDemandShelf.svelte";
  import Shelf from "../components/Shelf.svelte";
  import { clock } from "../lib/clock";
  import { epg, loadEpg } from "../lib/epg";
  import { brokenArt, markArtBroken, showArt } from "../lib/episode";
  import { formatTime } from "../lib/format";
  import {
    failedPortalsNotice,
    featuredChannel,
    liveInfo,
    recentChannels,
    shownPortalNotice,
    withoutRecent,
  } from "../lib/homeLogic";
  import {
    dismissedPortalNotice,
    lineup,
    lineupError,
    lineupLoading,
    loadLineup,
    onDemandRevoked,
  } from "../lib/lineup";
  import PortalDownNotice from "../components/PortalDownNotice.svelte";
  import { channelsNotice, loadContinue, playFrom, removeFromContinue } from "../lib/onDemand";
  import {
    SHELF_SIZE,
    itemsPath,
    onDemandShown,
    titlePath,
    withoutTitle,
  } from "../lib/onDemandLogic";
  import {
    channelKey,
    channelsInGroup,
    effectiveGroupMode,
    groupRail,
    launchGroupFor,
    sortChannels,
  } from "../lib/pickerLogic";
  import { groupMode, recentChannelKeys } from "../lib/prefs";
  import { navigate } from "../lib/router";
  import type { Channel, OnDemandItem } from "../lib/types";
  import { scopeKeys, watchUrl, type ZapScope } from "../lib/zapScope";
  import { allBusyNotice } from "../lib/tunerLogic";
  import { tuners, watchTuners } from "../lib/tuners";

  const controller = new AbortController();
  let continueItems = $state.raw<OnDemandItem[]>([]);

  const channels = $derived($lineup?.channels ?? []);
  const showOnDemand = $derived(onDemandShown($lineup, $onDemandRevoked));
  const mode = $derived(effectiveGroupMode($groupMode, $lineup?.blocks ?? []));
  const groups = $derived(groupRail(mode, $lineup?.blocks ?? [], channels));
  const favourites = $derived(sortChannels(channels.filter((channel) => channel.favourite)));
  const recent = $derived(recentChannels(channels, $recentChannelKeys));
  const featured = $derived(featuredChannel(channels, $recentChannelKeys, $epg, $clock));
  const featuredInfo = $derived(featured ? liveInfo(featured, $epg, $clock) : null);
  // The show's poster (TVmaze) behind the banner and in place of the logo, when known.
  const featuredArt = $derived(showArt(featuredInfo?.now, $brokenArt));
  const portalNotice = $derived(
    shownPortalNotice(failedPortalsNotice($lineup?.failedPortals), $dismissedPortalNotice),
  );
  const featuredHue = $derived(
    featured ? [...featured.name].reduce((sum, char) => sum + char.charCodeAt(0), 0) % 360 : 205,
  );

  onMount(() => {
    void loadLineup();
    void loadEpg();
    return watchTuners();
  });

  const busyNotice = $derived(allBusyNotice($tuners));

  $effect(() => {
    if (!showOnDemand) return;
    loadContinue(controller.signal)
      .then((items) => (continueItems = items))
      .catch(() => (continueItems = []));
  });

  onDestroy(() => controller.abort());

  function play(channel: Channel, scope: ZapScope) {
    navigate(watchUrl(channel, scope));
  }

  function inGroup(channel: Channel) {
    const group = launchGroupFor(mode, channel, null);
    play(channel, { kind: "group", block: group, label: group });
  }

  function inList(list: Channel[], label: string) {
    return (channel: Channel) => play(channel, { kind: "list", keys: scopeKeys(list), label });
  }

  async function removeContinue(item: OnDemandItem) {
    await removeFromContinue(item);
    continueItems = withoutTitle(continueItems, item);
  }

  const pickTitle = (item: OnDemandItem) => navigate(titlePath(item, "Home"));
  const recentPath = itemsPath({ category: "", q: "", sort: null }, 0, SHELF_SIZE);
</script>

<AppShell active="home" overlay>
  <section class="hero" style="--h:{featuredHue}">
    <div class="bd">
      {#if featured && featuredInfo?.now && featuredArt}<img
          src={featuredArt}
          alt=""
          onerror={() => markArtBroken(featuredArt)}
        />{/if}
    </div>
    {#if featured && featuredInfo?.now}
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
          <button class="btn primary" onclick={() => inGroup(featured)}>
            <Icon name="play" /> Watch live
          </button>
          <button class="btn" onclick={() => navigate("/guide")}><Icon name="guide" /> Guide</button
          >
          <button class="btn round" title="Multiview" onclick={() => navigate("/multiview")}>
            <Icon name="grid" />
          </button>
        </div>
      </div>
    {:else}
      <div class="copy">
        <h1>{$lineupLoading && !$lineup ? "Loading…" : "Welcome back"}</h1>
        <p>
          {channels.length > 0
            ? `${channels.length} channels are ready to watch.`
            : $lineupLoading
              ? "Getting your channels."
              : "This account has no channels yet."}
        </p>
        <div class="actions">
          <button class="btn primary" onclick={() => navigate("/live")}>
            <Icon name="tv" /> Browse Live TV
          </button>
          <button class="btn" onclick={() => navigate("/guide")}><Icon name="guide" /> Guide</button
          >
        </div>
      </div>
    {/if}
  </section>

  <div class="rows">
    {#if $channelsNotice || $lineupError || portalNotice || busyNotice}
      <div class="banners">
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

    {#if showOnDemand && continueItems.length > 0}
      <Shelf title="Continue watching">
        {#each continueItems as item (`${item.portal}:${item.id}`)}
          <ContinueCard
            {item}
            onpick={pickTitle}
            onplay={(start) => playFrom(start)}
            onremove={removeContinue}
          />
        {/each}
      </Shelf>
    {/if}

    {#if favourites.length > 0}
      <Shelf title="On now · Favourites" onseeall={() => navigate("/live?filter=favourites")}>
        {#each favourites as channel (`${channel.portal}:${channel.channelId}`)}
          <LiveCard {channel} onpick={inList(favourites, "Favourites")} />
        {/each}
      </Shelf>
    {/if}

    {#if recent.length > 0}
      <Shelf title="Recent channels">
        {#each recent as channel (`${channel.portal}:${channel.channelId}`)}
          <ChannelCircle
            {channel}
            onpick={inList(recent, "Recent")}
            onremove={(gone) =>
              recentChannelKeys.update((keys) => withoutRecent(keys, channelKey(gone)))}
          />
        {/each}
      </Shelf>
    {/if}

    {#if showOnDemand}
      <OnDemandShelf
        title="Recently added"
        path={recentPath}
        onpick={pickTitle}
        onseeall={() => navigate("/ondemand?all=1")}
      />
    {/if}

    {#each groups as group (group.name)}
      {@const list = sortChannels(channelsInGroup(mode, channels, group.name))}
      <Shelf
        title={`On now · ${group.name}`}
        count={group.count}
        onseeall={() => navigate(`/live?group=${encodeURIComponent(group.name)}`)}
      >
        {#each list.slice(0, 24) as channel (`${channel.portal}:${channel.channelId}`)}
          <LiveCard
            {channel}
            onpick={() => play(channel, { kind: "group", block: group.name, label: group.name })}
          />
        {/each}
      </Shelf>
    {/each}
  </div>
</AppShell>
