package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.ArrayList;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Fence-owned commands and upload storage, reused only after retirement.
@NotNullByDefault
final class VulkanFrameSlot implements AutoCloseable {
    /// Maximum draw count in one descriptor pool.
    private static final int SETS = 256;
    /// Owner.
    private final VulkanDevice d;
    /// Per-slot command allocator.
    private long pool;
    /// Primary recording buffer.
    final long cmd;
    /// Completion signal for this slot.
    long fence;
    /// Last submission number.
    long serial;
    /// Descriptor pools retained at the high-water mark.
    private final ArrayList<Long> pools = new ArrayList<>();
    /// Draw sets consumed in this recording.
    private int draws;
    /// Resources still in use by the submitted commands.
    private final ArrayList<AutoCloseable> deferred = new ArrayList<>();
    /// Reusable snapshot images owned by this slot until retirement.
    private final ArrayList<VulkanTexture> snapshots = new ArrayList<>();
    /// Dynamic uniform storage.
    final Ring uniforms;
    /// Vertex input storage.
    final Ring instances;

    /// Creates the primary command buffer and its fence.
    VulkanFrameSlot(VulkanDevice d) {
        this.d = d;
        uniforms = new Ring(16, d.uniformAlignment);
        instances = new Ring(128 | 64, 16); // VERTEX_BUFFER_BIT | INDEX_BUFFER_BIT
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_LONG);
            var info = struct(a, 24, 39);
            i(info, 20, d.family);
            d.check(d.vk.call(CREATE_COMMAND_POOL, d.handle, info, 0L, out));
            pool = out.get(JAVA_LONG, 0);
            var alloc = struct(a, 32, 40);
            put(alloc, 16, pool);
            i(alloc, 28, 1);
            d.check(d.vk.call(ALLOCATE_COMMAND_BUFFERS, d.handle, alloc, out));
            cmd = out.get(JAVA_LONG, 0);
            d.check(d.vk.call(CREATE_FENCE, d.handle, struct(a, 24, 8), 0L, out));
            fence = out.get(JAVA_LONG, 0);
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    /// Starts a new one-time submission after retirement.
    void begin() {
        d.check(d.vk.call(RESET_COMMAND_POOL, d.handle, pool, 0));
        for (long p : pools) d.check(d.vk.call(RESET_DESCRIPTOR_POOL, d.handle, p, 0));
        draws = 0;
        uniforms.cursor = instances.cursor = 0;
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 32, 42);
            i(info, 16, 1);
            d.check(d.vk.beginCommandBuffer(cmd, info));
        }
    }

    /// Allocates a fresh set, retaining all earlier pools until the fence signals.
    long descriptor(Arena a) {
        return descriptorFor(a, d.pipelines.descriptorLayout);
    }

    /// Allocates a fresh descriptor set using an explicit descriptor set layout.
    long descriptorFor(Arena a, long setLayout) {
        int index = draws / SETS;
        var out = a.allocate(JAVA_LONG);
        if (index == pools.size()) {
            var sizes = a.allocateFrom(JAVA_INT, 8, SETS, 2, 3 * SETS, 0, 2 * SETS);
            var info = struct(a, 40, 33);
            i(info, 20, SETS);
            i(info, 24, 3);
            ptr(info, 32, sizes);
            d.check(d.vk.call(CREATE_DESCRIPTOR_POOL, d.handle, info, 0L, out));
            pools.add(out.get(JAVA_LONG, 0));
        }
        var alloc = struct(a, 40, 34);
        put(alloc, 16, pools.get(index));
        i(alloc, 24, 1);
        ptr(alloc, 32, a.allocateFrom(JAVA_LONG, setLayout));
        d.check(d.vk.call(ALLOCATE_DESCRIPTOR_SETS, d.handle, alloc, out));
        draws++;
        return out.get(JAVA_LONG, 0);
    }

    /// Keeps a resource alive through the current submission.
    void defer(AutoCloseable resource) { deferred.add(resource); }

    /// Reuses a frame-local sampleable copy image matching dimensions and format without aliasing active operands.
    VulkanTexture acquireSnapshot(int width, int height, int format,
                                  @Nullable VulkanTexture avoid0, @Nullable VulkanTexture avoid1,
                                  @Nullable VulkanTexture avoid2) {
        for (int i = 0; i < snapshots.size(); i++) {
            VulkanTexture candidate = snapshots.get(i);
            if (candidate != avoid0 && candidate != avoid1 && candidate != avoid2
                    && candidate.width() == width && candidate.height() == height && candidate.format == format) {
                return candidate;
            }
        }
        var copy = new VulkanTexture(d, new GpuTextureDescriptor(width, height,
                switch (format) {
                    case 50, 44 -> GpuTextureFormat.BGRA8_UNORM;
                    case 9 -> GpuTextureFormat.R8_UNORM;
                    case 97 -> GpuTextureFormat.RGBA16_FLOAT;
                    default -> GpuTextureFormat.RGBA8_UNORM;
                },
                GpuTextureUsage.SAMPLED.mask(), "Pass snapshot"), 0L, format);
        snapshots.add(copy);
        return copy;
    }

    /// Releases transient resources after completion or cancellation.
    void retire() {
        @Nullable RuntimeException failure = null;
        while (!deferred.isEmpty()) {
            try {
                deferred.removeLast().close();
            } catch (Exception e) {
                if (failure == null) failure = new IllegalStateException("Failed to retire frame", e);
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    /// Destroys idle command and descriptor storage.
    @Override public void close() {
        if (pool != 0) d.vk.call(DESTROY_COMMAND_POOL, d.handle, pool, 0L);
        if (fence != 0) d.vk.call(DESTROY_FENCE, d.handle, fence, 0L);
        pool = fence = 0;
        for (long p : pools) d.vk.call(DESTROY_DESCRIPTOR_POOL, d.handle, p, 0L);
        pools.clear();
        instances.close();
        uniforms.close();
        for (var copy : snapshots) copy.destroy(true);
        snapshots.clear();
        retire();
    }

    /// Aligned bump allocator. Growth never invalidates a recorded buffer binding.
    @NotNullByDefault
    final class Ring implements AutoCloseable {
        /// Native usage mask.
        private final int usage;
        /// Required slice alignment.
        private final int alignment;
        /// Current storage, allocated lazily.
        private @Nullable MappedBuffer buffer;
        /// End of the last slice.
        private long cursor;
        /// Byte offset of the current slice.
        long offset;

        /// Configures allocation policy.
        Ring(int usage, int alignment) {
            this.usage = usage;
            this.alignment = alignment;
        }

        /// Returns storage with an exclusive range at offset.
        MappedBuffer reserve(long bytes) {
            offset = (cursor + alignment - 1) & -(long) alignment;
            if (buffer == null || offset + bytes > buffer.pixels.byteSize() || offset > Integer.MAX_VALUE) {
                long capacity = buffer == null ? 65536 : buffer.pixels.byteSize() * 2;
                var next = new MappedBuffer(d, Math.max(capacity, bytes), usage);
                if (buffer != null) defer(buffer);
                buffer = next;
                offset = 0;
            }
            cursor = offset + bytes;
            return buffer;
        }

        /// Releases the retained allocation.
        @Override public void close() {
            if (buffer != null) buffer.close();
            buffer = null;
        }
    }
}
