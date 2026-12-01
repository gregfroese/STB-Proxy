<script lang="ts">
  // A round channel logo with its name and portal under it (Recent channels). With
  // `onremove`, a ✕ in the corner (shown on hover or focus, always on touch screens), a
  // right-click or a long press takes it off the list straight away: nothing is lost.
  import type { Channel } from "../lib/types";
  import Icon from "./Icon.svelte";
  import Logo from "./Logo.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    channel,
    onpick,
    onremove,
  }: {
    channel: Channel;
    onpick: (channel: Channel) => void;
    onremove?: (channel: Channel) => void;
  } = $props();
</script>

<div class="chwrap">
  <button
    class="chcircle"
    onclick={() => onpick(channel)}
    oncontextmenu={(event) => {
      // Right-click, or a long press on a touch screen.
      if (!onremove) return;
      event.preventDefault();
      onremove(channel);
    }}
    title={channel.name}
  >
    <span class="disc"><Logo name={channel.name} logo={channel.logo} size={64} /></span>
    <Marquee class="t" text={channel.name} />
    <PortalTag portal={channel.portal} name={channel.portalName} />
  </button>
  {#if onremove}
    <button
      class="chx"
      onclick={() => onremove(channel)}
      title="Remove from Recent channels"
      aria-label="Remove {channel.name} from Recent channels"
    >
      <Icon name="x" size={13} />
    </button>
  {/if}
</div>
