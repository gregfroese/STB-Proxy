// STB Proxy's service worker. It exists only so Chrome on Android offers to install the
// app (its install prompt still asks for a fetch handler); it caches nothing.
//
// - Page loads go straight to the network (with navigation preload, so starting this
//   worker doesn't delay them), so a new build shows on the next load. Only when the
//   server can't be reached does it answer with a short "can't reach" page, built here.
// - Everything else (the API, live streams, On Demand, the app's files) isn't touched:
//   the browser fetches it as if there were no worker, so a stopped stream still closes
//   its connection at once and frees its tuner.

const PASS_THROUGH = /^\/(api|stream|hls)\/|^\/companion\.apk$/;

self.addEventListener("install", () => {
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    (async () => {
      if (self.registration.navigationPreload) {
        await self.registration.navigationPreload.enable();
      }
      // Any cache an earlier build might have made goes; this worker never makes one.
      for (const name of await caches.keys()) await caches.delete(name);
      await self.clients.claim();
    })(),
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.mode !== "navigate" || request.method !== "GET") return;
  if (PASS_THROUGH.test(new URL(request.url).pathname)) return;
  event.respondWith(
    (async () => {
      try {
        const preloaded = await event.preloadResponse;
        if (preloaded) return preloaded;
        return await fetch(request);
      } catch {
        return unreachable();
      }
    })(),
  );
});

function unreachable() {
  const page = `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#08080b"><title>STB Proxy</title>
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#08080b;
color:#f4f4f6;font:16px system-ui,-apple-system,sans-serif;text-align:center;padding:24px;
box-sizing:border-box}p{color:rgba(244,244,246,.7)}a{display:inline-block;margin-top:8px;
padding:10px 18px;border-radius:999px;background:#3fb6ff;color:#001726;font-weight:600;
text-decoration:none}</style></head><body><div><h1>Can't reach STB Proxy</h1>
<p>Check your connection, then try again.</p><a href="">Try again</a></div></body></html>`;
  return new Response(page, {
    status: 503,
    headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" },
  });
}
