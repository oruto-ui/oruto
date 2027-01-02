package org.glavo.oruto.render.gpu.graph;

import org.jetbrains.annotations.NotNullByDefault;

/// Lightweight handle identifying a texture resource within a single {@link RenderGraph} build.
@NotNullByDefault
public record RGTextureHandle(int index) {
    /// Rejects negative handle indices.
    public RGTextureHandle {
        if (index < 0) {
            throw new IllegalArgumentException("Texture handle index must be non-negative: " + index);
        }
    }
}
