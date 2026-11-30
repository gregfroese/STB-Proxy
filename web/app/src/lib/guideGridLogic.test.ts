import { describe, expect, it } from "vitest";
import { channelBatches, gridWindow, nowOffset, rowCells, timeSlots } from "./guideGridLogic";

const prog = (start: number, stop: number, title = "P") => ({ start, stop, title, desc: "" });

describe("gridWindow", () => {
  it("starts on the half hour before the last one", () => {
    // 20:10 → 19:30
    const now = Date.UTC(2026, 10, 29, 20, 10) / 1000;
    const window = gridWindow(now, 6);
    expect(window.from).toBe(Date.UTC(2026, 10, 29, 19, 30) / 1000);
    expect(window.to - window.from).toBe(6 * 3600);
  });

  it("lists a slot every half hour", () => {
    expect(timeSlots({ from: 0, to: 7200 })).toEqual([0, 1800, 3600, 5400]);
  });
});

describe("rowCells", () => {
  const window = { from: 3600, to: 3600 * 4 };

  it("clips programmes to the window and measures in minutes", () => {
    const cells = rowCells(
      [prog(0, 7200, "Long"), prog(7200, 9000), prog(9000, 99999, "Late")],
      window,
    );
    expect(cells.map((c) => [c.programme.title, c.offset, c.span])).toEqual([
      ["Long", 0, 60],
      ["P", 60, 30],
      ["Late", 90, 90],
    ]);
  });

  it("drops programmes outside the window and trims overlaps", () => {
    const cells = rowCells(
      [prog(0, 3600, "Before"), prog(3600, 5400, "A"), prog(5000, 7200, "B")],
      window,
    );
    expect(cells.map((c) => [c.programme.title, c.offset, c.span])).toEqual([
      ["A", 0, 30],
      ["B", 30, 30],
    ]);
  });
});

describe("channelBatches", () => {
  it("joins portal:channelId keys in batches", () => {
    const channels = [1, 2, 3].map((n) => ({ portal: "p", channelId: String(n) }));
    expect(channelBatches(channels, 2)).toEqual(["p:1,p:2", "p:3"]);
    expect(channelBatches([], 2)).toEqual([]);
  });
});

describe("nowOffset", () => {
  it("is minutes into the window, or null outside it", () => {
    expect(nowOffset(3600 + 600, { from: 3600, to: 7200 })).toBe(10);
    expect(nowOffset(100, { from: 3600, to: 7200 })).toBeNull();
  });
});
