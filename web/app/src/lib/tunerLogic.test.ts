import { describe, expect, it } from "vitest";
import {
  ALL_BUSY_NOTICE,
  allBusyNotice,
  channelMark,
  parseTuners,
  playingHere,
  pruneLocal,
  tunersFreeLabel,
} from "./tunerLogic";
import type { Tuners } from "./types";

const tuners = (over: Partial<Tuners> = {}): Tuners => ({
  total: 4,
  used: 2,
  free: 2,
  portals: [
    { portal: "p1", name: "Main", free: 1 },
    { portal: "p2", name: "Backup", free: 0 },
  ],
  mine: [{ portal: "p1", channelId: "12" }],
  ...over,
});

describe("parseTuners", () => {
  it("keeps a well-formed answer", () => {
    expect(parseTuners(tuners())).toEqual(tuners());
  });

  it("works out free when it's missing and never goes below nothing", () => {
    expect(parseTuners({ total: 2, used: 3 })).toEqual({
      total: 2,
      used: 3,
      free: 0,
      portals: [],
      mine: [],
    });
  });

  it("drops malformed entries and refuses an answer with no counts", () => {
    expect(parseTuners(null)).toBeNull();
    expect(parseTuners({ used: 1 })).toBeNull();
    const parsed = parseTuners({
      total: 1,
      used: 0,
      free: 1,
      portals: [{ portal: "p1", free: "x" }, { portal: "p2", free: 1 }, null],
      mine: [
        { portal: "p1", channelId: 5 },
        { portal: "p1", channelId: "5" },
      ],
    });
    expect(parsed?.portals).toEqual([{ portal: "p2", name: "p2", free: 1 }]);
    expect(parsed?.mine).toEqual([{ portal: "p1", channelId: "5" }]);
  });
});

describe("tunersFreeLabel / allBusyNotice", () => {
  it("counts the free Tuners", () => {
    expect(tunersFreeLabel(tuners())).toBe("2 of 4 tuners free");
    expect(tunersFreeLabel(tuners({ total: 1, used: 0, free: 1 }))).toBe("1 of 1 tuner free");
    expect(tunersFreeLabel(tuners({ used: 4, free: 0 }))).toBe("0 of 4 tuners free");
  });

  it("says nothing without a count", () => {
    expect(tunersFreeLabel(null)).toBeNull();
    expect(tunersFreeLabel(tuners({ total: 0, used: 0, free: 0 }))).toBeNull();
  });

  it("raises the notice only when every Tuner is taken", () => {
    expect(allBusyNotice(tuners())).toBeNull();
    expect(allBusyNotice(tuners({ used: 4, free: 0 }))).toBe(ALL_BUSY_NOTICE);
    expect(allBusyNotice(null)).toBeNull();
  });
});

describe("local plays", () => {
  it("counts a stream while it plays and for a while after", () => {
    const local = { "p1:1": Infinity, "p1:2": 1000 };
    expect(playingHere(local, "p1:1", 5000)).toBe(true);
    expect(playingHere(local, "p1:2", 999)).toBe(true);
    expect(playingHere(local, "p1:2", 1000)).toBe(false);
    expect(playingHere(local, "p1:3", 0)).toBe(false);
    expect(pruneLocal(local, 2000)).toEqual({ "p1:1": Infinity });
  });
});

describe("channelMark", () => {
  const ch = (portal: string, channelId: string) => ({ portal, channelId });

  it("marks a channel this login plays elsewhere", () => {
    expect(channelMark(tuners(), ch("p1", "12"), {}, 0)).toEqual({
      kind: "elsewhere",
      text: "Playing on another screen",
    });
  });

  it("doesn't mark the channel this tab plays itself", () => {
    expect(channelMark(tuners(), ch("p1", "12"), { "p1:12": Infinity }, 0)).toBeNull();
  });

  it("names a portal with no room while Tuners are free", () => {
    expect(channelMark(tuners(), ch("p2", "3"), {}, 0)).toEqual({
      kind: "full",
      text: "Backup is full",
    });
    expect(channelMark(tuners(), ch("p1", "3"), {}, 0)).toBeNull();
  });

  it("when every Tuner is taken, marks only this login's own channels", () => {
    const busy = tuners({ used: 4, free: 0 });
    expect(channelMark(busy, ch("p2", "3"), {}, 0)).toBeNull();
    expect(channelMark(busy, ch("p1", "3"), {}, 0)).toBeNull();
    expect(channelMark(busy, ch("p1", "12"), {}, 0)?.kind).toBe("elsewhere");
  });

  it("says nothing before the counts arrive", () => {
    expect(channelMark(null, ch("p1", "12"), {}, 0)).toBeNull();
  });
});
