import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import vm from "node:vm";

const swSource = readFileSync(new URL("../../../build/pwa-test-fixture/system/sw.js", import.meta.url), "utf8");

function loadWorker({ cachesImpl, fetchImpl, scope = "https://example.test/gallery/" }) {
    const handlers = new Map();
    let skipWaitingCalls = 0;
    let claimCalls = 0;
    const self = {
        registration: { scope },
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
    const context = {
        self,
        caches: cachesImpl,
        fetch: fetchImpl,
        URL,
        Response
    };
    vm.runInNewContext(swSource, context);
    return {
        handlers,
        stats: () => ({ skipWaitingCalls, claimCalls })
    };
}

function createCaches(initial = {}) {
    const stores = new Map();
    for (const [name, entries] of Object.entries(initial)) {
        stores.set(name, new Map(Object.entries(entries)));
    }
    const added = [];
    const deleted = [];
    const open = async name => {
        if (!stores.has(name)) stores.set(name, new Map());
        const store = stores.get(name);
        return {
            async addAll(urls) {
                added.push({ name, urls: [...urls] });
                for (const url of urls) store.set(url, new Response("cached:" + url));
            },
            async match(req) {
                const key = typeof req === "string" ? req : req.url;
                if (store.has(key)) return store.get(key);
                const rel = key.replace("https://example.test/gallery/", "./");
                return store.get(rel) ?? undefined;
            }
        };
    };
    return {
        stores,
        added,
        deleted,
        open,
        async keys() {
            return [...stores.keys()];
        },
        async delete(name) {
            deleted.push(name);
            return stores.delete(name);
        },
        async match(key) {
            for (const store of stores.values()) {
                if (store.has(key)) return store.get(key);
            }
            return undefined;
        }
    };
}

test("install precaches assets without calling skipWaiting automatically", async () => {
    const caches = createCaches();
    const worker = loadWorker({ cachesImpl: caches, fetchImpl: async () => new Response("net") });
    let pending;
    worker.handlers.get("install")({ waitUntil(promise) { pending = promise; } });
    await pending;
    assert.equal(worker.stats().skipWaitingCalls, 0);
    assert.equal(caches.added.length, 1);
    assert.match(caches.added[0].name, /^oruto-pwa-[0-9a-f]{12}$/);
    assert.ok(caches.added[0].urls.includes("./index.html"));
    assert.ok(caches.added[0].urls.includes("./manifest.webmanifest"));
    assert.ok(!caches.added[0].urls.includes("./sw.js"));
});

test("activate deletes stale oruto-pwa caches, preserves unrelated caches, and claims clients", async () => {
    const caches = createCaches({
        "oruto-pwa-000000000000": {},
        "other-app-v1": {}
    });
    const worker = loadWorker({ cachesImpl: caches, fetchImpl: async () => new Response("net") });
    let installDone;
    worker.handlers.get("install")({ waitUntil(promise) { installDone = promise; } });
    await installDone;
    let activateDone;
    worker.handlers.get("activate")({ waitUntil(promise) { activateDone = promise; } });
    await activateDone;
    assert.deepEqual(caches.deleted, ["oruto-pwa-000000000000"]);
    assert.ok(caches.stores.has("other-app-v1"));
    assert.equal(worker.stats().claimCalls, 1);
});

test("message SKIP_WAITING triggers skipWaiting only for the matching command", () => {
    const worker = loadWorker({ cachesImpl: createCaches(), fetchImpl: async () => new Response("net") });
    worker.handlers.get("message")({ data: { type: "OTHER" } });
    assert.equal(worker.stats().skipWaitingCalls, 0);
    worker.handlers.get("message")({ data: { type: "SKIP_WAITING" } });
    assert.equal(worker.stats().skipWaitingCalls, 1);
});

test("fetch uses network-first for navigation with offline fallback to cached index.html", async () => {
    const caches = createCaches();
    let online = true;
    const worker = loadWorker({
        cachesImpl: caches,
        fetchImpl: async () => {
            if (!online) throw new TypeError("Offline");
            return new Response("network-html", { headers: { "Content-Type": "text/html" } });
        }
    });
    let installDone;
    worker.handlers.get("install")({ waitUntil(promise) { installDone = promise; } });
    await installDone;

    let responsePromise;
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "navigate", url: "https://example.test/gallery/" },
        respondWith(promise) { responsePromise = promise; }
    });
    assert.equal(await (await responsePromise).text(), "network-html");

    online = false;
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "navigate", url: "https://example.test/gallery/" },
        respondWith(promise) { responsePromise = promise; }
    });
    assert.equal(await (await responsePromise).text(), "cached:./index.html");
});

test("fetch serves cached wasm preserving Content-Type and falls back to network on miss", async () => {
    const caches = createCaches();
    let networkCalls = 0;
    const worker = loadWorker({
        cachesImpl: caches,
        fetchImpl: async req => {
            networkCalls++;
            return new Response("net:" + req.url, { headers: { "Content-Type": "application/octet-stream" } });
        }
    });
    let installDone;
    worker.handlers.get("install")({ waitUntil(promise) { installDone = promise; } });
    await installDone;
    const [cacheName] = caches.stores.keys();
    caches.stores.get(cacheName).set(
        "https://example.test/gallery/oruto-gallery.js.wasm",
        new Response(new Uint8Array([0, 97, 115, 109]), { headers: { "Content-Type": "application/wasm" } })
    );

    let responsePromise;
    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "cors", url: "https://example.test/gallery/oruto-gallery.js.wasm" },
        respondWith(promise) { responsePromise = promise; }
    });
    const wasmResponse = await responsePromise;
    assert.equal(wasmResponse.headers.get("content-type"), "application/wasm");
    assert.equal(networkCalls, 0);

    worker.handlers.get("fetch")({
        request: { method: "GET", mode: "cors", url: "https://example.test/gallery/missing.js" },
        respondWith(promise) { responsePromise = promise; }
    });
    assert.equal(await (await responsePromise).text(), "net:https://example.test/gallery/missing.js");
    assert.equal(networkCalls, 1);
});

test("fetch ignores non-GET, cross-scope, and sw.js requests", () => {
    const worker = loadWorker({ cachesImpl: createCaches(), fetchImpl: async () => new Response("net") });
    for (const request of [
        { method: "POST", mode: "cors", url: "https://example.test/gallery/data.json" },
        { method: "GET", mode: "cors", url: "https://other.test/gallery/app.js" },
        { method: "GET", mode: "cors", url: "https://example.test/outside/app.js" },
        { method: "GET", mode: "cors", url: "https://example.test/gallery/sw.js" }
    ]) {
        let intercepted = false;
        worker.handlers.get("fetch")({
            request,
            respondWith() { intercepted = true; }
        });
        assert.equal(intercepted, false, `Should ignore ${request.method} ${request.url}`);
    }
});
