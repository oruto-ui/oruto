package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical or emulated adapter type reported by a backend.
@NotNullByDefault
public enum GPUAdapterKind {
    /// Dedicated hardware.
    DISCRETE,
    /// Graphics integrated with the processor.
    INTEGRATED,
    /// Virtualized device.
    VIRTUAL,
    /// Software implementation.
    SOFTWARE,
    /// Type not reported.
    UNKNOWN
}
