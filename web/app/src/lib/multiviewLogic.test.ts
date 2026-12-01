import { describe, expect, it } from "vitest";
import type { Channel } from "./types";
import {
  assignChannel,
  effectiveAudioSlot,
  emptyTiles,
  multiviewSnapshot,
  parseSnapshot,
  removeTile,
  restoreTiles,
  seedTile,
  swapTiles,
  tileStatus,
  visibleCount,
  visibleTiles,
  type MultiviewTile,
} from "./multiviewLogic";

function channel(id: string, name = `CH ${id}`): Channel {
  return {
    portal: "1",
    channelId: id,
    name,
    url: `/play/1/${id}`,
    portalName: "",
    number: null,
    logo: null,
    genre: null,
    epgId: null,
    blocks: [],
    favourite: false,
    blockFavourites: [],
  };
}

const a = channel("1", "BBC One");
const b = channel("2", "BBC Two");
const c = channel("3", "ITV");

function grid(...channels: (Channel | null)[]): MultiviewTile[] {
  return channels.map((ch, slot) => ({ slot, channel: ch }));
}

describe("swap", () => {
  it("exchange exchanges two tiles' channels", () => {
    const swapped = swapTiles(grid(a, b), 0, 1);
    expect(swapped[0].channel).toEqual(b);
    expect(swapped[1].channel).toEqual(a);
  });

  it("exchanges a filled and an empty tile", () => {
    const swapped = swapTiles(grid(a, null), 0, 1);
    expect(swapped[0].channel).toBeNull();
    expect(swapped[1].channel).toEqual(a);
  });

  it("swapping a tile with itself is a no-op", () => {
    const tiles = grid(a, b);
    expect(swapTiles(tiles, 0, 0)).toEqual(tiles);
  });

  it("swapping an unknown slot is a no-op", () => {
    const tiles = grid(a, b);
    expect(swapTiles(tiles, 0, 9)).toEqual(tiles);
  });
});

describe("remove / assign", () => {
  it("remove clears only the addressed slot", () => {
    const removed = removeTile(grid(a, b, c), 1);
    expect(removed[1].channel).toBeNull();
    expect(removed[0].channel).toEqual(a);
    expect(removed[2].channel).toEqual(c);
  });

  it("assign puts a channel into the addressed slot only", () => {
    const assigned = assignChannel(grid(null, b), 0, a);
    expect(assigned[0].channel).toEqual(a);
    expect(assigned[1].channel).toEqual(b);
  });
});

describe("audio source", () => {
  it("falls back to the first non-empty slot when none is requested", () => {
    expect(effectiveAudioSlot(grid(null, a, b), null)).toBe(1);
  });

  it("the requested audio slot is honoured when it has a channel", () => {
    expect(effectiveAudioSlot(grid(a, b, c), 2)).toBe(2);
  });

  it("moving audio updates the single source", () => {
    const tiles = grid(a, b, c);
    expect(effectiveAudioSlot(tiles, 0)).toBe(0);
    expect(effectiveAudioSlot(tiles, 1)).toBe(1);
  });

  it("an empty requested slot falls back to a filled one", () => {
    expect(effectiveAudioSlot(grid(a, null), 1)).toBe(0);
  });

  it("removing the audio tile falls back to the next non-empty slot", () => {
    expect(effectiveAudioSlot(removeTile(grid(a, b, c), 0), 0)).toBe(1);
  });

  it("an empty grid has no audio source", () => {
    expect(effectiveAudioSlot(grid(null, null), 0)).toBeNull();
  });
});

describe("status derivation", () => {
  it("status is empty without a channel", () => {
    expect(tileStatus({ slot: 0, channel: null }, null)).toEqual({ kind: "empty" });
  });

  it("a live 503 folds into tuner-busy", () => {
    expect(tileStatus({ slot: 0, channel: a }, { kind: "all_tuners_busy" })).toEqual({
      kind: "tuner_busy",
    });
  });

  it("a busy tile keeps STB-Proxy's reason", () => {
    expect(
      tileStatus(
        { slot: 0, channel: a },
        { kind: "all_tuners_busy", message: "Backup is at its limit of 3 streams" },
      ),
    ).toEqual({ kind: "tuner_busy", message: "Backup is at its limit of 3 streams" });
  });

  it("a non-503 error is a per-tile failure", () => {
    expect(tileStatus({ slot: 0, channel: a }, { kind: "unreachable" })).toEqual({
      kind: "failed",
      error: { kind: "unreachable" },
    });
  });

  it("a playable tile with no error is live", () => {
    expect(tileStatus({ slot: 0, channel: a }, null)).toEqual({ kind: "live" });
  });
});

describe("layouts", () => {
  it("each layout shows the right number of tiles", () => {
    const tiles = emptyTiles();
    expect(visibleCount("big")).toBe(4);
    expect(visibleCount("2x1")).toBe(2);
    expect(visibleCount("1x2")).toBe(2);
    expect(visibleCount("2x2")).toBe(4);
    expect(visibleCount("3x3")).toBe(9);
    expect(visibleTiles(tiles, "2x1")).toHaveLength(2);
    expect(visibleTiles(tiles, "1x2")).toHaveLength(2);
    expect(visibleTiles(tiles, "2x2")).toHaveLength(4);
    expect(visibleTiles(tiles, "3x3")).toHaveLength(9);
  });
});

describe("saving the grid", () => {
  it("round-trips tiles, layout and audio through a snapshot", () => {
    const tiles = assignChannel(assignChannel(emptyTiles(), 0, a), 2, c);
    const snapshot = multiviewSnapshot(tiles, "2x2", 2);
    expect(snapshot.keys.slice(0, 3)).toEqual(["1:1", null, "1:3"]);
    const parsed = parseSnapshot(JSON.parse(JSON.stringify(snapshot)));
    expect(parsed).toEqual(snapshot);
    const restored = restoreTiles(parsed!, [a, b, c]);
    expect(restored[0].channel).toBe(a);
    expect(restored[1].channel).toBeNull();
    expect(restored[2].channel).toBe(c);
    expect(restored).toHaveLength(9);
  });

  it("drops channels the lineup no longer has", () => {
    const snapshot = multiviewSnapshot(assignChannel(emptyTiles(), 0, a), "big", 0);
    expect(restoreTiles(snapshot, [b])[0].channel).toBeNull();
  });

  it("rejects something that isn't a snapshot", () => {
    expect(parseSnapshot(null)).toBeNull();
    expect(parseSnapshot("2x2")).toBeNull();
    expect(parseSnapshot({ keys: [], layout: "4x4" })).toBeNull();
    expect(parseSnapshot({ keys: "1:1", layout: "2x2" })).toBeNull();
  });

  it("cleans odd values inside a snapshot", () => {
    const parsed = parseSnapshot({
      keys: [1, "", "1:2", ...Array<null>(20).fill(null)],
      layout: "3x3",
      audio: 1.5,
    });
    expect(parsed?.keys.slice(0, 3)).toEqual([null, null, "1:2"]);
    expect(parsed?.keys).toHaveLength(9);
    expect(parsed?.audio).toBeNull();
  });
});

describe("seeding from the player", () => {
  it("puts the channel in tile 1 of an empty grid", () => {
    const seeded = seedTile(emptyTiles(), "2x2", a);
    expect(seeded.slot).toBe(0);
    expect(seeded.tiles[0].channel).toBe(a);
  });

  it("keeps the tile that already has it", () => {
    const tiles = assignChannel(assignChannel(emptyTiles(), 0, b), 3, a);
    const seeded = seedTile(tiles, "2x2", a);
    expect(seeded.slot).toBe(3);
    expect(seeded.tiles).toBe(tiles);
  });

  it("uses the first empty tile on show", () => {
    const tiles = assignChannel(assignChannel(emptyTiles(), 0, b), 1, c);
    const seeded = seedTile(tiles, "2x2", a);
    expect(seeded.slot).toBe(2);
    expect(seeded.tiles[0].channel).toBe(b);
  });

  it("replaces tile 1 when every tile on show is taken", () => {
    const tiles = assignChannel(assignChannel(emptyTiles(), 0, b), 1, c);
    const seeded = seedTile(tiles, "2x1", a);
    expect(seeded.slot).toBe(0);
    expect(seeded.tiles[0].channel).toBe(a);
  });
});
