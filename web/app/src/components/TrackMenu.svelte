<script lang="ts">
  // The players' Audio / Subtitles / Quality menu. It shows only when the stream has a
  // choice to make, and only the sections that do. A choice closes it; arrows move between
  // the options and Escape closes it without reaching the player's own keys.
  import { tick } from "svelte";
  import {
    menuButtonLabel,
    trackMenu,
    type TrackKind,
    type TrackPrefs,
    type TrackState,
  } from "../lib/tracks";
  import Icon from "./Icon.svelte";

  let {
    tracks,
    prefs,
    onselect,
    buttonClass = "labelbtn",
    onopen,
  }: {
    tracks: TrackState;
    prefs: TrackPrefs;
    onselect: (kind: TrackKind, id: number) => void;
    buttonClass?: string;
    /** The menu opened or closed (the player keeps its controls up while it's open). */
    onopen?: (open: boolean) => void;
  } = $props();

  let open = $state(false);
  let rootEl = $state<HTMLElement | null>(null);
  let buttonEl = $state<HTMLButtonElement | null>(null);

  const sections = $derived(trackMenu(tracks, prefs));
  const label = $derived(menuButtonLabel(sections));

  // The stream changed and has no choice any more: nothing to keep open.
  $effect(() => {
    if (label == null && open) setOpen(false);
  });

  async function setOpen(next: boolean) {
    open = next;
    onopen?.(next);
    await tick();
    if (next) {
      (rootEl?.querySelector<HTMLElement>(".tmopt.on") ?? rootEl?.querySelector(".tmopt"))?.focus();
    }
  }

  function choose(kind: TrackKind, id: number) {
    onselect(kind, id);
    void setOpen(false);
    buttonEl?.focus();
  }

  function onKey(event: KeyboardEvent) {
    if (!open) return;
    if (event.key === "Escape" || event.key === "Backspace") {
      event.preventDefault();
      event.stopPropagation();
      void setOpen(false);
      buttonEl?.focus();
      return;
    }
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      event.stopPropagation();
      const options = [...(rootEl?.querySelectorAll<HTMLElement>(".tmopt") ?? [])];
      const at = options.indexOf(document.activeElement as HTMLElement);
      const next = at < 0 ? 0 : at + (event.key === "ArrowDown" ? 1 : -1);
      options[Math.max(0, Math.min(options.length - 1, next))]?.focus();
      return;
    }
    // Enter, Space and the rest stay with the focused option, not the player.
    event.stopPropagation();
  }

  function closeOnOutside(event: PointerEvent) {
    if (open && rootEl && !rootEl.contains(event.target as Node)) void setOpen(false);
  }
</script>

<svelte:window onpointerdown={closeOnOutside} />

{#if label}
  <!-- svelte-ignore a11y_no_static_element_interactions -->
  <div class="trackmenu" bind:this={rootEl} onkeydown={onKey}>
    <button
      class={buttonClass}
      bind:this={buttonEl}
      aria-haspopup="menu"
      aria-expanded={open}
      title={label}
      onclick={() => void setOpen(!open)}
    >
      <Icon name="sliders" size={18} /><span>{label}</span>
    </button>
    {#if open}
      <div class="tmpop" role="menu" aria-label={label}>
        {#each sections as section (section.kind)}
          <div class="tmsec" role="group" aria-label={section.title}>
            <div class="tmh">{section.title}</div>
            {#each section.options as option (option.id)}
              <button
                class="tmopt"
                class:on={option.id === section.selected}
                role="menuitemradio"
                aria-checked={option.id === section.selected}
                onclick={() => choose(section.kind, option.id)}
              >
                <span class="tmcheck">
                  {#if option.id === section.selected}<Icon name="check" size={16} />{/if}
                </span>
                {option.label}
              </button>
            {/each}
          </div>
        {/each}
      </div>
    {/if}
  </div>
{/if}
