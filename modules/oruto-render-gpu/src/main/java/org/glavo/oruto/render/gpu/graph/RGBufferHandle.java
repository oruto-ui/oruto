package org.glavo.oruto.render.gpu.graph;

import org.jetbrains.annotations.NotNullByDefault;

/// Lightweight handle identifying a buffer resource within a single {@link RenderGraph} build.
@NotNullByDefault
public record RGBufferHandle(int index) {
    /// Rejects negative handle indices.
    public RGBufferHandle {
        if (index < 0) {
            throw new IllegalArgumentException("Buffer handle index must be non-negative: " + index);
        }
    }
}
