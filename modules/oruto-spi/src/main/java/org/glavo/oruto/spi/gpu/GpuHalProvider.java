package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import java.util.List;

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
        if (surface == NativeSurfaceKind.ANDROID_NATIVE_WINDOW) {
            return (kind() == GpuBackendKind.VULKAN || kind() == GpuBackendKind.GLES3) && isAvailable();
        }
        return (surface != NativeSurfaceKind.GBM_SURFACE || kind() == GpuBackendKind.OPENGL
                || kind() == GpuBackendKind.GLES3) && isAvailable();
    }

    /// Lists compatible adapters without opening a swapchain. Legacy providers expose one default adapter.
    default @Unmodifiable List<GpuAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        if (!isAvailable(surface)) return List.of();
        return List.of(new GpuAdapterInfo(id(), kind(), 0, id(), 0, 0, GpuAdapterKind.UNKNOWN, 0L, null, true));
    }

    /// Targets an index from {@link #enumerateAdapters}. Legacy providers use the default adapter.
    default GpuHal create(int adapterIndex) {
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        return create();
    }

    /// Creates a device factory for the chosen backend.
    GpuHal create();
}
