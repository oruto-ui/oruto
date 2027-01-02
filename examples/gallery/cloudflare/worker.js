// Static assets are served first. Only the Wasm URL needs a precompressed response.
export default {
    async fetch(request, env) {
        const url = new URL(request.url);
        if (url.pathname !== "/oruto-gallery.js.wasm") {
            return new Response("Not found", { status: 404 });
        }
        url.pathname += ".gz";
        const asset = await env.ASSETS.fetch(new Request(url, request));
        if (!asset.ok) return asset;

        const headers = new Headers(asset.headers);
        headers.set("Content-Type", "application/wasm");
        headers.set("Content-Encoding", "gzip");
        return new Response(asset.body, { status: asset.status, headers, encodeBody: "manual" });
    }
};
