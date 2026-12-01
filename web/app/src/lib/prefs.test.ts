import { beforeEach, describe, expect, it, vi } from "vitest";
import { get } from "svelte/store";

const storage = new Map<string, string>();
vi.stubGlobal("localStorage", {
  getItem: (key: string) => storage.get(key) ?? null,
  setItem: (key: string, value: string) => void storage.set(key, value),
  removeItem: (key: string) => void storage.delete(key),
});

const { forgetRecentAccount, recentChannelKeys, recentStorageKey, useRecentFor } =
  await import("./prefs");

describe("Recent channels per Account", () => {
  beforeEach(() => {
    forgetRecentAccount();
    storage.clear();
  });

  it("keeps each Account's list apart", () => {
    useRecentFor("katie");
    recentChannelKeys.set(["1:9"]);
    useRecentFor("sam");
    expect(get(recentChannelKeys)).toEqual([]);
    recentChannelKeys.set(["2:5"]);
    useRecentFor("katie");
    expect(get(recentChannelKeys)).toEqual(["1:9"]);
    expect(JSON.parse(storage.get(recentStorageKey("sam")) ?? "[]")).toEqual(["2:5"]);
  });

  it("hands the old shared list to the first Account that signs in, once", () => {
    storage.set("stbproxy.recentChannels", JSON.stringify(["1:9", "1:7"]));
    useRecentFor("katie");
    expect(get(recentChannelKeys)).toEqual(["1:9", "1:7"]);
    expect(storage.has("stbproxy.recentChannels")).toBe(false);
    useRecentFor("sam");
    expect(get(recentChannelKeys)).toEqual([]);
  });

  it("shows and saves nothing while signed out", () => {
    useRecentFor("katie");
    recentChannelKeys.set(["1:9"]);
    forgetRecentAccount();
    expect(get(recentChannelKeys)).toEqual([]);
    recentChannelKeys.set(["3:3"]);
    expect(JSON.parse(storage.get(recentStorageKey("katie")) ?? "[]")).toEqual(["1:9"]);
  });
});
