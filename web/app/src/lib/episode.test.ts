import { get } from "svelte/store";
import { describe, expect, it } from "vitest";
import {
  brokenArt,
  episodeLabel,
  episodeLine,
  hasEpisodeInfo,
  markArtBroken,
  showArt,
} from "./episode";

describe("episodeLabel", () => {
  it("reads S and E when both numbers are known", () => {
    expect(episodeLabel({ season: 2, number: 5 })).toBe("S2 E5");
  });

  it("is empty without both numbers", () => {
    expect(episodeLabel({ season: 2 })).toBe("");
    expect(episodeLabel({ number: 5 })).toBe("");
    expect(episodeLabel({})).toBe("");
    expect(episodeLabel(null)).toBe("");
  });
});

describe("episodeLine", () => {
  it("joins the numbers and the episode title", () => {
    expect(episodeLine({ season: 24, number: 7, episodeTitle: "Lucky Shot" })).toBe(
      "S24 E7 · Lucky Shot",
    );
  });

  it("gives whichever is known", () => {
    expect(episodeLine({ episodeTitle: "Lucky Shot" })).toBe("Lucky Shot");
    expect(episodeLine({ season: 1, number: 2 })).toBe("S1 E2");
    expect(episodeLine({ episodeTitle: "  " })).toBe("");
    expect(episodeLine(undefined)).toBe("");
  });
});

describe("hasEpisodeInfo", () => {
  it("is true for a NEW airing even without numbers", () => {
    expect(hasEpisodeInfo({ isNew: true })).toBe(true);
    expect(hasEpisodeInfo({ episodeTitle: "Pilot" })).toBe(true);
    expect(hasEpisodeInfo({ showImage: "https://img.test/a.jpg" })).toBe(false);
    expect(hasEpisodeInfo(null)).toBe(false);
  });
});

describe("showArt", () => {
  it("gives the show image until it fails to load", () => {
    const p = { showImage: "https://img.test/poster.jpg" };
    expect(showArt(p, get(brokenArt))).toBe("https://img.test/poster.jpg");
    markArtBroken("https://img.test/poster.jpg");
    expect(showArt(p, get(brokenArt))).toBeNull();
  });

  it("is null without an image", () => {
    expect(showArt({}, new Set())).toBeNull();
    expect(showArt({ showImage: "" }, new Set())).toBeNull();
    expect(showArt(null, new Set())).toBeNull();
  });
});
