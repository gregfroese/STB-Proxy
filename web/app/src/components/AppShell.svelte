<script lang="ts" module>
  export type Section =
    "home" | "live" | "guide" | "ondemand" | "downloads" | "multiview" | "settings";
</script>

<script lang="ts">
  // The app's frame: a top bar on wide screens (see-through over a hero until the page
  // scrolls, then frosted) and a bottom tab bar on phones.
  import type { Snippet } from "svelte";
  import { onMount } from "svelte";
  import { lineup, loadLineup, onDemandRevoked } from "../lib/lineup";
  import { onDemandShown } from "../lib/onDemandLogic";
  import { downloadsInfo, loadDownloadsInfo } from "../lib/downloads";
  import { downloadsShown } from "../lib/downloadsLogic";
  import { navigate } from "../lib/router";
  import { accountLabel, session } from "../lib/session";
  import Icon, { type IconName } from "./Icon.svelte";

  let {
    active,
    overlay = false,
    fill = false,
    children,
  }: {
    active: Section | null;
    /** The page starts with a hero: the bar sits over it until the page scrolls. */
    overlay?: boolean;
    /** The page fills the window and scrolls inside itself (the Guide grid). */
    fill?: boolean;
    children: Snippet;
  } = $props();

  let scrolled = $state(false);

  onMount(() => {
    void loadLineup(); // the bar needs it to know whether to offer On Demand
    const onScroll = () => (scrolled = window.scrollY > 40);
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  });

  const showOnDemand = $derived(onDemandShown($lineup, $onDemandRevoked));
  // Downloads shows once this login may download, or has downloads.
  $effect(() => {
    if (showOnDemand) void loadDownloadsInfo();
  });
  const showDownloads = $derived(downloadsShown(showOnDemand, $downloadsInfo));
  const label = $derived(accountLabel($session));
  const initial = $derived(($session?.account ?? "•").slice(0, 1).toUpperCase());

  interface NavItem {
    key: Section;
    label: string;
    path: string;
    icon: IconName;
  }

  const items = $derived<NavItem[]>(
    [
      { key: "home", label: "Home", path: "/", icon: "home" },
      { key: "live", label: "Live TV", path: "/live", icon: "tv" },
      { key: "guide", label: "Guide", path: "/guide", icon: "guide" },
      { key: "ondemand", label: "On Demand", path: "/ondemand", icon: "film" },
      { key: "downloads", label: "Downloads", path: "/downloads", icon: "download" },
      { key: "multiview", label: "Multiview", path: "/multiview", icon: "grid" },
    ].filter(
      (item) =>
        (item.key !== "ondemand" || showOnDemand) && (item.key !== "downloads" || showDownloads),
    ) as NavItem[],
  );
  // Phones: five tabs at most; Downloads opens from On Demand and Settings there.
  const tabs = $derived<NavItem[]>([
    ...items.filter((item) => item.key !== "multiview" && item.key !== "downloads"),
    { key: "settings", label: "Settings", path: "/settings", icon: "gear" },
  ]);
</script>

<div class="shell" class:fill>
  <header class="topnav" class:overlay class:solid={!overlay || scrolled}>
    <button class="brandmark" onclick={() => navigate("/")} aria-label="Home">
      <span class="mark"><Icon name="play" size={15} /></span>
      <span>STB Proxy</span>
    </button>
    <nav class="navlinks" aria-label="Sections">
      {#each items as item (item.key)}
        <button
          class:on={item.key === active}
          aria-current={item.key === active ? "page" : undefined}
          onclick={() => navigate(item.path)}>{item.label}</button
        >
      {/each}
    </nav>
    <div class="navright">
      <button class="iconbtn" title="Search channels" onclick={() => navigate("/live?search=1")}>
        <Icon name="search" />
      </button>
      <button
        class="iconbtn"
        class:on={active === "settings"}
        title="Settings"
        onclick={() => navigate("/settings")}
      >
        <Icon name="gear" />
      </button>
      <button class="avatar" title={label} onclick={() => navigate("/settings")}>{initial}</button>
    </div>
  </header>

  <main class="shellmain">
    {@render children()}
  </main>

  <nav class="tabbar" aria-label="Sections">
    {#each tabs as tab (tab.key)}
      {@const on = tab.key === (active === "downloads" ? "ondemand" : active)}
      <button class:on aria-current={on ? "page" : undefined} onclick={() => navigate(tab.path)}>
        <Icon name={tab.icon} size={23} />
        <span>{tab.label}</span>
      </button>
    {/each}
  </nav>
</div>
