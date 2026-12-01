import { describe, expect, it } from "vitest";
import {
  failedPortalsNotice,
  shownPortalNotice,
  featuredChannel,
  liveInfo,
  minutesLeftLabel,
  pushRecent,
  recentChannels,
  withoutRecent,
} from "./homeLogic";
import type { Channel, Epg, Programme } from "./types";

const NOW = new Date("2026-11-29T20:00:00Z");
const at = (minutes: number) => new Date(NOW.getTime() + minutes * 60000);
const prog = (title: string, from: number, to: number | null): Programme => ({
  title,
  start: at(from),
  stop: to == null ? null : at(to),
  description: null,
});

function channel(id: string, favourite = false, epgId: string | null = `e${id}`): Channel {
  return {
    portal: "1",
    portalName: "",
    channelId: id,
    name: `Ch ${id}`,
    number: id,
    logo: null,
    genre: null,
    epgId,
    blocks: [],
    favourite,
    blockFavourites: [],
    url: "",
  };
}

describe("liveInfo", () => {
  it("reports progress and minutes left of the programme on now", () => {
    const epg: Epg = { e1: { now: prog("A", -30, 30), next: prog("B", 30, 60) } };
    const info = liveInfo(channel("1"), epg, NOW);
    expect(info.now?.title).toBe("A");
    expect(info.next?.title).toBe("B");
    expect(info.progress).toBeCloseTo(0.5);
    expect(info.minutesLeft).toBe(30);
  });

  it("moves on to next when the stored now has ended", () => {
    const epg: Epg = { e1: { now: prog("A", -60, -5), next: prog("B", -5, 25) } };
    const info = liveInfo(channel("1"), epg, NOW);
    expect(info.now?.title).toBe("B");
    expect(info.next).toBeNull();
  });

  it("has nothing on now without guide data or before the first programme", () => {
    expect(liveInfo(channel("1", false, null), {}, NOW).now).toBeNull();
    const later: Epg = { e1: { now: prog("Soon", 10, 40), next: null } };
    const info = liveInfo(channel("1"), later, NOW);
    expect(info.now).toBeNull();
    expect(info.next?.title).toBe("Soon");
  });

  it("has no minutes left without a stop time", () => {
    const epg: Epg = { e1: { now: prog("Open", -10, null), next: null } };
    expect(liveInfo(channel("1"), epg, NOW).minutesLeft).toBeNull();
  });
});

describe("minutesLeftLabel", () => {
  it("speaks in minutes, then hours", () => {
    expect(minutesLeftLabel(null)).toBe("");
    expect(minutesLeftLabel(45)).toBe("45 min left");
    expect(minutesLeftLabel(60)).toBe("1 h left");
    expect(minutesLeftLabel(80)).toBe("1 h 20 min left");
  });
});

describe("featuredChannel", () => {
  const epg: Epg = {
    e1: { now: prog("Ending", -50, 5), next: null },
    e2: { now: prog("Long", -10, 90), next: null },
    e3: { now: prog("Mid", -10, 40), next: null },
  };

  it("prefers a favourite with room left", () => {
    const channels = [channel("1", true), channel("2"), channel("3", true)];
    expect(featuredChannel(channels, [], epg, NOW)?.channelId).toBe("3");
  });

  it("takes a favourite that is ending over nothing", () => {
    const channels = [channel("1", true), channel("2")];
    expect(featuredChannel(channels, [], epg, NOW)?.channelId).toBe("1");
  });

  it("falls back to recent channels, then any channel", () => {
    const channels = [channel("1"), channel("2"), channel("3")];
    expect(featuredChannel(channels, ["1:3"], epg, NOW)?.channelId).toBe("3");
    expect(featuredChannel(channels, [], epg, NOW)?.channelId).toBe("2");
  });

  it("is null when nothing has guide data", () => {
    expect(featuredChannel([channel("9")], [], epg, NOW)).toBeNull();
  });
});

describe("recent channels", () => {
  it("removes one key and keeps the rest in order", () => {
    expect(withoutRecent(["a", "b", "c"], "b")).toEqual(["a", "c"]);
    expect(withoutRecent(["a"], "z")).toEqual(["a"]);
    expect(withoutRecent([], "a")).toEqual([]);
  });

  it("moves a key to the front without duplicates and caps the list", () => {
    expect(pushRecent(["a", "b", "c"], "b")).toEqual(["b", "a", "c"]);
    expect(pushRecent(["a", "b"], "c", 2)).toEqual(["c", "a"]);
  });

  it("maps keys to channels in order, dropping unknown ones", () => {
    const channels = [channel("1"), channel("2")];
    expect(recentChannels(channels, ["1:2", "1:9", "1:1"]).map((c) => c.channelId)).toEqual([
      "2",
      "1",
    ]);
  });
});

describe("failedPortalsNotice", () => {
  it("is null when every portal answered", () => {
    expect(failedPortalsNotice([])).toBeNull();
    expect(failedPortalsNotice(undefined)).toBeNull();
    expect(failedPortalsNotice(["  "])).toBeNull();
  });

  it("names one portal", () => {
    expect(failedPortalsNotice(["Alpha"])).toBe(
      "Alpha isn't answering, so its channels are missing for now.",
    );
  });

  it("lists several, once each", () => {
    expect(failedPortalsNotice(["Alpha", "Beta", "Alpha", "Gamma"])).toBe(
      "Alpha, Beta and Gamma aren't answering, so their channels are missing for now.",
    );
  });

  it("stays hidden once closed, until the list changes", () => {
    const text = failedPortalsNotice(["Alpha"]);
    expect(shownPortalNotice(text, null)).toBe(text);
    expect(shownPortalNotice(text, text)).toBeNull();
    expect(shownPortalNotice(failedPortalsNotice(["Alpha", "Beta"]), text)).not.toBeNull();
    expect(shownPortalNotice(null, text)).toBeNull();
  });
});
