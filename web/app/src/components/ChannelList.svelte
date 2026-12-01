<script lang="ts">
  // Live channels as a table, one per row (the phone's Live TV and Multiview picker, in
  // place of the square logo cards): a "No. / Channel / Portal" header, then a ChannelRow
  // each. `current` (a channelKey) is highlighted.
  import { channelKey } from "../lib/pickerLogic";
  import type { Channel } from "../lib/types";
  import ChannelRow from "./ChannelRow.svelte";

  let {
    channels,
    current = null,
    onpick,
  }: {
    channels: Channel[];
    current?: string | null;
    onpick: (channel: Channel) => void;
  } = $props();
</script>

<div class="chlist">
  <div class="chhead" aria-hidden="true">
    <span>No.</span><span></span><span>Channel</span><span>Portal</span>
  </div>
  {#each channels as channel (channelKey(channel))}
    <ChannelRow {channel} current={current === channelKey(channel)} {onpick} />
  {/each}
</div>
