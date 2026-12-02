<script lang="ts">
  // One live channel as a row of the phone's channel list (ChannelList.svelte): its number
  // and the logo small on its plate, then three lines: the name with a favourite star, the
  // portal it comes from (with the tuner pill LogoCard shows: playing on another screen,
  // portal full), and what's on now with the time left (and a NEW mark), never scrolling.
  // The name wraps to show in full (event channels name the game).
  // The whole row is the tap target.
  import { rowLine, isStarred } from "../lib/channelListLogic";
  import { clock } from "../lib/clock";
  import { epg } from "../lib/epg";
  import { liveInfo } from "../lib/homeLogic";
  import { channelMark } from "../lib/tunerLogic";
  import { localPlays, tuners } from "../lib/tuners";
  import type { Channel } from "../lib/types";
  import Icon from "./Icon.svelte";
  import LogoPlate from "./LogoPlate.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channel,
    current = false,
    onpick,
  }: {
    channel: Channel;
    current?: boolean;
    onpick: (channel: Channel) => void;
  } = $props();

  const info = $derived(liveInfo(channel, $epg, $clock));
  // Re-reckoned on each poll (and as this tab starts or stops a stream).
  const mark = $derived(channelMark($tuners, channel, $localPlays, Date.now()));
  const line = $derived(rowLine(info));
</script>

<button
  class="chrow"
  class:current
  aria-current={current ? "true" : undefined}
  onclick={() => onpick(channel)}
  title={`${channel.number ?? ""} ${channel.name}${info.now ? ` · ${info.now.title}` : ""}`.trim()}
>
  <span class="no">{channel.number ?? ""}</span>
  <span class="logo"><LogoPlate name={channel.name} logo={channel.logo} /></span>
  <span class="nm">
    <span class="name">{channel.name}</span>
    {#if isStarred(channel)}
      <span class="fav" title="Favourite"><Icon name="star" size={13} /></span>
    {/if}
  </span>
  <span class="src">
    <PortalTag portal={channel.portal} name={channel.portalName} />
    {#if mark}<span class="tmark {mark.kind}" title={mark.text}>{mark.text}</span>{/if}
  </span>
  <span class="sub">
    {#if line.isNew}<span class="newmark">NEW</span>{/if}
    <span class="ell">{line.text}</span>
  </span>
</button>
