<script lang="ts">
  import { resetEpg } from "../lib/epg";
  import { onMount } from "svelte";
  import { clearLineup, lineup, loadLineup, onDemandRevoked } from "../lib/lineup";
  import { clearAllHistory } from "../lib/onDemand";
  import { isOnDemandOff, onDemandShown } from "../lib/onDemandLogic";
  import { resetMultiview } from "../lib/multiview";
  import { logout } from "../lib/api";
  import { groupMode } from "../lib/prefs";
  import { navigate } from "../lib/router";
  import { accountLabel, clearSession, session } from "../lib/session";

  let busy = $state(false);

  const label = $derived(accountLabel($session));
  const showOnDemand = $derived(onDemandShown($lineup, $onDemandRevoked));

  // Opened directly, Settings still needs the lineup to know whether On Demand is on.
  onMount(() => void loadLineup());

  /** Clear all watch history: asking, in flight, done, or failed. */
  let clearing = $state<"idle" | "asking" | "busy" | "done" | "failed">("idle");

  async function clearHistory() {
    clearing = "busy";
    try {
      await clearAllHistory();
      clearing = "done";
    } catch (error) {
      clearing = isOnDemandOff(error) ? "idle" : "failed";
    }
  }

  async function signOut() {
    if (busy) return;
    busy = true;
    try {
      await logout();
    } catch {
      /* clearing locally is enough */
    }
    clearSession();
    clearLineup();
    resetEpg();
    resetMultiview();
    navigate("/login", true);
  }
</script>

<div class="settings">
  <div class="appbar">
    <button class="btn" onclick={() => navigate("/")}>‹ Channels</button>
    <div class="spacer"></div>
    <div class="brand">Settings</div>
  </div>
  <div class="body">
    <div class="card">
      <h2>Account</h2>
      <div class="kv"><span>Signed in as</span><span>{label}</span></div>
      <div>
        <button class="btn danger" onclick={signOut} disabled={busy}>
          {busy ? "Signing out…" : "Sign out"}
        </button>
      </div>
    </div>
    <div class="card">
      <h2>Channel grouping</h2>
      <p class="notice" style="margin:0 0 8px">
        How the channel picker arranges its rail. Blocks are only used when the account has any;
        otherwise the picker groups by the portal's Genres either way.
      </p>
      <div class="chips" style="padding:0">
        <button
          class="chip {$groupMode === 'blocks' ? 'on' : ''}"
          onclick={() => groupMode.set("blocks")}
        >
          Blocks
        </button>
        <button
          class="chip {$groupMode === 'genres' ? 'on' : ''}"
          onclick={() => groupMode.set("genres")}
        >
          Genres
        </button>
      </div>
    </div>
    {#if showOnDemand}
      <div class="card">
        <h2>On Demand watch history</h2>
        <p class="notice" style="margin:0 0 8px">
          Where you stopped in each Movie and Episode, what you watched, and each Series' Up next.
          It's kept for {label} on every device.
        </p>
        {#if clearing === "asking" || clearing === "busy"}
          <p style="margin:0 0 8px">
            Clear all of it? Continue watching empties and this can't be undone.
          </p>
          <div class="chips" style="padding:0">
            <button class="btn danger" disabled={clearing === "busy"} onclick={clearHistory}>
              {clearing === "busy" ? "Clearing…" : "Clear all"}
            </button>
            <button class="btn" disabled={clearing === "busy"} onclick={() => (clearing = "idle")}>
              Cancel
            </button>
          </div>
        {:else}
          <button class="btn" onclick={() => (clearing = "asking")}>Clear all watch history…</button
          >
          {#if clearing === "done"}<span class="notice">Cleared.</span>{/if}
          {#if clearing === "failed"}<span class="inlineerr">Couldn't clear it. Try again.</span
            >{/if}
        {/if}
      </div>
    {/if}
    <div class="card">
      <h2>Companion app</h2>
      <p class="notice" style="margin:0 0 8px">
        On Android TV or phone, sideload the STB-Proxy companion app — the same channels, player and
        Multiview as this page.
      </p>
      <a class="btn" href="/companion.apk">Download the Android app (APK)</a>
    </div>
    <div class="card">
      <h2>About</h2>
      <div class="kv"><span>STB Proxy (web viewer)</span><span>v{__APP_VERSION__}</span></div>
      <p class="notice" style="margin:0">
        Switch account by signing out and signing in again. Only the last username is stored in this
        browser.
      </p>
    </div>
  </div>
</div>
