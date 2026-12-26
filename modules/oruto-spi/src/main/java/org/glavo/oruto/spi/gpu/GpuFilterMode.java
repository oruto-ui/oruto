package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Texture sampling filter.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuFilterMode {
    /// Nearest.
    NEAREST,
    /// Linear.
    LINEAR
}
