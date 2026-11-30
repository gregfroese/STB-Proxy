<script lang="ts">
  // A round channel logo with its name and portal under it (Recent channels).
  import type { Channel } from "../lib/types";
  import Logo from "./Logo.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let { channel, onpick }: { channel: Channel; onpick: (channel: Channel) => void } = $props();
</script>

<button class="chcircle" onclick={() => onpick(channel)} title={channel.name}>
  <span class="disc"><Logo name={channel.name} logo={channel.logo} size={64} /></span>
  <Marquee class="t" text={channel.name} />
  <PortalTag portal={channel.portal} name={channel.portalName} />
</button>
