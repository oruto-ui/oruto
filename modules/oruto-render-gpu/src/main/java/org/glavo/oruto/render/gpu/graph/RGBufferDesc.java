package org.glavo.oruto.render.gpu.graph;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable description of a transient buffer managed and aliased by {@link RGTransientPool}.
@NotNullByDefault
public record RGBufferDesc(
        long byteSize,
        int usageMask,
        boolean hostWritable,
        String label
) {
    /// Validates positive size, positive usage flags, and non-null label.
    public RGBufferDesc {
        Objects.requireNonNull(label, "label");
        if (byteSize <= 0L) {
            throw new IllegalArgumentException("byteSize must be positive: " + byteSize);
        }
        if (usageMask <= 0) {
            throw new IllegalArgumentException("usageMask must be positive: " + usageMask);
        }
    }
}
