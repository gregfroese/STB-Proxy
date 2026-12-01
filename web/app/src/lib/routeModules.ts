// Every screen but Home and Login loads on first use, so the first page needs only a
// small bundle (the players' mpegts.js and hls.js come with the screens that use them).
// Once the first page is up, the rest load in the background, so later screens open
// with no wait.

import type { Component } from "svelte";
import type { RouteName } from "./router";

export type LazyRoute = Exclude<RouteName, "login" | "home" | "notfound">;

type Loader = () => Promise<{ default: Component }>;

export const ROUTE_LOADERS: Record<LazyRoute, Loader> = {
  picker: () => import("../routes/Picker.svelte"),
  player: () => import("../routes/Player.svelte"),
  multiview: () => import("../routes/Multiview.svelte"),
  guide: () => import("../routes/Guide.svelte"),
  settings: () => import("../routes/Settings.svelte"),
  ondemand: () => import("../routes/OnDemand.svelte"),
  ondemandTitle: () => import("../routes/OnDemandTitle.svelte"),
  ondemandWatch: () => import("../routes/OnDemandWatch.svelte"),
  downloads: () => import("../routes/Downloads.svelte"),
};

export function isLazyRoute(name: RouteName): name is LazyRoute {
  return name in ROUTE_LOADERS;
}

/** Loads every lazy screen when the browser is idle; `done` gets each as it arrives. */
export function prefetchRoutes(done: (name: LazyRoute, component: Component) => void): void {
  const run = () => {
    for (const name of Object.keys(ROUTE_LOADERS) as LazyRoute[]) {
      ROUTE_LOADERS[name]()
        .then((module) => done(name, module.default))
        .catch(() => undefined);
    }
  };
  const idle = (window as { requestIdleCallback?: (fn: () => void) => number }).requestIdleCallback;
  if (idle) idle(run);
  else window.setTimeout(run, 1500);
}
