package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;

/// Portable device factory independent of the window host.
@NotNullByDefault
@FunctionalInterface
public interface GPUBackend {
    /// Opens a caller-owned device generation.
    GPUDevice createDevice();

    /// Opens a device on the native display of the target when the backend requires display affinity.
    default GPUDevice createDevice(Surface target) { return createDevice(); }

    /// Stable provider identifier when the factory represents a known backend.
    default String backendId() { return "gpu"; }

    /// Nonnegative enumeration index when pinned to a specific physical adapter, or {@code -1} for automatic selection.
    default int adapterIndex() { return -1; }
}
