<script lang="ts">
  // A channel's logo, large and centred on a plate that suits it: sampled once per logo
  // (lib/logoPlate), light for a dark wordmark on transparency, dark otherwise. When the
  // portal doesn't allow reading the pixels (no CORS) it loads again plainly and sits on the
  // dark plate with a faint light outline. No logo, or one that won't load: the channel's
  // initials on the dark plate in the channel's hue.
  import {
    UNREADABLE,
    channelHue,
    channelInitials,
    logoLooks,
    rememberLook,
    sampleLogo,
  } from "../lib/logoPlate";

  let { name, logo = null }: { name: string; logo?: string | null } = $props();

  const look = $derived(logo ? $logoLooks.get(logo) : undefined);
  const showLogo = $derived(logo != null && !look?.broken);
  const cors = $derived(look?.cors ?? true);
  const plate = $derived(showLogo ? (look?.plate ?? "dark") : "dark");

  // Each handler goes by how its own image was requested: another card with the same logo
  // may already have moved this one on to a plain load.
  function loaded(event: Event) {
    const image = event.currentTarget as HTMLImageElement;
    if (!logo || look || image.crossOrigin !== "anonymous") return;
    rememberLook(logo, sampleLogo(image) ?? UNREADABLE);
  }

  function failed(event: Event) {
    const image = event.currentTarget as HTMLImageElement;
    if (!logo) return;
    // The crossorigin load fails without CORS headers: try once more without it.
    if (image.crossOrigin === "anonymous") {
      if (!look) rememberLook(logo, UNREADABLE);
    } else {
      rememberLook(logo, { ...UNREADABLE, outline: false, broken: true });
    }
  }
</script>

<span class="plate {plate}" class:outline={look?.outline} style="--h:{channelHue(name)}">
  {#if showLogo && logo}
    {#key cors}
      <img
        src={logo}
        alt=""
        loading="lazy"
        crossorigin={cors ? "anonymous" : undefined}
        onload={loaded}
        onerror={failed}
      />
    {/key}
  {:else}
    <span class="init">{channelInitials(name)}</span>
  {/if}
</span>
