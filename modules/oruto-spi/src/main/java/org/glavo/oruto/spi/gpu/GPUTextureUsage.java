package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Combinable texture access flags.
@NotNullByDefault
public enum GPUTextureUsage {
    /// Sampled.
    SAMPLED,
    /// Render target.
    RENDER_TARGET,
    /// Copy src.
    COPY_SRC,
    /// Copy dst.
    COPY_DST,
    /// Depth-stencil attachment for hardware Z-buffer passes.
    DEPTH_ATTACHMENT,
    /// Storage texture (UAV / {@code texture_storage_2d} / {@code image2D}) for compute writes.
    STORAGE;

    /// Bitmask of all declared texture usage flags.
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
