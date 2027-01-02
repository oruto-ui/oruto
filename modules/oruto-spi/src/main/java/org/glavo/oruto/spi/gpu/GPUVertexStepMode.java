package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Advance rate for a vertex buffer binding slot.
@NotNullByDefault
public enum GPUVertexStepMode {
    /// Advances once per vertex.
    VERTEX,
    /// Advances once per instance.
    INSTANCE
}
