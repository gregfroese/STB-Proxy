<script lang="ts">
  // One line of text that ends in "…" when it doesn't fit, and scrolls across to show the
  // rest (then back) while its card is hovered or focused. Text that fits never moves.
  // `auto` also scrolls it on its own on touch screens (no hover there), `delay` seconds
  // in, unless the viewer asked for reduced motion.
  import { onMount } from "svelte";
  import { marqueeTiming } from "../lib/marquee";

  let {
    text,
    class: extra = "",
    auto = false,
    delay = 0,
  }: { text: string; class?: string; auto?: boolean; delay?: number } = $props();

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
  class:auto
  bind:this={box}
  style={timing
    ? `--mq-d:${timing.distance}px;--mq-dur:${timing.seconds}s;--mq-delay:${delay}s`
    : undefined}><span bind:this={inner}>{text}</span></span
>
