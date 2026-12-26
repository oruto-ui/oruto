package org.glavo.oruto.gpu.vulkan.internal;

import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;

/// Aligned, zero-initialized native records for the 64-bit Vulkan ABI.
@NotNullByDefault
final class VkUtil {
    /// No instances.
    private VkUtil() {}

    /// Allocates a tagged structure with a null extension chain.
    static MemorySegment struct(Arena arena, int size, int tag) {
        var data = arena.allocate(size, 8);
        i(data, 0, tag);
        return data;
    }

    /// Writes a native 32-bit field.
    static void i(MemorySegment data, int offset, int value) { data.set(JAVA_INT, offset, value); }

    /// Writes a native 64-bit field.
    static void put(MemorySegment data, int offset, long value) { data.set(JAVA_LONG, offset, value); }

    /// Writes an address field.
    static void ptr(MemorySegment data, int offset, MemorySegment value) { data.set(ADDRESS, offset, value); }

    /// Writes a single precision field.
    static void f(MemorySegment data, int offset, float value) { data.set(JAVA_FLOAT, offset, value); }
}
