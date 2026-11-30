<script lang="ts">
  // A round channel logo with its name under it (Recent channels).
  import type { Channel } from "../lib/types";
  import Logo from "./Logo.svelte";

  let { channel, onpick }: { channel: Channel; onpick: (channel: Channel) => void } = $props();
</script>

<button class="chcircle" onclick={() => onpick(channel)} title={channel.name}>
  <span class="disc"><Logo name={channel.name} logo={channel.logo} size={64} /></span>
  <span class="t">{channel.name}</span>
</button>
