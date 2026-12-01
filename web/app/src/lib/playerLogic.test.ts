import { describe, expect, it } from "vitest";
import type { Channel, NowNext, Programme } from "./types";
import {
  LIVE_SHORTCUTS,
  QUIET_RESTART_WINDOW_MS,
  channelByNumber,
  liveKey,
  shouldQuietRestart,
  typeDigit,
  type PlaybackError,
  classifySourceError,
  epgRefreshAction,
  fullscreenStrategy,
  minuteBoundaryPassed,
  programmeBoundaryPassed,
  programmeProgress,
  resolveNowNext,
  scopeZapList,
  zapIndex,
  zapList,
  zapTarget,
  zapWithin,
  sentence,
  tunerWaitDelay,
  TUNER_WAIT_GIVE_UP_MS,
  TUNER_WAIT_RETRY_MS,
  playerLayout,
} from "./playerLogic";

const t0 = new Date("2024-01-01T12:00:00Z");
const at = (seconds: number) => new Date(t0.getTime() + seconds * 1000);

function programme(title: string, start: Date, stop: Date | null): Programme {
  return { title, start, stop, description: null };
}

describe("error classification", () => {
  it("503 is all-tuners-busy", () => {
    expect(
      classifySourceError({ isHttpResponse: true, responseCode: 503, location: null }),
    ).toEqual({ kind: "all_tuners_busy" });
  });

  it("302 is a redirect carrying its target", () => {
    expect(
      classifySourceError({
        isHttpResponse: true,
        responseCode: 302,
        location: "http://portal/stream.m3u8",
      }),
    ).toEqual({ kind: "redirect", target: "http://portal/stream.m3u8" });
  });

  it("every 3xx redirect status maps to a redirect", () => {
    for (const code of [301, 302, 303, 307, 308]) {
      expect(
        classifySourceError({ isHttpResponse: true, responseCode: code, location: null }),
      ).toEqual({ kind: "redirect", target: null });
    }
  });

  it("other http errors and plain network failures are unreachable", () => {
    for (const code of [404, 500, 200]) {
      expect(
        classifySourceError({ isHttpResponse: true, responseCode: code, location: null }),
      ).toEqual({ kind: "unreachable" });
    }
    expect(
      classifySourceError({ isHttpResponse: false, responseCode: null, location: null }),
    ).toEqual({ kind: "unreachable" });
  });
});

describe("EPG refresh decision", () => {
  it("minute boundary is crossed only when the wall-clock minute changes", () => {
    expect(minuteBoundaryPassed(at(60), t0)).toBe(true);
    expect(minuteBoundaryPassed(at(1), t0)).toBe(false);
    expect(minuteBoundaryPassed(at(30), t0)).toBe(false);
    expect(minuteBoundaryPassed(t0, t0)).toBe(false);
  });

  it("programme boundary passes at or after stop, not before, tolerating null", () => {
    const stop = at(1800);
    expect(programmeBoundaryPassed(stop, stop)).toBe(true);
    expect(programmeBoundaryPassed(at(1801), stop)).toBe(true);
    expect(programmeBoundaryPassed(at(1799), stop)).toBe(false);
    expect(programmeBoundaryPassed(t0, null)).toBe(false);
  });

  it("a programme boundary forces a refetch even mid-minute", () => {
    expect(epgRefreshAction(at(30), t0, at(30))).toBe("REFETCH");
  });

  it("a new minute recomputes, otherwise nothing", () => {
    expect(epgRefreshAction(at(61), t0, at(600))).toBe("RECOMPUTE");
    expect(epgRefreshAction(at(30), t0, at(600))).toBe("NONE");
  });
});

describe("now/next resolution", () => {
  it("a still-airing now is kept", () => {
    const stored: NowNext = {
      now: programme("A", t0, at(600)),
      next: programme("B", at(600), at(1200)),
    };
    const resolved = resolveNowNext(stored, at(300))!;
    expect(resolved.now?.title).toBe("A");
    expect(resolved.next?.title).toBe("B");
  });

  it("a null-stop now never expires", () => {
    const stored: NowNext = { now: programme("Open", t0, null), next: null };
    expect(resolveNowNext(stored, at(99999))!.now?.title).toBe("Open");
  });

  it("an ended now promotes a started next", () => {
    const stored: NowNext = {
      now: programme("A", t0, at(600)),
      next: programme("B", at(600), at(1200)),
    };
    const resolved = resolveNowNext(stored, at(700))!;
    expect(resolved.now?.title).toBe("B");
    expect(resolved.next).toBeNull();
  });

  it("an ended now with an unstarted next leaves a gap", () => {
    const stored: NowNext = {
      now: programme("A", t0, at(600)),
      next: programme("B", at(900), at(1200)),
    };
    const resolved = resolveNowNext(stored, at(700))!;
    expect(resolved.now).toBeNull();
    expect(resolved.next?.title).toBe("B");
  });

  it("no stored entry resolves to null", () => {
    expect(resolveNowNext(null, t0)).toBeNull();
  });
});

describe("progress", () => {
  it("progress is the elapsed fraction, clamped", () => {
    const p = programme("A", t0, at(600));
    expect(programmeProgress(p, at(300))).toBeCloseTo(0.5, 4);
    expect(programmeProgress(p, at(-60))).toBe(0);
    expect(programmeProgress(p, at(900))).toBe(1);
    expect(programmeProgress(programme("A", t0, null), at(300))).toBe(0);
    expect(programmeProgress(null, t0)).toBe(0);
  });
});

function channel(id: string, name: string, blocks: string[]): Channel {
  return {
    portal: "1",
    channelId: id,
    name,
    blocks,
    url: `/play/1/${id}`,
    portalName: "",
    number: null,
    logo: null,
    genre: null,
    epgId: null,
    favourite: false,
    blockFavourites: [],
  };
}

const news1 = channel("1", "BBC News", ["News"]);
const news2 = channel("2", "Sky News", ["News"]);
const news3 = channel("3", "CNN", ["News", "US"]);
const kids = channel("4", "Cartoon Network", ["Kids"]);
const channels = [news1, news2, news3, kids];

describe("channel up/down within the launch Block", () => {
  it("zap list is the launch block's channels", () => {
    expect(zapList(channels, "News")).toEqual([news1, news2, news3]);
    expect(zapList(channels, "Kids")).toEqual([kids]);
  });

  it("a multi-block channel walks the launch block", () => {
    expect(zapTarget(channels, "News", news3, 1)).toEqual(news1);
    expect(zapTarget(channels, "News", news3, -1)).toEqual(news2);
  });

  it("channel up and down wrap at both ends", () => {
    expect(zapTarget(channels, "News", news1, 1)).toEqual(news2);
    expect(zapTarget(channels, "News", news1, -1)).toEqual(news3);
  });

  it("an empty block has no zap target", () => {
    expect(zapTarget(channels, "Sports", news1, 1)).toBeNull();
    expect(zapIndex(0, 0, 1)).toBe(-1);
  });

  it("a channel outside the list steps from the first entry", () => {
    expect(zapTarget(channels, "News", kids, 1)).toEqual(news2);
  });

  it("zap index wraps in both directions", () => {
    expect(zapIndex(3, 2, 1)).toBe(0);
    expect(zapIndex(3, 0, -1)).toBe(2);
    expect(zapIndex(3, 0, 1)).toBe(1);
  });

  it("zap follows the genre group when in genre mode", () => {
    const sporty = { ...channel("9", "ESPN", []), genre: "Sports" };
    const sporty2 = { ...channel("10", "Fox Sports", []), genre: "Sports" };
    const genreChannels = [...channels, sporty, sporty2];
    expect(zapList(genreChannels, "Sports", "genres")).toEqual([sporty, sporty2]);
    expect(zapTarget(genreChannels, "Sports", sporty, 1, "genres")).toEqual(sporty2);
  });
});

describe("zap scope (ticket 07)", () => {
  it("a group scope re-derives like today", () => {
    expect(
      scopeZapList(channels, { kind: "group", block: "News", label: "News" }, "blocks", null),
    ).toEqual([news1, news2, news3]);
  });

  it("a list scope walks the given order, filtering to the lineup", () => {
    const scope = { kind: "list" as const, keys: ["1:2", "1:9", "1:1"], label: "Results" };
    expect(scopeZapList(channels, scope, "blocks", null)).toEqual([news2, news1]);
  });

  it("a list scope keeps the launched channel even when absent from the set", () => {
    const scope = { kind: "list" as const, keys: ["1:2"], label: "Results" };
    expect(scopeZapList(channels, scope, "blocks", kids)).toEqual([kids, news2]);
  });

  it("a missing token yields an empty list scope", () => {
    const scope = { kind: "list" as const, keys: [], label: "" };
    expect(scopeZapList(channels, scope, "blocks", null)).toEqual([]);
  });

  it("zapWithin steps through the whole lineup, wrapping", () => {
    expect(zapWithin(channels, kids, 1)).toEqual(news1);
    expect(zapWithin(channels, news1, -1)).toEqual(kids);
    expect(zapWithin([], news1, 1)).toBeNull();
  });
});

describe("fullscreenStrategy", () => {
  const phone =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Mobile Safari/537.36";
  const fireTvSilk =
    "Mozilla/5.0 (Linux; Android 9; AFTKA Build/PS7633) AppleWebKit/537.36 (KHTML, like Gecko) Silk/112.5.1 like Chrome/112.0 Safari/537.36";
  const fireTvWebView =
    "Mozilla/5.0 (Linux; Android 9; AFTMM Build/PS7633; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0 Mobile Safari/537.36";
  const downloader =
    "Mozilla/5.0 (Linux; Android 11; AFTKM Build/RS8185.3891N; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/150.0.7871.181 Mobile Safari/537.36";
  const desktop =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Safari/537.36";

  it("fullscreens the video element on a touch phone", () => {
    expect(fullscreenStrategy(phone, true)).toBe("video");
  });

  it("fills the page in Fire TV's Silk, even when it reports a coarse pointer", () => {
    expect(fullscreenStrategy(fireTvSilk, true)).toBe("page");
    expect(fullscreenStrategy(fireTvSilk, false)).toBe("page");
  });

  it("only fills the browser in a Fire TV app's WebView (Downloader)", () => {
    expect(fullscreenStrategy(fireTvWebView, true)).toBe("window");
    expect(fullscreenStrategy(fireTvWebView, false)).toBe("window");
    expect(fullscreenStrategy(downloader, false)).toBe("window");
  });

  it("fills the page on desktop", () => {
    expect(fullscreenStrategy(desktop, false)).toBe("page");
  });
});

describe("sentence", () => {
  it("ends STB-Proxy's reason with a full stop, once", () => {
    expect(sentence("Backup is at its limit of 3 streams")).toBe(
      "Backup is at its limit of 3 streams.",
    );
    expect(sentence("All 4 tuners are in use.")).toBe("All 4 tuners are in use.");
    expect(sentence("  ")).toBeNull();
    expect(sentence(undefined)).toBeNull();
  });
});

describe("tunerWaitDelay", () => {
  it("keeps trying every 10 s, then gives up after 3 minutes", () => {
    expect(tunerWaitDelay(0, 0)).toBe(TUNER_WAIT_RETRY_MS);
    expect(tunerWaitDelay(0, TUNER_WAIT_GIVE_UP_MS - TUNER_WAIT_RETRY_MS)).toBe(
      TUNER_WAIT_RETRY_MS,
    );
    expect(tunerWaitDelay(0, TUNER_WAIT_GIVE_UP_MS - TUNER_WAIT_RETRY_MS + 1)).toBeNull();
  });
});

describe("quiet restart", () => {
  const unreachable: PlaybackError = { kind: "unreachable" };

  it("restarts a frozen or dropped stream once", () => {
    expect(shouldQuietRestart(null, null, 1_000)).toBe(true);
    expect(shouldQuietRestart(unreachable, null, 1_000)).toBe(true);
  });

  it("doesn't restart again within the window, so it can't loop", () => {
    expect(shouldQuietRestart(null, 1_000, 1_000 + QUIET_RESTART_WINDOW_MS - 1)).toBe(false);
    expect(shouldQuietRestart(null, 1_000, 1_000 + QUIET_RESTART_WINDOW_MS)).toBe(true);
  });

  it("leaves real refusals to the error screen", () => {
    expect(shouldQuietRestart({ kind: "all_tuners_busy" }, null, 1_000)).toBe(false);
    expect(shouldQuietRestart({ kind: "redirect", target: null }, null, 1_000)).toBe(false);
  });
});

describe("live player keys", () => {
  it("maps the shortcuts", () => {
    expect(liveKey("ArrowUp", false)).toEqual({ type: "zap", by: 1 });
    expect(liveKey("PageDown", false)).toEqual({ type: "zap", by: -1 });
    expect(liveKey("m", false)).toEqual({ type: "mute" });
    expect(liveKey("F", false)).toEqual({ type: "fullscreen" });
    expect(liveKey("c", false)).toEqual({ type: "channels" });
    expect(liveKey("g", false)).toEqual({ type: "guide" });
    expect(liveKey("l", false)).toEqual({ type: "previous" });
    expect(liveKey("?", false)).toEqual({ type: "help" });
    expect(liveKey("i", false)).toEqual({ type: "info" });
    expect(liveKey("Info", false)).toEqual({ type: "info" });
    expect(liveKey("+", false)).toEqual({ type: "volume", by: 0.1 });
    expect(liveKey("-", false)).toEqual({ type: "volume", by: -0.1 });
    expect(liveKey("x", false)).toBeNull();
  });

  it("types channel numbers", () => {
    expect(liveKey("7", false)).toEqual({ type: "digit", digit: "7" });
    expect(liveKey("Enter", true)).toEqual({ type: "enter" });
    expect(liveKey("Enter", false)).toBeNull();
  });

  it("Backspace takes a digit off while typing, else goes to the previous channel", () => {
    expect(liveKey("Backspace", true)).toEqual({ type: "erase" });
    expect(liveKey("Backspace", false)).toEqual({ type: "previous" });
  });

  it("caps a typed number's length", () => {
    expect(typeDigit("", "1")).toBe("1");
    expect(typeDigit("12", "3")).toBe("123");
    expect(typeDigit("12345", "6")).toBe("12345");
  });

  it("every shortcut is on the cheat sheet", () => {
    for (const key of ["M", "F", "C", "G", "?"]) {
      expect(LIVE_SHORTCUTS.some((shortcut) => shortcut.keys.includes(key))).toBe(true);
    }
  });
});

describe("channel by number", () => {
  const numbered = (ch: Channel, number: string): Channel => ({ ...ch, number });
  const one = numbered(news1, "101");
  const two = numbered(news2, "7");
  const other = numbered(kids, "101");

  it("finds the channel, ignoring leading zeros", () => {
    expect(channelByNumber("007", [one, two], [one, two])).toBe(two);
    expect(channelByNumber("101", [one, two], [one, two])).toBe(one);
  });

  it("prefers the list being zapped, then anywhere", () => {
    expect(channelByNumber("101", [other], [one, other])).toBe(other);
    expect(channelByNumber("7", [other], [one, two, other])).toBe(two);
  });

  it("is null for no match or no number", () => {
    expect(channelByNumber("55", [one], [one, two])).toBeNull();
    expect(channelByNumber("", [one], [one])).toBeNull();
    expect(channelByNumber("000", [one], [one])).toBeNull();
  });
});

describe("playerLayout", () => {
  it("stacks the video over what's on and the channels on a phone in portrait", () => {
    expect(playerLayout(true, false)).toBe("stacked");
  });

  it("keeps the full-screen player in landscape, on wider screens and in full screen", () => {
    expect(playerLayout(false, false)).toBe("overlay");
    expect(playerLayout(true, true)).toBe("overlay");
    expect(playerLayout(false, true)).toBe("overlay");
  });
});
