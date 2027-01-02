package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Memory and execution hazard scopes for explicit GPU barriers between passes or dispatches.
@NotNullByDefault
public enum GPUBarrierScope {
    /// Makes writes from a preceding compute dispatch visible to a subsequent compute dispatch.
    COMPUTE_TO_COMPUTE,
    /// Makes storage buffer or image writes from a compute dispatch visible to graphics pipeline stages.
    COMPUTE_TO_GRAPHICS,
    /// Makes writes from graphics passes visible to a subsequent compute dispatch.
    GRAPHICS_TO_COMPUTE,
    /// Transitions color render target writes so subsequent shader stages can sample or read them.
    RENDER_TARGET_TO_SHADER_READ,
    /// Transitions depth attachment writes so subsequent shader stages can sample or read them.
    DEPTH_WRITE_TO_SHADER_READ,
    /// Full memory barrier synchronizing all prior GPU writes with all subsequent GPU reads and writes.
    ALL
}
