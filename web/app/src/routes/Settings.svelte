<script lang="ts">
  import AppShell from "../components/AppShell.svelte";
  import Icon from "../components/Icon.svelte";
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
  import { downloadsInfo } from "../lib/downloads";
  import { downloadsShown } from "../lib/downloadsLogic";

  let busy = $state(false);

  const label = $derived(accountLabel($session));
  const showOnDemand = $derived(onDemandShown($lineup, $onDemandRevoked));
  const showDownloads = $derived(downloadsShown(showOnDemand, $downloadsInfo));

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

<AppShell active="settings">
  <div class="settings">
    <h1>Settings</h1>

    <section class="sgroup">
      <h3>Account</h3>
      <div class="scard">
        <div class="srow">
          <span class="avatar">{(label || "•").slice(0, 1).toUpperCase()}</span>
          <div class="l"><b>{label}</b><span>Signed in on this browser</span></div>
          <button class="btn sm danger" onclick={signOut} disabled={busy}>
            <Icon name="logout" size={16} />
            {busy ? "Signing out…" : "Sign out"}
          </button>
        </div>
      </div>
      <p class="shint">
        Switch account by signing out and signing in again. Only the last username is stored in this
        browser.
      </p>
    </section>

    <section class="sgroup">
      <h3>Channels</h3>
      <div class="scard">
        <div class="srow">
          <div class="l">
            <b>Group channels by</b>
            <span>
              How Live TV, Home and the Guide arrange channels. Blocks are only used when the
              account has any; otherwise channels are grouped by the portal's Genres either way.
            </span>
          </div>
          <div class="seg" role="group" aria-label="Group channels by">
            <button class:on={$groupMode === "blocks"} onclick={() => groupMode.set("blocks")}
              >Blocks</button
            >
            <button class:on={$groupMode === "genres"} onclick={() => groupMode.set("genres")}
              >Genres</button
            >
          </div>
        </div>
      </div>
    </section>

    {#if showOnDemand}
      <section class="sgroup">
        <h3>On Demand</h3>
        <div class="scard">
          {#if showDownloads}
            <div class="srow">
              <div class="l">
                <b>Downloads</b>
                <span
                  >The Movies and Episodes you asked STB-Proxy to save, and how far along they are.</span
                >
              </div>
              <button class="btn sm" onclick={() => navigate("/downloads")}
                ><Icon name="download" size={16} /> Open</button
              >
            </div>
          {/if}
          <div class="srow">
            <div class="l">
              <b>Watch history</b>
              <span>
                Where you stopped in each Movie and Episode, what you watched, and each Series' Up
                next. It's kept for {label} on every device.
              </span>
              {#if clearing === "asking" || clearing === "busy"}
                <span class="sconfirm"
                  >Clear all of it? Continue watching empties and this can't be undone.</span
                >
              {/if}
              {#if clearing === "done"}<span class="sok">Cleared.</span>{/if}
              {#if clearing === "failed"}<span class="inlineerr">Couldn't clear it. Try again.</span
                >{/if}
            </div>
            {#if clearing === "asking" || clearing === "busy"}
              <div class="sbtns">
                <button class="btn sm danger" disabled={clearing === "busy"} onclick={clearHistory}>
                  {clearing === "busy" ? "Clearing…" : "Clear all"}
                </button>
                <button
                  class="btn sm"
                  disabled={clearing === "busy"}
                  onclick={() => (clearing = "idle")}
                >
                  Cancel
                </button>
              </div>
            {:else}
              <button class="btn sm danger" onclick={() => (clearing = "asking")}>Clear all…</button
              >
            {/if}
          </div>
        </div>
      </section>
    {/if}

    <section class="sgroup">
      <h3>Apps</h3>
      <div class="scard">
        <div class="srow">
          <div class="l">
            <b>Android app</b>
            <span>
              For Android TV and phones: the same channels, Guide, On Demand and Multiview as this
              page.
            </span>
          </div>
          <a class="btn sm" href="/companion.apk"><Icon name="download" size={16} /> Download APK</a
          >
        </div>
      </div>
    </section>

    <section class="sgroup">
      <h3>About</h3>
      <div class="scard">
        <div class="srow">
          <div class="l"><b>STB Proxy</b><span>Web viewer</span></div>
          <span class="sval">v{__APP_VERSION__}</span>
        </div>
      </div>
    </section>
  </div>
</AppShell>
