<script lang="ts">
  // A titled, horizontally scrolling row of cards with an optional "See all".
  import type { Snippet } from "svelte";
  import Icon from "./Icon.svelte";

  let {
    title,
    count = null,
    onseeall,
    children,
  }: {
    title: string;
    count?: number | null;
    onseeall?: () => void;
    children: Snippet;
  } = $props();
</script>

<section class="shelfrow">
  <h2>
    <span>{title}</span>
    {#if count != null}<span class="count">{count}</span>{/if}
    {#if onseeall}
      <button class="more" onclick={onseeall}>See all <Icon name="chevR" size={15} /></button>
    {/if}
  </h2>
  <div class="track">
    {@render children()}
  </div>
</section>
