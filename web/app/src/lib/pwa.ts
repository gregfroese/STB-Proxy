// Installing the web viewer as an app ("Add to Home screen" / "Install app"). The manifest
// and icons do most of it; Chrome on Android also wants a service worker before it offers
// its install prompt. Ours (public/sw.js) caches nothing, so a new build still shows on
// the next load.

/** Whether this browser should register the service worker. */
export function wantsServiceWorker(env: {
  secure: boolean;
  supported: boolean;
  tv: boolean;
}): boolean {
  // TV browsers can't install apps; leave them exactly as they were.
  return env.secure && env.supported && !env.tv;
}

/** Registers /sw.js once the page has loaded (so it never competes with the app's start). */
export function registerServiceWorker(tv: boolean): void {
  if (
    !wantsServiceWorker({
      secure: window.isSecureContext,
      supported: "serviceWorker" in navigator,
      tv,
    })
  ) {
    return;
  }
  const register = () => {
    navigator.serviceWorker.register("/sw.js", { scope: "/" }).catch(() => undefined);
  };
  if (document.readyState === "complete") register();
  else window.addEventListener("load", register, { once: true });
}
