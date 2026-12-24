package cloud.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable device factory independent of the window host.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GpuHal {
    /// Opens a caller-owned device generation.
    GpuDevice createDevice();

    /// Stable provider identifier when the factory represents a known backend.
    default String backendId() { return "gpu"; }
}
