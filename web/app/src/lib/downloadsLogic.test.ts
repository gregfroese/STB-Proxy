import { describe, expect, it } from "vitest";
import {
  downloadLine,
  downloadSections,
  downloadTitlePath,
  downloadsShown,
  formatBytes,
  hasUnfinished,
  removeAction,
  waitingText,
  withDownloads,
  withoutDownload,
} from "./downloadsLogic";
import type { OnDemandDownload } from "./types";

const dl = (over: Partial<OnDemandDownload> = {}): OnDemandDownload => ({
  id: "d1",
  kind: "movie",
  item: { portal: "p1", id: "42" },
  title: "A Film",
  poster: "/api/ondemand/poster/p1/42",
  status: "queued",
  progress: 0,
  error: null,
  sizeBytes: null,
  mine: true,
  createdAt: 100,
  finishedAt: null,
  waiting: null,
  ...over,
});

const words = {
  portalName: (portal: string) => (portal === "p1" ? "Main" : null),
  clockTime: (sec: number) => `T${sec}`,
  date: (sec: number) => `D${sec}`,
};

describe("downloadSections", () => {
  it("sorts downloads into the four sections, leaving empty ones out", () => {
    const sections = downloadSections([
      dl({ id: "a", status: "done", finishedAt: 10 }),
      dl({ id: "b", status: "queued" }),
      dl({ id: "c", status: "downloading" }),
      dl({ id: "d", status: "done", finishedAt: 30 }),
      dl({ id: "e", status: "queued" }),
    ]);
    expect(sections.map((s) => [s.key, s.items.map((d) => d.id)])).toEqual([
      ["downloading", ["c"]],
      ["waiting", ["b", "e"]],
      ["done", ["d", "a"]],
    ]);
    expect(sections[0].title).toBe("Downloading");
  });

  it("has no sections for no downloads", () => {
    expect(downloadSections([])).toEqual([]);
  });
});

describe("hasUnfinished / downloadsShown", () => {
  it("keeps looking while one is queued or running", () => {
    expect(hasUnfinished([dl({ status: "done" }), dl({ status: "failed" })])).toBe(false);
    expect(hasUnfinished([dl({ status: "done" }), dl({ status: "queued" })])).toBe(true);
    expect(hasUnfinished([dl({ status: "downloading" })])).toBe(true);
  });

  it("offers Downloads with On Demand on, when it may download or has some", () => {
    expect(downloadsShown(true, { canDownload: true, count: 0 })).toBe(true);
    expect(downloadsShown(true, { canDownload: false, count: 2 })).toBe(true);
    expect(downloadsShown(true, { canDownload: false, count: 0 })).toBe(false);
    expect(downloadsShown(false, { canDownload: true, count: 3 })).toBe(false);
    expect(downloadsShown(true, null)).toBe(false);
  });
});

describe("formatBytes", () => {
  it("rounds to a readable size", () => {
    expect(formatBytes(null)).toBeNull();
    expect(formatBytes(0)).toBe("0 KB");
    expect(formatBytes(500)).toBe("1 KB");
    expect(formatBytes(640 * 1024)).toBe("640 KB");
    expect(formatBytes(1.2 * 1024 ** 3)).toBe("1.2 GB");
    expect(formatBytes(250 * 1024 ** 2)).toBe("250 MB");
  });
});

describe("waitingText", () => {
  it("says why it waits, never who", () => {
    expect(waitingText(dl({ waiting: { reason: "watching", retryAt: null } }), words)).toBe(
      "Waits until nobody is watching on Main",
    );
    expect(
      waitingText(
        dl({ item: { portal: "p9", id: "1" }, waiting: { reason: "watching", retryAt: null } }),
        words,
      ),
    ).toBe("Waits until nobody is watching on its portal");
    expect(waitingText(dl({ waiting: { reason: "turn", retryAt: null } }), words)).toBe(
      "Waiting its turn",
    );
    expect(waitingText(dl({ waiting: { reason: "retry", retryAt: 900 } }), words)).toBe(
      "Trying again at T900",
    );
    expect(waitingText(dl({ waiting: { reason: "no_folder", retryAt: null } }), words)).toBe(
      "No downloads folder",
    );
  });

  it("falls back for an STB-Proxy that doesn't say", () => {
    expect(waitingText(dl({ waiting: undefined }), words)).toBe("Waiting its turn");
  });
});

describe("downloadLine", () => {
  it("shows progress and the size so far while downloading", () => {
    expect(
      downloadLine(dl({ status: "downloading", progress: 42, sizeBytes: 300 * 1024 ** 2 }), words),
    ).toBe("42% · 300 MB so far");
  });

  it("names a pause and its reason", () => {
    expect(
      downloadLine(dl({ progress: 40, waiting: { reason: "watching", retryAt: null } }), words),
    ).toBe("Paused at 40% · Waits until nobody is watching on Main");
  });

  it("shows the error of a failed one and the size and date of a done one", () => {
    expect(downloadLine(dl({ status: "failed", error: "The portal refused it" }), words)).toBe(
      "The portal refused it",
    );
    expect(downloadLine(dl({ status: "failed" }), words)).toBe("It stopped before it finished.");
    expect(
      downloadLine(dl({ status: "done", sizeBytes: 1.2 * 1024 ** 3, finishedAt: 500 }), words),
    ).toBe("1.2 GB · D500");
  });
});

describe("downloadTitlePath / removeAction", () => {
  it("opens the Movie's or the Series' page", () => {
    expect(downloadTitlePath(dl())).toBe("/ondemand/title?portal=p1&id=42&from=Downloads");
    expect(
      downloadTitlePath(
        dl({
          kind: "episode",
          item: { portal: "p1", seriesId: "7", seasonId: "2", episodeId: "9" },
        }),
      ),
    ).toBe("/ondemand/title?portal=p1&id=7&from=Downloads");
  });

  it("cancels an unfinished one and takes a finished one off the list", () => {
    expect(removeAction(dl()).label).toBe("Cancel");
    expect(removeAction(dl({ status: "downloading" })).confirm).toBe("Cancel download");
    expect(removeAction(dl({ status: "done" })).label).toBe("Remove from list");
    expect(removeAction(dl({ status: "done" })).question).toContain("file stays");
    expect(removeAction(dl({ status: "failed" })).label).toBe("Remove");
  });
});

describe("withoutDownload / withDownloads", () => {
  it("drops one, and folds a POST's answer in", () => {
    const list = [dl({ id: "a" }), dl({ id: "b", status: "failed" })];
    expect(withoutDownload(list, "a").map((d) => d.id)).toEqual(["b"]);
    const merged = withDownloads(list, [dl({ id: "b", status: "queued" }), dl({ id: "c" })]);
    expect(merged.map((d) => [d.id, d.status])).toEqual([
      ["a", "queued"],
      ["b", "queued"],
      ["c", "queued"],
    ]);
  });
});
