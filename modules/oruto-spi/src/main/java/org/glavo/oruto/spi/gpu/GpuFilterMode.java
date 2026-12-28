package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Texture sampling filter.
@NotNullByDefault
public enum GpuFilterMode {
    /// Nearest.
    NEAREST,
    /// Linear.
    LINEAR
}
