const OFFLINE_HTML = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>Oruto Offline</title>
  <style>
    body { margin: 0; min-height: 100dvh; display: grid; place-items: center; padding: 1.5rem;
      font: 1rem/1.5 system-ui, sans-serif; color: #142045; background: #f3f5fa; }
    main { max-width: 28rem; text-align: center; }
    h1 { margin: 0 0 .5rem; font-size: 1.5rem; }
    p { margin: 0; color: #45516b; }
  </style>
</head>
<body>
  <main>
    <h1>Oruto host unavailable</h1>
    <p>Unable to reach the Oruto host. Retry when the server is available.</p>
  </main>
</body>
</html>
`;

self.addEventListener("install", () => {
  self.skipWaiting();
});

self.addEventListener("activate", event => {
  event.waitUntil(self.clients.claim());
});

// Never cache authenticated documents, credentials, or WebSocket upgrades.
self.addEventListener("fetch", event => {
  if (event.request.method !== "GET" || event.request.mode !== "navigate") return;
  event.respondWith(
    fetch(event.request).catch(() => new Response(OFFLINE_HTML, {
      status: 503,
      statusText: "Service Unavailable",
      headers: {
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "no-store"
      }
    }))
  );
});
