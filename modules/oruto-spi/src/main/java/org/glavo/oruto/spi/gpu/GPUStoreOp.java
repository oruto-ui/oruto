package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Attachment disposition at the end of a programmable render pass.
@NotNullByDefault
public enum GPUStoreOp {
    /// Persists rendered contents for subsequent passes or sampling.
    STORE,
    /// Allows the driver to discard rendered contents at the end of the pass.
    DISCARD
}
