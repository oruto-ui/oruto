package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation scheduling policy.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FramePacingMode {
    /// Waits for refresh only when work is pending.
    ON_DEMAND_VSYNC,
    /// Limits presentation to the configured rate.
    CAPPED,
    /// Requests a frame at every refresh.
    CONTINUOUS_VSYNC,
    /// Requests immediate presentation when available.
    UNCAPPED
}
