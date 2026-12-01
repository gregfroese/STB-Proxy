<script lang="ts">
  // A 2:3 poster with its title, year, ★ rating and portal; badges for Series, ✓ Watched
  // and a Resume point, and an HD tag when the portal marks it HD. Without a poster (or when it fails to load) the title is drawn.
  import { posterBadges } from "../lib/onDemandLogic";
  import type { OnDemandItem } from "../lib/types";
  import Icon from "./Icon.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let { item, onpick }: { item: OnDemandItem; onpick: (item: OnDemandItem) => void } = $props();

  let broken = $state(false);
  const badges = $derived(posterBadges(item));
  const showImage = $derived(item.poster != null && !broken);
</script>

<button class="pcard" onclick={() => onpick(item)} title={item.name}>
  <div class="poster" class:none={!showImage}>
    {#if showImage}
      <img src={item.poster} alt="" loading="lazy" onerror={() => (broken = true)} />
    {:else}
      <span class="pname">{item.name}</span>
    {/if}
    {#if badges.series}<span class="pill kind">SERIES</span>{/if}
    {#if badges.watched}<span class="wmark" title="Watched"><Icon name="check" size={14} /></span
      >{/if}
    {#if badges.progress != null}
      <span class="prog"><i style="width: {badges.progress * 100}%"></i></span>
    {/if}
  </div>
  <Marquee class="ptitle" text={item.name} />
  <div class="pmeta">
    {#if item.year != null}<span>{item.year}</span>{/if}
    {#if item.rating != null}<span class="star"><Icon name="star" size={11} /> {item.rating}</span
      >{/if}
    {#if item.hd}<span class="hdtag" title="HD">HD</span>{/if}
    <PortalTag portal={item.portal} name={item.portalName} />
  </div>
</button>
