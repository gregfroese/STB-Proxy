<script lang="ts">
  // A 16:9 show tile for a live channel: what's on now drawn big on the channel's tint (like
  // a poster with no art, or on the show's own poster when TVmaze knows it), its episode and
  // a NEW mark, the logo and number in the corner and a thin progress line; under
  // it the channel, time left and what's next, and the portal it comes from. A pill says when
  // this login plays it on another screen (it joins free) or its portal has no room left.
  // Long lines scroll while the card is hovered or focused.
  import { clock } from "../lib/clock";
  import { epg } from "../lib/epg";
  import { brokenArt, markArtBroken, showArt } from "../lib/episode";
  import { liveInfo, minutesLeftLabel } from "../lib/homeLogic";
  import { channelMark } from "../lib/tunerLogic";
  import { localPlays, tuners } from "../lib/tuners";
  import type { Channel } from "../lib/types";
  import EpisodeLine from "./EpisodeLine.svelte";
  import Icon from "./Icon.svelte";
  import Logo from "./Logo.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channel,
    current = false,
    onpick,
  }: { channel: Channel; current?: boolean; onpick: (channel: Channel) => void } = $props();

  const info = $derived(liveInfo(channel, $epg, $clock));
  // Re-reckoned on each poll (and as this tab starts or stops a stream).
  const mark = $derived(channelMark($tuners, channel, $localPlays, Date.now()));
  const art = $derived(showArt(info.now, $brokenArt));
  const hue = $derived([...channel.name].reduce((sum, char) => sum + char.charCodeAt(0), 0) % 360);
  const detail = $derived(
    info.now
      ? [minutesLeftLabel(info.minutesLeft), info.next ? `Next ${info.next.title}` : ""]
          .filter(Boolean)
          .join(" · ")
      : "No guide data",
  );
</script>

<button
  class="livecard"
  class:current
  onclick={() => onpick(channel)}
  title={`${channel.number ?? ""} ${channel.name}${info.now ? ` · ${info.now.title}` : ""}`.trim()}
>
  <div class="art" style="--h:{hue}">
    {#if art}
      <span class="showart"
        ><img src={art} alt="" loading="lazy" onerror={() => markArtBroken(art)} /></span
      >
    {/if}
    <span class="corner">
      <Logo name={channel.name} logo={channel.logo} size={30} />
      {#if channel.number}<span class="num">{channel.number}</span>{/if}
    </span>
    {#if channel.favourite || channel.blockFavourites.length > 0}
      <span class="fav" title="Favourite"><Icon name="star" size={15} /></span>
    {/if}
    {#if mark}<span class="tmark {mark.kind}">{mark.text}</span>{/if}
    <span class="show">{info.now?.title ?? channel.name}</span>
    <EpisodeLine programme={info.now} class="cardep" />
    {#if info.now}<span class="prog"><i style="width:{info.progress * 100}%"></i></span>{/if}
  </div>
  <Marquee class="t" text={channel.name} />
  {#if detail}<Marquee class="s" text={detail} />{/if}
  <span class="src"><PortalTag portal={channel.portal} name={channel.portalName} /></span>
</button>
