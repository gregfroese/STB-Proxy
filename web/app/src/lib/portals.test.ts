import { describe, expect, it } from "vitest";
import { chosenPortal, onlyPortal, portalHue, portalName, portalOptions } from "./portals";

const a = { portal: "p1", portalName: "Main" };
const b = { portal: "p2", portalName: "Backup" };

describe("portalOptions", () => {
  it("lists each portal once, in first-seen order", () => {
    expect(portalOptions([b, a, b, a])).toEqual([
      { portal: "p2", name: "Backup" },
      { portal: "p1", name: "Main" },
    ]);
  });
});

describe("chosenPortal", () => {
  const options = portalOptions([a, b]);
  it("keeps a saved portal that still exists", () => {
    expect(chosenPortal("p2", options)).toBe("p2");
  });
  it("falls back to all for a portal that's gone, nothing saved, or a single portal", () => {
    expect(chosenPortal("p9", options)).toBeNull();
    expect(chosenPortal(null, options)).toBeNull();
    expect(chosenPortal("p1", portalOptions([a]))).toBeNull();
  });
});

describe("onlyPortal", () => {
  it("keeps one portal's items, or all for null", () => {
    expect(onlyPortal([a, b, a], "p1")).toEqual([a, a]);
    expect(onlyPortal([a, b], null)).toEqual([a, b]);
  });
});

describe("portalName", () => {
  it("names a portal, or null", () => {
    expect(portalName(portalOptions([a, b]), "p2")).toBe("Backup");
    expect(portalName(portalOptions([a, b]), null)).toBeNull();
  });
});

describe("portalHue", () => {
  it("is steady and in range", () => {
    expect(portalHue("p1")).toBe(portalHue("p1"));
    expect(portalHue("p1")).not.toBe(portalHue("p2"));
    expect(portalHue("anything")).toBeGreaterThanOrEqual(0);
    expect(portalHue("anything")).toBeLessThan(360);
  });
});
