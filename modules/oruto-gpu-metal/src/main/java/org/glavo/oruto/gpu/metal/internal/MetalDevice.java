package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.output.SharedTextureDescriptor;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.*;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.*;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Single ordered Metal queue. Retained command buffers are the queue's completion fences.
@NotNullByDefault
@SuppressWarnings("try")
public final class MetalDevice implements GPUDevice, GPUReadbackCapability, GPUProgrammableDevice,
        SharedTextureExportCapability, SharedTextureImportCapability {
    /// Reports support for the current adapter.
    @Override public boolean supportsSharedExport() { return !isLost(); }

    /// Native handle namespace.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.MACOS_IOSURFACE_ID; }

    /// Allocates the render and export images together.
    @Override public SharedRenderTarget createSharedRenderTarget(int width, int height, GPUTextureFormat format, String label) {
        var desc = SharedTextureExportCapability.renderDescriptor(width, height, format, label);
        if (!supportsSharedExport()) throw new UnsupportedOperationException("Shared texture export unavailable");
        return new MetalSharedRenderTarget(this, desc);
    }

    /// Primary queue identity.
    private final QueueKey key = new QueueKey(QueueKey.nextGeneration(), 0);
    /// Device and queue owned for this generation.
    final MemorySegment device, queue;
    /// Shared textures are supported on unified-memory devices.
    final boolean unified;
    /// Immutable adapter capabilities.
    private final GPUCapabilities caps;
    /// Device-local pipeline states.
    final MetalPipelines pipelines;
    /// Transparent fallback for absent texture arguments.
    final MetalTexture dummy;
    /// External handles still owned by clients.
    final Set<AutoCloseable> live = new LinkedHashSet<>();
    /// Submitted staging resources in primary queue order.
    private final ArrayDeque<MetalFrameSlot> pending = new ArrayDeque<>();
    /// Last submitted and retired fences.
    private long submitted, completed;
    /// Exclusive recording context.
    private @Nullable MetalEncoder active;
    /// Permanent generation state.
    private boolean lost, closed;

    /// Copies device properties before releasing the default reference and the device array.
    public static @Unmodifiable List<GPUAdapterInfo> enumerateAdapters() {
        try (var scope = pool(); var preferred = new Owned(defaultDevice()); var array = new Owned(copyDevices())) {
            var devices = array.object();
            if (devices.address() == 0) {
                return preferred.object().address() == 0 ? List.of() : List.of(describe(preferred.object(), 0, true));
            }
            int count = Math.toIntExact(number(devices, "count"));
            var result = new ArrayList<GPUAdapterInfo>(count);
            int defaultIndex = 0;
            for (int i = 0; i < count; i++) {
                if (ptr(devices, "objectAtIndex:", (long) i).address() == preferred.object().address()) {
                    defaultIndex = i;
                    break;
                }
            }
            for (int i = 0; i < count; i++) {
                result.add(describe(ptr(devices, "objectAtIndex:", (long) i), i, i == defaultIndex));
            }
            return List.copyOf(result);
        }
    }

    /// Reads optional properties only on systems exposing the corresponding selectors.
    private static GPUAdapterInfo describe(MemorySegment device, int index, boolean preferred) {
        boolean lowPower = responds(device, "isLowPower") && bool(device, "isLowPower");
        boolean unified = responds(device, "hasUnifiedMemory") && bool(device, "hasUnifiedMemory");
        boolean removable = responds(device, "isRemovable") && bool(device, "isRemovable");
        long budget = responds(device, "recommendedMaxWorkingSetSize") ? number(device, "recommendedMaxWorkingSetSize") : 0;
        return new GPUAdapterInfo("metal", GPUBackendKind.METAL, index, text(ptr(device, "name")), 0, 0,
                adapterKind(lowPower, unified, removable), budget, null, preferred);
    }

    /// Unified memory identifies integrated Apple GPUs even without a low-power flag.
    public static GPUAdapterKind adapterKind(boolean lowPower, boolean unified, boolean removable) {
        return !removable && (lowPower || unified) ? GPUAdapterKind.INTEGRATED : GPUAdapterKind.DISCRETE;
    }

    /// Opens the system default GPU.
    public MetalDevice(@Nullable Path archiveFile) {
        this(archiveFile, -1);
    }

    /// Opens the indexed GPU, or the system default when no index is specified.
    public MetalDevice(@Nullable Path archiveFile, int index) {
        if (!MetalObjc.isAvailable()) throw new UnsupportedOperationException("No system Metal device");
        try (var scope = pool()) {
            device = acquireDevice(index);
            if (device.address() == 0) throw new UnsupportedOperationException("No system Metal device");
            MemorySegment created = NULL;
            @Nullable MetalPipelines states = null;
            try {
                queue = created = ptr(device, "newCommandQueue");
                if (queue.address() == 0) throw new IllegalStateException("Unable to create Metal command queue");
                unified = responds(device, "hasUnifiedMemory") && bool(device, "hasUnifiedMemory");
                String name = text(ptr(device, "name"));
                var version = osVersion();
                var language = MetalLanguageSupport.forVersion(version.major(), version.minor());
                pipelines = states = new MetalPipelines(device, archiveFile != null ? archiveFile : archivePath(name, version),
                        language);
                caps = new GPUCapabilities(
                        GPUBackendKind.METAL, 16384, pipelines.dualSource, true, name, true,
                        true, true, true, MetalProgrammableMappings.MIN_UNIFORM_BUFFER_OFFSET_ALIGNMENT, 4, 4);
                dummy = new MetalTexture(this, new GPUTextureDescriptor(1, 1, GPUTextureFormat.RGBA8_UNORM,
                        GPUTextureUsage.COPY_DST.mask() | GPUTextureUsage.SAMPLED.mask(), "Transparent"));
                dummy.uploadRegion(0, 0, 1, 1, MemorySegment.ofArray(new byte[4]), 4);
                live.remove(dummy);
            } catch (RuntimeException | Error failure) {
                for (var handle : List.copyOf(live)) dispose(handle);
                if (states != null) states.close();
                release(created);
                release(device);
                throw failure;
            }
        }
    }

    /// The OS build and registry ID isolate driver-specific pipeline archives.
    private @Nullable Path archivePath(String name, SystemVersion version) {
        if (!Boolean.getBoolean("oruto.metal.binaryArchive")) return null;
        try {
            long id = responds(device, "registryID") ? number(device, "registryID") : 0;
            String file = name.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + Long.toHexString(id)
                    + "-" + version + ".metallib";
            return Path.of(System.getProperty("user.home"), "Library", "Caches", "org.glavo.oruto", file);
        } catch (InvalidPathException | SecurityException ignored) {
            return null;
        }
    }

    /// Exposes synchronous texture transfer, programmable pipelines, and IOSurface sharing.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPUReadbackCapability.class || type == GPUProgrammableDevice.class
                || type == SharedTextureExportCapability.class
                || type == SharedTextureImportCapability.class ? type.cast(this) : null;
    }

    /// Whether the pipeline cache was restored from an existing file.
    public boolean loadedBinaryArchive() { return pipelines.loaded; }

    /// Number of open caller-visible resources.
    public int liveHandleCount() { return live.size(); }
    /// Unique adapter lifetime.
    @Override public long deviceGeneration() { return key.deviceGeneration(); }
    /// Primary graphics queue.
    @Override public QueueKey primaryQueue() { return key; }
    /// Adapter properties.
    @Override public GPUCapabilities capabilities() { return caps; }
    /// Permanent loss after any command buffer error.
    @Override public boolean isLost() { return lost || closed; }

    /// Rejects use after shutdown or device loss.
    void checkLive() {
        if (isLost()) throw new GPUDeviceLostException("Metal device unavailable");
    }

    /// Records permanent device loss and returns the exception to throw.
    GPUDeviceLostException markLost(String message) {
        lost = true;
        return new GPUDeviceLostException(message);
    }

    /// Validates ownership before native access.
    MetalTexture texture(GPUTexture source) {
        if (!(source instanceof MetalTexture t) || t.device != this || t.closed)
            throw new IllegalArgumentException("Invalid Metal texture");
        return t;
    }

    /// Validates buffer ownership and liveness before native access.
    MetalBuffer buffer(GPUBuffer source) {
        if (!(source instanceof MetalBuffer b) || b.device != this || b.closed)
            throw new IllegalArgumentException("Invalid Metal buffer");
        return b;
    }

    /// Validates sampler ownership and liveness before native access.
    MetalSampler sampler(GPUSampler source) {
        if (!(source instanceof MetalSampler s) || s.device != this || s.closed)
            throw new IllegalArgumentException("Invalid Metal sampler");
        return s;
    }

    /// Validates bind-group layout ownership and liveness before native access.
    MetalBindGroupLayout bindGroupLayout(GPUBindGroupLayout source) {
        if (!(source instanceof MetalBindGroupLayout l) || l.device != this || l.closed)
            throw new IllegalArgumentException("Invalid Metal bind group layout");
        return l;
    }

    /// Validates bind-group ownership and liveness before native access.
    MetalBindGroup bindGroup(GPUBindGroup source) {
        if (!(source instanceof MetalBindGroup g) || g.device != this || g.closed)
            throw new IllegalArgumentException("Invalid Metal bind group");
        return g;
    }

    /// Validates render pipeline ownership and liveness before native access.
    MetalRenderPipeline renderPipeline(GPURenderPipeline source) {
        if (!(source instanceof MetalRenderPipeline p) || p.device != this || p.closed)
            throw new IllegalArgumentException("Invalid Metal render pipeline");
        return p;
    }

    /// Validates compute pipeline ownership and liveness before native access.
    MetalComputePipeline computePipeline(GPUComputePipeline source) {
        if (!(source instanceof MetalComputePipeline p) || p.device != this || p.closed)
            throw new IllegalArgumentException("Invalid Metal compute pipeline");
        return p;
    }

    /// Creates a reusable native {@code MTLSamplerState}.
    @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
        checkLive();
        return new MetalSampler(this, descriptor);
    }

    /// Creates a managed bind-group layout handle.
    @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
        checkLive();
        return new MetalBindGroupLayout(this, descriptor);
    }

    /// Creates a bind group referencing validated Metal resources.
    @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) {
        checkLive();
        return new MetalBindGroup(this, descriptor);
    }

    /// Creates a programmable render pipeline compiling or reusing cached {@code MSL_2_1} pipeline state.
    @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) {
        checkLive();
        return new MetalRenderPipeline(this, descriptor);
    }

    /// Creates a programmable compute pipeline compiling or reusing cached {@code MSL_2_1} compute state.
    @Override public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
        checkLive();
        GPUProgrammableValidation.validateComputePipeline(caps, descriptor);
        return new MetalComputePipeline(this, descriptor);
    }

    /// Reads encoded pixels after pending rendering completes.
    @Override public void readback(GPUTexture source, MemorySegment destination, int rowStrideBytes) {
        checkLive();
        texture(source).read(destination, rowStrideBytes);
    }

    /// Creates a CPU shadow for instance data.
    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
        checkLive();
        return new MetalBuffer(this, descriptor);
    }

    /// Creates a device-local texture and its transfer storage.
    @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
        checkLive();
        return new MetalTexture(this, descriptor);
    }

    /// Binds a borrowed CAMetalLayer.
    @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        checkLive();
        return new MetalSwapchain(this, surface, width, height, pacing);
    }

    /// Bounds in-flight memory even for producers that never poll fences.
    @Override public GPUCommandEncoder beginFrame() {
        checkLive();
        if (active != null) throw new IllegalStateException("Frame already open");
        if (pending.size() >= 3) retire(true);
        return active = new MetalEncoder(this);
    }

    /// Releases the recording reservation on close.
    void finish(MetalEncoder encoder) {
        if (active == encoder) active = null;
    }

    /// Transfers the command buffer and all referenced slices to the retirement queue.
    @Override public long submit(GPUCommandEncoder encoder) {
        checkLive();
        if (active == null || encoder != active) throw new IllegalArgumentException("Invalid encoder");
        pending.addLast(active.submit());
        return ++submitted;
    }

    /// Reaps a single completion. A failed submission permanently invalidates this generation.
    private boolean retire(boolean wait) {
        var slot = pending.getFirst();
        if (wait) send(slot.command, "waitUntilCompleted");
        long status = number(slot.command, "status");
        if (status < 4) return false;
        pending.removeFirst();
        try (slot) {
            if (status != 4) {
                lost = true;
                try (var scope = pool()) {
                    var error = ptr(slot.command, "error");
                    throw new GPUDeviceLostException("Metal submission failed: " + text(ptr(error, "localizedDescription")));
                }
            }
            completed++;
            return true;
        }
    }

    /// Polls without blocking the submitting thread.
    @Override public long completedFence() {
        checkLive();
        while (!pending.isEmpty() && retire(false)) {
            // Retire the entire completed prefix.
        }
        return completed;
    }

    /// Establishes CPU visibility before texture access.
    void drain() {
        while (!pending.isEmpty()) retire(true);
    }

    /// Driver handles never throw checked exceptions.
    private static void dispose(AutoCloseable handle) {
        try { handle.close(); }
        catch (Exception failure) { throw new IllegalStateException("Metal cleanup failed", failure); }
    }

    /// Waits for outstanding GPU work before releasing persistent state.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (active != null) active.close();
        try (var scope = pool()) {
            while (!pending.isEmpty()) {
                try { retire(true); }
                catch (GPUDeviceLostException ignored) {
                    // Continue releasing later submissions on a lost device.
                }
            }
            try {
                for (var handle : List.copyOf(live)) dispose(handle);
            } finally {
                dummy.close();
                pipelines.close();
                release(queue);
                release(device);
            }
        }
    }

    /// Import and export share a native protocol on this adapter.
    @Override public boolean supportsSharedImport() { return supportsSharedExport(); }

    /// The new Metal texture retains its backing IOSurface.
    @Override public ImportedTexture importSharedTexture(SharedTextureDescriptor source) {
        validateImport(source);
        var layout = MetalIOSurfaceSpec.of(source.width(), source.format());
        if (source.handleValue() <= 0 || source.handleValue() > 0xffffffffL
                || source.nativeFormatCode() != layout.pixelFormatFourCC()
                || source.width() > 16384 || source.height() > 16384)
            throw new IllegalArgumentException("Invalid IOSurface descriptor");
        var desc = new GPUTextureDescriptor(source.width(), source.height(), source.format(),
                GPUTextureUsage.SAMPLED.mask(), "IOSurface import");
        try (var scope = pool()) {
            var surface = ioSurfaceLookup((int) source.handleValue());
            if (surface.address() == 0) throw new IllegalArgumentException("Unknown IOSurface");
            try {
                if (source.rowStrideBytes() != ioSurfaceGetBytesPerRow(surface))
                    throw new IllegalArgumentException("IOSurface pitch mismatch");
                var spec = ptr(cls("MTLTextureDescriptor"), "new");
                try {
                    send(spec, "setTextureType:", 2L);
                    send(spec, "setWidth:", (long) source.width());
                    send(spec, "setHeight:", (long) source.height());
                    send(spec, "setPixelFormat:", layout.metalExportPixelFormat());
                    send(spec, "setStorageMode:", unified ? 0L : 1L);
                    send(spec, "setUsage:", 1L);
                    var image = ptr(device, "newTextureWithDescriptor:iosurface:plane:", spec, surface, 0L);
                    if (image.address() == 0) throw new UnsupportedOperationException("Unsupported IOSurface");
                    return ImportedTexture.of(source, new MetalTexture(this, desc, image, false));
                } finally { release(spec); }
            } finally { cfRelease(surface); }
        }
    }
}
