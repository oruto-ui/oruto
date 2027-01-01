package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.gpu.web.WebGPUDevice;
import org.glavo.oruto.gpu.web.WebGPUTransport;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.surface.Surface;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.function.Consumer;

/// One browser-local WebGPU or WebGL2 generation, owned by the canvas.
@NotNullByDefault
final class WasmBrowserGPU implements WebGPUTransport, AutoCloseable {
    /// Canvas accepting the swapchain.
    private final WasmWindowSurface window;
    /// Browser renderer, including any pending device request.
    private final JSObject binding;
    /// Requests a full frame after loss or a skipped acquisition.
    private final Runnable redraw;
    /// Cleared as soon as negotiation completes.
    private @Nullable Consumer<@Nullable GPUDevice> pending;
    /// Negotiated queue, retained until shutdown.
    private @Nullable WebGPUDevice device;
    /// Four command bytes per Web Image array access, reused after synchronous decoding.
    private int[] words = new int[0];
    /// Latest batch handed to the browser.
    private long sent;
    /// Whether the producer needs another turn when the queue drains.
    private boolean stalled;
    /// Suppresses late completions.
    private boolean closed;

    /// Begins negotiation without blocking the browser event loop.
    WasmBrowserGPU(WasmWindowSurface window, JSObject canvas, String baseURL, String api,
                   Consumer<@Nullable GPUDevice> ready, Runnable redraw, Consumer<WasmBrowserGPU> restored) {
        this.window = window;
        this.pending = ready;
        this.redraw = redraw;
        binding = connect(canvas, JSString.of(baseURL), JSString.of(api), this::connected, this::failed,
                () -> restored.accept(this));
    }

    /// Publishes the browser's negotiated device limits and presentation format.
    private void connected(JSObject options) {
        var callback = pending;
        if (closed || callback == null) return;
        pending = null;
        var format = options.get("bgra", Boolean.class)
                ? GPUTextureFormat.BGRA8_UNORM : GPUTextureFormat.RGBA8_UNORM;
        boolean gl = options.get("api", String.class).equals("webgl2");
        device = new WebGPUDevice(this, options.get("limit", Integer.class), format, 0,
                gl ? GPUBackendKind.GLES3 : GPUBackendKind.WEBGPU, gl ? "Browser WebGL2" : "Browser WebGPU");
        callback.accept(device);
    }

    /// A failed request starts on software. Loss of a live device invalidates the visible frame.
    private void failed() {
        if (closed) return;
        var callback = pending;
        pending = null;
        close();
        if (callback != null) callback.accept(null);
        else redraw.run();
    }

    /// Restricts the queue to its original canvas.
    @Override public Surface surface() { return window; }

    /// Local uploads skip the network transport's mirror and byte-range comparisons.
    @Override public boolean incrementalUploads() { return false; }

    /// Leave at most two canvas submissions outstanding, even during continuous animation.
    @Override public boolean acquire(WebGPUDevice device) {
        stalled = sent - device.completedFence() >= 2;
        return !stalled;
    }

    /// A fence completes only when the browser queue has finished all preceding work.
    @Override public void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet) {
        if (closed || device.isLost()) throw new GPUDeviceLostException("Browser GPU generation retired");
        if (sent - device.completedFence() >= 2) throw new IllegalStateException("Browser GPU queue full");
        sent = fence;
        int count = Math.ceilDiv(packet.length, Integer.BYTES);
        if (words.length < count) words = new int[Math.max(count, words.length + words.length / 2)];
        // Web Image copies between unlike primitive arrays byte by byte. Pack four bytes per iteration.
        int i = 0;
        for (; i <= packet.length - 4; i += 4) {
            words[i / 4] = (packet[i] & 255) | (packet[i + 1] & 255) << 8
                    | (packet[i + 2] & 255) << 16 | packet[i + 3] << 24;
        }
        if (i < packet.length) {
            int tail = 0;
            for (int j = packet.length - 1; j >= i; j--) tail = (tail << 8) | (packet[j] & 255);
            words[i / 4] = tail;
        }
        if (!submit(binding, words, packet.length, () -> completed(device, fence))) {
            device.markLost();
            throw new GPUDeviceLostException("Browser GPU submission failed");
        }
    }

    /// A skipped frame must be retried even if the UI is otherwise idle.
    private void completed(WebGPUDevice device, long fence) {
        if (closed || device.isLost()) return;
        device.complete(fence);
        if (stalled && sent - device.completedFence() < 2) {
            stalled = false;
            redraw.run();
        }
    }

    /// A retired generation may be replaced by another request.
    boolean isClosed() { return closed; }

    /// Whether a device request is still outstanding.
    boolean isPending() { return pending != null; }

    /// The device and transport share a single lifetime.
    @Override public void release(WebGPUDevice device) {
        if (closed) return;
        closed = true;
        words = new int[0];
        disconnect(binding);
    }

    /// Aborts negotiation or destroys the active device and its resources.
    @Override public void close() {
        if (closed) return;
        pending = null;
        if (device != null) device.close();
        else {
            closed = true;
            disconnect(binding);
        }
    }

    /// Loads only the selected interpreter and shaders, shared with the streamed browser client.
    @JS(args = {"canvas", "root", "api", "ready", "failed", "restored"}, value = """
            const controller = new AbortController();
            const state = {controller, device: null, renderer: null, staging: null};
            const fail = error => {
                if (controller.signal.aborted) return;
                console.warn(api + " unavailable", error);
                failed();
            };
            const open = async () => {
                const gl2 = api === "webgl2";
                if (!gl2 && !navigator.gpu) throw new Error("No WebGPU adapter API");
                if (gl2 && !window.WebGL2RenderingContext) throw new Error("No WebGL2 context API");
                const base = new URL(root, document.baseURI);
                const [module, shaders] = await Promise.all([
                    import(new URL(api + ".js", base).href),
                    fetch(new URL(gl2 ? "oruto-webgl2-shaders.json" : "oruto-shaders.json", base),
                            {signal: controller.signal}).then(response => {
                        if (!response.ok) throw new Error("Shader bundle HTTP " + response.status);
                        return response.json();
                    })
                ]);
                if (controller.signal.aborted) return;
                if (gl2) {
                    canvas.addEventListener("webglcontextlost", event => {
                        event.preventDefault();
                        // Restoration invalidates all GL objects. Only signal a retry on a fresh canvas.
                        canvas.addEventListener("webglcontextrestored", () => restored(), {once: true});
                        fail(new Error("WebGL2 context lost"));
                    }, {signal: controller.signal});
                    const renderer = state.renderer = new module.WebGl2Renderer(canvas, shaders);
                    const gl = renderer.gl;
                    if (gl.isContextLost()) throw new Error("WebGL2 initialization failed");
                    return {api, limit: gl.getParameter(gl.MAX_TEXTURE_SIZE), bgra: false};
                }
                const gpu = await module.probeGpu();
                if (!gpu) throw new Error("No WebGPU adapter");
                const {device, preferredFormat} = gpu;
                if (controller.signal.aborted) {
                    device.destroy();
                    return;
                }
                state.device = device;
                device.lost.then(info => fail(info.message));
                device.addEventListener("uncapturederror", event => fail(event.error.message),
                    {signal: controller.signal});
                device.pushErrorScope("validation");
                state.renderer = new module.WebGpuRenderer(gpu, canvas, shaders);
                const error = await device.popErrorScope();
                if (error) throw new Error(error.message);
                if (controller.signal.aborted) return;
                return {api, limit: device.limits.maxTextureDimension2D, bgra: preferredFormat === "bgra8unorm"};
            };
            state.fail = fail;
            const timeout = setTimeout(() => fail(new Error(api + " startup timed out")), 10000);
            controller.signal.addEventListener("abort", () => clearTimeout(timeout), {once: true});
            open().then(options => {
                clearTimeout(timeout);
                if (options && !controller.signal.aborted) {
                    canvas.dataset.renderer = api;
                    ready(options);
                }
            }, fail);
            return state;
            """)
    private static native JSObject connect(JSObject canvas, JSString root, JSString api,
                                           Consumer<JSObject> ready, Runnable failed, Runnable restored);

    /// Submits a binary command batch without round-tripping rendered pixels through the CPU.
    @JS.Coerce
    @JS(args = {"state", "words", "length", "completed"}, value = """
            try {
                if (!state.staging || state.staging.byteLength < length) {
                    state.staging = new DataView(new ArrayBuffer(words.length * 4));
                }
                const staging = state.staging;
                let offset = 0;
                for (const word of words) {
                    staging.setInt32(offset, word, true);
                    offset += 4;
                    if (offset >= length) break;
                }
                // Omit padding from the last word. The decoder consumes the view before returning.
                const view = new DataView(staging.buffer, 0, length);
                // Promise callbacks receive an argument even when the fence resolves to undefined.
                state.renderer.batch(view).then(() => completed(), state.fail);
                return true;
            } catch (error) {
                console.warn("Browser GPU batch failed", error);
                return false;
            }
            """)
    private static native boolean submit(JSObject state, int[] words, int length, Runnable completed);

    /// Invalidates late callbacks before destroying the browser device.
    @JS(args = {"state"}, value = """
            state.controller.abort();
            try {
                state.renderer?.close();
            } finally {
                state.device?.destroy();
                state.staging = state.renderer = state.device = null;
            }
            """)
    private static native void disconnect(JSObject state);
}
