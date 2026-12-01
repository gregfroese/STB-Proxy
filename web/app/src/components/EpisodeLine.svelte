<script lang="ts">
  // A Programme's episode line from TVmaze: a small NEW mark for a first airing, then
  // "S2 E5 · Lucky Shot". Draws nothing when the Programme has none of it.
  import { episodeLine } from "../lib/episode";
  import type { EpisodeFields } from "../lib/types";

  let {
    programme,
    class: className = "",
  }: { programme: EpisodeFields | null | undefined; class?: string } = $props();

  const line = $derived(episodeLine(programme));
</script>

{#if programme?.isNew || line}
  <span class="epline {className}">
    {#if programme?.isNew}<span class="newmark">NEW</span>{/if}
    {#if line}<span class="eptext">{line}</span>{/if}
  </span>
{/if}
