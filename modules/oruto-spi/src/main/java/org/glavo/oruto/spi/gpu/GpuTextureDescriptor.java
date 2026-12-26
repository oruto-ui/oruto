package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Texture storage and permitted usage.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuTextureDescriptor(int width, int height, GpuTextureFormat format, int usageMask, String label) {
    /// Rejects malformed descriptors before driver allocation.
    public GpuTextureDescriptor {
        Objects.requireNonNull(format);
        Objects.requireNonNull(label);
        GpuTextureUsage.validate(usageMask);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty texture");
    }
}
