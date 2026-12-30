package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Texture storage and permitted usage.
@NotNullByDefault
public record GPUTextureDescriptor(int width, int height, GPUTextureFormat format, int usageMask, String label) {
    /// Rejects malformed descriptors before driver allocation.
    public GPUTextureDescriptor {
        Objects.requireNonNull(format);
        Objects.requireNonNull(label);
        GPUTextureUsage.validate(usageMask);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty texture");
    }
}
