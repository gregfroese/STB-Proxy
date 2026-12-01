<script lang="ts">
  import { onMount, type Component } from "svelte";
  import { navigate, route } from "./lib/router";
  import { installUnauthorizedHandler, loadSession, session, sessionChecked } from "./lib/session";
  import { startFreshness } from "./lib/freshness";
  import { forgetRecentAccount, useRecentFor } from "./lib/prefs";
  import { setMultiviewAccount } from "./lib/multiview";
  import { resetDownloads } from "./lib/downloads";
  import { resetTuners } from "./lib/tuners";
  import { ROUTE_LOADERS, isLazyRoute, prefetchRoutes, type LazyRoute } from "./lib/routeModules";
  import Login from "./routes/Login.svelte";
  import Home from "./routes/Home.svelte";

  /** The lazy screens loaded so far. */
  let loaded = $state<Partial<Record<LazyRoute, Component>>>({});
  let loadFailed = $state(false);

  onMount(() => {
    installUnauthorizedHandler();
    void loadSession();
    prefetchRoutes((name, component) => {
      if (!loaded[name]) loaded[name] = component;
    });
    return startFreshness();
  });

  // The screen for the address, loaded on first use.
  $effect(() => {
    const name = $route.name;
    if (!isLazyRoute(name) || loaded[name]) return;
    loadFailed = false;
    ROUTE_LOADERS[name]()
      .then((module) => (loaded[name] = module.default))
      .catch(() => (loadFailed = true));
  });

  const Screen = $derived(isLazyRoute($route.name) ? (loaded[$route.name] ?? null) : null);

  // What the app knows about a login's Downloads and streams is dropped when it signs out
  // or another login takes its place.
  // (Signed out, nobody's data is held, so the next sign-in starts clean as it is.)
  let shownFor: string | undefined = undefined;
  $effect(() => {
    const who = $session ? ($session.account ?? "") : undefined;
    if (who === shownFor) return;
    const before = shownFor;
    shownFor = who;
    if (before === undefined) return;
    resetDownloads();
    resetTuners();
  });

  // Recent channels and the Multiview grid belong to the Account signed in on this device.
  $effect(() => {
    if ($session) {
      useRecentFor($session.account);
      setMultiviewAccount($session.account);
    } else {
      forgetRecentAccount();
      setMultiviewAccount(undefined);
    }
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
{:else if isLazyRoute($route.name)}
  {#if Screen}
    <Screen />
  {:else if loadFailed}
    <div class="boot">
      Couldn't load this page.
      <button class="btn sm" onclick={() => location.reload()}>Reload</button>
    </div>
  {:else}
    <div class="boot">Loading…</div>
  {/if}
{:else}
  <Home />
{/if}
