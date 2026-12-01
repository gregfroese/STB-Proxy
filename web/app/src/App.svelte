<script lang="ts">
  import { onMount } from "svelte";
  import { navigate, route } from "./lib/router";
  import { installUnauthorizedHandler, loadSession, session, sessionChecked } from "./lib/session";
  import { startFreshness } from "./lib/freshness";
  import { forgetRecentAccount, useRecentFor } from "./lib/prefs";
  import Login from "./routes/Login.svelte";
  import Home from "./routes/Home.svelte";
  import Picker from "./routes/Picker.svelte";
  import Player from "./routes/Player.svelte";
  import Multiview from "./routes/Multiview.svelte";
  import Guide from "./routes/Guide.svelte";
  import Settings from "./routes/Settings.svelte";
  import OnDemand from "./routes/OnDemand.svelte";
  import OnDemandTitle from "./routes/OnDemandTitle.svelte";
  import OnDemandWatch from "./routes/OnDemandWatch.svelte";

  onMount(() => {
    installUnauthorizedHandler();
    void loadSession();
    return startFreshness();
  });

  // Recent channels belong to the Account signed in on this device.
  $effect(() => {
    if ($session) useRecentFor($session.account);
    else forgetRecentAccount();
  });

  const authed = $derived($session !== null);

  $effect(() => {
    if (!$sessionChecked) return;
    if (!authed && $route.name !== "login") navigate("/login", true);
    else if (authed && $route.name === "login") navigate("/", true);
  });
</script>

{#if !$sessionChecked}
  <div class="boot">Loading…</div>
{:else if !authed}
  <Login />
{:else if $route.name === "picker"}
  <Picker />
{:else if $route.name === "settings"}
  <Settings />
{:else if $route.name === "player"}
  <Player />
{:else if $route.name === "multiview"}
  <Multiview />
{:else if $route.name === "guide"}
  <Guide />
{:else if $route.name === "ondemand"}
  <OnDemand />
{:else if $route.name === "ondemandTitle"}
  <OnDemandTitle />
{:else if $route.name === "ondemandWatch"}
  <OnDemandWatch />
{:else}
  <Home />
{/if}
