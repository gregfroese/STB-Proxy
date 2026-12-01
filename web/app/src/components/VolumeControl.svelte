<script lang="ts">
  // The players' mute button with a volume slider beside it. The wheel over either one
  // turns the volume up or down.
  import { VOLUME_STEP, soundIcon } from "../lib/soundLogic";
  import Icon from "./Icon.svelte";

  let {
    muted,
    volume,
    ontoggle,
    onvolume,
    size = 24,
    label = true,
  }: {
    muted: boolean;
    volume: number;
    ontoggle: () => void;
    onvolume: (volume: number, by?: number) => void;
    size?: number;
    /** Show the slider (hidden where there's no room, e.g. phones in portrait). */
    label?: boolean;
  } = $props();

  function wheel(event: WheelEvent) {
    if (event.deltaY === 0) return;
    event.preventDefault();
    const by = event.deltaY < 0 ? VOLUME_STEP : -VOLUME_STEP;
    onvolume(volume + by, by);
  }

  const shown = $derived(muted ? 0 : volume);
</script>

<div class="volctl" onwheel={wheel}>
  <button class="iconbtn" title={muted ? "Unmute (M)" : "Mute (M)"} onclick={ontoggle}>
    <Icon name={soundIcon({ muted, volume })} {size} />
  </button>
  {#if label}
    <input
      type="range"
      min="0"
      max="1"
      step="0.05"
      value={shown}
      aria-label="Volume"
      style="--v:{shown * 100}%"
      oninput={(event) => onvolume(Number((event.currentTarget as HTMLInputElement).value))}
    />
  {/if}
</div>
