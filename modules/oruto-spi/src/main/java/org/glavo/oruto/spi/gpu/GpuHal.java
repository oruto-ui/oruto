package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;

/// Portable device factory independent of the window host.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GpuHal {
    /// Opens a caller-owned device generation.
    GpuDevice createDevice();

    /// Opens a device on the native display of the target when the backend requires display affinity.
    default GpuDevice createDevice(Surface target) { return createDevice(); }

    /// Stable provider identifier when the factory represents a known backend.
    default String backendId() { return "gpu"; }
}
