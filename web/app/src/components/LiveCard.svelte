<script lang="ts">
  // A 16:9 live channel card: the logo on a tint, LIVE, the channel number, then what's on
  // now with a red progress bar, minutes left and what's next, and the portal it comes from.
  import { clock } from "../lib/clock";
  import { epg } from "../lib/epg";
  import { formatTime } from "../lib/format";
  import { liveInfo, minutesLeftLabel } from "../lib/homeLogic";
  import type { Channel } from "../lib/types";
  import Icon from "./Icon.svelte";
  import Logo from "./Logo.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channel,
    current = false,
    onpick,
  }: { channel: Channel; current?: boolean; onpick: (channel: Channel) => void } = $props();

  const info = $derived(liveInfo(channel, $epg, $clock));
  const hue = $derived([...channel.name].reduce((sum, char) => sum + char.charCodeAt(0), 0) % 360);
</script>

<button
  class="livecard"
  class:current
  onclick={() => onpick(channel)}
  title={`${channel.number ?? ""} ${channel.name}`.trim()}
>
  <div class="art" style="--h:{hue}">
    <span class="badge-live">LIVE</span>
    {#if channel.number}<span class="num">{channel.number}</span>{/if}
    <span class="logowrap"><Logo name={channel.name} logo={channel.logo} size={84} /></span>
    {#if channel.favourite || channel.blockFavourites.length > 0}
      <span class="fav" title="Favourite"><Icon name="star" size={15} /></span>
    {/if}
    <PortalTag portal={channel.portal} name={channel.portalName} onart />
  </div>
  <div class="prog live"><i style="width:{info.progress * 100}%"></i></div>
  <div class="t">{info.now?.title ?? channel.name}</div>
  <div class="s">
    {#if info.now}<span>{channel.name}</span>{/if}
    {#if info.minutesLeft != null}<span>{minutesLeftLabel(info.minutesLeft)}</span>{/if}
    {#if !info.now}<span>No guide data</span>{/if}
  </div>
  {#if info.next}
    <div class="nx">Next <b>{formatTime(info.next.start)}</b> · {info.next.title}</div>
  {/if}
</button>
