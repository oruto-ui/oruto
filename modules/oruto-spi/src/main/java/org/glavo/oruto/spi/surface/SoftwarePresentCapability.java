package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Leases a software presentation buffer to one renderer at a time.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SoftwarePresentCapability {
    /// Returns null for empty extents or when presentation is unavailable.
    @Nullable SoftwareFrame acquireFrame(int physicalWidth, int physicalHeight);
}
