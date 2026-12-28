package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Initial attachment contents.
@NotNullByDefault
public enum GpuLoadAction {
    /// Clear.
    CLEAR,
    /// Load.
    LOAD,
    /// Dont care.
    DONT_CARE
}
