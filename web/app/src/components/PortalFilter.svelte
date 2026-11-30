<script lang="ts">
  // "All portals" plus one button per portal; nothing at all when there's only one portal.
  import { portalHue, type PortalOption } from "../lib/portals";

  let {
    options,
    chosen,
    onchoose,
  }: {
    options: PortalOption[];
    chosen: string | null;
    onchoose: (portal: string | null) => void;
  } = $props();
</script>

{#if options.length > 1}
  <div class="seg portalseg" role="group" aria-label="Portal">
    <button class:on={chosen == null} aria-pressed={chosen == null} onclick={() => onchoose(null)}
      >All portals</button
    >
    {#each options as option (option.portal)}
      <button
        class:on={chosen === option.portal}
        aria-pressed={chosen === option.portal}
        style="--ph:{portalHue(option.portal)}"
        onclick={() => onchoose(option.portal)}><i></i>{option.name}</button
      >
    {/each}
  </div>
{/if}
