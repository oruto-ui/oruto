package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.output.SharedTextureDescriptor;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.LongConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Single-owner logical device with ordered graphics and transfer submissions.
@NotNullByDefault
public final class VulkanDevice implements GPUDevice, GPUReadbackCapability, SharedTextureExportCapability,
        SharedTextureImportCapability, GPUProgrammableDevice {
    /// Reports support for the current adapter.
    @Override public boolean supportsSharedExport() { return !isLost() && dmaBufExport && !closed; }

    /// Native handle namespace.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.LINUX_DMA_BUF_FD; }

    /// Allocates the render and export images together.
    @Override public SharedRenderTarget createSharedRenderTarget(int width, int height, GPUTextureFormat format, String label) {
        var desc = SharedTextureExportCapability.renderDescriptor(width, height, format, label);
        if (!supportsSharedExport()) throw new UnsupportedOperationException("Shared texture export unavailable");
        return new VulkanSharedRenderTarget(this, desc);
    }

    /// Primary graphics timeline.
    private final QueueKey key = new QueueKey(QueueKey.nextGeneration(), 0);
    /// Dispatch table owner.
    final VKLoader vk;
    /// Physical adapter.
    final long physical;
    /// Logical device.
    final long handle;
    /// Primary queue.
    final long queue;
    /// Selected graphics family.
    final int family;
    /// Dynamic uniform offset alignment.
    final int uniformAlignment;
    /// Whether the device supports and enabled {@code samplerAnisotropy}.
    final boolean anisotropyEnabled;
    /// Maximum hardware sampler anisotropy reported by the physical device.
    final float maxSamplerAnisotropy;
    /// Raw adapter properties retained for cache identity.
    final MemorySegment properties;
    /// Memory type flags.
    private final MemorySegment memory;
    /// Enabled device limits.
    private final GPUCapabilities caps;
    /// Whether window presentation was enabled.
    private final boolean presentation;
    /// Single-plane linear DMA-BUF export support.
    private final boolean dmaBufExport;
    /// Single-plane linear DMA-BUF import support.
    private final boolean dmaBufImport;
    /// Shared pipeline state.
    final VulkanPipelines pipelines;
    /// Growable descriptor pool allocator for programmable bind groups.
    final VulkanDescriptorPool descriptorPool;
    /// Transparent descriptor fallback.
    final VulkanTexture dummy;
    /// Caller-owned resources.
    final Set<AutoCloseable> live = new LinkedHashSet<>();
    /// Submitted slots in queue order.
    private final Deque<VulkanFrameSlot> pending = new ArrayDeque<>();
    /// Idle slots retained for subsequent frames.
    private final Deque<VulkanFrameSlot> free = new ArrayDeque<>();
    /// Currently recording graphics commands.
    private @Nullable VulkanEncoder active;
    /// Outstanding presentation image.
    @Nullable VulkanSwapchain acquired;
    /// Last public submission number.
    long submitted;
    /// Last signaled public submission number.
    private long completed;
    /// Permanent device loss.
    private boolean lost;
    /// Terminal disposal flag.
    private boolean closed;

    /// Counts eligible devices without retaining a native instance.
    public static int count() {
        try (var loader = new VKLoader()) {
            return loader.adapters().size();
        } catch (UnsupportedOperationException | IllegalCallerException | LinkageError unavailable) {
            return 0;
        }
    }

    /// Describes physical devices without creating a logical device, queue or surface.
    public static @Unmodifiable List<GPUAdapterInfo> enumerateAdapters() {
        try (var loader = new VKLoader()) {
            var adapters = loader.physicalAdapters();
            @Nullable var preferred = adapters.stream().filter(VKLoader.Adapter::eligible)
                    .max(Comparator.comparingInt(VKLoader.Adapter::rank)).orElse(null);
            var result = new ArrayList<GPUAdapterInfo>(adapters.size());
            var memory = loader.arena.allocate(1024, 8);
            for (var adapter : adapters) {
                loader.call(MEMORY_PROPERTIES, adapter.physical(), memory);
                result.add(describe(result.size(), adapter.properties(), memory, adapter == preferred));
            }
            return List.copyOf(result);
        }
    }

    /// Decodes Vulkan properties and counts each device-local heap once, regardless of memory type aliases.
    public static GPUAdapterInfo describe(int index, MemorySegment properties, MemorySegment memory, boolean preferred) {
        int api = properties.get(JAVA_INT, 0);
        String driver = "api " + ((api >>> 22) & 127) + "." + ((api >>> 12) & 1023) + "." + (api & 4095)
                + " / driver 0x" + Integer.toHexString(properties.get(JAVA_INT, 4));
        var kind = switch (properties.get(JAVA_INT, 16)) {
            case 1 -> GPUAdapterKind.INTEGRATED;
            case 2 -> GPUAdapterKind.DISCRETE;
            case 3 -> GPUAdapterKind.VIRTUAL;
            case 4 -> GPUAdapterKind.SOFTWARE;
            default -> GPUAdapterKind.UNKNOWN;
        };
        // VkPhysicalDeviceMemoryProperties contains 32 memory types before the heap count.
        int count = memory.get(JAVA_INT, 260);
        if (count < 0 || count > 16) throw new IllegalStateException("Invalid Vulkan memory heap count");
        long bytes = 0;
        for (int i = 0; i < count; i++) {
            long offset = 264L + i * 16L;
            if ((memory.get(JAVA_INT, offset + 8) & 1) != 0) {
                bytes = Math.addExact(bytes, memory.get(JAVA_LONG, offset));
            }
        }
        return new GPUAdapterInfo("vulkan", GPUBackendKind.VULKAN, index, properties.asSlice(20, 256).getString(0),
                properties.get(JAVA_INT, 8), properties.get(JAVA_INT, 12), kind, bytes, driver, preferred);
    }

    /// Opens a native physical index, failing before device creation if it cannot render.
    public static VulkanDevice openPhysical(int index) {
        return open(index, true);
    }

    /// Opens a graphics-only index or selects the preferred default, hardware or software device.
    public static VulkanDevice open(int index) {
        return open(index, false);
    }

    /// Transfers loader ownership to the logical device only after successful initialization.
    private static VulkanDevice open(int index, boolean physicalIndex) {
        var loader = new VKLoader();
        try {
            if (physicalIndex) {
                var devices = loader.physicalAdapters();
                if (index < 0 || index >= devices.size()) throw new IllegalStateException("Unknown Vulkan adapter " + index);
                var device = devices.get(index);
                if (!device.eligible()) throw new IllegalStateException("No Vulkan 1.1 graphics queue on adapter " + index);
                return new VulkanDevice(loader, device);
            }
            var adapters = loader.adapters();
            if (index >= adapters.size()) throw new IllegalArgumentException("Unknown Vulkan adapter " + index);
            var adapter = index >= 0 ? adapters.get(index) : adapters.stream()
                    .filter(a -> index == -1 || (index == -3) == (a.rank() == 0))
                    .max(Comparator.comparingInt(VKLoader.Adapter::rank))
                    .orElseThrow(() -> new UnsupportedOperationException("No matching Vulkan graphics adapter"));
            return new VulkanDevice(loader, adapter);
        } catch (RuntimeException | Error failure) {
            loader.close();
            throw failure;
        }
    }

    /// Enables only supported features and available WSI extensions.
    private VulkanDevice(VKLoader loader, VKLoader.Adapter adapter) {
        vk = loader;
        physical = adapter.physical();
        family = adapter.family();
        properties = adapter.properties();
        var a = vk.arena;
        memory = a.allocate(1024, 8);
        vk.call(MEMORY_PROPERTIES, physical, memory);
        var features = a.allocate(256, 4);
        vk.call(FEATURES, physical, features);
        int dualSource = features.get(JAVA_INT, 28);
        int samplerAnisotropy = features.get(JAVA_INT, 76);
        features.fill((byte) 0);
        features.set(JAVA_INT, 28, dualSource);
        features.set(JAVA_INT, 76, samplerAnisotropy);
        anisotropyEnabled = samplerAnisotropy != 0;
        maxSamplerAnisotropy = Math.max(1.0f, properties.get(JAVA_FLOAT, 568));
        long rawUniformAlign = properties.get(JAVA_LONG, 616);
        uniformAlignment = (rawUniformAlign >= 1 && rawUniformAlign <= Integer.MAX_VALUE
                && (rawUniformAlign & (rawUniformAlign - 1)) == 0)
                ? (int) rawUniformAlign : 256;
        int maxColorAttachments = Math.max(1, Math.min(4, properties.get(JAVA_INT, 688)));
        int maxBindGroups = Math.max(1, Math.min(4, properties.get(JAVA_INT, 360)));
        // Enable dual-source blending and anisotropy whenever the physical device supports them.
        caps = new GPUCapabilities(
                GPUBackendKind.VULKAN,
                properties.get(JAVA_INT, 300),
                dualSource != 0,
                true,
                properties.getString(20),
                true,
                true,
                adapter.compute(),
                true,
                uniformAlignment,
                maxColorAttachments,
                maxBindGroups
        );
        var familyInfo = struct(a, 40, 2);
        i(familyInfo, 20, family);
        i(familyInfo, 24, 1);
        ptr(familyInfo, 32, a.allocateFrom(JAVA_FLOAT, 1f));
        var info = struct(a, 72, 3);
        i(info, 20, 1);
        ptr(info, 24, familyInfo);
        var available = vk.extensions(physical);
        var names = new ArrayList<String>();
        presentation = available.contains("VK_KHR_swapchain") && vk.extensions.contains("VK_KHR_surface");
        if (presentation) names.add("VK_KHR_swapchain");
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        dmaBufExport = (os.contains("linux") || os.contains("bsd"))
                && available.contains("VK_KHR_external_memory_fd") && available.contains("VK_EXT_external_memory_dma_buf")
                && VulkanSharedRenderTarget.supports(this, 44, 2);
        dmaBufImport = (os.contains("linux") || os.contains("bsd"))
                && available.contains("VK_KHR_external_memory_fd") && available.contains("VK_EXT_external_memory_dma_buf")
                && VulkanSharedRenderTarget.supports(this, 44, 4);
        if (dmaBufExport || dmaBufImport) {
            if (available.contains("VK_KHR_external_memory")) names.add("VK_KHR_external_memory");
            names.add("VK_KHR_external_memory_fd");
            names.add("VK_EXT_external_memory_dma_buf");
        }
        if (available.contains("VK_KHR_portability_subset")) names.add("VK_KHR_portability_subset");
        vk.strings(info, 48, names);
        ptr(info, 64, features);
        var out = a.allocate(JAVA_LONG);
        check(vk.call(CREATE_DEVICE, physical, info, 0L, out));
        handle = vk.device = out.get(JAVA_LONG, 0);
        vk.call(GET_QUEUE, handle, family, 0, out);
        queue = out.get(JAVA_LONG, 0);
        pipelines = new VulkanPipelines(this);
        descriptorPool = new VulkanDescriptorPool(this);
        try {
            dummy = new VulkanTexture(this, new GPUTextureDescriptor(1, 1, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "Transparent"));
            try {
                dummy.uploadRegion(0, 0, 1, 1, a.allocate(4), 4);
            } catch (RuntimeException | Error failure) {
                dummy.close();
                throw failure;
            }
        } catch (RuntimeException | Error failure) {
            free.forEach(VulkanFrameSlot::close);
            descriptorPool.close();
            pipelines.close();
            throw failure;
        }
    }

    /// Finds an allowed memory type satisfying all requested flags.
    int memoryType(int bits, int flags) {
        for (int k = 0; k < memory.get(JAVA_INT, 0); k++) {
            if ((bits & (1 << k)) != 0 && (memory.get(JAVA_INT, 4 + 8L * k) & flags) == flags) return k;
        }
        if (flags == 1) return memoryType(bits, 0);
        throw new UnsupportedOperationException("No compatible Vulkan memory type");
    }

    /// Rejects use after shutdown or loss.
    void ensureOpen() {
        if (closed) throw new IllegalStateException("Closed Vulkan device");
        if (lost) throw new GPUDeviceLostException("Vulkan device lost");
    }

    /// Turns device loss into a permanent generation failure.
    void check(long result) {
        if (result == -4) {
            lost = true;
            throw new GPUDeviceLostException("VK_ERROR_DEVICE_LOST");
        }
        VKLoader.success(result);
    }

    /// Number of outstanding API handles, excluding device internals.
    public int liveHandleCount() { return live.size(); }

    /// Number of pipeline cache bytes reported by the driver on close, or -1 if export did not succeed.
    public long exportedCacheBytes() { return pipelines.exportedCacheBytes; }

    /// Stable queue generation.
    @Override public long deviceGeneration() { return key.deviceGeneration(); }

    /// Queue identity for resource tracking.
    @Override public QueueKey primaryQueue() { return key; }

    /// Physical adapter capabilities.
    @Override public GPUCapabilities capabilities() { return caps; }

    /// Permanent generation failure.
    @Override public boolean isLost() { return lost; }

    /// Exposes synchronous staging readback, shared texture interop, and programmable pipeline creation.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPUReadbackCapability.class || type == SharedTextureExportCapability.class
                || type == SharedTextureImportCapability.class || type == GPUProgrammableDevice.class
                ? type.cast(this) : null;
    }

    /// Creates a reusable sampler supporting optional hardware depth comparison.
    @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
        ensureOpen();
        return new VulkanSampler(this, descriptor);
    }

    /// Creates a descriptor-set layout matching {@code descriptor}.
    @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
        ensureOpen();
        return new VulkanBindGroupLayout(this, descriptor);
    }

    /// Creates a descriptor set populated from {@code descriptor}.
    @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) {
        ensureOpen();
        return new VulkanBindGroup(this, descriptor);
    }

    /// Creates a programmable graphics pipeline backed by SPIR-V 1.3 shader payloads.
    @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) {
        ensureOpen();
        return new VulkanRenderPipeline(this, descriptor);
    }

    /// Creates a programmable compute pipeline backed by a SPIR-V 1.3 shader payload.
    @Override public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
        ensureOpen();
        GPUProgrammableValidation.validateComputePipeline(caps, descriptor);
        return new VulkanComputePipeline(this, descriptor);
    }

    /// Allocates caller-owned shadow storage.
    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
        ensureOpen();
        return new VulkanBuffer(this, descriptor);
    }

    /// Allocates an independent optimal image.
    @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
        ensureOpen();
        var texture = new VulkanTexture(this, descriptor);
        live.add(texture);
        return texture;
    }

    /// Wraps a borrowed native window.
    @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        ensureOpen();
        if (!presentation) throw new UnsupportedOperationException("VK_KHR_swapchain unavailable");
        return new VulkanSwapchain(this, surface, width, height, pacing);
    }

    /// Verifies resource ownership before crossing the native boundary.
    VulkanTexture texture(GPUTexture value) {
        ensureOpen();
        if (!(value instanceof VulkanTexture t) || t.d != this || t.closed)
            throw new IllegalArgumentException("Foreign or closed texture");
        return t;
    }

    /// Verifies buffer ownership before crossing the native boundary.
    VulkanBuffer buffer(GPUBuffer value) {
        ensureOpen();
        if (!(value instanceof VulkanBuffer b) || b.device != this || b.closed)
            throw new IllegalArgumentException("Foreign or closed buffer");
        return b;
    }

    /// Verifies sampler ownership before crossing the native boundary.
    VulkanSampler sampler(GPUSampler value) {
        ensureOpen();
        if (!(value instanceof VulkanSampler s) || s.device != this || s.closed)
            throw new IllegalArgumentException("Foreign or closed sampler");
        return s;
    }

    /// Verifies bind-group layout ownership before crossing the native boundary.
    VulkanBindGroupLayout bindGroupLayout(GPUBindGroupLayout value) {
        ensureOpen();
        if (!(value instanceof VulkanBindGroupLayout l) || l.device != this || l.closed)
            throw new IllegalArgumentException("Foreign or closed bind group layout");
        return l;
    }

    /// Verifies bind-group ownership before crossing the native boundary.
    VulkanBindGroup bindGroup(GPUBindGroup value) {
        ensureOpen();
        if (!(value instanceof VulkanBindGroup g) || g.device != this || g.closed)
            throw new IllegalArgumentException("Foreign or closed bind group");
        return g;
    }

    /// Verifies render-pipeline ownership before crossing the native boundary.
    VulkanRenderPipeline renderPipeline(GPURenderPipeline value) {
        ensureOpen();
        if (!(value instanceof VulkanRenderPipeline p) || p.device != this || p.closed)
            throw new IllegalArgumentException("Foreign or closed render pipeline");
        return p;
    }

    /// Verifies compute-pipeline ownership before crossing the native boundary.
    VulkanComputePipeline computePipeline(GPUComputePipeline value) {
        ensureOpen();
        if (!(value instanceof VulkanComputePipeline p) || p.device != this || p.closed)
            throw new IllegalArgumentException("Foreign or closed compute pipeline");
        return p;
    }

    /// Reads the latest submitted pixels, preserving caller padding.
    @Override public void readback(GPUTexture source, MemorySegment dst, int stride) {
        texture(source).read(dst, stride);
    }

    /// Drops private upload arenas when the last renderer allocation is released.
    void releaseResource(AutoCloseable owner) {
        if (live.remove(owner) && active == null && pending.isEmpty()
                && live.stream().allMatch(resource -> resource instanceof VulkanSwapchain)) {
            while (!free.isEmpty()) free.removeFirst().close();
        }
    }

    /// Starts a reusable command slot with bounded in-flight depth.
    private VulkanFrameSlot start() {
        completedFence();
        if (pending.size() >= 3) await(pending.getFirst());
        var slot = free.isEmpty() ? new VulkanFrameSlot(this) : free.removeFirst();
        try {
            slot.begin();
            return slot;
        } catch (RuntimeException | Error failure) {
            slot.close();
            throw failure;
        }
    }

    /// Acquires the exclusive graphics encoder.
    @Override public GPUCommandEncoder beginFrame() {
        ensureOpen();
        if (active != null) throw new IllegalStateException("Already recording");
        return active = new VulkanEncoder(this, start());
    }

    /// Returns unsubmitted storage without advancing the public timeline.
    void abort(VulkanEncoder encoder) {
        if (encoder != active) return;
        active = null;
        if (!pending.isEmpty()) {
            // Canceled commands may have retired resources also used by earlier frames.
            pending.getLast().defer(encoder.slot);
            return;
        }
        encoder.slot.retire();
        free.add(encoder.slot);
    }

    /// Retains images until every prior reference has completed.
    void dispose(AutoCloseable action) {
        if (active != null) active.slot.defer(action);
        else if (!pending.isEmpty()) pending.getLast().defer(action);
        else {
            try {
                action.close();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    /// Immediate transfers cannot observe predicted layouts in a recording.
    void requireTransferable(VulkanTexture image) {
        if (active != null && active.references(image))
            throw new IllegalStateException("Image in an unsubmitted pass");
    }

    /// Executes a synchronous transfer without consuming a swapchain acquisition or public serial.
    void transfer(LongConsumer record) {
        ensureOpen();
        var slot = start();
        try {
            record.accept(slot.cmd);
            enqueue(slot, null);
        } catch (RuntimeException | Error failure) {
            slot.close();
            throw failure;
        }
        await(slot);
    }

    /// Orders one graphics submission after acquisition and before presentation.
    @Override public long submit(GPUCommandEncoder encoder) {
        ensureOpen();
        if (!(encoder instanceof VulkanEncoder e) || e != active) throw new IllegalArgumentException("Inactive encoder");
        e.finish();
        @Nullable VulkanSwapchain targetSwap = acquired != null && e.references(acquired.current()) ? acquired : null;
        if (targetSwap != null) targetSwap.current().transition(e.slot.cmd, 1000001002);
        enqueue(e.slot, targetSwap);
        e.submitted = true;
        active = null;
        e.slot.serial = ++submitted;
        if (targetSwap != null) {
            targetSwap.submitted();
            acquired = null;
        }
        return submitted;
    }

    /// Submits the primary command buffer with optional WSI synchronization.
    private void enqueue(VulkanFrameSlot slot, @Nullable VulkanSwapchain swap) {
        check(vk.endCommandBuffer(slot.cmd));
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 72, 4);
            if (swap != null) {
                i(info, 16, 1);
                ptr(info, 24, a.allocateFrom(JAVA_LONG, swap.available()));
                ptr(info, 32, a.allocateFrom(JAVA_INT, 0x10000)); // VK_PIPELINE_STAGE_ALL_COMMANDS_BIT
                i(info, 56, 1);
                ptr(info, 64, a.allocateFrom(JAVA_LONG, swap.finished()));
            }
            i(info, 40, 1);
            ptr(info, 48, a.allocateFrom(JAVA_LONG, slot.cmd));
            check(vk.call(RESET_FENCES, handle, 1, a.allocateFrom(JAVA_LONG, slot.fence)));
            check(vk.queueSubmit(queue, 1, info, slot.fence));
            slot.serial = submitted;
            pending.add(slot);
        }
    }

    /// Blocks only for synchronous transfers or exhausted frame slots.
    private void await(VulkanFrameSlot slot) {
        try (var a = Arena.ofConfined()) {
            check(vk.call(WAIT_FENCES, handle, 1, a.allocateFrom(JAVA_LONG, slot.fence), 1, -1L));
        }
        completedFence();
    }

    /// Reuses an acquisition semaphore as soon as the submission that waited on it retires.
    void awaitSerial(long serial) {
        if (serial <= completedFence()) return;
        for (var slot : pending) {
            if (slot.serial >= serial) {
                await(slot);
                return;
            }
        }
        throw new IllegalStateException("Unknown submission " + serial);
    }

    /// Polls completion without waiting.
    @Override public long completedFence() {
        ensureOpen();
        while (!pending.isEmpty()) {
            var slot = pending.getFirst();
            long result = vk.call(FENCE_STATUS, handle, slot.fence);
            if (result == 1) break;
            check(result);
            pending.removeFirst();
            completed = slot.serial;
            slot.retire();
            free.add(slot);
        }
        return completed;
    }

    /// Waits for all queue users, including presentation.
    void idle() {
        if (!lost) {
            check(vk.call(DEVICE_IDLE, handle));
            completedFence();
        }
    }

    /// Releases outstanding resources before their parent objects.
    @Override public void close() {
        if (closed) return;
        try {
            if (active != null) active.close();
            try {
                idle();
            } catch (GPUDeviceLostException ignored) {
                // Lost submissions cannot progress further.
            }
            while (!pending.isEmpty()) pending.removeFirst().close();
            for (var owner : new ArrayList<>(live)) owner.close();
            dummy.close();
            pipelines.close();
            descriptorPool.close();
            assert live.isEmpty() : "Vulkan handles retained after teardown: " + live.size();
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        } finally {
            closed = true;
            pending.forEach(VulkanFrameSlot::close);
            free.forEach(VulkanFrameSlot::close);
            vk.close();
        }
    }

    /// Whether linear DMA-BUF external memory import is supported for BGRA8.
    @Override public boolean supportsSharedImport() { return dmaBufImport; }

    /// Acquires a producer-released, linear DMA-BUF image from GENERAL layout.
    @Override public ImportedTexture importSharedTexture(SharedTextureDescriptor source) {
        validateImport(source);
        int code = switch (source.format()) {
            case BGRA8_UNORM -> 44;
            case RGBA8_UNORM -> 37;
            case RGBA16_FLOAT -> 97;
            default -> throw new UnsupportedOperationException("Unsupported DMA-BUF import format: " + source.format());
        };
        if (!VulkanSharedRenderTarget.supports(this, code, 4)) {
            throw new UnsupportedOperationException("Unsupported DMA-BUF import format");
        }
        int drm = code == 44 ? 0x34325241 : code == 37 ? 0x34324241 : 0x48344241;
        if (source.handleValue() < 0 || source.handleValue() > Integer.MAX_VALUE || drm != source.nativeFormatCode())
            throw new IllegalArgumentException("Invalid DMA-BUF descriptor");
        var desc = new GPUTextureDescriptor(source.width(), source.height(), source.format(),
                GPUTextureUsage.SAMPLED.mask(), "DMA-BUF import");
        var texture = new VulkanTexture(this, desc, 0, code, true, (int) source.handleValue(), source.rowStrideBytes());
        live.add(texture);
        try {
            texture.layout = 1;
            transfer(cmd -> texture.transition(cmd, 5));
            return ImportedTexture.of(source, texture);
        } catch (RuntimeException | Error failure) {
            texture.close();
            throw failure;
        }
    }
}
