package org.glavo.oruto.render.gpu.graph;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical GPU access state of a render-graph texture or buffer for automatic barrier derivation.
@NotNullByDefault
public enum RGResourceState {
    /// Uninitialized or discarded resource state prior to the first write in a frame.
    UNDEFINED,
    /// Bound as a color render target attachment for graphics output.
    RENDER_TARGET,
    /// Bound as a depth attachment for graphics depth writes.
    DEPTH_WRITE,
    /// Bound for shader sampling or read-only access in graphics or compute passes.
    SHADER_READ,
    /// Bound for unordered read/write storage access in a compute pass.
    COMPUTE_WRITE,
    /// Source of a GPU copy or blit transfer.
    COPY_SRC,
    /// Destination of a GPU copy or blit transfer.
    COPY_DST,
    /// Exported to the platform presentation engine.
    PRESENT
}
