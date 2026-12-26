package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;

/// Discovery metadata. Selection and fallback policy belong to the application.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuHalProvider {
    /// Stable lowercase backend identifier.
    String id();

    /// Presentation technology.
    GpuBackendKind kind();

    /// Higher values indicate a stronger preference among compatible providers.
    int priority();

    /// Cheap availability probe safe on unsupported operating systems.
    boolean isAvailable();

    /// Checks compatibility before probing the installed driver.
    default boolean isAvailable(NativeSurfaceKind surface) {
        return (surface != NativeSurfaceKind.GBM_SURFACE || kind() == GpuBackendKind.OPENGL
                || kind() == GpuBackendKind.GLES3) && isAvailable();
    }

    /// Creates a device factory for the chosen backend.
    GpuHal create();
}
