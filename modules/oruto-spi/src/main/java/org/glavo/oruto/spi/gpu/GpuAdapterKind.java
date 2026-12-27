package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical or emulated adapter type reported by a backend.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuAdapterKind {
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
