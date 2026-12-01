<script lang="ts">
  import { channelHue, channelInitials } from "../lib/logoPlate";

  let {
    name,
    logo = null,
    size = 56,
  }: { name: string; logo?: string | null; size?: number } = $props();

  const initials = $derived(channelInitials(name));
  const hue = $derived(channelHue(name));
</script>

{#if logo}
  <img class="logo-img" src={logo} alt="" style="width:{size}px;height:{size}px" />
{:else}
  <div
    class="logo"
    style="width:{size}px;height:{size}px;font-size:{Math.round(
      size / 4,
    )}px;background:hsl({hue} 45% 32%)"
  >
    {initials}
  </div>
{/if}
