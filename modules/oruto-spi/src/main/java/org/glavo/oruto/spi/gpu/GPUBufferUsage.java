package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Combinable buffer binding flags.
@NotNullByDefault
public enum GPUBufferUsage {
    /// Vertex.
    VERTEX,
    /// Index.
    INDEX,
    /// Instance.
    INSTANCE,
    /// Uniform.
    UNIFORM,
    /// Storage read.
    STORAGE_READ,
    /// Read/write storage buffer (SSBO / UAV) for compute and shader read/write access.
    STORAGE;

    /// Bitmask of all declared buffer usage flags.
    private static final int ALL_BITS = (1 << values().length) - 1;

    /// Bit to combine with other flags using bitwise OR.
    public int mask() {
        return 1 << ordinal();
    }

    /// Validates an allocation request.
    static void validate(int mask) {
        if (mask <= 0 || (mask & ~ALL_BITS) != 0) throw new IllegalArgumentException("Invalid usage flags");
    }
}
