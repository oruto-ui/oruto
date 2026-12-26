package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Accepts bounded software-rendered regions instead of requiring a frame-sized write lease.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SoftwareRegionPresentCapability {
    /// Starts a frame or returns null for empty extents or temporary unavailability.
    @Nullable SoftwareRegionSession beginFrame(int physicalWidth, int physicalHeight);

    /// Selects streaming on surfaces that also support full-frame leases.
    default boolean prefersRegionPresentation() { return true; }
}
