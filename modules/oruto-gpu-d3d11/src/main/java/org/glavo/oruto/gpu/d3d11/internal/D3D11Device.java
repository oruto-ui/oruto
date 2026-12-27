package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.output.SharedTextureDescriptor;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One immediate context. Serialize all calls, including destruction, on the rendering thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class D3D11Device implements GpuDevice, GpuReadbackCapability, SharedTextureExportCapability, SharedTextureImportCapability {
    /// One immediate encoder for the lifetime of the device.
    private @Nullable Encoder reusable;
    /// Short native call arguments, never retained by D3D.
    final MemorySegment scratch = Arena.ofAuto().allocate(32, 8);
    /// Upload storage reused across synchronous transfers.
    private Arena staging = Arena.ofShared();
    /// Current transfer capacity.
    private MemorySegment upload = MemorySegment.NULL;

    /// Grows staging on demand, bypassing the pool for exceptional transfers.
    MemorySegment stage(long bytes) {
        if (bytes > 8L << 20) return Arena.ofAuto().allocate(bytes);
        if (upload.byteSize() < bytes) {
            staging.close();
            staging = Arena.ofShared();
            upload = staging.allocate(Math.max(65536, bytes));
        }
        return upload;
    }

    /// Cached adapter probe.
    private @Nullable Boolean exportable;

    /// Probe the full sharing path once, including IDXGIResource.
    private boolean probeExport() {
        if (exportable == null) {
            var desc = SharedTextureExportCapability.renderDescriptor(1, 1, GpuTextureFormat.BGRA8_UNORM, "Share probe");
            try (var probe = new D3D11SharedRenderTarget(this, desc)) {
                exportable = probe.descriptor().handleValue() != 0;
            } catch (IllegalStateException unavailable) {
                exportable = false;
            }
        }
        return exportable;
    }

    /// Imports a legacy shared handle on a second device for interoperability tests.
    public GpuTexture openSharedTextureForTest(long sharedHandle, int width, int height, GpuTextureFormat format) {
        return openShared(sharedHandle, width, height, format);
    }

    /// Opens a typed DXGI resource with a sampled view.
    private GpuTexture openShared(long sharedHandle, int width, int height, GpuTextureFormat format) {
        var desc = new GpuTextureDescriptor(width, height, format,
                GpuTextureUsage.COPY_SRC.mask() | GpuTextureUsage.SAMPLED.mask(), "Receiver");
        D3D11SharedRenderTarget.format(format);
        if (width > 16384 || height > 16384) throw new IllegalArgumentException("Texture too large");
        try (var arena = Arena.ofConfined()) {
            var iid = ints(arena, 0x6f15aaf2, 0x4e89d208, 0x9548b49a, 0x9c4fd335);
            return new D3D11Texture(this, desc, create(OpenSharedResource, ptr(), MemorySegment.ofAddress(sharedHandle), iid));
        }
    }

    /// Reports support for the current adapter.
    @Override public boolean supportsSharedExport() { return !isLost() && probeExport(); }

    /// Native handle namespace.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.DXGI_SHARED_HANDLE; }

    /// Allocates the render and export images together.
    @Override public SharedRenderTarget createSharedRenderTarget(int width, int height, GpuTextureFormat format, String label) {
        var desc = SharedTextureExportCapability.renderDescriptor(width, height, format, label);
        if (!supportsSharedExport()) throw new UnsupportedOperationException("Shared texture export unavailable");
        return new D3D11SharedRenderTarget(this, desc);
    }

    /// Distinct lifetimes for independent devices.
    private static final AtomicLong GENERATIONS = new AtomicLong();
    /// Device and immediate context.
    private final Com device, immediate;
    /// Permanent device removal indicator.
    private boolean lost;
    /// Shutdown flag.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Current outstanding external handles.
    final Set<AutoCloseable> live = new LinkedHashSet<>();
    /// One ordered graphics queue.
    private final QueueKey queue = new QueueKey(GENERATIONS.incrementAndGet(), 0);
    /// Adapter properties.
    private final GpuCapabilities caps;
    /// Cached state.
    final Pipelines pipelines;
    /// Completed queries available for reuse.
    private final ArrayDeque<Com> idle = new ArrayDeque<>();
    /// In-flight events in submission order.
    private final ArrayDeque<Com> pending = new ArrayDeque<>();
    /// Queue high-water marks.
    private long submitted, completed;
    /// Active encoder, if any.
    private @Nullable Encoder active;

    /// Requests feature level 11.0 with BGRA support.
    public D3D11Device(boolean warp) {
        this(warp, -1);
    }

    /// A pinned DXGI adapter requires D3D_DRIVER_TYPE_UNKNOWN and never falls back to WARP.
    public D3D11Device(boolean warp, int index) {
        if (!Call.isAvailable()) throw new UnsupportedOperationException("Direct3D 11 runtime unavailable");
        String name = warp ? "Microsoft WARP" : "Default DXGI hardware adapter";
        try (var arena = Arena.ofConfined();
             @Nullable var adapter = index < 0 ? null : DxgiAdapters.acquire(arena, index)) {
            var dev = arena.allocate(ADDRESS);
            var context = arena.allocate(ADDRESS);
            if (adapter != null) name = DxgiAdapters.describe(arena, adapter, index).name();
            D3D11CreateDevice.check(adapter == null ? NULL : adapter.ptr(), adapter != null ? 0 : warp ? 5 : 1,
                    NULL, 32, ints(arena, 0xb000), 1, 7, dev, NULL, context);
            device = new Com(dev.get(ADDRESS, 0));
            immediate = new Com(context.get(ADDRESS, 0));
        }
        try {
            caps = new GpuCapabilities(GpuBackendKind.D3D11, 16384, true, true, name, true);
            pipelines = new Pipelines(ptr());
        } catch (RuntimeException | Error failure) {
            immediate.close();
            device.close();
            throw failure;
        }
    }

    /// Native device pointer.
    MemorySegment ptr() { return device.ptr(); }
    /// Native immediate context.
    MemorySegment context() { return immediate.ptr(); }

    /// Rejects cross-device texture bindings before passing pointers to D3D.
    D3D11Texture texture(GpuTexture source) {
        if (!(source instanceof D3D11Texture t) || t.device != this) throw new IllegalArgumentException("Foreign texture");
        return t;
    }

    /// Exposes synchronous staging readback.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GpuReadbackCapability.class || type == SharedTextureExportCapability.class
                || type == SharedTextureImportCapability.class ? type.cast(this) : null;
    }

    /// Copies encoded texture bytes in top-down order.
    @Override public void readback(GpuTexture source, MemorySegment destination, int rowStrideBytes) {
        texture(source).read(destination, rowStrideBytes);
    }

    /// Number of outstanding HAL handles, including the swapchain and its current buffer.
    public int liveHandleCount() { return live.size(); }

    /// Process-local generation.
    @Override public long deviceGeneration() { return queue.deviceGeneration(); }
    /// Stable primary queue.
    @Override public QueueKey primaryQueue() { return queue; }
    /// Device limits.
    @Override public GpuCapabilities capabilities() { return caps; }
    /// Allocates upload storage.
    @Override public GpuBuffer createBuffer(GpuBufferDescriptor descriptor) {
        return new D3D11Buffer(this, descriptor);
    }
    /// Allocates a single-sample texture.
    @Override public GpuTexture createTexture(GpuTextureDescriptor descriptor) {
        return new D3D11Texture(this, descriptor, null);
    }
    /// Creates a flip-model presentation queue.
    @Override public GpuSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        return new D3D11Swapchain(this, surface, width, height, pacing);
    }

    /// Reserves the immediate context until the encoder closes.
    @Override public GpuCommandEncoder beginFrame() {
        if (active != null) throw new IllegalStateException("Frame already open");
        if (isLost()) throw new GpuDeviceLostException("D3D11 device unavailable");
        if (reusable == null) reusable = new Encoder(this);
        active = reusable;
        active.reset();
        return active;
    }

    /// Releases the current encoder.
    void finish(Encoder encoder) {
        if (active == encoder) active = null;
    }

    /// Inserts an event after all draws. Flush makes progress possible without presentation.
    @Override public long submit(GpuCommandEncoder encoder) {
        if (active == null || active != encoder) throw new IllegalArgumentException("Invalid encoder");
        active.seal();
        // Reclaim already completed event queries even if callers never poll completedFence().
        completedFence();
        {
            var event = idle.isEmpty() ? create(CreateQuery, ptr(), scratch.fill((byte) 0)) : idle.removeFirst();
            pending.addLast(event);
            End.run(context(), event.ptr());
            Flush.run(context());
            return ++submitted;
        }
    }

    /// Polls completed event queries without flushing or blocking.
    @Override public long completedFence() {
        while (!pending.isEmpty()) {
            int hr = GetData.check(context(), pending.getFirst().ptr(), NULL, 0, 1);
            if (hr != 0) break;
            idle.addLast(pending.removeFirst());
            completed++;
        }
        return completed;
    }

    /// Marks a permanently lost DXGI generation.
    void removed() { lost = true; }

    /// Detects removal even after a void context call.
    @Override public boolean isLost() {
        if (!lost && !closed.get()) lost = GetDeviceRemovedReason.result(ptr()) < 0;
        return lost || closed.get();
    }

    /// Detaches bound views, retires outstanding references and releases the device last.
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (active != null) active.close();
        if (reusable != null) reusable.dispose();
        staging.close();
        ClearState.run(context());
        Flush.run(context());
        try {
            for (var handle : new ArrayList<>(live)) handle.close();
            assert live.isEmpty() : "D3D11 handles retained after teardown: " + live.size();
        } catch (Exception failure) {
            throw new IllegalStateException("D3D11 cleanup failed", failure);
        } finally {
            pending.forEach(Com::close);
            idle.forEach(Com::close);
            pending.clear();
            idle.clear();
            pipelines.close();
            immediate.close();
            device.close();
        }
    }

    /// Import and export share a native protocol on this adapter.
    @Override public boolean supportsSharedImport() { return supportsSharedExport(); }

    /// Opens an independent reference to a legacy shared resource.
    @Override public ImportedTexture importSharedTexture(SharedTextureDescriptor source) {
        validateImport(source);
        if (source.handleValue() == 0 || source.nativeFormatCode() != D3D11SharedRenderTarget.format(source.format()))
            throw new IllegalArgumentException("Invalid DXGI descriptor");
        return ImportedTexture.of(source, openShared(source.handleValue(), source.width(), source.height(), source.format()));
    }

    /// Diagnostic counter for validating packaged bytecode.
    public static int runtimeCompilations() { return Pipelines.compilations; }
}
