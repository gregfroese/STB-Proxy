<script lang="ts">
  // Which portal a channel or title comes from: a coloured dot (steady per portal) and its
  // name. `onart` puts it on a dark pill, for sitting over artwork.
  import { portalHue } from "../lib/portals";

  let { portal, name, onart = false }: { portal: string; name: string; onart?: boolean } = $props();
</script>

<span class="ptag" class:onart style="--ph:{portalHue(portal)}" title="From {name}"
  ><i></i><span>{name}</span></span
>
