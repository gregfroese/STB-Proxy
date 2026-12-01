import { describe, expect, it } from "vitest";
import {
  MAX_AHEAD_SECONDS,
  channelBatches,
  gridWindow,
  guideUpdatedText,
  laterWindow,
  nowOffset,
  rowCells,
  timeSlots,
  tonightWindow,
  windowFrom,
  windowLabel,
} from "./guideGridLogic";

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

describe("paging", () => {
  const at = (h: number, m = 0, day = 29) => new Date(2026, 10, day, h, m).getTime() / 1000;
  const clock = (sec: number) => {
    const d = new Date(sec * 1000);
    return `${d.getHours()}:${String(d.getMinutes()).padStart(2, "0")}`;
  };

  it("Later starts half an hour before the shown window ends", () => {
    const now = gridWindow(at(9, 10));
    const next = laterWindow(now, at(9, 10));
    expect(next).toEqual(windowFrom(now.to - 1800));
    expect(next!.to - next!.from).toBe(12 * 3600);
  });

  it("stops paging a week ahead", () => {
    const far = windowFrom(at(9) + MAX_AHEAD_SECONDS);
    expect(laterWindow(far, at(9))).toBeNull();
  });

  it("Tonight is from 6 PM while that's still to come", () => {
    expect(tonightWindow(at(9, 10))).toEqual(windowFrom(at(18)));
    expect(tonightWindow(at(18, 5))).toBeNull();
  });

  it("labels the page by its day and start", () => {
    expect(windowLabel(null, at(9), clock)).toBe("Today");
    expect(windowLabel(windowFrom(at(18)), at(9), clock)).toBe("Tonight from 18:00");
    expect(windowLabel(windowFrom(at(14)), at(9), clock)).toBe("Today from 14:00");
    expect(windowLabel(windowFrom(at(5, 30, 30)), at(9), clock)).toBe("Tomorrow from 5:30");
    expect(windowLabel(windowFrom(at(5, 30, 31)), at(9), clock)).toMatch(/ from 5:30$/);
  });
});

describe("guideUpdatedText", () => {
  it("says how long ago the guide was loaded", () => {
    expect(guideUpdatedText(null, 1000)).toBeNull();
    expect(guideUpdatedText(1000, 1030)).toBe("Guide updated just now");
    expect(guideUpdatedText(1000, 1000 + 12 * 60 + 5)).toBe("Guide updated 12 min ago");
    expect(guideUpdatedText(1000, 1000 + 3 * 3600)).toBe("Guide updated 3 h ago");
    expect(guideUpdatedText(1000, 1000 + 3 * 86400)).toBe("Guide updated 3 days ago");
    expect(guideUpdatedText(5000, 1000)).toBe("Guide updated just now");
  });
});
