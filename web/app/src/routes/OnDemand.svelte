<script lang="ts">
  // On Demand browse and search (ticket 10; layout from On Demand issue 09, variant A with
  // B's shelves): search, sort chips and status pills over a category rail. All shows
  // shelves; a category, a search or See all shows a poster grid with infinite scroll.
  // With two or more portals, a portal filter keeps all of it (categories and their counts
  // too) to one portal.
  import { onDestroy, onMount, tick, untrack } from "svelte";
  import { get } from "svelte/store";
  import ContinueCard from "../components/ContinueCard.svelte";
  import OnDemandShelf from "../components/OnDemandShelf.svelte";
  import PosterCard from "../components/PosterCard.svelte";
  import AppShell from "../components/AppShell.svelte";
  import Icon from "../components/Icon.svelte";
  import PortalTag from "../components/PortalTag.svelte";
  import PortalFilter from "../components/PortalFilter.svelte";
  import Shelf from "../components/Shelf.svelte";
  import { ApiError } from "../lib/api";
  import {
    loadCategories,
    loadContinue,
    loadDetail,
    loadItems,
    playFrom,
    removeFromContinue,
  } from "../lib/onDemand";
  import {
    SEARCH_DEBOUNCE_MS,
    SORTS,
    activeSort,
    allShelves,
    appendPage,
    backLabel,
    browseFromQuery,
    browsePath,
    browseView,
    categorySource,
    debounce,
    emptyText,
    initialPaging,
    isOnDemandOff,
    itemsPath,
    nextOffset,
    searchHint,
    searchTerm,
    gridFooter,
    statusPills,
    titlePath,
    withoutTitle,
    type Browse,
    type ItemsQuery,
    type OnDemandSort,
  } from "../lib/onDemandLogic";
  import { chosenPortal, onlyPortal, portalName, type PortalOption } from "../lib/portals";
  import { ratingText } from "../lib/onDemandDetailLogic";
  import { onDemandPortal } from "../lib/prefs";
  import { navigate, route } from "../lib/router";
  import type { OnDemandCategories, OnDemandDetail, OnDemandItem } from "../lib/types";

  const browse = $derived(browseFromQuery($route.query));
  const view = $derived(browseView(browse));
  const term = $derived(searchTerm(browse.q));
  const searching = $derived(term !== null);

  let typed = $state(browseFromQuery(get(route).query).q);
  let cats = $state.raw<OnDemandCategories | null>(null);
  let catsError = $state<string | null>(null);
  let continueItems = $state.raw<OnDemandItem[]>([]);
  /** The All count: the total of an unfiltered listing, once one has loaded. */
  let allTotal = $state<number | null>(null);
  // The page scrolls (not a box inside it), so observers watch the viewport.
  const scrollRoot = null;
  let hero = $state.raw<OnDemandDetail | null>(null);
  let heroBroken = $state(false);

  const pageController = new AbortController();
  /** For the categories and hero of the chosen portal: a new choice cancels the last. */
  let portalController: AbortController | null = null;

  /** The portal the viewer keeps to, as saved (checked against the list once it loads). */
  const portal = $derived($onDemandPortal);
  const portalChoices = $derived<PortalOption[]>(
    (cats?.portals ?? []).map((entry) => ({ portal: entry.portal, name: entry.name })),
  );
  /** Set when the viewer switches portal in a category, until the new categories arrive. */
  let checkCategory = false;

  function go(next: Browse) {
    navigate(browsePath(next), true);
  }

  async function fetchCategories(signal = portalController?.signal ?? pageController.signal) {
    catsError = null;
    try {
      const loaded = await loadCategories(
        untrack(() => portal),
        signal,
      );
      if (signal.aborted) return;
      cats = loaded;
      afterCategories(loaded);
    } catch (error) {
      if (signal.aborted || isOnDemandOff(error)) return;
      catsError = error instanceof ApiError ? error.message : "Couldn't load On Demand.";
    }
  }

  /** A saved portal that's gone falls back to all; a category the new portal lacks, to All. */
  function afterCategories(loaded: OnDemandCategories) {
    const saved = untrack(() => portal);
    const choices = loaded.portals.map((entry) => ({ portal: entry.portal, name: entry.name }));
    if (saved != null && chosenPortal(saved, choices) !== saved) {
      onDemandPortal.set(null);
      return;
    }
    const current = browseFromQuery(get(route).query);
    if (
      checkCategory &&
      current.category &&
      !loaded.categories.some((c) => c.id === current.category)
    ) {
      go({ ...current, category: "", allGrid: false });
    }
    checkCategory = false;
  }

  function choosePortal(next: string | null) {
    if (next === portal) return;
    checkCategory = true;
    onDemandPortal.set(next);
  }

  async function fetchContinue() {
    try {
      continueItems = await loadContinue(pageController.signal);
    } catch {
      continueItems = [];
    }
  }

  /** Take a title off the row; a failure throws back to the card, which says so. */
  async function removeContinue(item: OnDemandItem) {
    await removeFromContinue(item);
    continueItems = withoutTitle(continueItems, item);
  }

  /** The hero: the newest title with a poster (of the chosen portal), with its synopsis. */
  async function fetchHero(signal: AbortSignal) {
    try {
      const page = await loadItems(
        itemsPath({ category: "", q: "", sort: null, portal: untrack(() => portal) }, 0, 8),
        signal,
      );
      const pick = page.items.find((item) => item.poster) ?? page.items[0];
      const found = pick ? await loadDetail(pick.portal, pick.id, signal) : null;
      if (!signal.aborted) hero = found;
    } catch {
      if (!signal.aborted) hero = null;
    }
  }

  onMount(() => {
    void fetchContinue();
  });

  // The categories and the hero, again whenever the viewer picks another portal.
  $effect(() => {
    void portal;
    untrack(() => {
      portalController?.abort();
      const controller = new AbortController();
      portalController = controller;
      pageController.signal.addEventListener("abort", () => controller.abort());
      allTotal = null;
      heroBroken = false;
      void fetchCategories(controller.signal);
      void fetchHero(controller.signal);
    });
  });

  const applySearch = debounce((value: string) => {
    const current = browseFromQuery(get(route).query);
    if (searchTerm(value) === searchTerm(current.q)) return;
    go({ ...current, q: searchTerm(value) ?? "", allGrid: false });
  }, SEARCH_DEBOUNCE_MS);

  function selectCategory(key: string) {
    applySearch.cancel();
    typed = "";
    go({ category: key, q: "", sort: browse.sort, allGrid: false });
    window.scrollTo({ top: 0 });
  }

  function chooseSort(sort: OnDemandSort) {
    go({ ...browse, sort, allGrid: browse.allGrid || view === "shelves" });
  }

  function pick(item: OnDemandItem) {
    navigate(titlePath(item, backLabel(browse, categoryName)));
  }

  const categoryName = $derived(
    browse.category
      ? (cats?.categories.find((category) => category.id === browse.category)?.name ??
          browse.category)
      : null,
  );

  const railEntries = $derived([
    { key: "", label: "All", count: allTotal, sub: null as string | null },
    ...(cats?.categories ?? []).map((category) => ({
      key: category.id,
      label: category.name,
      count: category.count,
      sub: categorySource(category, portal ? 1 : (cats?.portals.length ?? 0)),
    })),
  ]);

  /** The open category's source line, shown under its full name above the grid. */
  const categorySourceLine = $derived(
    categorySource(
      cats?.categories.find((category) => category.id === browse.category),
      portal ? 1 : (cats?.portals.length ?? 0),
    ),
  );

  const pills = $derived(
    cats ? statusPills(onlyPortal(cats.portals, portal), Date.now() / 1000) : [],
  );
  const shownContinue = $derived(onlyPortal(continueItems, portal));
  const shelves = $derived(cats ? allShelves(shownContinue, cats.categories, portal) : []);
  const chosenName = $derived(portalName(portalChoices, portal));

  // ---- the grid: infinite scroll over offset/limit ----

  const query = $derived<ItemsQuery>({
    category: browse.category,
    q: term ?? "",
    sort: browse.sort,
    portal,
  });
  const gridKey = $derived(view === "grid" ? itemsPath(query, 0) : null);

  let paging = $state.raw(initialPaging());
  let loading = $state(false);
  let gridError = $state<string | null>(null);
  let generation = 0;
  let gridController: AbortController | null = null;
  let sentinelEl = $state<HTMLElement | null>(null);
  let observer: IntersectionObserver | null = null;

  async function loadMore() {
    const offset = nextOffset(paging);
    if (offset === null || loading || gridKey === null) return;
    const mine = generation;
    const signal = gridController?.signal;
    const asked = query;
    loading = true;
    gridError = null;
    try {
      const page = await loadItems(itemsPath(asked, offset), signal);
      if (mine !== generation) return;
      paging = appendPage(paging, page);
      if (asked.category === "" && asked.q === "") allTotal = page.total;
    } catch (error) {
      if (mine !== generation || signal?.aborted || isOnDemandOff(error)) return;
      gridError = error instanceof ApiError ? error.message : "Couldn't load more titles.";
    } finally {
      if (mine === generation) loading = false;
    }
    // Still in view (a short page or a tall screen)? Re-observing fires again if so.
    await tick();
    if (mine === generation && observer && sentinelEl) {
      observer.unobserve(sentinelEl);
      observer.observe(sentinelEl);
    }
  }

  $effect(() => {
    const key = gridKey;
    untrack(() => {
      generation += 1;
      gridController?.abort();
      gridController = key ? new AbortController() : null;
      paging = initialPaging();
      loading = false;
      gridError = null;
      if (key) void loadMore();
    });
  });

  $effect(() => {
    const el = sentinelEl;
    const root = scrollRoot;
    if (!el) return;
    const io = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) void untrack(() => loadMore());
      },
      { root, rootMargin: "600px 0px" },
    );
    io.observe(el);
    observer = io;
    return () => {
      io.disconnect();
      if (observer === io) observer = null;
    };
  });

  const line = $derived(gridFooter(paging, emptyText(browse.q, categoryName)));

  onDestroy(() => {
    applySearch.cancel();
    pageController.abort();
    gridController?.abort();
  });
</script>

{#snippet searchField()}
  <label class="searchbox">
    <Icon name="search" size={18} />
    <input
      placeholder="Search all titles"
      bind:value={typed}
      oninput={() => applySearch(typed)}
      onkeydown={(event) => {
        if (event.key === "Enter") {
          applySearch.cancel();
          applySearch(typed);
        }
      }}
    />
    {#if typed}
      <button
        class="clear"
        title="Clear"
        onclick={() => {
          typed = "";
          applySearch.cancel();
          applySearch("");
        }}><Icon name="x" size={16} /></button
      >
    {/if}
  </label>
{/snippet}

{#snippet categoryChips()}
  <div class="chipbar">
    {#each railEntries as entry (entry.key)}
      <button
        class="chip"
        class:on={!searching &&
          browse.category === entry.key &&
          (entry.key !== "" || view === "shelves" || browse.allGrid)}
        title={entry.sub ? `${entry.label} (${entry.sub})` : entry.label}
        onclick={() =>
          entry.key === "" && view === "grid" && !searching
            ? go({ category: "", q: "", sort: null, allGrid: false })
            : selectCategory(entry.key)}
      >
        {entry.label}
        {#if entry.count != null}<span class="n">{entry.count}</span>{/if}
      </button>
    {/each}
  </div>
{/snippet}

<AppShell active="ondemand" overlay={view === "shelves" && hero != null}>
  {#if view === "shelves" && hero}
    <section class="hero odhero">
      <div class="bd">
        {#if hero.poster && !heroBroken}<img
            src={hero.poster}
            alt=""
            onerror={() => (heroBroken = true)}
          />{/if}
      </div>
      {#if hero.poster && !heroBroken}
        <div class="art"><img class="poster" src={hero.poster} alt="" /></div>
      {/if}
      <div class="copy">
        <div class="eyebrow">
          New on <PortalTag portal={hero.portal} name={hero.portalName} onart />
        </div>
        <h1>{hero.name}</h1>
        <div class="meta">
          {#if hero.year}<span>{hero.year}</span>{/if}
          {#if hero.kind === "series"}<span class="pill">SERIES</span>{/if}
          {#if hero.durationMin}<span
              >{Math.floor(hero.durationMin / 60)}h {hero.durationMin % 60}m</span
            >{/if}
          {#if hero.ageRating}<span class="pill">{hero.ageRating}</span>{/if}
          {#if hero.hd}<span class="pill">HD</span>{/if}
          {#if hero.rating != null}<span class="star"
              ><Icon name="star" size={13} /> {ratingText(hero.rating, hero.votes)}</span
            >{/if}
        </div>
        {#if hero.description}<p>{hero.description}</p>{/if}
        <div class="actions">
          <button class="btn primary" onclick={() => pick(hero!)}
            ><Icon name="info" /> More info</button
          >
        </div>
      </div>
    </section>
  {:else}
    <div class="phead">
      <div>
        <h1>
          {searching ? "Search" : (categoryName ?? (browse.allGrid ? "All titles" : "On Demand"))}
        </h1>
        {#if searching}
          <div class="sub">
            {searchHint(categoryName, browse.sort)}{chosenName ? ` · ${chosenName}` : ""}
          </div>
        {:else if categorySourceLine}
          <div class="sub">{categorySourceLine}</div>
        {:else if chosenName}
          <div class="sub">On {chosenName}</div>
        {/if}
      </div>
      <div class="tools">
        <PortalFilter options={portalChoices} chosen={portal} onchoose={choosePortal} />
        {@render searchField()}
        {#if view === "grid"}
          <div class="seg" role="group" aria-label="Sort">
            {#each SORTS as chip (chip.key)}
              <button
                class:on={activeSort(browse.sort, searching) === chip.key}
                onclick={() => chooseSort(chip.key)}>{chip.label}</button
              >
            {/each}
          </div>
        {/if}
      </div>
    </div>
  {/if}

  <div class="stickybar odbar">
    {#if view === "shelves" && hero}
      <div class="odbarsearch">
        {@render searchField()}
        <PortalFilter options={portalChoices} chosen={portal} onchoose={choosePortal} />
      </div>
    {/if}
    {@render categoryChips()}
  </div>

  {#if pills.length > 0 || catsError}
    <div class="banners" style="padding-top:14px">
      {#if pills.length > 0}
        <div class="odstatus">
          {#each pills as pill (pill.portal)}
            <span class="statuspill {pill.status}">{pill.text}</span>
          {/each}
        </div>
      {/if}
      {#if catsError}
        <div class="error-banner noticerow">
          <span>{catsError}</span>
          <button class="btn sm" onclick={() => void fetchCategories()}>Try again</button>
        </div>
      {/if}
    </div>
  {/if}

  {#if view === "shelves"}
    <div class="rows" style="padding-top:28px">
      {#if !cats}
        {#if !catsError}<div class="empty">Loading…</div>{/if}
      {:else}
        {#each shelves as shelf (`${portal ?? ""}|${shelf.key}`)}
          {#if shelf.kind === "continue"}
            <Shelf title={shelf.title}>
              {#each shownContinue as item (`${item.portal}:${item.id}`)}
                <ContinueCard
                  {item}
                  onpick={pick}
                  onplay={(start) => playFrom(start)}
                  onremove={removeContinue}
                />
              {/each}
            </Shelf>
          {:else if shelf.kind === "recent"}
            <OnDemandShelf
              title={shelf.title}
              path={shelf.path}
              {scrollRoot}
              onpick={pick}
              onseeall={() => go({ category: "", q: "", sort: browse.sort, allGrid: true })}
              onloaded={(page) => (allTotal = page.total)}
            />
          {:else}
            <OnDemandShelf
              title={shelf.title}
              count={shelf.count}
              path={shelf.path}
              {scrollRoot}
              onpick={pick}
              onseeall={() => selectCategory(shelf.category)}
            />
          {/if}
        {/each}
      {/if}
    </div>
  {:else}
    <div class="postergrid">
      {#each paging.items as item (`${item.portal}:${item.id}`)}
        <PosterCard {item} onpick={pick} />
      {/each}
      <div class="sentinel" bind:this={sentinelEl}>
        {#if gridError}
          <span>{gridError}</span>
          <button class="btn sm" onclick={() => void loadMore()}>Try again</button>
        {:else}
          {line.text}
        {/if}
      </div>
    </div>
  {/if}
</AppShell>
