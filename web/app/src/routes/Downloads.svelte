<script lang="ts">
  // Downloads: the Movies and Episodes this login asked STB-Proxy to save in its downloads
  // folder, in Downloading / Waiting / Failed / Done. A row opens its title page; Try again
  // asks again; Cancel (or Remove from list, once done) asks first. Looks again every few
  // seconds while something is unfinished and the page is in view. Nothing is kept here.
  import { onDestroy, onMount } from "svelte";
  import AppShell from "../components/AppShell.svelte";
  import Icon from "../components/Icon.svelte";
  import { ApiError } from "../lib/api";
  import { noteDownloads } from "../lib/downloads";
  import {
    DOWNLOADS_POLL_MS,
    downloadLine,
    downloadSections,
    downloadTitlePath,
    hasUnfinished,
    removeAction,
    withDownloads,
    withoutDownload,
  } from "../lib/downloadsLogic";
  import { downloadErrorText } from "../lib/onDemandDownloadLogic";
  import { formatTime } from "../lib/format";
  import { lineup, loadLineup, onDemandRevoked } from "../lib/lineup";
  import { cancelDownload, loadCategories, loadDownloads, requestDownload } from "../lib/onDemand";
  import { isOnDemandOff, onDemandShown } from "../lib/onDemandLogic";
  import { navigate } from "../lib/router";
  import type { OnDemandDownload } from "../lib/types";

  let items = $state.raw<OnDemandDownload[] | null>(null);
  let canDownload = $state(false);
  let loadError = $state<string | null>(null);
  let actionError = $state<string | null>(null);
  /** The download whose Cancel / Remove is being confirmed. */
  let confirming = $state<string | null>(null);
  let busy = $state<string | null>(null);
  let brokenPosters = $state<Record<string, boolean>>({});
  /** On Demand portals' names, for those with no live channels in this lineup. */
  let onDemandPortals = $state<Record<string, string>>({});
  let askedPortals = false;
  let visible = $state(document.visibilityState !== "hidden");

  const controller = new AbortController();
  const showOnDemand = $derived(onDemandShown($lineup, $onDemandRevoked));

  async function load() {
    try {
      const answer = await loadDownloads(controller.signal);
      if (controller.signal.aborted) return;
      items = answer.items;
      canDownload = answer.canDownload;
      loadError = null;
      noteDownloads({ canDownload: answer.canDownload, count: answer.items.length });
    } catch (error) {
      if (controller.signal.aborted || isOnDemandOff(error)) return;
      // A failed refresh keeps what's shown.
      if (items == null) {
        loadError = error instanceof ApiError ? error.message : "Couldn't load your downloads.";
      }
    }
  }

  onMount(() => {
    void loadLineup();
    void load();
    const onVisibility = () => {
      visible = document.visibilityState !== "hidden";
      if (visible) void load();
    };
    document.addEventListener("visibilitychange", onVisibility);
    return () => document.removeEventListener("visibilitychange", onVisibility);
  });

  onDestroy(() => controller.abort());

  // Every few seconds while something is unfinished and the page is in view.
  $effect(() => {
    if (!visible || !items || !hasUnfinished(items)) return;
    const timer = window.setInterval(() => void load(), DOWNLOADS_POLL_MS);
    return () => window.clearInterval(timer);
  });

  const portalNames = $derived.by(() => {
    const names: Record<string, string> = { ...onDemandPortals };
    for (const channel of $lineup?.channels ?? []) names[channel.portal] = channel.portalName;
    return names;
  });

  // A download waiting on a portal with no live channel here: its name comes from On Demand.
  $effect(() => {
    if (askedPortals || !items || !$lineup) return;
    const missing = items.some(
      (d) => d.waiting?.reason === "watching" && portalNames[d.item.portal] == null,
    );
    if (!missing) return;
    askedPortals = true;
    loadCategories(null, controller.signal)
      .then((cats) => {
        onDemandPortals = Object.fromEntries(cats.portals.map((p) => [p.portal, p.name]));
      })
      .catch(() => undefined);
  });

  const DATE = new Intl.DateTimeFormat(undefined, { dateStyle: "medium" });
  const words = $derived({
    portalName: (portal: string) => portalNames[portal] ?? null,
    clockTime: (sec: number) => formatTime(new Date(sec * 1000)),
    date: (sec: number) => DATE.format(new Date(sec * 1000)),
  });

  const sections = $derived(items ? downloadSections(items) : []);

  async function tryAgain(download: OnDemandDownload) {
    if (busy) return;
    busy = download.id;
    actionError = null;
    try {
      const fresh = await requestDownload(download.item);
      items = withDownloads(items ?? [], fresh);
    } catch (error) {
      if (!isOnDemandOff(error)) actionError = downloadErrorText(error);
    } finally {
      busy = null;
    }
  }

  async function remove(download: OnDemandDownload) {
    if (busy) return;
    busy = download.id;
    actionError = null;
    try {
      await cancelDownload(download.id);
      items = withoutDownload(items ?? [], download.id);
      confirming = null;
      noteDownloads({ count: items.length });
    } catch (error) {
      if (isOnDemandOff(error)) return;
      if (error instanceof ApiError && error.status === 404) {
        // Already gone (another device took it off the list).
        items = withoutDownload(items ?? [], download.id);
        confirming = null;
      } else {
        actionError = "Couldn't do that. Try again.";
      }
    } finally {
      busy = null;
    }
  }
</script>

<AppShell active="downloads">
  <div class="phead">
    <div>
      <h1>Downloads</h1>
      <div class="sub">
        Saved by STB-Proxy in its downloads folder. Nothing is kept on this device.
      </div>
    </div>
  </div>

  <div class="dlpage">
    {#if $lineup && !showOnDemand}
      <div class="empty">On Demand isn't available on this login.</div>
    {:else if loadError}
      <div class="error-banner noticerow">
        <span>{loadError}</span>
        <button class="btn sm" onclick={() => void load()}>Try again</button>
      </div>
    {:else if !items}
      <div class="empty">Loading…</div>
    {:else if items.length === 0}
      <div class="empty">
        {canDownload
          ? "Nothing downloaded yet. A Movie's or Episode's page has a Download button."
          : "Nothing downloaded on this login."}
      </div>
    {:else}
      {#if actionError}<div class="error-banner">{actionError}</div>{/if}
      {#each sections as section (section.key)}
        <section class="dlsec">
          <h2>{section.title}<span class="n">{section.items.length}</span></h2>
          <div class="dllist">
            {#each section.items as download (download.id)}
              {@const action = removeAction(download)}
              <div class="dlrow {download.status}">
                <button
                  class="dlmain"
                  title="Open {download.title}"
                  onclick={() => navigate(downloadTitlePath(download))}
                >
                  <span class="dlposter">
                    {#if download.poster && !brokenPosters[download.id]}
                      <img
                        src={download.poster}
                        alt=""
                        loading="lazy"
                        onerror={() => (brokenPosters = { ...brokenPosters, [download.id]: true })}
                      />
                    {:else}
                      <Icon name="film" size={22} />
                    {/if}
                  </span>
                  <span class="dltext">
                    <b>{download.title}</b>
                    <span class="dlline">{downloadLine(download, words)}</span>
                    {#if download.status === "downloading" || (download.status === "queued" && download.progress > 0)}
                      <span class="prog" class:paused={download.status === "queued"}
                        ><i style="width:{download.progress}%"></i></span
                      >
                    {/if}
                  </span>
                </button>
                <div class="dlbtns">
                  {#if confirming === download.id}
                    <span class="dlask">{action.question}</span>
                    <button
                      class="btn sm danger"
                      disabled={busy === download.id}
                      onclick={() => void remove(download)}>{action.confirm}</button
                    >
                    <button class="btn sm" onclick={() => (confirming = null)}>Keep</button>
                  {:else}
                    {#if download.status === "failed" && canDownload}
                      <button
                        class="btn sm"
                        disabled={busy === download.id}
                        onclick={() => void tryAgain(download)}>Try again</button
                      >
                    {/if}
                    <button class="btn sm" onclick={() => (confirming = download.id)}
                      >{action.label}</button
                    >
                  {/if}
                </div>
              </div>
            {/each}
          </div>
        </section>
      {/each}
    {/if}
  </div>
</AppShell>
