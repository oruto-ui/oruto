package org.glavo.oruto.render.gpu.graph;

import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable description of a transient texture managed and aliased by {@link RGTransientPool}.
@NotNullByDefault
public record RGTextureDesc(
        int width,
        int height,
        GPUTextureFormat format,
        int usageMask,
        String label
) {
    /// Validates strictly positive dimensions, non-null metadata, and positive usage flags.
    public RGTextureDesc {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(label, "label");
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Texture dimensions must be positive: " + width + "x" + height);
        }
        if (usageMask <= 0) {
            throw new IllegalArgumentException("usageMask must be positive: " + usageMask);
        }
    }

    /// Estimates uncompressed GPU memory footprint in bytes for this texture.
    public long estimatedByteSize() {
        return (long) width * height * format.bytesPerPixel();
    }
}
