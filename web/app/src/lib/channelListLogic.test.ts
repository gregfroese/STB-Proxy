import { describe, expect, it } from "vitest";
import { SECTION_ROWS, isStarred, rowLine, section } from "./channelListLogic";
import type { LiveInfo } from "./homeLogic";
import type { Programme } from "./types";

const programme = (title: string, isNew?: boolean): Programme => ({
  title,
  start: new Date("2026-11-29T20:00:00Z"),
  stop: new Date("2026-11-29T21:00:00Z"),
  description: null,
  ...(isNew == null ? {} : { isNew }),
});

const info = (now: Programme | null, minutesLeft: number | null): LiveInfo => ({
  now,
  next: null,
  progress: 0,
  minutesLeft,
});

describe("isStarred", () => {
  it("stars the Account's favourites and a Block's", () => {
    expect(isStarred({ favourite: true, blockFavourites: [] })).toBe(true);
    expect(isStarred({ favourite: false, blockFavourites: ["Main"] })).toBe(true);
    expect(isStarred({ favourite: false, blockFavourites: [] })).toBe(false);
  });
});

describe("rowLine", () => {
  it("says what's on and the time left", () => {
    expect(rowLine(info(programme("Evening Show"), 45))).toEqual({
      isNew: false,
      text: "Evening Show · 45 min left",
    });
  });

  it("uses hours for long waits", () => {
    expect(rowLine(info(programme("Late Film"), 81)).text).toBe("Late Film · 1 h 21 min left");
  });

  it("leaves the time out when the programme has no end", () => {
    expect(rowLine(info(programme("Open Ended"), null)).text).toBe("Open Ended");
  });

  it("marks a new programme", () => {
    expect(rowLine(info(programme("Fresh Episode", true), 10)).isNew).toBe(true);
  });

  it("says when there's no guide data", () => {
    expect(rowLine(info(null, null))).toEqual({ isNew: false, text: "No guide data" });
  });
});

describe("section", () => {
  const items = ["a", "b", "c", "d", "e", "f"];

  it("shows the first rows and how many See all opens", () => {
    expect(section(items)).toEqual({ rows: ["a", "b", "c", "d"], seeAll: 6 });
    expect(SECTION_ROWS).toBe(4);
  });

  it("has no See all when every row fits", () => {
    expect(section(items.slice(0, 4))).toEqual({ rows: ["a", "b", "c", "d"], seeAll: null });
    expect(section(["a"])).toEqual({ rows: ["a"], seeAll: null });
    expect(section([])).toEqual({ rows: [], seeAll: null });
  });

  it("takes another size", () => {
    expect(section(items, 2)).toEqual({ rows: ["a", "b"], seeAll: 6 });
  });
});
