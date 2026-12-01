<script lang="ts">
  // A wide Continue watching card: art, a progress bar, "80 min left" or
  // "S2 · E4 · Name · Up next", and its portal. A click plays on from where the viewer left
  // off (`onplay`); the ⓘ in the corner opens the title's page (`onpick`). With
  // `onremove`, a ✕ in the corner (shown on hover or focus, always on touch screens), a
  // right-click or a long press asks to take it off the row.
  import { tick } from "svelte";
  import { continueStart, type PlayStart } from "../lib/onDemandDetailLogic";
  import { continueLine, posterBadges } from "../lib/onDemandLogic";
  import type { OnDemandItem } from "../lib/types";
  import Icon from "./Icon.svelte";
  import Marquee from "./Marquee.svelte";
  import PortalTag from "./PortalTag.svelte";

  let {
    item,
    onpick,
    onplay,
    onremove,
  }: {
    item: OnDemandItem;
    /** Opens the title's page. */
    onpick: (item: OnDemandItem) => void;
    /** Plays on straight away; without it (or with nothing to resume) a click opens the page. */
    onplay?: (start: PlayStart, item: OnDemandItem) => void;
    onremove?: (item: OnDemandItem) => Promise<void>;
  } = $props();

  const start = $derived(onplay ? continueStart(item) : null);

  function click() {
    if (start && onplay) onplay(start, item);
    else onpick(item);
  }

  let broken = $state(false);
  let confirming = $state(false);
  let busy = $state(false);
  let failed = $state(false);
  let card = $state<HTMLButtonElement | null>(null);
  let removeButton = $state<HTMLButtonElement | null>(null);
  const progress = $derived(posterBadges(item).progress);
  const showImage = $derived(item.poster != null && !broken);

  async function ask() {
    if (!onremove) return;
    failed = false;
    confirming = true;
    await tick();
    removeButton?.focus();
  }

  async function cancel() {
    confirming = false;
    await tick();
    card?.focus();
  }

  function escape(event: KeyboardEvent) {
    if (event.key === "Escape") void cancel();
  }

  async function remove() {
    if (!onremove || busy) return;
    busy = true;
    failed = false;
    try {
      await onremove(item); // the row drops this card once it's gone
    } catch {
      failed = true;
    } finally {
      busy = false;
    }
  }
</script>

<div class="cwwrap">
  <button
    class="cwcard"
    bind:this={card}
    onclick={click}
    aria-label={start ? `Play ${item.name} from where you left off` : item.name}
    oncontextmenu={(event) => {
      // Right-click, or a long press on a touch screen.
      if (!onremove) return;
      event.preventDefault();
      void ask();
    }}
    title={item.name}
  >
    <div class="art">
      {#if showImage}
        <img class="bd" src={item.poster} alt="" loading="lazy" onerror={() => (broken = true)} />
        <img class="thumb" src={item.poster} alt="" loading="lazy" />
      {/if}
      <span class="cwname">{item.name}</span>
      <span class="play"><Icon name="play" size={22} /></span>
      {#if progress != null}
        <span class="prog"><i style="width: {progress * 100}%"></i></span>
      {/if}
    </div>
    <Marquee class="t" text={item.name} />
    <div class="sub">{continueLine(item)}</div>
    <div class="cwsrc"><PortalTag portal={item.portal} name={item.portalName} /></div>
  </button>
  {#if start && !confirming}
    <button
      class="cwinfo"
      onclick={() => onpick(item)}
      title="Details"
      aria-label="Details for {item.name}"
    >
      <Icon name="info" size={14} />
    </button>
  {/if}
  {#if onremove && !confirming}
    <button
      class="cwx"
      onclick={ask}
      title="Remove from Continue watching"
      aria-label="Remove {item.name} from Continue watching"
    >
      <Icon name="x" size={14} />
    </button>
  {/if}
  {#if confirming}
    <div class="cwconfirm" role="group" aria-label="Remove {item.name} from Continue watching?">
      <span>{failed ? "Couldn't remove it. Try again?" : "Remove from Continue watching?"}</span>
      <small>Playing it again brings it back.</small>
      <div class="cwbtns">
        <button
          class="cwyes"
          bind:this={removeButton}
          disabled={busy}
          onclick={remove}
          onkeydown={escape}
        >
          {busy ? "Removing…" : "Remove"}
        </button>
        <button onclick={cancel} onkeydown={escape}>Cancel</button>
      </div>
    </div>
  {/if}
</div>
