// Measure navigation through the last CPU upload of the first animation frame.
probe.install = () => {
    const stream = WebAssembly.instantiateStreaming;
    if (stream) WebAssembly.instantiateStreaming = function (...args) {
        probe.streaming = true;
        return stream.apply(this, args);
    };
    const put = CanvasRenderingContext2D.prototype.putImageData;
    CanvasRenderingContext2D.prototype.putImageData = function (...args) {
        put.apply(this, args);
        if (this.canvas.id !== "oruto" || probe.done) return;
        if (probe.firstFrame === undefined) queueMicrotask(() => probe.done = true);
        probe.firstFrame = performance.now();
    };
};

async function probe(canvas, context, frame) {
    while (!probe.done) await frame();
    const modules = performance.getEntriesByType("resource").filter(r => r.name.endsWith(".js.wasm"));
    if (modules.length !== 1 || !modules[0].decodedBodySize) {
        throw new Error("Expected a single measured Wasm transfer.");
    }
    const metrics = {
        streaming: Boolean(probe.streaming),
        wasmBytes: modules[0].decodedBodySize,
        firstFrameMs: Math.round(probe.firstFrame),
        jsHeapBytes: performance.memory?.usedJSHeapSize ?? null,
        width: canvas.width, height: canvas.height
    };
    await fetch("/startup", {method:"POST", body:JSON.stringify(metrics)});
}
