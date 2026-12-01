// The Downloads screen: the Movies and Episodes this login asked STB-Proxy to save, in
// Downloading / Waiting / Failed / Done, each with what it's doing in words. A download
// several Accounts asked for is theirs too, but nothing here says who else asked.

import { titlePath } from "./onDemandLogic";
import type { OnDemandDownload } from "./types";

/** How often the screen looks again while something isn't finished. */
export const DOWNLOADS_POLL_MS = 5_000;

export type DownloadSectionKey = "downloading" | "waiting" | "failed" | "done";

export interface DownloadSection {
  key: DownloadSectionKey;
  title: string;
  items: OnDemandDownload[];
}

const SECTIONS: { key: DownloadSectionKey; title: string }[] = [
  { key: "downloading", title: "Downloading" },
  { key: "waiting", title: "Waiting" },
  { key: "failed", title: "Failed" },
  { key: "done", title: "Done" },
];

function sectionOf(download: OnDemandDownload): DownloadSectionKey {
  switch (download.status) {
    case "downloading":
      return "downloading";
    case "failed":
      return "failed";
    case "done":
      return "done";
    default:
      return "waiting";
  }
}

/** The non-empty sections, in order. Waiting keeps the server's order (the order they run
 * in); Done shows the newest first. */
export function downloadSections(downloads: OnDemandDownload[]): DownloadSection[] {
  return SECTIONS.map(({ key, title }) => {
    const items = downloads.filter((download) => sectionOf(download) === key);
    if (key === "done") {
      items.sort((a, b) => (b.finishedAt ?? b.createdAt) - (a.finishedAt ?? a.createdAt));
    }
    return { key, title, items };
  }).filter((section) => section.items.length > 0);
}

/** Whether the list can still change on its own (so the screen keeps looking). */
export function hasUnfinished(downloads: OnDemandDownload[]): boolean {
  return downloads.some((d) => d.status === "queued" || d.status === "downloading");
}

/** Whether Downloads is offered: On Demand is on, and this login may download or has some. */
export function downloadsShown(
  onDemand: boolean,
  info: { canDownload: boolean; count: number } | null,
): boolean {
  return onDemand && info != null && (info.canDownload || info.count > 0);
}

const UNITS = ["KB", "MB", "GB", "TB"];

/** "640 KB", "1.2 GB" (powers of 1024, as file managers show them). */
export function formatBytes(bytes: number | null | undefined): string | null {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return null;
  let value = bytes / 1024;
  let unit = 0;
  while (value >= 1000 && unit < UNITS.length - 1) {
    value /= 1024;
    unit += 1;
  }
  const shown = value >= 100 || unit === 0 ? Math.round(value) : Math.round(value * 10) / 10;
  return `${Math.max(shown, unit === 0 && bytes > 0 ? 1 : 0)} ${UNITS[unit]}`;
}

export interface WaitingWords {
  /** The portal's name, by portal id (null when unknown). */
  portalName: (portal: string) => string | null;
  /** A clock time for epoch seconds ("3:05 PM"). */
  clockTime: (epochSec: number) => string;
}

/** Why a queued download waits, in words ("Waits until nobody is watching on Main"). */
export function waitingText(download: OnDemandDownload, words: WaitingWords): string {
  const waiting = download.waiting;
  switch (waiting?.reason) {
    case "watching": {
      const name = words.portalName(download.item.portal);
      return `Waits until nobody is watching on ${name ?? "its portal"}`;
    }
    case "turn":
      return "Waiting its turn";
    case "retry":
      return waiting.retryAt != null
        ? `Trying again at ${words.clockTime(waiting.retryAt)}`
        : "Trying again soon";
    case "no_folder":
      return "No downloads folder";
    default:
      return "Waiting its turn";
  }
}

/** The line under a download's title. */
export function downloadLine(
  download: OnDemandDownload,
  words: WaitingWords & { date: (epochSec: number) => string },
): string {
  const size = formatBytes(download.sizeBytes);
  switch (download.status) {
    case "downloading":
      return [`${download.progress}%`, size ? `${size} so far` : null].filter(Boolean).join(" · ");
    case "failed":
      return download.error || "It stopped before it finished.";
    case "done": {
      const when = download.finishedAt ?? download.createdAt;
      return [size, when ? words.date(when) : null].filter(Boolean).join(" · ");
    }
    default: {
      const why = waitingText(download, words);
      return download.progress > 0 ? `Paused at ${download.progress}% · ${why}` : why;
    }
  }
}

/** The title page a download belongs to (a Movie's, or its Series'). */
export function downloadTitlePath(download: OnDemandDownload): string {
  const key = download.item;
  return titlePath({ portal: key.portal, id: "id" in key ? key.id : key.seriesId }, "Downloads");
}

export interface RemoveAction {
  /** The button. */
  label: string;
  /** The question asked before it happens. */
  question: string;
  /** The button that does it. */
  confirm: string;
}

/** Cancel an unfinished download, or take a finished one off the list (the file stays). */
export function removeAction(download: OnDemandDownload): RemoveAction {
  if (download.status === "done") {
    return {
      label: "Remove from list",
      question: "Take it off your list? The saved file stays on the server.",
      confirm: "Remove",
    };
  }
  if (download.status === "failed") {
    return {
      label: "Remove",
      question: "Take it off your list?",
      confirm: "Remove",
    };
  }
  return {
    label: "Cancel",
    question: "Cancel this download?",
    confirm: "Cancel download",
  };
}

/** The list without one download (after it was cancelled or removed). */
export function withoutDownload(downloads: OnDemandDownload[], id: string): OnDemandDownload[] {
  return downloads.filter((download) => download.id !== id);
}

/** The list with these answers to a POST folded in (a failed one tried again). */
export function withDownloads(
  downloads: OnDemandDownload[],
  fresh: OnDemandDownload[],
): OnDemandDownload[] {
  const byId = new Map(fresh.map((download) => [download.id, download]));
  const merged = downloads.map((download) => byId.get(download.id) ?? download);
  const known = new Set(downloads.map((download) => download.id));
  return [...merged, ...fresh.filter((download) => !known.has(download.id))];
}
