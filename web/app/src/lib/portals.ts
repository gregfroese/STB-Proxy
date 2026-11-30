// The portal filter on Live TV and On Demand, and the portal tag on every channel and title.

/** One choice of the portal filter: a portal's id and the name viewers see. */
export interface PortalOption {
  portal: string;
  name: string;
}

/** The distinct portals of these channels (or titles), in the order they first appear. */
export function portalOptions(list: { portal: string; portalName: string }[]): PortalOption[] {
  const seen = new Map<string, PortalOption>();
  for (const item of list) {
    if (!seen.has(item.portal))
      seen.set(item.portal, { portal: item.portal, name: item.portalName });
  }
  return [...seen.values()];
}

/** The saved choice if it's still one of `options` (and there's a choice to make), else null = all. */
export function chosenPortal(saved: string | null, options: PortalOption[]): string | null {
  if (saved == null || options.length < 2) return null;
  return options.some((option) => option.portal === saved) ? saved : null;
}

/** `list` kept to one portal; null keeps everything. */
export function onlyPortal<T extends { portal: string }>(list: T[], portal: string | null): T[] {
  return portal == null ? list : list.filter((item) => item.portal === portal);
}

/** A portal's name from `options`, or null. */
export function portalName(options: PortalOption[], portal: string | null): string | null {
  return options.find((option) => option.portal === portal)?.name ?? null;
}

/** A steady hue (0-359) for a portal, so its tag's dot is the same colour everywhere. */
export function portalHue(portal: string): number {
  let hash = 0;
  for (const char of portal) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  return (hash * 137) % 360;
}
