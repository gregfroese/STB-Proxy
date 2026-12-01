<script lang="ts">
  // "Backup isn't answering, so its channels are missing for now." Shown on Home and Live
  // TV while the lineup names portals whose channel list didn't load; OK hides it until
  // the list of portals changes.
  import { failedPortalsNotice, shownPortalNotice } from "../lib/homeLogic";
  import { dismissedPortalNotice, lineup } from "../lib/lineup";

  const text = $derived(
    shownPortalNotice(failedPortalsNotice($lineup?.failedPortals), $dismissedPortalNotice),
  );
</script>

{#if text}
  <div class="notice noticerow" role="status">
    <span>{text}</span>
    <button class="btn sm" onclick={() => dismissedPortalNotice.set(text)}>OK</button>
  </div>
{/if}
