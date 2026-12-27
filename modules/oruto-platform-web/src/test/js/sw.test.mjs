import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import vm from "node:vm";

const swSource = readFileSync(
    new URL("../../main/resources/org/glavo/oruto/platform/web/client/sw.js", import.meta.url),
    "utf8"
);

function loadWorker(fetchImpl) {
    const handlers = new Map();
    let skipWaitingCalls = 0;
    let claimCalls = 0;
    let cacheAccesses = 0;
    const self = {
        clients: {
            async claim() {
                claimCalls++;
            }
        },
        skipWaiting() {
            skipWaitingCalls++;
        },
        addEventListener(type, fn) {
            handlers.set(type, fn);
        }
    };
    const caches = new Proxy({}, {
        get() {
            cacheAccesses++;
            throw new Error("JVM Web Service Worker must never access caches");
        }
    });
    vm.runInNewContext(swSource, { self, caches, fetch: fetchImpl, Response });
    return {
        handlers,
        stats: () => ({ skipWaitingCalls, claimCalls, cacheAccesses })
    };
}

test("install activates immediately and activate claims clients without using caches", async () => {
    const worker = loadWorker(async () => new Response("ok"));
    worker.handlers.get("install")({});
    let pending;
    worker.handlers.get("activate")({ waitUntil(promise) { pending = promise; } });
    await pending;
    assert.deepEqual(worker.stats(), { skipWaitingCalls: 1, claimCalls: 1, cacheAccesses: 0 });
});

test("fetch passes through online 200 and 401 navigations and ignores non-navigation requests", async () => {
    let nextResponse = new Response("ok", { status: 200 });
    const worker = loadWorker(async () => nextResponse);

    let intercepted;
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "navigate", url: "https://example.test/" },
        respondWith(promise) { intercepted = promise; }
    });
    assert.equal((await intercepted).status, 200);

    nextResponse = new Response("unauthorized", { status: 401 });
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "navigate", url: "https://example.test/index.html" },
        respondWith(promise) { intercepted = promise; }
    });
    assert.equal((await intercepted).status, 401);

    for (const request of [
        { method: "GET", mode: "cors", url: "https://example.test/ws" },
        { method: "GET", mode: "cors", url: "https://example.test/app.js" },
        { method: "POST", mode: "navigate", url: "https://example.test/" }
    ]) {
        let handled = false;
        worker.handlers.get("fetch")({ request, respondWith() { handled = true; } });
        assert.equal(handled, false);
    }
    assert.equal(worker.stats().cacheAccesses, 0);
});

test("fetch returns a 503 offline HTML fallback only on network failure", async () => {
    const worker = loadWorker(async () => {
        throw new TypeError("Network unreachable");
    });
    let intercepted;
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "navigate", url: "https://example.test/" },
        respondWith(promise) { intercepted = promise; }
    });
    const response = await intercepted;
    assert.equal(response.status, 503);
    assert.equal(response.headers.get("content-type"), "text/html; charset=utf-8");
    assert.equal(response.headers.get("cache-control"), "no-store");
    assert.match(await response.text(), /Unable to reach the Oruto host\. Retry when the server is available\./);
    assert.equal(worker.stats().cacheAccesses, 0);
});
