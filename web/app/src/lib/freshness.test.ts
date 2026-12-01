import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { get } from "svelte/store";

const read = vi.fn();
vi.mock("./api", () => ({
  read: (...args: unknown[]) => read(...args),
  ApiError: class extends Error {},
}));

const { clearLineup, lineup, lineupError, lineupLoading, loadLineup, refreshLineupIfStale } =
  await import("./lineup");
const { epg, loadEpg, refreshEpgIfStale, resetEpg } = await import("./epg");

const LINEUP = { channels: [], blocks: [], failedPortals: [] };

describe("lineup refresh", () => {
  beforeEach(() => {
    read.mockReset();
    clearLineup();
  });

  it("does nothing until a screen has loaded the lineup", () => {
    refreshLineupIfStale(0);
    expect(read).not.toHaveBeenCalled();
  });

  it("reloads once the lineup is older than the limit, quietly", async () => {
    read.mockResolvedValue(LINEUP);
    await loadLineup();
    refreshLineupIfStale(60_000);
    expect(read).toHaveBeenCalledTimes(1); // still fresh

    let resolve: (value: unknown) => void = () => undefined;
    read.mockReturnValueOnce(new Promise((r) => (resolve = r)));
    refreshLineupIfStale(60_000, Date.now() + 60_000);
    expect(read).toHaveBeenCalledTimes(2);
    expect(get(lineupLoading)).toBe(false); // no "Loading…" over channels already shown
    resolve({ ...LINEUP, blocks: ["News"] });
    await loadLineup();
    expect(get(lineup)?.blocks).toEqual(["News"]);
  });

  it("keeps the shown lineup when a refresh fails", async () => {
    read.mockResolvedValueOnce(LINEUP).mockRejectedValueOnce(new Error("down"));
    await loadLineup();
    await loadLineup(true);
    expect(get(lineup)).toEqual(LINEUP);
    expect(get(lineupError)).toBeNull();
  });
});

describe("now/next refresh", () => {
  afterEach(() => resetEpg());

  it("reloads now/next once it's older than the limit, only if loaded", async () => {
    read.mockReset();
    refreshEpgIfStale(0);
    expect(read).not.toHaveBeenCalled();

    read.mockResolvedValue({});
    await loadEpg();
    refreshEpgIfStale(300_000);
    expect(read).toHaveBeenCalledTimes(1);
    refreshEpgIfStale(300_000, Date.now() + 300_000);
    expect(read).toHaveBeenCalledTimes(2);
    expect(get(epg)).toEqual({});
  });
});
