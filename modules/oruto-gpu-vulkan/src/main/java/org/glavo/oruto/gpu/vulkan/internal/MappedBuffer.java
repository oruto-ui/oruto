package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Coherent Vulkan staging, vertex or uniform allocation mapped for its entire lifetime.
@NotNullByDefault
final class MappedBuffer implements AutoCloseable {
    /// Owning logical device.
    private final VulkanDevice d;
    /// Revokes access to mapped memory on release.
    private final Arena lifetime = Arena.ofShared();
    /// Native buffer.
    long handle;
    /// Dedicated host-visible memory.
    private long memory;
    /// Whether unmapping is required.
    private boolean mapped;
    /// Accessible bytes, excluding allocation padding.
    final MemorySegment pixels;

    /// Binds the first compatible coherent heap and maps the requested range.
    @SuppressWarnings("restricted")
    MappedBuffer(VulkanDevice d, long size, int usage) {
        this.d = d;
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_LONG);
            var info = struct(a, 56, 12);
            put(info, 24, size);
            i(info, 32, usage);
            d.check(d.vk.call(CREATE_BUFFER, d.handle, info, 0L, out));
            handle = out.get(JAVA_LONG, 0);
            var req = a.allocate(24, 8);
            d.vk.call(GET_BUFFER_MEMORY_REQUIREMENTS, d.handle, handle, req);
            var alloc = struct(a, 32, 5);
            put(alloc, 16, req.get(JAVA_LONG, 0));
            i(alloc, 24, d.memoryType(req.get(JAVA_INT, 16), 6));
            d.check(d.vk.call(ALLOCATE_MEMORY, d.handle, alloc, 0L, out));
            memory = out.get(JAVA_LONG, 0);
            d.check(d.vk.call(BIND_BUFFER_MEMORY, d.handle, handle, memory, 0L));
            d.check(d.vk.mapMemory(d.handle, memory, 0L, size, 0, out));
            mapped = true;
            pixels = out.get(ADDRESS, 0).reinterpret(size, lifetime, null);
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    /// Releases the allocation after its last dependent submission.
    @Override public void close() {
        if (!lifetime.scope().isAlive()) return;
        lifetime.close();
        if (mapped) d.vk.unmapMemory(d.handle, memory);
        if (handle != 0) d.vk.call(DESTROY_BUFFER, d.handle, handle, 0L);
        if (memory != 0) d.vk.call(FREE_MEMORY, d.handle, memory, 0L);
    }
}
