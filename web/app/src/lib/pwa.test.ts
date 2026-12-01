import { describe, expect, it } from "vitest";
import { wantsServiceWorker } from "./pwa";

describe("wantsServiceWorker", () => {
  it("registers on a secure page in a browser that has service workers", () => {
    expect(wantsServiceWorker({ secure: true, supported: true, tv: false })).toBe(true);
  });

  it("leaves plain-HTTP pages, browsers without them and TV browsers alone", () => {
    expect(wantsServiceWorker({ secure: false, supported: true, tv: false })).toBe(false);
    expect(wantsServiceWorker({ secure: true, supported: false, tv: false })).toBe(false);
    expect(wantsServiceWorker({ secure: true, supported: true, tv: true })).toBe(false);
  });
});
