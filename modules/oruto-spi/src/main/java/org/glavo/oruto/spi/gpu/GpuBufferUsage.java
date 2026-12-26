package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Combinable buffer binding flags.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuBufferUsage {
    /// Vertex.
    VERTEX,
    /// Index.
    INDEX,
    /// Instance.
    INSTANCE,
    /// Uniform.
    UNIFORM,
    /// Storage read.
    STORAGE_READ;

    /// Bit to combine with other flags using bitwise OR.
    public int mask() {
        return 1 << ordinal();
    }

    /// Validates an allocation request.
    static void validate(int mask) {
        if (mask <= 0 || mask >= 32) throw new IllegalArgumentException("Invalid usage flags");
    }
}
