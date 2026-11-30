<script lang="ts">
  // One line of text that ends in "…" when it doesn't fit, and scrolls across to show the
  // rest (then back) while its card is hovered or focused. Text that fits never moves.
  import { onMount } from "svelte";
  import { marqueeTiming } from "../lib/marquee";

  let { text, class: extra = "" }: { text: string; class?: string } = $props();

  let box = $state<HTMLElement | null>(null);
  let inner = $state<HTMLElement | null>(null);
  let overflow = $state(0);

  function measure() {
    if (!box || !inner) return;
    overflow = inner.scrollWidth - box.clientWidth;
  }

  onMount(() => {
    const observer = new ResizeObserver(measure);
    if (box) observer.observe(box);
    void document.fonts?.ready.then(measure);
    return () => observer.disconnect();
  });

  $effect(() => {
    void text;
    measure();
  });

  const timing = $derived(marqueeTiming(overflow));
</script>

<span
  class="mq {extra}"
  class:over={timing != null}
  bind:this={box}
  style={timing ? `--mq-d:${timing.distance}px;--mq-dur:${timing.seconds}s` : undefined}
  ><span bind:this={inner}>{text}</span></span
>
