package org.glavo.oruto.platform.web;

import org.glavo.oruto.gpu.web.WebGpuDevice;
import org.glavo.oruto.gpu.web.WebGpuTransport;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One ordered GPU stream for a mirrored canvas. Membership changes rebuild the device.
@NotNullByDefault
final class WebGpuSession implements RemoteGpuCapability, WebGpuTransport {
    /// A zero limit denotes raster or negotiation in progress.
    @NotNullByDefault
    private static final class Viewer {
        /// Negotiated remote GPU API (`"webgpu"`, `"webgl2"`, or `""` for raster).
        String gpuApi = "";
        /// Device limit in physical pixels.
        int limit;
        /// Preferred presentation format.
        GpuTextureFormat format = GpuTextureFormat.BGRA8_UNORM;
        /// Highest completed submission for this connection.
        long completed;
    }

    /// Canvas that owns this stream.
    private final WebSurface surface;
    /// Protected by the session monitor, including render-thread broadcasts.
    private final Map<Connection, Viewer> peers = new HashMap<>();
    /// Application repaint hook, platform thread only.
    private @Nullable Runnable listener;
    /// Exclusive live generation.
    private volatile @Nullable WebGpuDevice active;
    /// Effective negotiated limit, zero for raster.
    private volatile int limit;
    /// Monotonic across reconnects to reject stale acknowledgements.
    private long sent;
    /// Whether the producer skipped a frame due to queue saturation.
    private boolean stalled;

    /// Defers all shader work until a device is actually requested.
    WebGpuSession(WebSurface surface) { this.surface = surface; }

    /// Canvas served by this transport.
    @Override public WebSurface surface() { return surface; }

    /// Reports whether presentation has switched from PNG.
    boolean streaming() { return active != null; }

    /// All viewers must support the protocol before promoting the canvas.
    @Override public boolean isRemoteGpuReady() {
        var size = surface.metrics().physicalSize();
        return limit > 0 && Math.max(size.width(), size.height()) <= limit
                && surface.lifecycleState() == SurfaceLifecycleState.ACTIVE;
    }

    /// The returned factory may be used by a dedicated presentation thread.
    @Override public @Nullable GpuHal createRemoteGpuHal() {
        return isRemoteGpuReady() ? this::create : null;
    }

    /// Installs the platform-side invalidation hook.
    @Override public void setRemoteGpuStateListener(@Nullable Runnable callback) {
        surface.host.check();
        listener = callback;
    }

    /// Compiles outside the monitor so the event loop can still remove clients.
    private WebGpuDevice create() {
        var entries = OrutoUiShaders.compileBundle().entries();
        var names = new ArrayList<String>();
        for (var kind : GpuPipelineKind.values()) {
            if (kind == GpuPipelineKind.GLYPH_LCD) continue;
            String suffix = kind.name().toLowerCase(Locale.ROOT);
            names.add(entries.get("vs_" + suffix).name());
            names.add(entries.get("ps_" + suffix).name());
        }
        var bindings = entries.get(names.getFirst()).bindings().stream()
                .map(b -> Map.of("name", b.name(), "set", b.set(), "binding", b.binding(), "kind", b.kind().name()))
                .toList();
        boolean needWebGpu;
        boolean needWebGl2;
        synchronized (this) {
            needWebGpu = peers.values().stream().anyMatch(v -> v.gpuApi.equals("webgpu"));
            needWebGl2 = peers.values().stream().anyMatch(v -> v.gpuApi.equals("webgl2"));
        }
        @Nullable String wgslInit = needWebGpu
                ? Wire.message("gpu_init", surface.id, "api", "webgpu", "wgsl", OrutoUiShaders.wgslSource(),
                        "wgsl3d", Oruto3dShaders.wgslSource(),
                        "entryNames", names, "bindings", bindings)
                : null;
        @Nullable String esslInit = null;
        if (needWebGl2) {
            var essl = new LinkedHashMap<String, String>(names.size());
            for (String entryName : names) {
                essl.put(entryName, OrutoUiShaders.essl300Source(entryName));
            }
            var essl3d = new LinkedHashMap<String, String>(4);
            for (String entry3d : List.of(Oruto3dShaders.VS_LIT, Oruto3dShaders.FS_LIT,
                    Oruto3dShaders.VS_UNLIT, Oruto3dShaders.FS_UNLIT)) {
                essl3d.put(entry3d, Oruto3dShaders.essl300Source(entry3d));
            }
            esslInit = Wire.message("gpu_init", surface.id, "api", "webgl2", "essl", essl,
                    "essl3d", essl3d, "entryNames", names, "bindings", bindings);
        }
        synchronized (this) {
            if (!isRemoteGpuReady() || peers.isEmpty()) throw new GpuDeviceLostException("Browser GPU disconnected");
            if (active != null) throw new IllegalStateException("Canvas already has a GPU device");
            boolean hasWebGpu = peers.values().stream().anyMatch(v -> v.gpuApi.equals("webgpu"));
            boolean hasWebGl2 = peers.values().stream().anyMatch(v -> v.gpuApi.equals("webgl2"));
            if ((hasWebGpu && wgslInit == null) || (hasWebGl2 && esslInit == null)) {
                throw new GpuDeviceLostException("Browser GPU capabilities changed during initialization");
            }
            var format = hasWebGl2 ? GpuTextureFormat.RGBA8_UNORM : peers.values().iterator().next().format;
            var backendKind = hasWebGl2 && !hasWebGpu ? GpuBackendKind.GLES3 : GpuBackendKind.WEBGPU;
            var label = hasWebGpu && hasWebGl2 ? "Browser WebGPU+WebGL2"
                    : hasWebGl2 ? "Browser WebGL2" : "Browser WebGPU";
            var device = new WebGpuDevice(this, limit, format, sent, backendKind, label);
            surface.frames.gpuActive(true);
            active = device;
            for (var peer : peers.entrySet()) {
                var viewer = peer.getValue();
                viewer.completed = sent;
                String init = viewer.gpuApi.equals("webgl2")
                        ? Objects.requireNonNull(esslInit)
                        : Objects.requireNonNull(wgslInit);
                peer.getKey().text(init);
            }
            return device;
        }
    }

    /// Adds an unnegotiated viewer before sending any retained image.
    void join(Connection peer) {
        synchronized (this) {
            reset();
            peers.put(peer, new Viewer());
            if (limit == 0) return;
            limit = 0;
        }
        if (listener != null) listener.run();
    }

    /// Remaining viewers can promote again after the last raster viewer leaves.
    void leave(Connection peer) {
        synchronized (this) {
            peers.remove(peer);
            reset();
        }
        negotiate();
    }

    /// Invalidates the old generation before publishing a new effective limit.
    private void negotiate() {
        synchronized (this) {
            int next = peers.values().stream().mapToInt(v -> v.limit).min().orElse(0);
            if (limit == 0 && next == 0) return;
            reset();
            limit = next;
        }
        if (listener != null) listener.run();
    }

    /// Only the slowest viewer advances the shared retirement fence.
    boolean receive(Connection peer, Wire wire) {
        if (wire.type().equals("client_caps")) {
            boolean allowGpu = surface.host.config.webGpuEnabled();
            boolean allowGl2 = surface.host.config.webGl2Enabled();
            if (!allowGpu && !allowGl2) return true;
            String api;
            if (wire.fields().containsKey("gpuApi")) {
                api = wire.text("gpuApi", "");
            } else if (wire.flag("webgpu")) {
                api = "webgpu";
            } else if (wire.flag("webgl2")) {
                api = "webgl2";
            } else {
                api = "";
            }
            boolean allowed = (api.equals("webgpu") && allowGpu) || (api.equals("webgl2") && allowGl2);
            int requested = wire.number("maxTextureDimension", 8192).intValue();
            int size = allowed && requested >= 2048 ? Math.min(requested, 16384) : 0;
            String normalizedApi = size > 0 ? api : "";
            var format = normalizedApi.equals("webgl2") || wire.text("preferredFormat", "").equals("rgba8unorm")
                    ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
            synchronized (this) {
                var viewer = peers.get(peer);
                if (viewer == null || (viewer.limit == size && viewer.format == format
                        && viewer.gpuApi.equals(normalizedApi))) return true;
                viewer.gpuApi = normalizedApi;
                viewer.limit = size;
                viewer.format = format;
            }
            negotiate();
            return true;
        }
        if (!wire.type().equals("gpu_ack")) return false;
        long fence = wire.number("fenceId", 0).longValue();
        synchronized (this) {
            var viewer = peers.get(peer);
            if (viewer == null || active == null || fence <= viewer.completed || fence > sent) return true;
            viewer.completed = fence;
            active.complete(peers.values().stream().mapToLong(v -> v.completed).min().orElseThrow());
            if (!stalled || sent - active.completedFence() >= 2) return true;
            stalled = false;
        }
        if (listener != null) listener.run();
        return true;
    }

    /// Rejects a reset that raced with acquisition or submission.
    private void requireActive(WebGpuDevice device) {
        if (active != device || device.isLost()) throw new GpuDeviceLostException("Browser GPU generation retired");
    }

    /// Never waits for network completion on the producer thread.
    @Override public synchronized boolean acquire(WebGpuDevice device) {
        requireActive(device);
        stalled = sent - device.completedFence() >= 2;
        return !stalled;
    }

    /// Serializes submissions and resets even across renderer and platform threads.
    @Override public synchronized void send(WebGpuDevice device, long fence, byte @Unmodifiable [] packet) {
        requireActive(device);
        if (sent - device.completedFence() >= 2) throw new IllegalStateException("Remote GPU queue full");
        sent = fence;
        for (var peer : peers.keySet()) peer.binary(packet);
    }

    /// Avoid retrying the same unsupported atlas on every repaint until capabilities change.
    @Override public synchronized void unsupported(WebGpuDevice device) {
        if (active != device) return;
        limit = 0;
        for (var viewer : peers.values()) viewer.limit = 0;
        reset();
        surface.host.loop.post(() -> {
            if (listener != null) listener.run();
        });
    }

    /// A stale renderer must never reset its replacement.
    @Override public synchronized void release(WebGpuDevice device) {
        if (active == device) reset();
    }

    /// Retires all browser handles as a single generation.
    synchronized void reset() {
        if (active == null) return;
        active.markLost();
        active = null;
        stalled = false;
        var packet = ByteBuffer.allocate(22).put((byte) 2).putLong(surface.id).putLong(0)
                .putInt(1).put((byte) 12).array();
        for (var peer : peers.keySet()) peer.binary(packet);
        surface.frames.gpuActive(false);
    }
}
