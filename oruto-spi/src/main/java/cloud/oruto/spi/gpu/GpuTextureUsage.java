package cloud.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Combinable texture access flags.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuTextureUsage {
    /// Sampled.
    SAMPLED,
    /// Render target.
    RENDER_TARGET,
    /// Copy src.
    COPY_SRC,
    /// Copy dst.
    COPY_DST;

    /// Bit to combine with other flags using bitwise OR.
    public int mask() {
        return 1 << ordinal();
    }

    /// Validates an allocation request.
    static void validate(int mask) {
        if (mask <= 0 || mask >= 16) throw new IllegalArgumentException("Invalid usage flags");
    }
}
