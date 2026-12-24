package cloud.oruto.platform.web;

import cloud.oruto.platform.web.internal.net.Connection;
import cloud.oruto.shader.ui.OrutoUiShaders;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.surface.RemoteGpuCapability;
import cloud.oruto.spi.surface.SurfaceLifecycleState;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One ordered GPU stream for a mirrored canvas. Membership changes rebuild the device.
@NotNullByDefault
final class WebGpuSession implements RemoteGpuCapability {
    /// A zero limit denotes raster or negotiation in progress.
    @NotNullByDefault
    private static final class Viewer {
        /// Device limit in physical pixels.
        int limit;
        /// Preferred presentation format.
        GpuTextureFormat format = GpuTextureFormat.BGRA8_UNORM;
        /// Highest completed submission for this connection.
        long completed;
    }

    /// Canvas that owns this stream.
    final WebSurface surface;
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
        String init = Wire.message("gpu_init", surface.id, "wgsl", OrutoUiShaders.wgslSource(),
                "entryNames", names, "bindings", bindings);
        synchronized (this) {
            if (!isRemoteGpuReady() || peers.isEmpty()) throw new GpuDeviceLostException("Browser GPU disconnected");
            if (active != null) throw new IllegalStateException("Canvas already has a GPU device");
            var device = new WebGpuDevice(this, limit, peers.values().iterator().next().format, sent);
            surface.frames.gpuActive(true);
            active = device;
            for (var peer : peers.entrySet()) {
                peer.getValue().completed = sent;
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
            if (!surface.host.config.webGpuEnabled()) return true;
            int requested = wire.number("maxTextureDimension", 8192).intValue();
            int size = wire.flag("webgpu") && requested >= 2048 ? Math.min(requested, 16384) : 0;
            var format = wire.text("preferredFormat", "").equals("rgba8unorm")
                    ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
            synchronized (this) {
                var viewer = peers.get(peer);
                if (viewer == null || viewer.limit == size && viewer.format == format) return true;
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
            active.completed = peers.values().stream().mapToLong(v -> v.completed).min().orElseThrow();
            if (!stalled || sent - active.completed >= 2) return true;
            stalled = false;
        }
        if (listener != null) listener.run();
        return true;
    }

    /// Never waits for network completion on the producer thread.
    synchronized boolean acquire(WebGpuDevice device) {
        device.check();
        stalled = sent - device.completed >= 2;
        return !stalled;
    }

    /// Serializes submissions and resets even across renderer and platform threads.
    synchronized void send(WebGpuDevice device, long fence, byte @Unmodifiable [] packet) {
        device.check();
        if (sent - device.completed >= 2) throw new IllegalStateException("Remote GPU queue full");
        sent = fence;
        for (var peer : peers.keySet()) peer.binary(packet);
    }

    /// Avoid retrying the same unsupported atlas on every repaint until capabilities change.
    synchronized void unsupported(WebGpuDevice device) {
        if (active != device) return;
        limit = 0;
        for (var viewer : peers.values()) viewer.limit = 0;
        reset();
        surface.host.loop.post(() -> {
            if (listener != null) listener.run();
        });
    }

    /// A stale renderer must never reset its replacement.
    synchronized void release(WebGpuDevice device) {
        if (active == device) reset();
    }

    /// Retires all browser handles as a single generation.
    synchronized void reset() {
        if (active == null) return;
        active.lost = true;
        active = null;
        stalled = false;
        var packet = ByteBuffer.allocate(22).put((byte) 2).putLong(surface.id).putLong(0)
                .putInt(1).put((byte) 12).array();
        for (var peer : peers.keySet()) peer.binary(packet);
        surface.frames.gpuActive(false);
    }
}
