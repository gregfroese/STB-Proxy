<script lang="ts">
  // A square live channel card, poster-sized: the channel's logo big on its plate with the
  // number, a favourite star and a thin progress line; under it what's on now (with a NEW
  // mark), the episode, the channel and time left, and the portal it comes from. A pill
  // says when this login plays it on another screen (it joins free) or its portal has no
  // room left. A title that doesn't fit scrolls: on its own on touch screens (staggered by
  // `index`), on hover or focus elsewhere.
  import { isStarred } from "../lib/channelListLogic";
  import { clock } from "../lib/clock";
  import { epg } from "../lib/epg";
  import { episodeLine } from "../lib/episode";
  import { liveInfo, minutesLeftLabel } from "../lib/homeLogic";
  import { marqueeDelay } from "../lib/marquee";
  import { channelMark } from "../lib/tunerLogic";
  import { localPlays, tuners } from "../lib/tuners";
  import type { Channel } from "../lib/types";
  import Icon from "./Icon.svelte";
  import LogoPlate from "./LogoPlate.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channel,
    current = false,
    index = 0,
    onpick,
  }: {
    channel: Channel;
    current?: boolean;
    /** Its place in a row or grid, to stagger scrolling titles. */
    index?: number;
    onpick: (channel: Channel) => void;
  } = $props();

  const info = $derived(liveInfo(channel, $epg, $clock));
  // Re-reckoned on each poll (and as this tab starts or stops a stream).
  const mark = $derived(channelMark($tuners, channel, $localPlays, Date.now()));
  const episode = $derived(episodeLine(info.now));
  // Without guide data the title is already the channel's name: say so instead (as the apps do).
  const meta = $derived(
    info.now
      ? [channel.name, minutesLeftLabel(info.minutesLeft)].filter(Boolean).join(" · ")
      : "No guide data",
  );
</script>

<button
  class="logocard"
  class:current
  onclick={() => onpick(channel)}
  title={`${channel.number ?? ""} ${channel.name}${info.now ? ` · ${info.now.title}` : ""}`.trim()}
>
  <div class="art">
    <LogoPlate name={channel.name} logo={channel.logo} />
    {#if channel.number}<span class="num">{channel.number}</span>{/if}
    {#if isStarred(channel)}
      <span class="fav" title="Favourite"><Icon name="star" size={14} /></span>
    {/if}
    {#if mark}<span class="tmark {mark.kind}" title={mark.text}>{mark.text}</span>{/if}
    {#if info.now}<span class="prog"><i style="width:{info.progress * 100}%"></i></span>{/if}
  </div>
  <span class="lt">
    {#if info.now?.isNew}<span class="newmark">NEW</span>{/if}
    <Marquee class="t" text={info.now?.title ?? channel.name} auto delay={marqueeDelay(index)} />
  </span>
  {#if episode}<Marquee class="lep" text={episode} />{/if}
  <Marquee class="s" text={meta} />
  <span class="src"><PortalTag portal={channel.portal} name={channel.portalName} /></span>
</button>
